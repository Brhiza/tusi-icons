package com.alice.tusi.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alice.toast.ToastAppearanceBridge
import com.alice.toast.deviceApplyGuideHint
import com.alice.tusi.BuildConfig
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
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.catalog.RemoteCatalogRepository
import com.alice.tusi.catalog.RemoteIndex
import com.alice.tusi.feedback.AppAdaptBucket
import com.alice.tusi.feedback.ScannedAppFeedbackRow
import com.alice.tusi.feedback.UnifiedFeedbackManager
import com.alice.tusi.feedback.WaitlistItem
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.CustomPackSnapshot
import com.alice.tusi.packer.OnlineThemeExporter
import com.alice.tusi.packer.PngBundleExporter
import com.alice.tusi.packer.ThemeExportOptions
import com.alice.tusi.packer.ThemeExportTarget
import com.alice.tusi.provider.FeedbackFileProvider
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.OneClickAdaptEngine
import com.alice.tusi.studio.StudioAssetsStore
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioBackdropPreset
import com.alice.tusi.studio.StudioRepository
import com.alice.tusi.studio.StudioToneConfig
import com.alice.tusi.updater.ApkUpdateDownloader
import com.alice.tusi.updater.BatchUpdateQueue
import com.alice.tusi.updater.InstallOutcome
import com.alice.tusi.updater.InstalledArtifactSnapshot
import com.alice.tusi.updater.InstalledCustomPackInfo
import com.alice.tusi.updater.PackInstallManager
import com.alice.tusi.updater.PackInstallStatus
import com.orange.ui.OrangeSnackbarHostState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

private const val THEME_ASSISTANT_PKG = "com.alice.toast.assistant"

/**
 * Central state holder for the lightweight Tusi online icon hub:
 * remote catalog, desktop workbench, cross-style overrides,
 * multi-vendor theme file export (primary), optional custom APK & PNG export,
 * and unified feedback / waitlist tracking.
 */
