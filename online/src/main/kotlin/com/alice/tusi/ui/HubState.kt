package com.alice.tusi.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import com.alice.toast.ToastAppearanceBridge
import com.alice.toast.deviceApplyGuideHintForFormat
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.CommunityCatalog
import com.alice.tusi.catalog.CommunityCatalogRepository
import com.alice.tusi.catalog.CommunityIconEntry
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.OriginalsCatalogStore
import com.alice.tusi.catalog.PackCoverageStats
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.catalog.RemoteCatalogRepository
import com.alice.tusi.catalog.RemoteIndex
import com.alice.tusi.catalog.SecurityIo
import com.alice.tusi.catalog.SyncMode
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.deploy.ThemeArchiveValidator
import com.alice.tusi.deploy.VendorThemeFormat
import com.alice.tusi.feedback.AppAdaptBucket
import com.alice.tusi.feedback.ScannedAppFeedbackRow
import com.alice.tusi.feedback.UnifiedFeedbackManager
import com.alice.tusi.feedback.WaitlistItem
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.CustomPackSnapshot
import com.alice.tusi.packer.DirectThemeDirectoryWriter
import com.alice.tusi.packer.OnlineThemeExporter
import com.alice.tusi.packer.PngBundleExporter
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.packer.ThemeExportOptions
import com.alice.tusi.packer.ThemeExportTarget
import com.alice.tusi.provider.ApkInstallProvider
import com.alice.tusi.provider.FeedbackFileProvider
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.OneClickAdaptEngine
import com.alice.tusi.studio.StudioAssetsStore
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioRepository
import com.alice.tusi.studio.StudioToneConfig
import com.alice.tusi.updater.ApkUpdateDownloader
import com.alice.tusi.updater.BatchUpdateQueue
import com.alice.tusi.updater.InstallOutcome
import com.alice.tusi.updater.InstalledArtifactSnapshot
import com.alice.tusi.updater.InstalledCustomPackInfo
import com.alice.tusi.updater.PackInstallManager
import com.alice.tusi.updater.PackInstallStatus
import com.orange.ui.OrangeSnackbarDuration
import com.orange.ui.OrangeSnackbarHostState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val THEME_ASSISTANT_PKG = "com.alice.toast.assistant"
private const val MAX_DIY_UNDO_ENTRIES = 20
private const val DIY_UNDO_COALESCE_MS = 900L
private const val RECIPE_SAVE_DEBOUNCE_MS = 300L
private val SAFE_SLUG_RE = Regex("^[a-z0-9_-]{1,64}$")

data class AutoAdaptBackup(
    val recipeId: String,
    val styleId: String,
    val prevOverrides: Map<String, IconOverride>,
    val prevUnadaptedMask: Boolean = false,
)

data class ExportCompletionState(
    val target: ThemeExportTarget,
    val message: String,
    val guideHint: String,
    val verifiedInstalled: Boolean = false,
    val installedPackageName: String? = null,
    val directWrittenPath: String? = null,
)

private data class PendingInstallVerify(
    val packageName: String,
    val beforeUpdateTimeMs: Long,
    val target: ThemeExportTarget,
    val summaryMessage: String,
    val styleId: String,
    val snapshotToCommit: CustomPackSnapshot?,
)

private data class PendingCustomApkPermission(
    val apkFile: File,
    val packageName: String,
    val summaryMessage: String,
    val styleId: String,
    val snapshotToCommit: CustomPackSnapshot?,
)

/**
 * Central state holder for the unified Tusi icon-pack framework (`tusi-app` & offline icon packs).
 * Hosted in a ViewModel so long-running jobs survive config changes and pending picker targets
 * survive process death via SavedStateHandle.
 */