class HubState(
    context: Context,
    private val scope: CoroutineScope,
    val snackbarHostState: OrangeSnackbarHostState,
) {
    private val appContext = context.applicationContext
    private val exportPrefs = appContext.getSharedPreferences("tusi_export_prefs", Context.MODE_PRIVATE)

    val catalogRepo = RemoteCatalogRepository(appContext)
    val communityRepo = CommunityCatalogRepository(appContext)
    val studioRepo = StudioRepository(appContext)
    val installManager = PackInstallManager(appContext)
    val feedbackManager = UnifiedFeedbackManager(appContext)
    val customPacker = CustomApkPacker(appContext)
    // Remote data (load index first so assetStore preserves cached mirrors & memory cache across refreshes)
    var remoteIndex by mutableStateOf<RemoteIndex?>(catalogRepo.loadCachedIndex())
        private set
    private var activeImageBaseUrl: String =
        remoteIndex?.imageBaseUrl ?: RemoteCatalogRepository.DEFAULT_IMAGE_BASE_URL
    private var activeMirrorPrefixes: List<String> =
        remoteIndex?.mirrors?.map { it.prefix }?.ifEmpty { HybridIconAssetStore.DEFAULT_MIRROR_PREFIXES }
            ?: HybridIconAssetStore.DEFAULT_MIRROR_PREFIXES
    var assetStore by mutableStateOf(HybridIconAssetStore(appContext, activeImageBaseUrl, activeMirrorPrefixes))
        private set
    private var lastLocalRefreshAtMs: Long = 0L

    var catalogData by mutableStateOf<CatalogData?>(catalogRepo.loadCachedCatalog())
        private set
    var mappingBundle by mutableStateOf<MappingBundle?>(catalogRepo.loadCachedMapping())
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
    val customPackSnapshot: InstalledArtifactSnapshot?
        get() {
            val targetPkg = CustomApkPacker.customPackageNameForStyle(activeRecipe.primaryStyleId)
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

    // Studio recipes
    var recipes by mutableStateOf<List<MixRecipe>>(studioRepo.listRecipes())
        private set
    var activeRecipe by mutableStateOf(
        recipes.firstOrNull { it.id == studioRepo.getActiveRecipeId() } ?: recipes.first(),
    )
        private set

    // Export preferences (defaults to custom APK)
    var selectedExportTarget by mutableStateOf(ThemeExportTarget.CUSTOM_APK)
    var includeCoreApps by mutableStateOf(exportPrefs.getBoolean("include_core_apps", false))
        private set
    var vivoCompat192 by mutableStateOf(false)
    var miuiUiVersion by mutableIntStateOf(OnlineThemeExporter.defaultMiuiUiVersion())
    var colorEditorVersion by mutableStateOf(OnlineThemeExporter.defaultColorEditorVersion())

    fun updateIncludeCoreApps(enabled: Boolean) {
        includeCoreApps = enabled
        exportPrefs.edit().putBoolean("include_core_apps", enabled).apply()
    }

    // Waitlist & feedback
    var waitlist by mutableStateOf<List<WaitlistItem>>(feedbackManager.loadWaitlist())
        private set
    val arrivedWaitlistCount: Int
        get() = waitlist.count { it.arrived }

    // UI transient state (4-step wizard: 0=风格, 1=替换, 2=DIY, 3=导出)
    var currentStep by mutableIntStateOf(0)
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
    var pendingCompareApp by mutableStateOf<InstalledAppEntry?>(null)
    var pendingReplaceInitialTab by mutableIntStateOf(-1)
    var pendingLocalIconTarget by mutableStateOf<InstalledAppEntry?>(null)
    var pendingSingleExportIcon by mutableStateOf<Triple<String, String, IconAssetKind>?>(null)
    var pendingCommunityApply by mutableStateOf<CommunityIconEntry?>(null)
    var lastAutoAdaptBackup by mutableStateOf<MixRecipe?>(null)
        private set
    var sessionHandledPending by mutableStateOf<Map<String, Set<String>>>(emptyMap())
        private set
    var customPlateVersion by mutableIntStateOf(0)
        private set
    var customBackdropIds by mutableStateOf<List<String>>(studioRepo.listCustomBackdropIds())
        private set
    var showAboutSheet by mutableStateOf(false)
    var showSponsorSheet by mutableStateOf(false)
    var showFeedbackSheet by mutableStateOf(false)
    var showOfflinePacksSheet by mutableStateOf(false)
    var showSelfUpdateSheet by mutableStateOf(false)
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
    private val batchQueue = BatchUpdateQueue()
    var batchUpdate by mutableStateOf(batchQueue.snapshot())
        private set
    var lastExportNotice by mutableStateOf<String?>(null)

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
        )

    init {
        ToastAppearanceBridge.init(appContext)
        OriginalsCatalogStore.init(appContext)
        StudioAssetsStore.init(appContext, studioRepo)
        assetStore.syncOfficialPackVersions(remoteIndex)
        assetStore.syncCatalogRevisions(catalogData)
        refreshAll(forceRemote = true, quiet = true)
    }

    private fun syncAssetStore(idx: RemoteIndex) {
        val nextBase = idx.imageBaseUrl.ifBlank { RemoteCatalogRepository.DEFAULT_IMAGE_BASE_URL }
        val nextMirrors = idx.mirrors.map { it.prefix }.ifEmpty { HybridIconAssetStore.DEFAULT_MIRROR_PREFIXES }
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
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    private fun checkThemeAssistantInstalled(): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(THEME_ASSISTANT_PKG, 0)
        true
    }.getOrDefault(false)

    fun refreshLocalState(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && installedApps.isNotEmpty() && (refreshing || now - lastLocalRefreshAtMs < 2_000L)) {
            return
        }
        scope.launch(Dispatchers.IO) {
            assetStore.invalidateInstalledApkCache()
            val apps = catalogRepo.scanInstalledLauncherApps()
            val idx = remoteIndex
            val statuses = LinkedHashMap<String, InstalledArtifactSnapshot>()
            idx?.packs?.forEach { p ->
                statuses[p.id] = installManager.inspectArtifact(p)
            }
            val foundSelfUpdate = listOfNotNull(idx?.tusiApp, idx?.assistant).firstOrNull {
                it.packageName == appContext.packageName && it.versionCode > BuildConfig.VERSION_CODE.toLong()
            }
            val customPacks = installManager.inspectAllInstalledCustomPacks()
            val assistantInstalled = checkThemeAssistantInstalled()
            val cat = catalogData
            val map = mappingBundle
            val cov = if (cat != null && map != null) {
                RemoteCatalogRepository.computeCoverage(apps, cat, map)
            } else {
                emptyMap()
            }
            val pendingRefresh = if (cat != null && map != null) {
                customPacker.countPendingRefreshApps(apps, activeRecipe, cat, map)
            } else {
                0
            }
            val buildMeta = customPacker.loadSnapshot(activeRecipe.primaryStyleId)
            lastLocalRefreshAtMs = System.currentTimeMillis()
            withContext(Dispatchers.Main) {
                installedApps = apps
                installStatusById = statuses
                selfUpdate = foundSelfUpdate
                installedCustomPacks = customPacks
                isThemeAssistantInstalled = assistantInstalled
                coverageByStyle = cov
                lastCustomBuildMeta = buildMeta
                pendingRefreshAppsCount = pendingRefresh
            }
        }
    }

    fun refreshAll(forceRemote: Boolean = true, quiet: Boolean = false) {
        if (refreshing) return
        refreshing = true
        lastError = null
        // Community catalog is detached so 404/fallback never blocks core sync.
        refreshCommunity(force = forceRemote, silent = true)
        scope.launch {
            val prevIndex = remoteIndex
            val prevCatalog = catalogData
            val prevMapping = mappingBundle
            val hadApps = installedApps.isNotEmpty()

            val apps: List<InstalledAppEntry>
            val indexRes: Result<com.alice.tusi.catalog.ConditionalFetch<RemoteIndex>>
            val idx: RemoteIndex?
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
                    syncAssetStore(idx)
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
            val cat = synced?.catalog ?: prevCatalog
            val map = synced?.mapping ?: prevMapping
            if (cat != null) {
                catalogData = cat
                assetStore.syncCatalogRevisions(cat)
            }
            if (idx != null) {
                assetStore.syncOfficialPackVersions(idx)
            }
            if (map != null) mappingBundle = map

            val computed = withContext(Dispatchers.Default) {
                val cov = if (cat != null && map != null) {
                    RemoteCatalogRepository.computeCoverage(apps, cat, map)
                } else {
                    emptyMap()
                }
                val statuses = LinkedHashMap<String, InstalledArtifactSnapshot>()
                idx?.packs?.forEach { p ->
                    statuses[p.id] = installManager.inspectArtifact(p)
                }
                val foundSelfUpdate = listOfNotNull(idx?.tusiApp, idx?.assistant).firstOrNull {
                    it.packageName == appContext.packageName && it.versionCode > BuildConfig.VERSION_CODE.toLong()
                }
                val customPacks = installManager.inspectAllInstalledCustomPacks()
                val assistantInstalled = checkThemeAssistantInstalled()
                val reconciled = if (cat != null && map != null && waitlist.isNotEmpty()) {
                    val updated = UnifiedFeedbackManager.reconcileWaitlist(waitlist, cat, map)
                    feedbackManager.saveWaitlist(updated)
                    updated
                } else {
                    waitlist
                }
                val pendingRefresh = if (cat != null && map != null) {
                    customPacker.countPendingRefreshApps(apps, activeRecipe, cat, map)
                } else {
                    0
                }
                Triple(
                    Triple(cov, statuses, foundSelfUpdate),
                    Triple(customPacks, assistantInstalled, reconciled),
                    pendingRefresh,
                )
            }

            val (cov, statuses, foundSelfUpdate) = computed.first
            val (customPacks, assistantInstalled, reconciled) = computed.second
            val pendingRefresh = computed.third

            installedApps = apps
            coverageByStyle = cov
            installStatusById = statuses
            selfUpdate = foundSelfUpdate
            if (foundSelfUpdate != null) {
                val lastPrompted = exportPrefs.getLong("auto_prompted_self_vc", 0L)
                if (foundSelfUpdate.versionCode > lastPrompted) {
                    exportPrefs.edit().putLong("auto_prompted_self_vc", foundSelfUpdate.versionCode).apply()
                    showSelfUpdateSheet = true
                }
            }
            installedCustomPacks = customPacks
            isThemeAssistantInstalled = assistantInstalled
            waitlist = reconciled
            lastCustomBuildMeta = customPacker.loadSnapshot(activeRecipe.primaryStyleId)
            pendingRefreshAppsCount = pendingRefresh
            lastLocalRefreshAtMs = System.currentTimeMillis()

            val err = listOfNotNull(
                indexRes.exceptionOrNull()?.message,
                syncRes.exceptionOrNull()?.message,
            ).firstOrNull()
            lastError = err
            refreshing = false
            if (!quiet) {
                val dataUpdated = synced != null && !synced.notModified
                val indexUpdated = indexRes.getOrNull()?.notModified == false
                when {
                    err != null -> toast("同步失败：$err")
                    dataUpdated && synced?.mode == com.alice.tusi.catalog.SyncMode.DELTA -> toast("已增量同步最新图库")
                    dataUpdated || indexUpdated -> toast("已同步最新图库")
                    else -> toast("已是最新")
                }
            }
        }
    }

    fun openPackDownloadPage(packId: String) {
        val safeId = packId.trim()
        if (safeId.isEmpty()) {
            openExternalUrl("https://tusi.cc/icons")
            return
        }
        openExternalUrl("https://tusi.cc/download/$safeId")
    }

    fun checkSelfUpdateManually() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            val prevIndex = remoteIndex
            val res = catalogRepo.fetchIndexConditional(cachedInMemory = prevIndex, forceRefresh = true)
            refreshing = false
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
                it.packageName == appContext.packageName && it.versionCode > BuildConfig.VERSION_CODE.toLong()
            }
            selfUpdate = found
            if (found != null) {
                showAboutSheet = false
                showSelfUpdateSheet = true
            } else {
                toast("已是最新版本 v${BuildConfig.VERSION_NAME}")
            }
        }
    }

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
            if (activeId == artifact.id) {
                toast("正在下载中，请稍候")
            } else {
                toast("已有其他安装包正在下载，请稍候或先取消")
            }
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
            val res = ApkUpdateDownloader.downloadVerifiedApk(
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
            activeDownloadArtifactId = null
            res.onSuccess { file ->
                downloadPercent = 100
                when (val outcome = installManager.installVerifiedApk(file, artifact.sha256, artifact.packageName)) {
                    is InstallOutcome.SystemPromptLaunched -> {
                        pendingInstallAfterPermission = null
                        if (fromBatch && batchUpdate.active) {
                            batchQueue.markAwaitingInstall()
                            batchUpdate = batchQueue.snapshot()
                        }
                        toast(outcome.message)
                    }
                    is InstallOutcome.NeedsUnknownSourcePermission -> {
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
        if (batchUpdate.active) {
            cancelBatchUpdate()
        } else {
            downloadCancelFlag.set(true)
        }
    }

    fun dismissSelfUpdateSheet() {
        showSelfUpdateSheet = false
    }

    fun onAppResumed() {
        if (pendingInstallAfterPermission != null) {
            retryPendingInstallIfPermitted()
            return
        }
        val cur = batchUpdate.current ?: return
        if (!batchUpdate.active || !batchUpdate.awaitingInstall || activeDownloadArtifactId != null) return
        scope.launch {
            val snap = withContext(Dispatchers.IO) { installManager.inspectArtifact(cur) }
            val updated = LinkedHashMap(installStatusById)
            updated[cur.id] = snap
            installStatusById = updated

            val next = batchQueue.completeCurrentInstall(snap.status == PackInstallStatus.UP_TO_DATE)
            batchUpdate = batchQueue.snapshot()
            if (next != null) {
                downloadAndInstallArtifact(next, fromBatch = true)
            } else {
                refreshLocalState(force = true)
                toast(batchQueue.summaryText())
            }
        }
    }

    fun retryPendingInstallIfPermitted() {
        val pending = pendingInstallAfterPermission ?: return
        if (!installManager.canRequestPackageInstalls()) return
        pendingInstallAfterPermission = null
        val (file, artifact) = pending
        when (val outcome = installManager.installVerifiedApk(file, artifact.sha256, artifact.packageName)) {
            is InstallOutcome.SystemPromptLaunched -> {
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

    // --- Studio Recipes ---

    fun selectRecipe(recipeId: String) {
        val target = recipes.firstOrNull { it.id == recipeId } ?: return
        studioRepo.setActiveRecipeId(target.id)
        activeRecipe = target
        refreshPendingDelta()
    }

    fun createRecipe(name: String, copyCurrent: Boolean = true) {
        val created = studioRepo.createRecipe(name, if (copyCurrent) activeRecipe else null)
        recipes = studioRepo.listRecipes()
        studioRepo.setActiveRecipeId(created.id)
        activeRecipe = created
        refreshPendingDelta()
    }

    fun deleteRecipe(recipeId: String) {
        if (!studioRepo.deleteRecipe(recipeId)) {
            toast("至少保留一套方案")
            return
        }
        recipes = studioRepo.listRecipes()
        activeRecipe = recipes.firstOrNull { it.id == studioRepo.getActiveRecipeId() } ?: recipes.first()
        refreshPendingDelta()
    }

    fun updateActiveRecipe(transform: (MixRecipe) -> MixRecipe) {
        val updated = studioRepo.saveRecipe(transform(activeRecipe))
        activeRecipe = updated
        recipes = studioRepo.listRecipes()
        refreshPendingDelta()
    }

    fun setPrimaryStyle(styleId: String) {
        if (normalizeStyleId(activeRecipe.primaryStyleId) == normalizeStyleId(styleId)) return
        lastAutoAdaptBackup = null
        ToastAppearanceBridge.setActiveStyle(styleId)
        updateActiveRecipe { it.withPrimaryStyle(styleId) }
    }

    fun markHandledInPending(flatComponents: Collection<String>) {
        if (flatComponents.isEmpty()) return
        val sid = normalizeStyleId(activeRecipe.primaryStyleId)
        val cur = sessionHandledPending[sid].orEmpty()
        val next = LinkedHashMap(sessionHandledPending)
        next[sid] = cur + flatComponents
        sessionHandledPending = next
    }

    fun unmarkHandledInPending(flatComponent: String) {
        val sid = normalizeStyleId(activeRecipe.primaryStyleId)
        val cur = sessionHandledPending[sid] ?: return
        if (flatComponent !in cur) return
        val next = LinkedHashMap(sessionHandledPending)
        val reduced = cur - flatComponent
        if (reduced.isEmpty()) next.remove(sid) else next[sid] = reduced
        sessionHandledPending = next
    }

    fun clearSessionHandledPending(styleId: String = activeRecipe.primaryStyleId) {
        val sid = normalizeStyleId(styleId)
        if (!sessionHandledPending.containsKey(sid)) return
        val next = LinkedHashMap(sessionHandledPending)
        next.remove(sid)
        sessionHandledPending = next
    }

    fun setAppOverride(flatComponent: String, override: IconOverride?, keepInPending: Boolean = false) {
        val cat = catalogData
        val map = mappingBundle
        val wasUnadapted = if (override != null && cat != null && map != null) {
            val app = installedApps.firstOrNull { it.flatComponent == flatComponent }
            app != null && CustomApkPacker.resolveSourceForApp(app, activeRecipe, cat, map) is
                com.alice.tusi.packer.ResolvedIconSource.Unadapted
        } else {
            false
        }
        updateActiveRecipe { r ->
            val sid = r.primaryStyleId
            val next = LinkedHashMap(r.overridesFor(sid))
            if (override == null) next.remove(flatComponent) else next[flatComponent] = override
            r.withOverridesFor(sid, next)
        }
        if (keepInPending || wasUnadapted) {
            markHandledInPending(listOf(flatComponent))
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

    fun toggleAllSeries(enableAll: Boolean) {
        val allIds = catalogData?.seriesGroups?.map { it.id }.orEmpty().toSet()
        updateActiveRecipe { r ->
            r.withEnabledSeriesFor(r.primaryStyleId, if (enableAll) allIds else emptySet())
                .withGlobalRegionBadge(enableAll && (mappingBundle?.regionByPackage?.isNotEmpty() == true))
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
            src is com.alice.tusi.packer.ResolvedIconSource.RemoteAsset &&
                src.key.kind == IconAssetKind.SERIES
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
        setAppOverride(app.flatComponent, IconOverride.MaskedOriginal, keepInPending = true)
    }

    fun applyMaskChoicesBatch(apps: List<InstalledAppEntry>) {
        if (apps.isEmpty()) return
        lastAutoAdaptBackup = activeRecipe
        updateActiveRecipe { r ->
            val sid = r.primaryStyleId
            val next = LinkedHashMap(r.overridesFor(sid))
            apps.forEach { next[it.flatComponent] = IconOverride.MaskedOriginal }
            r.withOverridesFor(sid, next)
        }
        markHandledInPending(apps.map { it.flatComponent })
        toast("已为 ${apps.size} 款套用遮罩")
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
            updateAppearanceCode(com.alice.toast.applyCustomImagePlateKey(activeRecipe.appearanceCode, plateKey))
        }
    }

    fun refreshCommunity(force: Boolean = true, silent: Boolean = false) {
        if (communityLoading) return
        communityLoading = true
        scope.launch {
            val res = communityRepo.fetchCatalog(forceRefresh = force)
            communityLoading = false
            res.onSuccess {
                communityCatalog = it
            }.onFailure { e ->
                if (!silent) {
                    toast("社区同步失败：${e.message ?: "请检查网络"}")
                }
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
                    setAppOverride(app.flatComponent, IconOverride.LocalImage(fileName))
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

    fun oneClickAdaptUnadapted() {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        val backup = activeRecipe
        val plan = OneClickAdaptEngine.planAutoAdapt(installedApps, backup, cat, map)
        if (plan.newOverrides.isEmpty()) {
            toast("暂无可自动匹配项，建议申请适配或在「通用 / 图库」挑选")
            return
        }
        lastAutoAdaptBackup = backup
        markHandledInPending(plan.newOverrides.keys)
        updateActiveRecipe { r ->
            val sid = r.primaryStyleId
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
        toast("已匹配：${parts.joinToString(" · ")}$tail")
    }

    fun undoLastAutoAdapt() {
        val backup = lastAutoAdaptBackup ?: return
        lastAutoAdaptBackup = null
        val restored = studioRepo.saveRecipe(backup)
        activeRecipe = restored
        recipes = studioRepo.listRecipes()
        refreshPendingDelta()
        toast("已撤销")
    }

    fun importLocalIconForTarget(uri: Uri) {
        val target = pendingLocalIconTarget ?: return
        pendingLocalIconTarget = null
        scope.launch {
            studioRepo.importLocalIconFromUri(uri)
                .onSuccess { fileName ->
                    setAppOverride(target.flatComponent, IconOverride.LocalImage(fileName))
                }
                .onFailure { e ->
                    toast("导入失败：${e.message ?: "请检查图片"}")
                }
        }
    }

    fun exportActiveRecipeToUri(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                appContext.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(studioRepo.exportRecipeJson(activeRecipe).toByteArray(Charsets.UTF_8))
                } ?: error("无法写入保存位置")
            }.onSuccess {
                withContext(Dispatchers.Main) { toast("已导出方案「${activeRecipe.name}」") }
            }.onFailure { e ->
                withContext(Dispatchers.Main) { toast("导出失败：${e.message}") }
            }
        }
    }

    fun importRecipeFromUri(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val text = appContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() } ?: error("无法读取方案文件")
                studioRepo.importRecipeJson(text).getOrThrow()
            }.onSuccess { imported ->
                withContext(Dispatchers.Main) {
                    recipes = studioRepo.listRecipes()
                    studioRepo.setActiveRecipeId(imported.id)
                    activeRecipe = imported
                    toast("已导入方案「${imported.name}」")
                }
            }.onFailure { e ->
                withContext(Dispatchers.Main) { toast("导入失败：${e.message ?: "格式无效"}") }
            }
        }
    }

    private fun refreshPendingDelta() {
        lastCustomBuildMeta = customPacker.loadSnapshot(activeRecipe.primaryStyleId)
        val cat = catalogData ?: return
        val map = mappingBundle ?: return
        pendingRefreshAppsCount = customPacker.countPendingRefreshApps(installedApps, activeRecipe, cat, map)
    }

    // --- Exports ---

    fun cancelPacking() {
        packingCancelFlag.set(true)
    }

    fun exportOnlineTheme(
        target: ThemeExportTarget,
        destUri: Uri? = null,
        sendToAssistant: Boolean = false,
    ) {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        if (packingBusy) return
        packingBusy = true
        packingPhase = "准备导出 .${target.extension}…"
        packingPercent = 0
        packingCancelFlag = AtomicBoolean(false)
        val options = currentExportOptions
        scope.launch {
            val dir = FeedbackFileProvider.directory(appContext)
            val outFile = File(dir, "online_mix_${activeRecipe.primaryStyleId}_${System.currentTimeMillis()}.${target.extension}")
            val res = OnlineThemeExporter.exportThemeToFile(
                context = appContext,
                target = target,
                options = options,
                outputFile = outFile,
                recipe = activeRecipe,
                installedApps = installedApps,
                catalog = cat,
                mapping = map,
                assetStore = assetStore,
                studioRepo = studioRepo,
                includeCoreApps = includeCoreApps,
                cancelled = packingCancelFlag,
                onProgress = { phase, pct ->
                    scope.launch(Dispatchers.Main) {
                        packingPhase = phase
                        packingPercent = pct
                    }
                },
            )
            packingBusy = false
            packingPhase = ""
            packingPercent = 0

            val built = res.getOrElse { e ->
                toast("导出失败：${e.message ?: "请重试"}")
                return@launch
            }
            if (destUri != null) {
                val writeRes = withContext(Dispatchers.IO) {
                    runCatching {
                        appContext.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                            built.outputFile.inputStream().use { it.copyTo(out) }
                        } ?: error("无法写入目标位置")
                    }
                }
                built.outputFile.delete()
                writeRes.onSuccess {
                    lastExportNotice = "已导出 ${built.iconCount} 枚图标（${formatBytes(built.outputBytes)}）\n${deviceApplyGuideHint()}"
                    toast("已导出 ${built.iconCount} 枚图标（${formatBytes(built.outputBytes)}）")
                }.onFailure { e ->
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
                    lastExportNotice = "已发送 ${built.iconCount} 枚图标到主题助手"
                    toast("已发送 ${built.iconCount} 枚图标到主题助手")
                }.onFailure {
                    toast("无法拉起主题助手")
                }
            }
        }
    }

    fun buildAndInstallCustomApk(saveCopyUri: Uri? = null) {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        if (packingBusy) return
        packingBusy = true
        packingPhase = "准备打包 APK…"
        packingPercent = 0
        packingCancelFlag = AtomicBoolean(false)
        scope.launch {
            val res = customPacker.buildAndSignCustomApk(
                installedApps = installedApps,
                recipe = activeRecipe,
                catalog = cat,
                mapping = map,
                assetStore = assetStore,
                studioRepo = studioRepo,
                includeCoreApps = includeCoreApps,
                cancelled = packingCancelFlag,
                onProgress = { phase, pct ->
                    scope.launch(Dispatchers.Main) {
                        packingPhase = phase
                        packingPercent = pct
                    }
                },
            )
            packingBusy = false
            packingPhase = ""
            packingPercent = 0
            iconCacheBytes = withContext(Dispatchers.IO) { assetStore.diskCacheSizeBytes() }

            val built = res.getOrElse { e ->
                toast("打包失败：${e.message ?: "请重试"}")
                return@launch
            }
            lastCustomBuildMeta = customPacker.loadSnapshot(activeRecipe.primaryStyleId)
            pendingRefreshAppsCount = 0

            if (saveCopyUri != null) {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(saveCopyUri, "wt")?.use { out ->
                        built.outputFile.inputStream().use { it.copyTo(out) }
                    }
                }
                toast("已保存 APK：${built.message}")
                lastExportNotice = "${built.message}\n${deviceApplyGuideHint()}"
                return@launch
            }

            when (val outcome = installManager.installCustomApk(built.outputFile)) {
                is InstallOutcome.SystemPromptLaunched -> {
                    lastExportNotice = "${built.message}\n${deviceApplyGuideHint()}"
                    toast(built.message)
                }
                is InstallOutcome.NeedsUnknownSourcePermission -> {
                    needsUnknownSourcePrompt = true
                    toast(outcome.message)
                }
                is InstallOutcome.Failed -> toast("安装失败：${outcome.message}")
            }
        }
    }

    fun exportPngZipToUri(destUri: Uri) {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步图库")
            return
        }
        if (packingBusy) return
        packingBusy = true
        packingPhase = "导出透明 PNG…"
        packingPercent = 0
        packingCancelFlag = AtomicBoolean(false)
        scope.launch {
            val res = PngBundleExporter.exportRecipeZip(
                context = appContext,
                destUri = destUri,
                recipe = activeRecipe,
                installedApps = installedApps,
                catalog = cat,
                mapping = map,
                assetStore = assetStore,
                studioRepo = studioRepo,
                includeCoreApps = includeCoreApps,
                cancelled = packingCancelFlag,
                onProgress = { phase, pct ->
                    scope.launch(Dispatchers.Main) {
                        packingPhase = phase
                        packingPercent = pct
                    }
                },
            )
            packingBusy = false
            packingPhase = ""
            packingPercent = 0
            res.onSuccess { count ->
                lastExportNotice = "已导出 $count 枚透明 PNG"
                toast("已导出 $count 枚 PNG")
            }
                .onFailure { e -> toast("导出失败：${e.message ?: "请重试"}") }
        }
    }

    fun exportSingleIconToUri(destUri: Uri) {
        val target = pendingSingleExportIcon ?: return
        pendingSingleExportIcon = null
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
        if (selectedApps.isEmpty()) {
            toast("请先选择应用")
            return
        }
        val styleId = activeRecipe.primaryStyleId
        val packInfo = remoteIndex?.packs?.firstOrNull { it.styleId == styleId }
        val styleName = packInfo?.name ?: catalogData?.packById?.get(styleId)?.name ?: "吐司图标"
        val slug = packInfo?.id ?: "tusi-app"
        scope.launch {
            feedbackManager.packFeedbackZip(
                selectedApps = selectedApps,
                styleId = styleId,
                styleDisplayName = styleName,
                updateSlug = slug,
                assistantVersion = BuildConfig.VERSION_NAME,
            ).onSuccess { result ->
                waitlist = feedbackManager.loadWaitlist()
                showFeedbackSheet = false
                runCatching {
                    appContext.startActivity(feedbackManager.buildMailIntent(result, styleName))
                }.onFailure {
                    toast("未找到邮箱应用，已加入等待清单（${result.entryCount}）")
                }
            }.onFailure { e ->
                toast("打包反馈失败：${e.message ?: "请重试"}")
            }
        }
    }

    fun removeWaitlistItem(packageName: String) {
        waitlist = feedbackManager.removeFromWaitlist(packageName)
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
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