class HubState(
    context: Context,
    private val scope: CoroutineScope,
    var snackbarHostState: OrangeSnackbarHostState,
    val config: AppShellConfig = AppShellConfig(),
    private val savedStateHandle: SavedStateHandle? = null,
) {
    private val appContext = context.applicationContext
    private val versionInfo = readAppVersionInfo(appContext)
    val appVersionName: String = versionInfo.first
    val appVersionCode: Long = versionInfo.second
    private val exportPrefs = appContext.getSharedPreferences("tusi_export_prefs", Context.MODE_PRIVATE)

    val catalogRepo = RemoteCatalogRepository(appContext)
    val communityRepo = CommunityCatalogRepository(appContext)
    val studioRepo = StudioRepository(appContext)
    val installManager = PackInstallManager(appContext)
    val feedbackManager = UnifiedFeedbackManager(appContext)
    val customPacker = CustomApkPacker(appContext)

    private val refreshMutex = Mutex()
    private val recipeSaveLock = Any()
    private var recipeSaveJob: Job? = null
    private val pendingRecipeSaves = LinkedHashMap<String, MixRecipe>()
    private val recipeRevision = AtomicLong(0L)
    private val packingTaskToken = AtomicLong(0L)
    private val waitlistVersion = AtomicLong(0L)
    @Volatile
    private var lastLocalRefreshAtMs: Long = 0L

    var remoteIndex by mutableStateOf<RemoteIndex?>(
        if (config.useLocalAssetsOnly) null else catalogRepo.loadCachedIndex(),
    )
        private set
    private var activeImageBaseUrl: String =
        remoteIndex?.imageBaseUrl ?: RemoteCatalogRepository.DEFAULT_IMAGE_BASE_URL
    private var activeMirrorPrefixes: List<String> =
        remoteIndex?.mirrors?.map { it.prefix }?.ifEmpty { HybridIconAssetStore.DEFAULT_MIRROR_PREFIXES }
            ?: HybridIconAssetStore.DEFAULT_MIRROR_PREFIXES
    var assetStore by mutableStateOf(
        HybridIconAssetStore(
            context = appContext,
            imageBaseUrl = activeImageBaseUrl,
            mirrorPrefixes = activeMirrorPrefixes,
            localOnly = config.useLocalAssetsOnly,
        ),
    )
        private set

    var catalogData by mutableStateOf<CatalogData?>(
        if (config.useLocalAssetsOnly) null else catalogRepo.loadCachedCatalog(),
    )
        private set
    var mappingBundle by mutableStateOf<MappingBundle?>(
        if (config.useLocalAssetsOnly) null else catalogRepo.loadCachedMapping(),
    )
        private set
    var communityCatalog by mutableStateOf<CommunityCatalog>(communityRepo.loadCachedCatalog())
        private set
    var communityLoading by mutableStateOf(false)
        private set
    var installedApps by mutableStateOf<List<InstalledAppEntry>>(emptyList())
        private set
    var coverageByStyle by mutableStateOf<Map<String, PackCoverageStats>>(emptyMap())
        private set
    var installStatusById by mutableStateOf<Map<String, InstalledArtifactSnapshot>>(emptyMap())
        private set
    var selfUpdate by mutableStateOf<RemoteArtifactInfo?>(null)
        private set
    var installedCustomPacks by mutableStateOf<List<InstalledCustomPackInfo>>(emptyList())
        private set
    val activeTargetPackageName: String
        get() = CustomApkPacker.previewTargetPackageName(activeRecipe, appContext.packageName)

    fun targetPackageNameFor(recipe: MixRecipe): String =
        CustomApkPacker.previewTargetPackageName(recipe, appContext.packageName)

    fun validateExportPackage(raw: String): String? =
        CustomApkPacker.validateExportPackageError(raw, appContext.packageName)

    private fun knownCustomPackages(): Set<String> {
        val saved = exportPrefs.getStringSet("known_custom_packages", emptySet()).orEmpty()
        val out = LinkedHashSet<String>(saved)
        for (r in recipes) {
            val raw = r.exportPackageName.trim()
            if (raw.isNotEmpty() && validateExportPackage(raw) == null) {
                out.add(raw)
            }
        }
        return out
    }

    private fun recordKnownCustomPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty() || validateExportPackage(clean) != null) return
        val next = LinkedHashSet<String>(exportPrefs.getStringSet("known_custom_packages", emptySet()).orEmpty())
        if (next.add(clean)) {
            exportPrefs.edit().putStringSet("known_custom_packages", next).apply()
        }
    }

    fun suggestCoexistPackageFor(recipe: MixRecipe): String {
        val existing = LinkedHashSet<String>()
        existing.addAll(knownCustomPackages())
        installedCustomPacks.forEach { existing.add(it.packageName) }
        recipes.forEach { existing.add(targetPackageNameFor(it)) }
        return CustomApkPacker.suggestCoexistPackageName(recipe, existing)
    }

    fun updateRecipeExportIdentity(recipeId: String, appLabel: String, packageName: String): String? {
        val pkgClean = packageName.trim()
        validateExportPackage(pkgClean)?.let { return it }
        val labelClean = SecurityIo.sanitizeDisplayText(appLabel, 40)
        if (recipeId == activeRecipe.id) {
            updateActiveRecipe { it.copy(exportAppLabel = labelClean, exportPackageName = pkgClean) }
            if (pkgClean.isNotEmpty()) recordKnownCustomPackage(pkgClean)
            return null
        }
        val target = recipes.firstOrNull { it.id == recipeId } ?: return "未找到目标方案"
        val updated = studioRepo.saveRecipe(target.copy(exportAppLabel = labelClean, exportPackageName = pkgClean))
        recipes = recipes.map { if (it.id == updated.id) updated else it }
        if (pkgClean.isNotEmpty()) recordKnownCustomPackage(pkgClean)
        return null
    }

    val customPackSnapshot: InstalledArtifactSnapshot?
        get() {
            val targetPkg = activeTargetPackageName
            val match = installedCustomPacks.firstOrNull { it.packageName == targetPkg } ?: return null
            return InstalledArtifactSnapshot(
                packageName = match.packageName,
                versionName = match.versionName,
                versionCode = match.versionCode,
                status = PackInstallStatus.UP_TO_DATE,
            )
        }
    var isThemeAssistantInstalled by mutableStateOf(false)
        private set
    var lastCustomBuildMeta by mutableStateOf<CustomPackSnapshot?>(null)
        private set
    var pendingRefreshAppsCount by mutableIntStateOf(0)
        private set

    // Studio recipes (enforced through normalizeForShell)
    var recipes by mutableStateOf<List<MixRecipe>>(studioRepo.listRecipes().map(::normalizeForShell))
        private set
    var activeRecipe by mutableStateOf(
        normalizeForShell(
            recipes.firstOrNull { it.id == studioRepo.getActiveRecipeId() } ?: recipes.first(),
        ),
    )
        private set

    // Device-aware default export target (persisted in SavedStateHandle)
    private var _selectedExportTarget by mutableStateOf(
        run {
            val savedName = savedStateHandle?.get<String>("selected_export_target")
            savedName?.let { n -> ThemeExportTarget.entries.firstOrNull { it.name == n } }
                ?: OnlineThemeExporter.defaultExportTargetForDevice()
        },
    )
    var selectedExportTarget: ThemeExportTarget
        get() = _selectedExportTarget
        set(value) {
            _selectedExportTarget = value
            savedStateHandle?.set("selected_export_target", value.name)
        }

    var vivoCompat192 by mutableStateOf(false)
    var miuiUiVersion by mutableIntStateOf(OnlineThemeExporter.defaultMiuiUiVersion())
    var colorEditorVersion by mutableStateOf(OnlineThemeExporter.defaultColorEditorVersion())
    var includeDynamicIcons by mutableStateOf(
        exportPrefs.getBoolean("export_include_dynamic_icons", true),
    )
        private set

    fun updateIncludeDynamicIcons(enabled: Boolean) {
        includeDynamicIcons = enabled
        exportPrefs.edit().putBoolean("export_include_dynamic_icons", enabled).apply()
    }

    var hasLocalFullAssetsForPrimary by mutableStateOf(config.isOfflinePack)
        private set
    var offlineExportFullCatalog by mutableStateOf(
        exportPrefs.getBoolean("offline_export_full_catalog", true),
    )
        private set

    fun updateOfflineExportFullCatalog(full: Boolean) {
        offlineExportFullCatalog = full
        exportPrefs.edit().putBoolean("offline_export_full_catalog", full).apply()
    }

    private val shouldExportFullCatalog: Boolean
        get() = if (config.isOfflinePack) offlineExportFullCatalog else hasLocalFullAssetsForPrimary

    // Waitlist & feedback
    var waitlist by mutableStateOf<List<WaitlistItem>>(feedbackManager.loadWaitlist())
        private set
    var feedbackSending by mutableStateOf(false)
        private set
    val arrivedWaitlistCount: Int
        get() = waitlist.count { it.arrived }

    // Shared UI transient state (persisted across steps & process death where appropriate)
    private val minStep: Int = if (config.showStyleSelectStep) 0 else 1
    private var _currentStep by mutableIntStateOf(
        (savedStateHandle?.get<Int>("current_step") ?: minStep).coerceIn(minStep, 3),
    )
    var currentStep: Int
        get() = _currentStep
        set(value) {
            val clamped = value.coerceIn(minStep, 3)
            _currentStep = clamped
            savedStateHandle?.set("current_step", clamped)
        }

    var sharedDarkPreview by mutableStateOf(false)
    var replaceModeTab by mutableIntStateOf(0)
    var refreshing by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set

    var packingBusy by mutableStateOf(false)
        private set
    var packingPhase by mutableStateOf("")
        private set
    var packingPercent by mutableIntStateOf(0)
        private set
    private var packingCancelFlag = AtomicBoolean(false)

    var needsUnknownSourcePrompt by mutableStateOf(false)
    var certMismatchPackage by mutableStateOf<String?>(null)
    var directStorageGranted by mutableStateOf(DirectThemeDirectoryWriter.hasDirectStorageAccess(appContext))
        private set
    var directStoragePromptTarget by mutableStateOf<ThemeExportTarget?>(null)
    var pendingDirectStorageExportTarget by mutableStateOf<ThemeExportTarget?>(null)
    var pendingCompareApp by mutableStateOf<InstalledAppEntry?>(null)
    var pendingReplaceInitialTab by mutableIntStateOf(-1)
    var pendingLibrarySelection by mutableStateOf<LibraryPreviewSelection?>(null)
    var pendingCommunityApply by mutableStateOf<CommunityIconEntry?>(null)

    var pendingLocalIconTarget: InstalledAppEntry? = null
        set(value) {
            field = value
            savedStateHandle?.set("pending_local_icon_comp", value?.flatComponent)
        }
    var pendingSingleExportIcon: Triple<String, String, IconAssetKind>? = null
        set(value) {
            field = value
            val encoded = value?.let { "${it.first}|${it.second}|${it.third.name}" }
            savedStateHandle?.set("pending_single_export", encoded)
        }
    var pendingThemeTargetName: String?
        get() = savedStateHandle?.get<String>("pending_theme_target")
        set(value) {
            savedStateHandle?.set("pending_theme_target", value)
        }

    var lastAutoAdaptBackup by mutableStateOf<AutoAdaptBackup?>(null)
        private set

    // Keyed by "${recipeId}|${styleId}" so handled markers never leak across recipes.
    var sessionHandledPending by mutableStateOf<Map<String, Set<String>>>(emptyMap())
        private set

    // Per-recipe DIY undo stacks keyed by "${recipeId}|${styleId}".
    private var diyUndoByKey by mutableStateOf<Map<String, List<String>>>(emptyMap())
    private var lastDiyUndoPushByKey = HashMap<String, Long>()

    val canUndoDiy: Boolean
        get() = diyUndoByKey[diyUndoKey()].orEmpty().isNotEmpty()

    var customPlateVersion by mutableIntStateOf(0)
        private set
    var customBackdropIds by mutableStateOf<List<String>>(studioRepo.listCustomBackdropIds())
        private set
    var showAboutSheet by mutableStateOf(false)
    var showSponsorSheet by mutableStateOf(false)
    var showFeedbackSheet by mutableStateOf(false)
    var showOfflinePacksSheet by mutableStateOf(false)
    var showSelfUpdateSheet by mutableStateOf(false)

    // Toast undo action pill
    var toastActionLabel by mutableStateOf<String?>(null)
        private set
    var toastActionCallback by mutableStateOf<(() -> Unit)?>(null)
        private set

    var activeDownloadArtifactId by mutableStateOf<String?>(null)
        private set
    var downloadPercent by mutableIntStateOf(0)
        private set
    var downloadBytesDone by mutableStateOf(0L)
        private set
    var downloadBytesTotal by mutableStateOf(0L)
        private set
    var downloadRouteLabel by mutableStateOf("")
        private set
    var downloadError by mutableStateOf<String?>(null)
        private set
    var failedDownloadArtifactId by mutableStateOf<String?>(null)
        private set
    private var downloadCancelFlag = AtomicBoolean(false)
    private var pendingInstallAfterPermission: Pair<File, RemoteArtifactInfo>? = null
    private var pendingCustomApkPermission: PendingCustomApkPermission? = null
    private var pendingInstallVerify: PendingInstallVerify? = null
    private val batchQueue = BatchUpdateQueue()
    var batchUpdate by mutableStateOf(batchQueue.snapshot())
        private set

    var exportCompletion by mutableStateOf<ExportCompletionState?>(null)
        private set
    var lastExportNotice: String?
        get() = exportCompletion?.let { "${it.message}\n${it.guideHint}" }
        set(value) {
            if (value == null) exportCompletion = null
        }

    // Storage metrics
    var iconCacheBytes by mutableStateOf(0L)
        private set

    val updatablePacks: List<RemoteArtifactInfo>
        get() = remoteIndex?.packs.orEmpty().filter {
            installStatusById[it.id]?.status == PackInstallStatus.UPDATE_AVAILABLE
        }

    val totalUpdateCount: Int
        get() = updatablePacks.size + if (selfUpdate != null) 1 else 0

    val currentExportOptions: ThemeExportOptions
        get() = ThemeExportOptions(
            vivoCompat192 = vivoCompat192,
            miuiUiVersion = miuiUiVersion,
            colorEditorVersion = colorEditorVersion,
            includeDynamicIcons = includeDynamicIcons,
        )

    init {
        ToastAppearanceBridge.init(appContext)
        OriginalsCatalogStore.init(appContext)
        StudioAssetsStore.init(appContext, studioRepo)
        ToastAppearanceBridge.setActiveStyle(activeRecipe.primaryStyleId)

        val fixed = config.fixedStyleId?.let(::normalizeStyleId)
        if (fixed != null) {
            val rawActive = recipes.firstOrNull { it.id == studioRepo.getActiveRecipeId() } ?: recipes.first()
            if (normalizeStyleId(rawActive.primaryStyleId) != fixed) {
                enqueueRecipeSave(activeRecipe)
                flushPendingRecipeSaveSync()
            }
        }

        val corruptCount = studioRepo.consumeCorruptRecipeWarning()
        if (corruptCount > 0) {
            toast("检测到 $corruptCount 份损坏方案，已备份为 .corrupt")
        }

        if (!config.useLocalAssetsOnly) {
            assetStore.syncOfficialPackVersions(remoteIndex)
            assetStore.syncCatalogRevisions(catalogData)
            communityRepo.updateMirrors(activeMirrorPrefixes)
        }

        // Cleanup unreferenced local icons and stale packer temp files off the main thread.
        scope.launch(Dispatchers.IO) {
            runCatching { studioRepo.cleanupOrphanLocalIcons(recipes) }
            CustomApkPacker.cleanupStaleTempFiles(appContext)
        }

        refreshAll(forceRemote = !config.useLocalAssetsOnly, quiet = true)
    }

    private fun normalizeForShell(recipe: MixRecipe): MixRecipe {
        val fixed = config.fixedStyleId?.let(::normalizeStyleId) ?: return recipe
        return if (normalizeStyleId(recipe.primaryStyleId) != fixed) {
            recipe.withPrimaryStyle(fixed)
        } else {
            recipe
        }
    }

    private fun sessionKey(recipeId: String = activeRecipe.id, styleId: String = activeRecipe.primaryStyleId): String =
        "$recipeId|${normalizeStyleId(styleId)}"

    private fun diyUndoKey(recipeId: String = activeRecipe.id, styleId: String = activeRecipe.primaryStyleId): String =
        "$recipeId|${normalizeStyleId(styleId)}"

    fun sessionHandledFor(styleId: String = activeRecipe.primaryStyleId): Set<String> =
        sessionHandledPending[sessionKey(activeRecipe.id, styleId)].orEmpty()

    private fun syncAssetStore(idx: RemoteIndex) {
        if (config.useLocalAssetsOnly) return
        val nextBase = idx.imageBaseUrl.ifBlank { RemoteCatalogRepository.DEFAULT_IMAGE_BASE_URL }
        val nextMirrors = idx.mirrors.map { it.prefix }.ifEmpty { HybridIconAssetStore.DEFAULT_MIRROR_PREFIXES }
        communityRepo.updateMirrors(nextMirrors)
        if (nextBase != activeImageBaseUrl || nextMirrors != activeMirrorPrefixes) {
            activeImageBaseUrl = nextBase
            activeMirrorPrefixes = nextMirrors
            assetStore = HybridIconAssetStore(appContext, nextBase, nextMirrors).apply {
                syncOfficialPackVersions(idx)
                syncCatalogRevisions(catalogData)
            }
        } else {
            assetStore.invalidateInstalledApkCache()
            assetStore.syncOfficialPackVersions(idx)
            assetStore.syncCatalogRevisions(catalogData)
        }
    }

    fun refreshCacheSize() {
        scope.launch(Dispatchers.IO) {
            val bytes = assetStore.diskCacheSizeBytes()
            withContext(Dispatchers.Main) {
                iconCacheBytes = bytes
            }
        }
    }

    fun toast(msg: String) {
        toastActionLabel = null
        toastActionCallback = null
        scope.launch {
            snackbarHostState.showSnackbar(msg, duration = OrangeSnackbarDuration.Short)
        }
    }

    fun showUndoToast(msg: String, actionLabel: String = "撤销", onUndo: () -> Unit) {
        toastActionLabel = actionLabel
        toastActionCallback = onUndo
        scope.launch {
            snackbarHostState.showSnackbar(msg, duration = OrangeSnackbarDuration.Long)
        }
    }

    fun clearToastAction() {
        toastActionLabel = null
        toastActionCallback = null
    }

    fun clearExportCompletion() {
        exportCompletion = null
    }

    fun openApplySettingsForLastExport() {
        val target = exportCompletion?.target ?: selectedExportTarget
        if (!installManager.tryOpenApplySettings(target)) {
            toast("请按下方文字路径手动打开设置启用")
        }
    }

    fun refreshDirectStorageAccess() {
        directStorageGranted = DirectThemeDirectoryWriter.hasDirectStorageAccess(appContext)
    }

    fun requestDirectVendorExport(target: ThemeExportTarget) {
        refreshDirectStorageAccess()
        if (!DirectThemeDirectoryWriter.supportsDirectDirectoryExport(target)) return
        if (directStorageGranted) {
            exportOnlineTheme(target = target, writeDirectToVendorDir = true)
        } else {
            directStoragePromptTarget = target
        }
    }

    fun onLegacyStoragePermissionResult(granted: Boolean) {
        refreshDirectStorageAccess()
        val pending = pendingDirectStorageExportTarget
        pendingDirectStorageExportTarget = null
        if (granted && directStorageGranted && pending != null) {
            exportOnlineTheme(target = pending, writeDirectToVendorDir = true)
        } else if (!granted) {
            toast("未获得存储权限，可改用「另存为」导出")
        }
    }

    private fun checkThemeAssistantInstalled(): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(THEME_ASSISTANT_PKG, 0)
        true
    }.getOrDefault(false)

    // --- Unified Refresh Pipeline (Mutex + try/finally + revision guard) ---

    fun refreshLocalState(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && installedApps.isNotEmpty() && (refreshing || now - lastLocalRefreshAtMs < 2_000L)) {
            return
        }
        scope.launch {
            if (!force && !refreshMutex.tryLock()) return@launch
            if (force) refreshMutex.lock()
            try {
                val recipeSnap = activeRecipe
                val revSnap = recipeRevision.get()
                val idx = remoteIndex
                val cat = catalogData
                val map = mappingBundle
                val local = withContext(Dispatchers.IO) {
                    assetStore.invalidateInstalledApkCache()
                    val apps = catalogRepo.scanInstalledLauncherApps()
                    computeLocalSnapshot(apps, idx, cat, map, recipeSnap)
                }
                installedApps = local.apps
                installStatusById = local.statuses
                if (local.selfUpdate != null || !config.isOfflinePack) {
                    selfUpdate = local.selfUpdate
                }
                installedCustomPacks = local.customPacks
                isThemeAssistantInstalled = local.assistantInstalled
                coverageByStyle = local.coverage
                if (recipeRevision.get() == revSnap) {
                    lastCustomBuildMeta = local.buildMeta
                    pendingRefreshAppsCount = local.pendingRefresh
                    hasLocalFullAssetsForPrimary = local.hasLocalFullAssets
                }
                lastLocalRefreshAtMs = System.currentTimeMillis()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep previous state intact on transient local scan failures.
            } finally {
                refreshMutex.unlock()
            }
        }
    }

    fun refreshAll(forceRemote: Boolean = true, quiet: Boolean = false) {
        if (refreshing) return
        refreshing = true
        lastError = null
        // Community catalog is detached so offline/404 never blocks core sync.
        if (!config.useLocalAssetsOnly) {
            refreshCommunity(force = forceRemote, silent = true)
        }
        scope.launch {
            refreshMutex.withLock {
                try {
                    val revSnap = recipeRevision.get()
                    val recipeSnap = activeRecipe
                    val prevIndex = remoteIndex
                    val prevCatalog = catalogData
                    val prevMapping = mappingBundle
                    val hadApps = installedApps.isNotEmpty()

                    val apps: List<InstalledAppEntry>
                    var idx: RemoteIndex? = prevIndex
                    var cat: CatalogData? = prevCatalog
                    var map: MappingBundle? = prevMapping
                    var errMsg: String? = null
                    var dataUpdated = false
                    var indexUpdated = false
                    var deltaMode = false

                    if (config.localCatalogLoader != null) {
                        val loaded = withContext(Dispatchers.IO) {
                            val pairRes = runCatching { config.localCatalogLoader.invoke(appContext) }
                            val scannedApps = catalogRepo.scanInstalledLauncherApps()
                            pairRes to scannedApps
                        }
                        loaded.first.onSuccess { (c, m) ->
                            cat = c
                            map = m
                            catalogData = c
                            mappingBundle = m
                        }.onFailure { e ->
                            if (e is CancellationException) throw e
                            errMsg = e.message?.takeIf { it.isNotBlank() } ?: "本地图库加载失败，请重试"
                        }
                        apps = loaded.second
                    } else {
                        val indexRes: Result<com.alice.tusi.catalog.ConditionalFetch<RemoteIndex>>
                        val syncRes: Result<com.alice.tusi.catalog.DataSyncResult>
                        coroutineScope {
                            val appsDeferred = async { catalogRepo.scanInstalledLauncherApps() }
                            val indexDeferred = async {
                                catalogRepo.fetchIndexConditional(
                                    cachedInMemory = prevIndex,
                                    forceRefresh = forceRemote,
                                )
                            }
                            if (!hadApps) {
                                launch {
                                    val quickApps = appsDeferred.await()
                                    val quickCov = if (prevCatalog != null && prevMapping != null) {
                                        withContext(Dispatchers.Default) {
                                            RemoteCatalogRepository.computeCoverage(quickApps, prevCatalog, prevMapping)
                                        }
                                    } else {
                                        emptyMap()
                                    }
                                    if (installedApps.isEmpty()) {
                                        installedApps = quickApps
                                        if (quickCov.isNotEmpty()) coverageByStyle = quickCov
                                    }
                                }
                            }
                            indexRes = indexDeferred.await()
                            idx = indexRes.getOrNull()?.value ?: prevIndex
                            if (idx != null) {
                                remoteIndex = idx
                                syncAssetStore(idx!!)
                            } else {
                                assetStore.invalidateInstalledApkCache()
                            }
                            val dataDeferred = async {
                                catalogRepo.syncDataBundle(
                                    index = idx,
                                    cachedCatalog = prevCatalog,
                                    cachedMapping = prevMapping,
                                    forceRefresh = forceRemote,
                                )
                            }
                            apps = appsDeferred.await()
                            syncRes = dataDeferred.await()
                        }
                        val synced = syncRes.getOrNull()
                        cat = synced?.catalog ?: prevCatalog
                        map = synced?.mapping ?: prevMapping
                        if (cat != null) {
                            catalogData = cat
                            assetStore.syncCatalogRevisions(cat)
                        }
                        if (idx != null) {
                            assetStore.syncOfficialPackVersions(idx)
                        }
                        if (map != null) mappingBundle = map
                        errMsg = listOfNotNull(
                            indexRes.exceptionOrNull()?.message,
                            syncRes.exceptionOrNull()?.message,
                        ).firstOrNull()
                        dataUpdated = synced != null && !synced.notModified
                        indexUpdated = indexRes.getOrNull()?.notModified == false
                        deltaMode = synced?.mode == SyncMode.DELTA
                    }

                    val wlVerSnap = waitlistVersion.get()
                    val local = withContext(Dispatchers.Default) {
                        val snap = computeLocalSnapshot(apps, idx, cat, map, recipeSnap)
                        val reconciled = if (cat != null && map != null) {
                            feedbackManager.reconcileAndSaveWaitlist(cat!!, map!!)
                        } else {
                            feedbackManager.loadWaitlist()
                        }
                        snap to reconciled
                    }
                    val (snap, reconciled) = local
                    installedApps = snap.apps
                    coverageByStyle = snap.coverage
                    installStatusById = snap.statuses
                    if (!config.isOfflinePack) {
                        selfUpdate = snap.selfUpdate
                        maybeAutoPromptSelfUpdate(snap.selfUpdate)
                    }
                    installedCustomPacks = snap.customPacks
                    isThemeAssistantInstalled = snap.assistantInstalled
                    waitlist = if (waitlistVersion.get() == wlVerSnap) {
                        reconciled
                    } else {
                        feedbackManager.loadWaitlist()
                    }
                    if (recipeRevision.get() == revSnap) {
                        lastCustomBuildMeta = snap.buildMeta
                        pendingRefreshAppsCount = snap.pendingRefresh
                        hasLocalFullAssetsForPrimary = snap.hasLocalFullAssets
                    }
                    lastLocalRefreshAtMs = System.currentTimeMillis()
                    lastError = errMsg

                    if (!quiet) {
                        when {
                            config.localCatalogLoader != null && errMsg != null -> toast("本地图库加载失败：$errMsg")
                            config.localCatalogLoader != null -> toast("已刷新本地图库")
                            errMsg != null -> toast("同步失败：$errMsg")
                            dataUpdated && deltaMode -> toast("已增量同步最新图库")
                            dataUpdated || indexUpdated -> toast("已同步最新图库")
                            else -> toast("已是最新")
                        }
                    }

                    // Quiet self-update check only when online updates are allowed (never when useLocalAssetsOnly=true).
                    val safeUpdateAppId = config.updateAppId.trim().lowercase(Locale.ROOT)
                    if (config.isOfflinePack && !config.useLocalAssetsOnly && SAFE_SLUG_RE.matches(safeUpdateAppId)) {
                        scope.launch {
                            val found = runCatching {
                                catalogRepo.fetchLatestArtifact(safeUpdateAppId)?.takeIf {
                                    it.packageName == appContext.packageName && it.versionCode > appVersionCode
                                }
                            }.getOrNull()
                            if (found != null) {
                                selfUpdate = found
                                maybeAutoPromptSelfUpdate(found)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    lastError = e.message ?: "刷新失败，请重试"
                    if (!quiet) toast("刷新失败：${lastError}")
                } finally {
                    refreshing = false
                }
            }
        }
    }

    private fun maybeAutoPromptSelfUpdate(found: RemoteArtifactInfo?) {
        if (found == null) return
        val lastPrompted = exportPrefs.getLong("auto_prompted_self_vc", 0L)
        if (found.versionCode > lastPrompted) {
            exportPrefs.edit().putLong("auto_prompted_self_vc", found.versionCode).apply()
            showSelfUpdateSheet = true
        }
    }

    private data class LocalSnapshot(
        val apps: List<InstalledAppEntry>,
        val coverage: Map<String, PackCoverageStats>,
        val statuses: Map<String, InstalledArtifactSnapshot>,
        val selfUpdate: RemoteArtifactInfo?,
        val customPacks: List<InstalledCustomPackInfo>,
        val assistantInstalled: Boolean,
        val buildMeta: CustomPackSnapshot?,
        val pendingRefresh: Int,
        val hasLocalFullAssets: Boolean,
    )

    private fun computeLocalSnapshot(
        apps: List<InstalledAppEntry>,
        idx: RemoteIndex?,
        cat: CatalogData?,
        map: MappingBundle?,
        recipeSnap: MixRecipe,
    ): LocalSnapshot {
        val cov = if (cat != null && map != null) {
            RemoteCatalogRepository.computeCoverage(apps, cat, map)
        } else {
            emptyMap()
        }
        val statuses = LinkedHashMap<String, InstalledArtifactSnapshot>()
        idx?.packs?.forEach { p ->
            statuses[p.id] = installManager.inspectArtifact(p)
        }
        val foundSelfUpdate = if (config.isOfflinePack) {
            selfUpdate
        } else {
            listOfNotNull(idx?.tusiApp, idx?.assistant).firstOrNull {
                it.packageName == appContext.packageName && it.versionCode > appVersionCode
            }
        }
        val customPacks = installManager.inspectAllInstalledCustomPacks(knownCustomPackages())
        val assistantInstalled = checkThemeAssistantInstalled()
        val buildMeta = customPacker.loadSnapshot(targetPackageNameFor(recipeSnap))
        val pendingRefresh = if (cat != null && map != null) {
            customPacker.countPendingRefreshApps(apps, recipeSnap, cat, map)
        } else {
            0
        }
        val hasLocalFull = config.isOfflinePack || assetStore.hasInstalledOfficialPack(recipeSnap.primaryStyleId)
        return LocalSnapshot(
            apps = apps,
            coverage = cov,
            statuses = statuses,
            selfUpdate = foundSelfUpdate,
            customPacks = customPacks,
            assistantInstalled = assistantInstalled,
            buildMeta = buildMeta,
            pendingRefresh = pendingRefresh,
            hasLocalFullAssets = hasLocalFull,
        )
    }

    fun openPackDownloadPage(packId: String) {
        val safeId = packId.trim().lowercase(Locale.ROOT)
        if (!SAFE_SLUG_RE.matches(safeId)) {
            openExternalUrl("https://tusi.cc/icons")
            return
        }
        openExternalUrl("https://tusi.cc/download/$safeId")
    }

    fun checkSelfUpdateManually() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            try {
                if (config.isOfflinePack) {
                    val safeUpdateAppId = config.updateAppId.trim().lowercase(Locale.ROOT)
                    if (!SAFE_SLUG_RE.matches(safeUpdateAppId)) {
                        toast("更新标识无效")
                        return@launch
                    }
                    val found = catalogRepo.fetchLatestArtifact(safeUpdateAppId)?.takeIf {
                        it.packageName == appContext.packageName && it.versionCode > appVersionCode
                    }
                    selfUpdate = found
                    if (found != null) {
                        showAboutSheet = false
                        showSelfUpdateSheet = true
                    } else {
                        toast("已是最新版本 v$appVersionName")
                    }
                    return@launch
                }
                val prevIndex = remoteIndex
                val res = catalogRepo.fetchIndexConditional(cachedInMemory = prevIndex, forceRefresh = true)
                val idx = res.getOrNull()?.value
                if (idx == null) {
                    toast("检查更新失败：${res.exceptionOrNull()?.message ?: "请检查网络"}")
                    return@launch
                }
                remoteIndex = idx
                syncAssetStore(idx)
                val statuses = withContext(Dispatchers.Default) {
                    LinkedHashMap<String, InstalledArtifactSnapshot>().also { map ->
                        idx.packs.forEach { p -> map[p.id] = installManager.inspectArtifact(p) }
                    }
                }
                installStatusById = statuses
                val found = listOfNotNull(idx.tusiApp, idx.assistant).firstOrNull {
                    it.packageName == appContext.packageName && it.versionCode > appVersionCode
                }
                selfUpdate = found
                if (found != null) {
                    showAboutSheet = false
                    showSelfUpdateSheet = true
                } else {
                    toast("已是最新版本 v$appVersionName")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("检查更新失败：${e.message ?: "请检查网络"}")
            } finally {
                refreshing = false
            }
        }
    }

    // --- Batch & Artifact Updates ---

    fun startBatchUpdateAllPacks() {
        if (activeDownloadArtifactId != null || batchUpdate.active) {
            toast("已有更新任务进行中，请稍候或先停止")
            return
        }
        val targets = updatablePacks
        if (targets.isEmpty()) {
            toast("所有已装离线包均为最新")
            return
        }
        val first = batchQueue.start(targets)
        batchUpdate = batchQueue.snapshot()
        if (first != null) {
            downloadAndInstallArtifact(first, fromBatch = true)
        }
    }

    fun cancelBatchUpdate() {
        downloadCancelFlag.set(true)
        val wasAwaitingOnly = batchUpdate.active && activeDownloadArtifactId == null
        batchQueue.cancel()
        batchUpdate = batchQueue.snapshot()
        if (wasAwaitingOnly) {
            toast("已停止全部更新")
        }
    }

    fun startInAppArtifactUpdate(artifact: RemoteArtifactInfo) {
        if (batchUpdate.active) {
            toast("正在批量更新中，请稍候或先停止")
            return
        }
        val activeId = activeDownloadArtifactId
        if (activeId != null) {
            toast(if (activeId == artifact.id) "正在下载中，请稍候" else "已有其他安装包正在下载，请稍候或先取消")
            return
        }
        downloadAndInstallArtifact(artifact, fromBatch = false)
    }

    private fun downloadAndInstallArtifact(artifact: RemoteArtifactInfo, fromBatch: Boolean) {
        val mirrors = remoteIndex?.mirrors.orEmpty()
        activeDownloadArtifactId = artifact.id
        downloadPercent = 0
        downloadBytesDone = 0L
        downloadBytesTotal = artifact.apkSize
        downloadRouteLabel = ""
        downloadError = null
        failedDownloadArtifactId = null
        val cancelFlag = AtomicBoolean(false)
        downloadCancelFlag = cancelFlag

        scope.launch {
            val res = try {
                ApkUpdateDownloader.downloadVerifiedApk(
                    context = appContext,
                    artifact = artifact,
                    mirrors = mirrors,
                    cancelled = cancelFlag,
                    onProgress = { progress ->
                        scope.launch(Dispatchers.Main) {
                            if (activeDownloadArtifactId == artifact.id) {
                                downloadPercent = progress.percent
                                downloadBytesDone = progress.downloadedBytes
                                downloadBytesTotal = progress.totalBytes
                                downloadRouteLabel = progress.routeLabel
                            }
                        }
                    },
                )
            } catch (e: CancellationException) {
                activeDownloadArtifactId = null
                throw e
            } finally {
                activeDownloadArtifactId = null
            }

            res.onSuccess { file ->
                downloadPercent = 100
                when (val outcome = installManager.installVerifiedApk(file, artifact.sha256, artifact.packageName, expectedVersionCode = artifact.versionCode)) {
                    is InstallOutcome.SystemPromptLaunched -> {
                        ApkInstallProvider.markActiveInstallSha(artifact.sha256)
                        pendingInstallAfterPermission = null
                        if (fromBatch && batchUpdate.active) {
                            batchQueue.markAwaitingInstall()
                            batchUpdate = batchQueue.snapshot()
                        }
                        toast(outcome.message)
                    }
                    is InstallOutcome.NeedsUnknownSourcePermission -> {
                        ApkInstallProvider.markActiveInstallSha(artifact.sha256)
                        pendingInstallAfterPermission = file to artifact
                        needsUnknownSourcePrompt = true
                        toast(outcome.message)
                    }
                    is InstallOutcome.Failed -> {
                        downloadError = outcome.message
                        failedDownloadArtifactId = artifact.id
                        if (fromBatch && batchUpdate.active) {
                            toast("${artifact.name} 安装失败，继续下一套")
                            advanceBatchAfterFailure()
                        } else {
                            toast("安装失败：${outcome.message}")
                        }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException || cancelFlag.get()) {
                    downloadPercent = 0
                    downloadBytesDone = 0L
                    downloadRouteLabel = ""
                    if (fromBatch) {
                        batchQueue.cancel()
                        batchUpdate = batchQueue.snapshot()
                        toast("已停止全部更新")
                    } else {
                        toast("已取消下载")
                    }
                } else {
                    val msg = err.message?.takeIf { it.isNotBlank() } ?: "下载失败，请重试"
                    downloadError = msg
                    failedDownloadArtifactId = artifact.id
                    if (fromBatch && batchUpdate.active) {
                        toast("${artifact.name} 更新失败，继续下一套")
                        advanceBatchAfterFailure()
                    } else {
                        toast("下载失败：$msg")
                    }
                }
            }
        }
    }

    private fun advanceBatchAfterFailure() {
        val next = batchQueue.markCurrentFailedAndAdvance()
        batchUpdate = batchQueue.snapshot()
        if (next != null) {
            downloadAndInstallArtifact(next, fromBatch = true)
        } else {
            refreshLocalState(force = true)
            toast(batchQueue.summaryText())
        }
    }

    fun cancelArtifactDownload() {
        if (batchUpdate.active) cancelBatchUpdate() else downloadCancelFlag.set(true)
    }

    fun dismissSelfUpdateSheet() {
        showSelfUpdateSheet = false
    }

    fun onAppPaused() {
        flushPendingRecipeSaveAsync()
    }

    fun onCleared() {
        flushPendingRecipeSaveSync()
    }

    fun onAppResumed() {
        refreshDirectStorageAccess()
        val pendingDirect = pendingDirectStorageExportTarget
        if (pendingDirect != null) {
            pendingDirectStorageExportTarget = null
            if (directStorageGranted) {
                exportOnlineTheme(target = pendingDirect, writeDirectToVendorDir = true)
                return
            }
        }

        // 1. Auto-resume custom APK installation once unknown-sources permission is granted.
        if (pendingCustomApkPermission != null && installManager.canRequestPackageInstalls()) {
            val pending = pendingCustomApkPermission!!
            pendingCustomApkPermission = null
            launchCustomApkInstaller(
                apkFile = pending.apkFile,
                targetPkg = pending.packageName,
                styleId = pending.styleId,
                summaryMessage = pending.summaryMessage,
                snapshotToCommit = pending.snapshotToCommit,
            )
            return
        }

        // 2. Auto-resume verified remote APK install once permission is granted.
        if (pendingInstallAfterPermission != null) {
            retryPendingInstallIfPermitted()
            return
        }

        // 3. Verify whether the last launched custom APK installer actually completed.
        val verify = pendingInstallVerify
        if (verify != null) {
            pendingInstallVerify = null
            scope.launch {
                val afterTs = withContext(Dispatchers.IO) { installManager.lastUpdateTimeOf(verify.packageName) }
                val installed = afterTs > 0L && afterTs != verify.beforeUpdateTimeMs
                if (installed) {
                    recordKnownCustomPackage(verify.packageName)
                    if (verify.snapshotToCommit != null) {
                        withContext(Dispatchers.IO) {
                            customPacker.saveSnapshot(verify.packageName, verify.snapshotToCommit)
                        }
                        if (activeTargetPackageName == verify.packageName) {
                            lastCustomBuildMeta = verify.snapshotToCommit
                            pendingRefreshAppsCount = 0
                        }
                    }
                    exportCompletion = ExportCompletionState(
                        target = verify.target,
                        message = "已安装：${verify.summaryMessage}",
                        guideHint = deviceApplyGuideHintForFormat(
                            extension = verify.target.extension,
                            isApk = verify.target == ThemeExportTarget.CUSTOM_APK,
                            isVendorTheme = verify.target.isVendorTheme,
                        ),
                        verifiedInstalled = true,
                        installedPackageName = verify.packageName,
                    )
                    toast("安装完成，可点底部「去启用」")
                    refreshLocalState(force = true)
                } else {
                    exportCompletion = ExportCompletionState(
                        target = verify.target,
                        message = "已生成安装包（未检测到完成安装，可重试）",
                        guideHint = deviceApplyGuideHintForFormat(
                            extension = verify.target.extension,
                            isApk = verify.target == ThemeExportTarget.CUSTOM_APK,
                            isVendorTheme = verify.target.isVendorTheme,
                        ),
                        verifiedInstalled = false,
                        installedPackageName = verify.packageName,
                    )
                }
            }
        }

        // 4. Advance batch update queue only when installation actually finished (avoid skipping in split-screen).
        val cur = batchUpdate.current ?: return
        if (!batchUpdate.active || !batchUpdate.awaitingInstall || activeDownloadArtifactId != null) return
        scope.launch {
            val snap = withContext(Dispatchers.IO) { installManager.inspectArtifact(cur) }
            val updated = LinkedHashMap(installStatusById)
            updated[cur.id] = snap
            installStatusById = updated

            if (snap.status == PackInstallStatus.UP_TO_DATE) {
                ApkInstallProvider.unmarkActiveInstallSha(cur.sha256)
                val next = batchQueue.completeCurrentInstall(true)
                batchUpdate = batchQueue.snapshot()
                if (next != null) {
                    downloadAndInstallArtifact(next, fromBatch = true)
                } else {
                    refreshLocalState(force = true)
                    toast(batchQueue.summaryText())
                }
            } else {
                showUndoToast("${cur.name} 尚未完成安装", actionLabel = "跳过") {
                    skipCurrentBatchInstall()
                }
            }
        }
    }

    fun skipCurrentBatchInstall() {
        val cur = batchUpdate.current ?: return
        if (!batchUpdate.active || !batchUpdate.awaitingInstall || activeDownloadArtifactId != null) return
        ApkInstallProvider.unmarkActiveInstallSha(cur.sha256)
        val next = batchQueue.completeCurrentInstall(false)
        batchUpdate = batchQueue.snapshot()
        if (next != null) {
            downloadAndInstallArtifact(next, fromBatch = true)
        } else {
            refreshLocalState(force = true)
            toast(batchQueue.summaryText())
        }
    }

    fun retryPendingInstallIfPermitted() {
        val pending = pendingInstallAfterPermission ?: return
        if (!installManager.canRequestPackageInstalls()) return
        pendingInstallAfterPermission = null
        val (file, artifact) = pending
        when (val outcome = installManager.installVerifiedApk(file, artifact.sha256, artifact.packageName, expectedVersionCode = artifact.versionCode)) {
            is InstallOutcome.SystemPromptLaunched -> {
                ApkInstallProvider.markActiveInstallSha(artifact.sha256)
                if (batchUpdate.active && batchUpdate.current?.id == artifact.id) {
                    batchQueue.markAwaitingInstall()
                    batchUpdate = batchQueue.snapshot()
                }
                toast(outcome.message)
            }
            is InstallOutcome.NeedsUnknownSourcePermission -> {
                pendingInstallAfterPermission = pending
                needsUnknownSourcePrompt = true
            }
            is InstallOutcome.Failed -> {
                downloadError = outcome.message
                failedDownloadArtifactId = artifact.id
                if (batchUpdate.active && batchUpdate.current?.id == artifact.id) {
                    toast("${artifact.name} 安装失败，继续下一套")
                    advanceBatchAfterFailure()
                } else {
                    toast("安装失败：${outcome.message}")
                }
            }
        }
    }

    // --- Studio Recipes (debounced async persistence + strict shell normalization) ---

    private fun enqueueRecipeSave(recipe: MixRecipe) {
        val stamped = normalizeForShell(recipe).copy(updatedAtMs = System.currentTimeMillis())
        synchronized(recipeSaveLock) {
            pendingRecipeSaves[stamped.id] = stamped
        }
        recipeSaveJob?.cancel()
        recipeSaveJob = scope.launch(Dispatchers.IO) {
            delay(RECIPE_SAVE_DEBOUNCE_MS)
            flushPendingRecipeSaveSync()
        }
    }

    private fun flushPendingRecipeSaveAsync() {
        scope.launch(Dispatchers.IO) { flushPendingRecipeSaveSync() }
    }

    private fun flushPendingRecipeSaveSync() {
        recipeSaveJob?.cancel()
        val batch: List<MixRecipe> = synchronized(recipeSaveLock) {
            if (pendingRecipeSaves.isEmpty()) return
            pendingRecipeSaves.values.toList().also { pendingRecipeSaves.clear() }
        }
        for (r in batch) {
            runCatching { studioRepo.saveRecipe(r) }
        }
    }

    fun selectRecipe(recipeId: String) {
        val raw = recipes.firstOrNull { it.id == recipeId } ?: return
        val target = normalizeForShell(raw)
        lastAutoAdaptBackup = null
        studioRepo.setActiveRecipeId(target.id)
        activeRecipe = target
        ToastAppearanceBridge.setActiveStyle(target.primaryStyleId)
        recipeRevision.incrementAndGet()
        refreshPendingDeltaAsync()
    }

    fun createRecipe(name: String, copyCurrent: Boolean = true) {
        flushPendingRecipeSaveSync()
        val base = if (copyCurrent) normalizeForShell(activeRecipe) else null
        val created = normalizeForShell(studioRepo.createRecipe(name, base))
        lastAutoAdaptBackup = null
        recipes = listOf(created) + recipes.filterNot { it.id == created.id }
        studioRepo.setActiveRecipeId(created.id)
        activeRecipe = created
        ToastAppearanceBridge.setActiveStyle(created.primaryStyleId)
        recipeRevision.incrementAndGet()
        refreshPendingDeltaAsync()
    }

    fun deleteRecipe(recipeId: String) {
        flushPendingRecipeSaveSync()
        val target = recipes.firstOrNull { it.id == recipeId } ?: return
        if (recipes.size <= 1) {
            toast("至少保留一套方案")
            return
        }
        val prevActiveId = activeRecipe.id
        if (!studioRepo.deleteRecipe(recipeId)) {
            toast("至少保留一套方案")
            return
        }
        lastAutoAdaptBackup = null
        diyUndoByKey = diyUndoByKey.filterKeys { !it.startsWith("$recipeId|") }
        sessionHandledPending = sessionHandledPending.filterKeys { !it.startsWith("$recipeId|") }
        val nextList = studioRepo.listRecipes().map(::normalizeForShell)
        recipes = nextList
        val nextActive = nextList.firstOrNull { it.id == studioRepo.getActiveRecipeId() } ?: nextList.first()
        activeRecipe = nextActive
        ToastAppearanceBridge.setActiveStyle(nextActive.primaryStyleId)
        recipeRevision.incrementAndGet()
        refreshPendingDeltaAsync()

        showUndoToast("已删除「${target.name}」") {
            val restored = normalizeForShell(studioRepo.saveRecipe(target))
            lastAutoAdaptBackup = null
            recipes = listOf(restored) + recipes.filterNot { it.id == restored.id }
            if (prevActiveId == restored.id) {
                studioRepo.setActiveRecipeId(restored.id)
                activeRecipe = restored
                ToastAppearanceBridge.setActiveStyle(restored.primaryStyleId)
            }
            recipeRevision.incrementAndGet()
            refreshPendingDeltaAsync()
        }
    }

    fun updateActiveRecipe(transform: (MixRecipe) -> MixRecipe) {
        val next = normalizeForShell(transform(activeRecipe)).copy(updatedAtMs = System.currentTimeMillis())
        activeRecipe = next
        recipes = recipes.map { if (it.id == next.id) next else it }
        recipeRevision.incrementAndGet()
        enqueueRecipeSave(next)
        refreshPendingDeltaAsync()
    }

    fun setPrimaryStyle(styleId: String) {
        if (!config.canSwitchStyle) return
        if (normalizeStyleId(activeRecipe.primaryStyleId) == normalizeStyleId(styleId)) return
        lastAutoAdaptBackup = null
        ToastAppearanceBridge.setActiveStyle(styleId)
        updateActiveRecipe { it.withPrimaryStyle(styleId) }
    }

    // --- Per-recipe DIY Undo Stack ---

    fun pushDiyUndoImmediate() {
        val key = diyUndoKey()
        val current = activeRecipe.appearanceCode
        val stack = diyUndoByKey[key].orEmpty().toMutableList()
        if (stack.lastOrNull() != current) {
            if (stack.size >= MAX_DIY_UNDO_ENTRIES) stack.removeAt(0)
            stack.add(current)
            val nextMap = LinkedHashMap(diyUndoByKey)
            nextMap[key] = stack
            diyUndoByKey = nextMap
        }
        lastDiyUndoPushByKey[key] = SystemClock.elapsedRealtime()
    }

    fun commitDiyAppearanceCode(nextCode: String) {
        val current = activeRecipe.appearanceCode
        if (nextCode == current) return
        val key = diyUndoKey()
        val now = SystemClock.elapsedRealtime()
        val lastMs = lastDiyUndoPushByKey[key] ?: 0L
        val stack = diyUndoByKey[key].orEmpty().toMutableList()
        if (stack.isEmpty() || now - lastMs > DIY_UNDO_COALESCE_MS) {
            if (stack.size >= MAX_DIY_UNDO_ENTRIES) stack.removeAt(0)
            stack.add(current)
            val nextMap = LinkedHashMap(diyUndoByKey)
            nextMap[key] = stack
            diyUndoByKey = nextMap
        }
        lastDiyUndoPushByKey[key] = now
        updateAppearanceCode(nextCode)
    }

    fun undoDiyAppearance(): Boolean {
        val key = diyUndoKey()
        val stack = diyUndoByKey[key].orEmpty().toMutableList()
        if (stack.isEmpty()) return false
        val prev = stack.removeAt(stack.lastIndex)
        val nextMap = LinkedHashMap(diyUndoByKey)
        if (stack.isEmpty()) nextMap.remove(key) else nextMap[key] = stack
        diyUndoByKey = nextMap
        lastDiyUndoPushByKey[key] = 0L
        updateAppearanceCode(prev)
        return true
    }

    // --- Pending Session Handled (isolated by recipeId|styleId) ---

    fun markHandledInPending(flatComponents: Collection<String>) {
        if (flatComponents.isEmpty()) return
        val key = sessionKey()
        val cur = sessionHandledPending[key].orEmpty()
        val next = LinkedHashMap(sessionHandledPending)
        next[key] = cur + flatComponents
        sessionHandledPending = next
    }

    fun unmarkHandledInPending(flatComponent: String) {
        val key = sessionKey()
        val cur = sessionHandledPending[key] ?: return
        if (flatComponent !in cur) return
        val next = LinkedHashMap(sessionHandledPending)
        val reduced = cur - flatComponent
        if (reduced.isEmpty()) next.remove(key) else next[key] = reduced
        sessionHandledPending = next
    }

    fun clearSessionHandledPending(styleId: String = activeRecipe.primaryStyleId) {
        val key = sessionKey(activeRecipe.id, styleId)
        if (!sessionHandledPending.containsKey(key)) return
        val next = LinkedHashMap(sessionHandledPending)
        next.remove(key)
        sessionHandledPending = next
    }

    fun setAppOverride(
        flatComponent: String,
        override: IconOverride?,
        keepInPending: Boolean = false,
        showUndo: Boolean = false,
        appLabel: String? = null,
    ) {
        val cat = catalogData
        val map = mappingBundle
        val sid = normalizeStyleId(activeRecipe.primaryStyleId)
        val prevOverride = activeRecipe.overridesFor(sid)[flatComponent]
        val wasUnadapted = if (override != null && cat != null && map != null) {
            val app = installedApps.firstOrNull { it.flatComponent == flatComponent }
            app != null && CustomApkPacker.resolveSourceForApp(app, activeRecipe, cat, map) is ResolvedIconSource.Unadapted
        } else {
            false
        }
        updateActiveRecipe { r ->
            val next = LinkedHashMap(r.overridesFor(sid))
            if (override == null) next.remove(flatComponent) else next[flatComponent] = override
            r.withOverridesFor(sid, next)
        }
        if (keepInPending || wasUnadapted) {
            markHandledInPending(listOf(flatComponent))
        }
        if (showUndo) {
            val name = appLabel?.takeIf { it.isNotBlank() } ?: "图标"
            val verb = if (override == null) "已恢复默认「$name」" else "已替换「$name」"
            val targetRecipeId = activeRecipe.id
            showUndoToast(verb) {
                if (activeRecipe.id != targetRecipeId) return@showUndoToast
                updateActiveRecipe { r ->
                    val next = LinkedHashMap(r.overridesFor(sid))
                    if (prevOverride == null) next.remove(flatComponent) else next[flatComponent] = prevOverride
                    r.withOverridesFor(sid, next)
                }
                if (wasUnadapted) unmarkHandledInPending(flatComponent)
            }
        }
    }

    fun toggleSeriesGroup(groupId: String) {
        updateActiveRecipe { r ->
            val sid = r.primaryStyleId
            val next = LinkedHashSet(r.enabledSeriesFor(sid))
            if (!next.add(groupId)) next.remove(groupId)
            r.withEnabledSeriesFor(sid, next)
        }
    }

    // Decoupled from region badges so toggling series never silently wipes regional settings.
    fun toggleAllSeries(enableAll: Boolean) {
        val allIds = catalogData?.seriesGroups?.map { it.id }.orEmpty().toSet()
        updateActiveRecipe { r ->
            r.withEnabledSeriesFor(r.primaryStyleId, if (enableAll) allIds else emptySet())
        }
    }

    fun togglePreferOriginals(enabled: Boolean? = null) {
        if (OriginalsCatalogStore.originalsLabelForStyle(activeRecipe.primaryStyleId) == null) return
        val next = enabled ?: !activeRecipe.preferOriginalsFor(activeRecipe.primaryStyleId)
        updateActiveRecipe { r -> r.withPreferOriginalsFor(r.primaryStyleId, next) }
    }

    fun toggleSingleSeriesForApps(
        apps: List<InstalledAppEntry>,
        seriesGroupId: String,
        itemId: String,
    ) {
        if (apps.isEmpty()) return
        val cat = catalogData ?: return
        val map = mappingBundle ?: return
        val primaryStyle = normalizeStyleId(activeRecipe.primaryStyleId)
        val groupEnabled = seriesGroupId in activeRecipe.enabledSeriesFor(primaryStyle)
        val currentlySeries = apps.any { app ->
            val src = CustomApkPacker.resolveSourceForApp(app, activeRecipe, cat, map)
            src is ResolvedIconSource.RemoteAsset && src.key.kind == IconAssetKind.SERIES
        }
        updateActiveRecipe { r ->
            val sid = r.primaryStyleId
            val next = LinkedHashMap(r.overridesFor(sid))
            apps.forEach { app ->
                if (currentlySeries) {
                    if (groupEnabled) {
                        next[app.flatComponent] = IconOverride.StyleIcon(primaryStyle, itemId, useSeries = false)
                    } else {
                        next.remove(app.flatComponent)
                    }
                } else {
                    if (groupEnabled) {
                        val existing = next[app.flatComponent]
                        if (existing is IconOverride.StyleIcon && !existing.useSeries) {
                            next.remove(app.flatComponent)
                        } else {
                            next[app.flatComponent] = IconOverride.StyleIcon(primaryStyle, itemId, useSeries = true)
                        }
                    } else {
                        next[app.flatComponent] = IconOverride.StyleIcon(primaryStyle, itemId, useSeries = true)
                    }
                }
            }
            r.withOverridesFor(sid, next)
        }
    }

    fun toggleSingleRegionForPackage(packageName: String) {
        updateActiveRecipe { r ->
            val next = !r.isRegionBadgeEnabledFor(packageName)
            r.withRegionBadgeForPackage(packageName, next)
        }
    }

    fun setGlobalRegionBadge(enabled: Boolean) {
        updateActiveRecipe { r -> r.withGlobalRegionBadge(enabled) }
    }

    fun applyMaskChoice(app: InstalledAppEntry) {
        setAppOverride(
            flatComponent = app.flatComponent,
            override = IconOverride.MaskedOriginal,
            keepInPending = true,
            showUndo = true,
            appLabel = app.label,
        )
    }

    fun applyMaskChoicesBatch(apps: List<InstalledAppEntry>) {
        if (apps.isEmpty()) return
        val sid = normalizeStyleId(activeRecipe.primaryStyleId)
        lastAutoAdaptBackup = AutoAdaptBackup(
            recipeId = activeRecipe.id,
            styleId = sid,
            prevOverrides = LinkedHashMap(activeRecipe.overridesFor(sid)),
            prevUnadaptedMask = activeRecipe.unadaptedMaskFor(sid),
        )
        updateActiveRecipe { r ->
            val next = LinkedHashMap(r.overridesFor(sid))
            apps.forEach { next[it.flatComponent] = IconOverride.MaskedOriginal }
            r.withOverridesFor(sid, next).withUnadaptedMaskFor(sid, true)
        }
        markHandledInPending(apps.map { it.flatComponent })
        showUndoToast("已为 ${apps.size} 款统一底板") { undoLastAutoAdapt() }
    }

    fun updateAppearanceCode(code: String) {
        updateActiveRecipe { it.withAppearanceCodeFor(it.primaryStyleId, code.trim()) }
    }

    fun updateUnadaptedMask(enabled: Boolean) {
        updateActiveRecipe { it.withUnadaptedMaskFor(it.primaryStyleId, enabled) }
    }

    fun deleteCustomBackdrop(key: String) {
        ToastAppearanceBridge.deleteCustomPlate(appContext, key)
        customPlateVersion++
    }

    fun importCustomBackdropFromUri(uri: Uri) {
        scope.launch {
            val plateKey = withContext(Dispatchers.IO) {
                ToastAppearanceBridge.importCustomPlate(appContext, uri)
            }
            if (plateKey == null) {
                toast("底板图片导入失败")
                return@launch
            }
            customPlateVersion++
            commitDiyAppearanceCode(com.alice.toast.applyCustomImagePlateKey(activeRecipe.appearanceCode, plateKey))
        }
    }

    fun refreshCommunity(force: Boolean = true, silent: Boolean = false) {
        if (config.useLocalAssetsOnly || communityLoading) return
        communityLoading = true
        scope.launch {
            try {
                val res = communityRepo.fetchCatalog(forceRefresh = force)
                res.onSuccess {
                    communityCatalog = it
                }.onFailure { e ->
                    if (!silent) {
                        toast("社区同步失败：${e.message ?: "请检查网络"}")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!silent) toast("社区同步失败：${e.message ?: "请检查网络"}")
            } finally {
                communityLoading = false
            }
        }
    }

    fun applyCommunityIconToApp(entry: CommunityIconEntry, app: InstalledAppEntry) {
        scope.launch {
            val bytes = communityRepo.loadIconBytes(entry)
            if (bytes == null) {
                toast("社区图标下载失败")
                return@launch
            }
            studioRepo.importLocalIconBytes(bytes, prefix = "comm")
                .onSuccess { fileName ->
                    setAppOverride(
                        flatComponent = app.flatComponent,
                        override = IconOverride.LocalImage(fileName),
                        showUndo = true,
                        appLabel = app.label,
                    )
                    pendingCommunityApply = null
                }
                .onFailure { e ->
                    toast("应用失败：${e.message ?: "图片无效"}")
                }
        }
    }

    fun updateTone(tone: StudioToneConfig) {
        updateActiveRecipe { it.copy(tone = tone) }
    }

    fun updateBackdrop(backdrop: StudioBackdropConfig) {
        updateActiveRecipe { it.copy(backdrop = backdrop) }
    }

    /**
     * One-click fill: smart matches everything possible, then applies unified plate to remaining unadapted apps.
     */
    fun oneClickFillAllUnadapted() {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        val sid = normalizeStyleId(activeRecipe.primaryStyleId)
        val prevOverrides = LinkedHashMap(activeRecipe.overridesFor(sid))
        val plan = OneClickAdaptEngine.planAutoAdapt(installedApps, activeRecipe, cat, map)
        val merged = LinkedHashMap(prevOverrides)
        merged.putAll(plan.newOverrides)

        val tempRecipe = activeRecipe.withOverridesFor(sid, merged)
        val stillUnadapted = installedApps.filter { app ->
            CustomApkPacker.resolveSourceForApp(app, tempRecipe, cat, map) is ResolvedIconSource.Unadapted
        }
        stillUnadapted.forEach { merged[it.flatComponent] = IconOverride.MaskedOriginal }

        val changedKeys = (plan.newOverrides.keys + stillUnadapted.map { it.flatComponent }).toSet()
        if (changedKeys.isEmpty()) {
            toast("没有未适配应用需要处理")
            return
        }
        lastAutoAdaptBackup = AutoAdaptBackup(
            recipeId = activeRecipe.id,
            styleId = sid,
            prevOverrides = prevOverrides,
            prevUnadaptedMask = activeRecipe.unadaptedMaskFor(sid),
        )
        markHandledInPending(changedKeys)
        updateActiveRecipe { r ->
            val updated = r.withOverridesFor(sid, merged)
            if (stillUnadapted.isNotEmpty()) updated.withUnadaptedMaskFor(sid, true) else updated
        }

        val matchedCount = plan.newOverrides.size
        val plateCount = stillUnadapted.size
        val msg = when {
            matchedCount > 0 && plateCount > 0 -> "已补齐 ${changedKeys.size} 款（匹配 $matchedCount · 统一底板 $plateCount）"
            matchedCount > 0 -> "已智能匹配 $matchedCount 款"
            else -> "已为 $plateCount 款统一底板"
        }
        showUndoToast(msg) { undoLastAutoAdapt() }
    }

    fun oneClickAdaptUnadapted() {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        val sid = normalizeStyleId(activeRecipe.primaryStyleId)
        val prevOverrides = LinkedHashMap(activeRecipe.overridesFor(sid))
        val plan = OneClickAdaptEngine.planAutoAdapt(installedApps, activeRecipe, cat, map)
        if (plan.newOverrides.isEmpty()) {
            toast("暂无可自动匹配项，建议申请适配或点「一键补齐」")
            return
        }
        lastAutoAdaptBackup = AutoAdaptBackup(
            recipeId = activeRecipe.id,
            styleId = sid,
            prevOverrides = prevOverrides,
            prevUnadaptedMask = activeRecipe.unadaptedMaskFor(sid),
        )
        markHandledInPending(plan.newOverrides.keys)
        updateActiveRecipe { r ->
            val merged = LinkedHashMap(r.overridesFor(sid))
            merged.putAll(plan.newOverrides)
            r.withOverridesFor(sid, merged)
        }
        val parts = buildList {
            if (plan.crossStyleCount > 0) add("跨风格 ${plan.crossStyleCount}")
            if (plan.nameMatchCount > 0) add("同名 ${plan.nameMatchCount}")
            if (plan.genericMatchCount > 0) add("通用 ${plan.genericMatchCount}")
            if (plan.categoryMatchCount > 0) add("分类 ${plan.categoryMatchCount}")
        }
        val tail = if (plan.remainingUnadaptedCount > 0) " · 剩 ${plan.remainingUnadaptedCount} 款" else ""
        showUndoToast("已匹配：${parts.joinToString(" · ")}$tail") { undoLastAutoAdapt() }
    }

    fun undoLastAutoAdapt() {
        val backup = lastAutoAdaptBackup ?: return
        lastAutoAdaptBackup = null
        if (backup.recipeId != activeRecipe.id) {
            toast("方案已切换，无法撤销上次批量操作")
            return
        }
        // Delta-only restore: keeps any subsequent DIY appearance or other-style edits intact.
        updateActiveRecipe { r ->
            r.withOverridesFor(backup.styleId, backup.prevOverrides)
                .withUnadaptedMaskFor(backup.styleId, backup.prevUnadaptedMask)
        }
        toast("已撤销上次批量操作")
    }

    fun importLocalIconForTarget(uri: Uri) {
        val restoredComp = savedStateHandle?.get<String>("pending_local_icon_comp")
        val target = pendingLocalIconTarget
            ?: restoredComp?.let { comp -> installedApps.firstOrNull { it.flatComponent == comp } }
        pendingLocalIconTarget = null
        if (target == null) {
            toast("未找到待替换应用，请重试")
            return
        }
        scope.launch {
            studioRepo.importLocalIconFromUri(uri)
                .onSuccess { fileName ->
                    setAppOverride(
                        flatComponent = target.flatComponent,
                        override = IconOverride.LocalImage(fileName),
                        showUndo = true,
                        appLabel = target.label,
                    )
                }
                .onFailure { e ->
                    toast("导入失败：${e.message ?: "请检查图片"}")
                }
        }
    }

    fun importLocalIconBytesForApp(
        app: InstalledAppEntry,
        pngBytes: ByteArray,
        prefix: String = "extpack",
        onResult: (Boolean) -> Unit = {},
    ) {
        scope.launch {
            studioRepo.importLocalIconBytes(pngBytes, prefix)
                .onSuccess { fileName ->
                    setAppOverride(
                        flatComponent = app.flatComponent,
                        override = IconOverride.LocalImage(fileName),
                        showUndo = true,
                        appLabel = app.label,
                    )
                    onResult(true)
                }
                .onFailure { e ->
                    toast("导入图标失败：${e.message ?: "请重试"}")
                    onResult(false)
                }
        }
    }

    fun exportActiveRecipeToUri(uri: Uri) {
        flushPendingRecipeSaveSync()
        val snapshot = activeRecipe
        scope.launch(Dispatchers.IO) {
            val res = runCatching {
                appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    studioRepo.exportRecipeZip(snapshot, out)
                } ?: error("无法写入保存位置")
            }
            withContext(Dispatchers.Main) {
                res.onSuccess { toast("已导出方案「${snapshot.name}」") }
                    .onFailure { e ->
                        runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
                        toast("导出失败：${e.message ?: "请重试"}")
                    }
            }
        }
    }

    fun importRecipeFromUri(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            val res = runCatching {
                appContext.contentResolver.openInputStream(uri)?.use { ins ->
                    studioRepo.importRecipeStream(ins).getOrThrow()
                } ?: error("无法读取方案文件")
            }
            withContext(Dispatchers.Main) {
                res.onSuccess { rawImported ->
                    val imported = normalizeForShell(rawImported)
                    if (imported != rawImported) {
                        studioRepo.saveRecipe(imported)
                    }
                    lastAutoAdaptBackup = null
                    recipes = listOf(imported) + recipes.filterNot { it.id == imported.id }
                    studioRepo.setActiveRecipeId(imported.id)
                    activeRecipe = imported
                    ToastAppearanceBridge.setActiveStyle(imported.primaryStyleId)
                    recipeRevision.incrementAndGet()
                    refreshPendingDeltaAsync()
                    toast("已导入方案「${imported.name}」")
                }.onFailure { e ->
                    toast("导入失败：${e.message ?: "格式无效"}")
                }
            }
        }
    }

    private fun refreshPendingDeltaAsync() {
        val recipeSnap = activeRecipe
        val revSnap = recipeRevision.get()
        val apps = installedApps
        val cat = catalogData
        val map = mappingBundle
        scope.launch(Dispatchers.Default) {
            val buildMeta = customPacker.loadSnapshot(targetPackageNameFor(recipeSnap))
            val delta = if (cat != null && map != null) {
                customPacker.countPendingRefreshApps(apps, recipeSnap, cat, map)
            } else {
                0
            }
            val hasLocalFull = withContext(Dispatchers.IO) {
                config.isOfflinePack || assetStore.hasInstalledOfficialPack(recipeSnap.primaryStyleId)
            }
            withContext(Dispatchers.Main) {
                if (recipeRevision.get() == revSnap) {
                    lastCustomBuildMeta = buildMeta
                    pendingRefreshAppsCount = delta
                    hasLocalFullAssetsForPrimary = hasLocalFull
                }
            }
        }
    }

    // --- Exports (try/finally busy guards + token-gated progress + real install verification) ---

    fun cancelPacking() {
        packingCancelFlag.set(true)
    }

    private fun emitPackingProgress(token: Long, phase: String, pct: Int) {
        scope.launch(Dispatchers.Main) {
            if (packingBusy && packingTaskToken.get() == token) {
                packingPhase = phase
                packingPercent = pct
            }
        }
    }

    fun exportOnlineTheme(
        target: ThemeExportTarget,
        destUri: Uri? = null,
        sendToAssistant: Boolean = false,
        writeDirectToVendorDir: Boolean = false,
    ) {
        flushPendingRecipeSaveSync()
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        if (packingBusy) return
        val token = packingTaskToken.incrementAndGet()
        packingBusy = true
        packingPhase = "准备导出 .${target.extension}…"
        packingPercent = 0
        val cancelFlag = AtomicBoolean(false)
        packingCancelFlag = cancelFlag
        val options = currentExportOptions
        val recipeSnap = activeRecipe
        val appsSnap = installedApps

        scope.launch {
            val dir = FeedbackFileProvider.directory(appContext)
            val outFile = File(dir, "online_mix_${recipeSnap.primaryStyleId}_${System.currentTimeMillis()}.${target.extension}")
            var keepTempForAssistant = false
            try {
                val res = OnlineThemeExporter.exportThemeToFile(
                    context = appContext,
                    target = target,
                    options = options,
                    outputFile = outFile,
                    recipe = recipeSnap,
                    installedApps = appsSnap,
                    catalog = cat,
                    mapping = map,
                    assetStore = assetStore,
                    studioRepo = studioRepo,
                    includeCoreApps = true,
                    includeFullCatalog = shouldExportFullCatalog,
                    cancelled = cancelFlag,
                    onProgress = { phase, pct -> emitPackingProgress(token, phase, pct) },
                )
                val built = res.getOrElse { e ->
                    toast("导出失败：${e.message ?: "请重试"}")
                    return@launch
                }
                val guide = deviceApplyGuideHintForFormat(target.extension, isApk = false, isVendorTheme = target.isVendorTheme)
                if (writeDirectToVendorDir && DirectThemeDirectoryWriter.supportsDirectDirectoryExport(target)) {
                    val expectedFormat = if (target == ThemeExportTarget.HONOR_HNT) VendorThemeFormat.HNT else VendorThemeFormat.HWT
                    val report = withContext(Dispatchers.IO) {
                        ThemeArchiveValidator.inspect(built.outputFile, expectedFormat)
                    }
                    if (report.hasFatalError) {
                        toast("主题包校验未通过：${report.issues.firstOrNull()?.message ?: "文件异常"}")
                        return@launch
                    }
                    val directRes = withContext(Dispatchers.IO) {
                        DirectThemeDirectoryWriter.writeToExternalStorage(
                            context = appContext,
                            target = target,
                            sourceFile = built.outputFile,
                            rawFileName = target.suggestedFileName(recipeSnap),
                        )
                    }
                    if (directRes.ok) {
                        val dynNote = if (built.dynamicWritten > 0) " · 动态图标 ${built.dynamicWritten} 组" else ""
                        val msg = "已直出 ${directRes.relativePath}（${built.iconCount} 枚图标$dynNote · ${formatBytes(built.outputBytes)}）"
                        val warnNote = report.issues.firstOrNull()?.let { " · 注意：${it.message}" }.orEmpty()
                        val directGuide = "打开系统「主题」→ 我的 → 混搭 → 图标应用（未出现时彻底关闭主题 App 重开）$warnNote"
                        exportCompletion = ExportCompletionState(
                            target = target,
                            message = msg,
                            guideHint = directGuide,
                            directWrittenPath = directRes.relativePath,
                        )
                        toast("已写入 ${directRes.relativePath}")
                    } else {
                        toast("写入失败：${directRes.message}，可改用底部「另存为」")
                    }
                } else if (destUri != null) {
                    val writeRes = withContext(Dispatchers.IO) {
                        runCatching {
                            appContext.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                                built.outputFile.inputStream().use { it.copyTo(out) }
                            } ?: error("无法写入目标位置")
                        }
                    }
                    writeRes.onSuccess {
                        val dynNote = if (built.dynamicWritten > 0) " · 动态图标 ${built.dynamicWritten} 组" else ""
                        val msg = "已导出 ${built.iconCount} 枚图标$dynNote（${formatBytes(built.outputBytes)}）"
                        exportCompletion = ExportCompletionState(target, msg, guide)
                        toast(msg)
                    }.onFailure { e ->
                        runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, destUri) }
                        toast("保存失败：${e.message ?: "请检查存储空间"}")
                    }
                } else if (sendToAssistant && isThemeAssistantInstalled && target == ThemeExportTarget.VIVO_ITZ) {
                    val uri = FeedbackFileProvider.contentUri(appContext, built.outputFile)
                    val intent = Intent("com.alice.toast.assistant.ACTION_IMPORT_THEME").apply {
                        setPackage(THEME_ASSISTANT_PKG)
                        setDataAndType(uri, "application/octet-stream")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching {
                        appContext.startActivity(intent)
                        keepTempForAssistant = true
                        val dynNote = if (built.dynamicWritten > 0) "（含动态图标 ${built.dynamicWritten} 组）" else ""
                        exportCompletion = ExportCompletionState(
                            target = target,
                            message = "已发送 ${built.iconCount} 枚图标到主题助手$dynNote",
                            guideHint = "请在主题助手中确认导入",
                        )
                        toast("已发送到主题助手")
                    }.onFailure {
                        toast("无法拉起主题助手")
                    }
                } else {
                    toast("未指定保存位置，已取消导出")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("导出失败：${e.message ?: "请重试"}")
            } finally {
                if (!keepTempForAssistant && outFile.exists()) outFile.delete()
                if (packingTaskToken.get() == token) {
                    packingBusy = false
                    packingPhase = ""
                    packingPercent = 0
                }
            }
        }
    }

    fun buildAndInstallCustomApk(saveCopyUri: Uri? = null) {
        flushPendingRecipeSaveSync()
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        val recipeSnap = activeRecipe
        validateExportPackage(recipeSnap.exportPackageName)?.let { err ->
            toast(err)
            return
        }
        if (packingBusy) return
        val token = packingTaskToken.incrementAndGet()
        packingBusy = true
        packingPhase = "准备打包图标包 APK…"
        packingPercent = 0
        val cancelFlag = AtomicBoolean(false)
        packingCancelFlag = cancelFlag
        val appsSnap = installedApps

        scope.launch {
            try {
                val res = customPacker.buildAndSignCustomApk(
                    installedApps = appsSnap,
                    recipe = recipeSnap,
                    catalog = cat,
                    mapping = map,
                    assetStore = assetStore,
                    studioRepo = studioRepo,
                    includeCoreApps = true,
                    includeFullCatalog = shouldExportFullCatalog,
                    commitSnapshot = saveCopyUri != null,
                    cancelled = cancelFlag,
                    onProgress = { phase, pct -> emitPackingProgress(token, phase, pct) },
                )
                iconCacheBytes = withContext(Dispatchers.IO) { assetStore.diskCacheSizeBytes() }

                val built = res.getOrElse { e ->
                    toast("打包失败：${e.message ?: "请重试"}")
                    return@launch
                }

                if (saveCopyUri != null) {
                    val copyRes = withContext(Dispatchers.IO) {
                        runCatching {
                            appContext.contentResolver.openOutputStream(saveCopyUri, "wt")?.use { out ->
                                built.outputFile.inputStream().use { it.copyTo(out) }
                            } ?: error("无法写入目标位置")
                        }
                    }
                    copyRes.onSuccess {
                        val targetPkg = built.targetPackageName.ifBlank { targetPackageNameFor(recipeSnap) }
                        recordKnownCustomPackage(targetPkg)
                        lastCustomBuildMeta = built.pendingSnapshot ?: customPacker.loadSnapshot(targetPkg)
                        pendingRefreshAppsCount = 0
                        exportCompletion = ExportCompletionState(
                            target = ThemeExportTarget.CUSTOM_APK,
                            message = built.message,
                            guideHint = deviceApplyGuideHintForFormat("apk", isApk = true, isVendorTheme = false),
                        )
                        toast("已保存：${built.message}")
                    }.onFailure { e ->
                        runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, saveCopyUri) }
                        toast("保存失败：${e.message ?: "请检查存储空间"}")
                    }
                    return@launch
                }

                val targetPkg = built.targetPackageName.ifBlank { targetPackageNameFor(recipeSnap) }
                launchCustomApkInstaller(
                    apkFile = built.outputFile,
                    targetPkg = targetPkg,
                    styleId = recipeSnap.primaryStyleId,
                    summaryMessage = built.message,
                    snapshotToCommit = built.pendingSnapshot,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("打包失败：${e.message ?: "请重试"}")
            } finally {
                if (packingTaskToken.get() == token) {
                    packingBusy = false
                    packingPhase = ""
                    packingPercent = 0
                }
            }
        }
    }

    private fun launchCustomApkInstaller(
        apkFile: File,
        targetPkg: String,
        styleId: String,
        summaryMessage: String,
        snapshotToCommit: CustomPackSnapshot?,
    ) {
        val archivePkg = runCatching {
            appContext.packageManager.getPackageArchiveInfo(apkFile.path, 0)?.packageName
        }.getOrNull()
        if (archivePkg == null || archivePkg != targetPkg) {
            toast("安装包校验失败（期望 $targetPkg，实际 ${archivePkg ?: "未知"}），请重新打包")
            return
        }

        // Pre-check signing certificate mismatch (e.g. after reinstalling this app with a new AndroidKeyStore key).
        if (customPacker.checkInstalledCertMismatch(targetPkg)) {
            pendingCustomApkPermission = PendingCustomApkPermission(
                apkFile = apkFile,
                packageName = targetPkg,
                summaryMessage = summaryMessage,
                styleId = styleId,
                snapshotToCommit = snapshotToCommit,
            )
            certMismatchPackage = targetPkg
            toast("旧版图标包签名不一致，请先卸载旧包")
            return
        }

        val beforeUpdateTs = installManager.lastUpdateTimeOf(targetPkg)
        when (val outcome = installManager.installCustomApk(apkFile)) {
            is InstallOutcome.SystemPromptLaunched -> {
                pendingCustomApkPermission = null
                pendingInstallVerify = PendingInstallVerify(
                    packageName = targetPkg,
                    beforeUpdateTimeMs = beforeUpdateTs,
                    target = ThemeExportTarget.CUSTOM_APK,
                    summaryMessage = summaryMessage,
                    styleId = styleId,
                    snapshotToCommit = snapshotToCommit,
                )
                toast("已拉起安装器，请确认安装")
            }
            is InstallOutcome.NeedsUnknownSourcePermission -> {
                pendingCustomApkPermission = PendingCustomApkPermission(
                    apkFile = apkFile,
                    packageName = targetPkg,
                    summaryMessage = summaryMessage,
                    styleId = styleId,
                    snapshotToCommit = snapshotToCommit,
                )
                needsUnknownSourcePrompt = true
                toast(outcome.message)
            }
            is InstallOutcome.Failed -> {
                toast("安装失败：${outcome.message}")
            }
        }
    }

    fun exportPngZipToUri(destUri: Uri) {
        flushPendingRecipeSaveSync()
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        if (packingBusy) return
        val token = packingTaskToken.incrementAndGet()
        packingBusy = true
        packingPhase = "导出透明 PNG…"
        packingPercent = 0
        val cancelFlag = AtomicBoolean(false)
        packingCancelFlag = cancelFlag
        val recipeSnap = activeRecipe
        val appsSnap = installedApps

        scope.launch {
            try {
                val res = PngBundleExporter.exportRecipeZip(
                    context = appContext,
                    destUri = destUri,
                    recipe = recipeSnap,
                    installedApps = appsSnap,
                    catalog = cat,
                    mapping = map,
                    assetStore = assetStore,
                    studioRepo = studioRepo,
                    includeCoreApps = true,
                    includeFullCatalog = shouldExportFullCatalog,
                    cancelled = cancelFlag,
                    onProgress = { phase, pct -> emitPackingProgress(token, phase, pct) },
                )
                res.onSuccess { count ->
                    exportCompletion = ExportCompletionState(
                        target = ThemeExportTarget.PNG_ZIP,
                        message = "已导出 $count 枚透明 PNG",
                        guideHint = deviceApplyGuideHintForFormat("zip", isApk = false, isVendorTheme = false),
                    )
                    toast("已导出 $count 枚 PNG")
                }.onFailure { e ->
                    toast("导出失败：${e.message ?: "请重试"}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast("导出失败：${e.message ?: "请重试"}")
            } finally {
                if (packingTaskToken.get() == token) {
                    packingBusy = false
                    packingPhase = ""
                    packingPercent = 0
                }
            }
        }
    }

    fun exportSingleIconToUri(destUri: Uri) {
        val restoredRaw = savedStateHandle?.get<String>("pending_single_export")
        val target = pendingSingleExportIcon ?: restoredRaw?.split('|')?.takeIf { it.size == 3 }?.let { parts ->
            runCatching { Triple(parts[0], parts[1], IconAssetKind.valueOf(parts[2])) }.getOrNull()
        }
        pendingSingleExportIcon = null
        if (target == null) {
            toast("未找到待保存图标，请重试")
            return
        }
        scope.launch {
            PngBundleExporter.exportSingleIcon(appContext, destUri, target.first, target.second, target.third, assetStore)
                .onSuccess { toast("已保存 PNG") }
                .onFailure { e -> toast("保存失败：${e.message ?: "请检查网络"}") }
        }
    }

    // --- Feedback & Waitlist ---

    fun classifyForFeedback(): List<ScannedAppFeedbackRow> {
        val cat = catalogData ?: return emptyList()
        val map = mappingBundle ?: return emptyList()
        return UnifiedFeedbackManager.classifyInstalledApps(installedApps, activeRecipe.primaryStyleId, cat, map)
    }

    fun sendFeedbackZip(selectedApps: List<InstalledAppEntry>) {
        if (feedbackSending) return
        if (selectedApps.isEmpty()) {
            toast("请先选择应用")
            return
        }
        val styleId = normalizeStyleId(activeRecipe.primaryStyleId)
        val packInfo = remoteIndex?.packs?.firstOrNull { normalizeStyleId(it.styleId) == styleId }
        val styleName = packInfo?.name ?: catalogData?.packById?.get(styleId)?.name ?: "吐司图标"
        val slug = packInfo?.id ?: config.updateAppId.ifBlank { "tusi-app" }
        val manualOverrideKeys = activeRecipe.overridesFor(styleId).keys
        feedbackSending = true
        scope.launch {
            try {
                feedbackManager.packFeedbackZip(
                    selectedApps = selectedApps,
                    styleId = styleId,
                    styleDisplayName = styleName,
                    updateSlug = slug,
                    assistantVersion = appVersionName,
                    mapping = mappingBundle,
                    allInstalledApps = installedApps,
                    manualOverrideKeys = manualOverrideKeys,
                ).onSuccess { result ->
                    waitlistVersion.incrementAndGet()
                    waitlist = feedbackManager.loadWaitlist()
                    showFeedbackSheet = false
                    when {
                        feedbackManager.canHandleSendZipIntent(result, styleName) -> {
                            runCatching {
                                appContext.startActivity(feedbackManager.buildMailIntent(result, styleName))
                            }.onFailure {
                                toast("无法打开邮箱应用，请手动发送至 ${UnifiedFeedbackManager.FEEDBACK_EMAIL}（已记入等待清单 ${result.entryCount} 项）")
                            }
                        }
                        feedbackManager.hasMailtoHandler() -> {
                            toast("未找到支持附件的邮箱应用，请手动发送至 ${UnifiedFeedbackManager.FEEDBACK_EMAIL}（已记入等待清单 ${result.entryCount} 项）")
                        }
                        else -> {
                            toast("未找到邮箱应用，已记入等待清单（${result.entryCount} 项），可复制 ${UnifiedFeedbackManager.FEEDBACK_EMAIL} 反馈")
                        }
                    }
                }.onFailure { e ->
                    toast("打包反馈失败：${e.message ?: "请重试"}")
                }
            } finally {
                feedbackSending = false
            }
        }
    }

    fun removeWaitlistItem(packageName: String, activityName: String) {
        waitlistVersion.incrementAndGet()
        waitlist = feedbackManager.removeFromWaitlist(packageName, activityName)
    }

    fun copyText(label: String, value: String, toastMessage: String) {
        runCatching {
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
            toast(toastMessage)
        }.onFailure {
            toast("复制失败")
        }
    }

    fun clearIconCache() {
        scope.launch(Dispatchers.IO) {
            val freed = assetStore.clearDiskCache()
            withContext(Dispatchers.Main) {
                iconCacheBytes = 0L
                toast("已清理 ${formatBytes(freed)}")
            }
        }
    }

    fun openExternalUrl(url: String) {
        val clean = url.trim()
        val parsed = runCatching { URI(clean) }.getOrNull()
        val safe = parsed != null &&
            parsed.scheme?.equals("https", ignoreCase = true) == true &&
            !parsed.host.isNullOrBlank() &&
            parsed.rawUserInfo == null
        if (!safe) {
            toast("已拦截非安全链接")
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
        }.onFailure { toast("无法打开链接") }
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            return when {
                bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / 1048576.0)
                bytes >= 1024L -> "${bytes / 1024L} KB"
                else -> "$bytes B"
            }
        }
    }
}
