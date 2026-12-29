package com.alice.tusi.ui

import android.content.Intent
import android.net.Uri
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alice.tusi.BuildConfig
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.PackCoverageStats
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.catalog.RemoteCatalogRepository
import com.alice.tusi.catalog.RemoteIndex
import com.alice.tusi.feedback.AppAdaptBucket
import com.alice.tusi.feedback.ScannedAppFeedbackRow
import com.alice.tusi.feedback.UnifiedFeedbackManager
import com.alice.tusi.feedback.WaitlistItem
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.CustomPackSnapshot
import com.alice.tusi.packer.OnlineVivoItzExporter
import com.alice.tusi.packer.PngBundleExporter
import com.alice.tusi.provider.FeedbackFileProvider
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioRepository
import com.alice.tusi.studio.StudioToneConfig
import com.alice.tusi.updater.InstallOutcome
import com.alice.tusi.updater.InstalledArtifactSnapshot
import com.alice.tusi.updater.PackInstallManager
import com.alice.tusi.updater.PackInstallStatus
import com.orange.ui.OrangeSnackbarHostState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Central state holder for the lightweight Tusi online icon hub:
 * remote catalog, coverage inspection, cross-style MixRecipes,
 * code-free custom APK / online vivo .itz / PNG packing,
 * unified feedback & waitlist arrival tracking.
 * Updates and standalone full-pack downloads open in the system browser.
 */
class HubState(
    context: Context,
    private val scope: CoroutineScope,
    val snackbarHostState: OrangeSnackbarHostState,
) {
    private val appContext = context.applicationContext

    val catalogRepo = RemoteCatalogRepository(appContext)
    val studioRepo = StudioRepository(appContext)
    val installManager = PackInstallManager(appContext)
    val feedbackManager = UnifiedFeedbackManager(appContext)
    val customPacker = CustomApkPacker(appContext)
    var assetStore by mutableStateOf(HybridIconAssetStore(appContext))
        private set

    // Remote data
    var remoteIndex by mutableStateOf<RemoteIndex?>(catalogRepo.loadCachedIndex())
        private set
    var catalogData by mutableStateOf<CatalogData?>(catalogRepo.loadCachedCatalog())
        private set
    var mappingBundle by mutableStateOf<MappingBundle?>(catalogRepo.loadCachedMapping())
        private set
    var installedApps by mutableStateOf<List<InstalledAppEntry>>(emptyList())
        private set
    var coverageByStyle by mutableStateOf<Map<String, PackCoverageStats>>(emptyMap())
        private set
    var installStatusById by mutableStateOf<Map<String, InstalledArtifactSnapshot>>(emptyMap())
        private set
    var selfUpdate by mutableStateOf<RemoteArtifactInfo?>(null)
        private set
    var customPackSnapshot by mutableStateOf<InstalledArtifactSnapshot?>(null)
        private set
    var lastCustomBuildMeta by mutableStateOf<CustomPackSnapshot?>(customPacker.loadSnapshot())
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

    // Waitlist & feedback
    var waitlist by mutableStateOf<List<WaitlistItem>>(feedbackManager.loadWaitlist())
        private set
    val arrivedWaitlistCount: Int
        get() = waitlist.count { it.arrived }

    // UI transient state
    var selectedTab by mutableIntStateOf(0)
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
    var pendingPackDetail by mutableStateOf<RemoteArtifactInfo?>(null)
    var pendingCompareApp by mutableStateOf<InstalledAppEntry?>(null)
    var pendingLocalIconTarget by mutableStateOf<InstalledAppEntry?>(null)
    var pendingSingleExportIcon by mutableStateOf<Triple<String, String, IconAssetKind>?>(null)
    var showFeedbackSheet by mutableStateOf(false)

    // Storage metrics
    var iconCacheBytes by mutableStateOf(0L)
        private set

    val updatablePacks: List<RemoteArtifactInfo>
        get() = remoteIndex?.packs.orEmpty().filter {
            installStatusById[it.id]?.status == PackInstallStatus.UPDATE_AVAILABLE
        }

    val totalUpdateCount: Int
        get() = updatablePacks.size + if (selfUpdate != null) 1 else 0

    init {
        refreshLocalState()
        refreshAll(forceRemote = true, quiet = true)
    }

    fun toast(msg: String) {
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    fun refreshLocalState() {
        scope.launch(Dispatchers.IO) {
            assetStore.invalidateInstalledApkCache()
            val apps = catalogRepo.scanInstalledLauncherApps()
            val idx = remoteIndex
            val statuses = LinkedHashMap<String, InstalledArtifactSnapshot>()
            idx?.packs?.forEach { p ->
                statuses[p.id] = installManager.inspectArtifact(p)
            }
            val foundSelfUpdate = idx?.assistant?.takeIf {
                it.packageName == appContext.packageName && it.versionCode > BuildConfig.VERSION_CODE.toLong()
            }
            val customInfo = installManager.inspectCustomPack()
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
            val iconBytes = assetStore.diskCacheSizeBytes()
            withContext(Dispatchers.Main) {
                installedApps = apps
                installStatusById = statuses
                selfUpdate = foundSelfUpdate
                customPackSnapshot = customInfo
                coverageByStyle = cov
                pendingRefreshAppsCount = pendingRefresh
                iconCacheBytes = iconBytes
            }
        }
    }

    fun refreshAll(forceRemote: Boolean = true, quiet: Boolean = false) {
        if (refreshing) return
        refreshing = true
        lastError = null
        scope.launch {
            val apps = catalogRepo.scanInstalledLauncherApps()
            val indexRes = catalogRepo.fetchIndex(forceRefresh = forceRemote)
            val idx = indexRes.getOrNull() ?: remoteIndex
            if (idx != null) {
                remoteIndex = idx
                assetStore = HybridIconAssetStore(appContext, idx.imageBaseUrl)
            }
            val catalogUrl = idx?.catalogUrl ?: RemoteCatalogRepository.DEFAULT_CATALOG_URL
            val mappingUrl = idx?.mappingUrl ?: RemoteCatalogRepository.DEFAULT_MAPPING_URL
            val catRes = catalogRepo.fetchCatalog(catalogUrl, forceRefresh = forceRemote)
            val mapRes = catalogRepo.fetchMapping(mappingUrl, forceRefresh = forceRemote)

            val cat = catRes.getOrNull() ?: catalogData
            val map = mapRes.getOrNull() ?: mappingBundle
            if (cat != null) catalogData = cat
            if (map != null) mappingBundle = map

            val cov = if (cat != null && map != null) {
                RemoteCatalogRepository.computeCoverage(apps, cat, map)
            } else {
                emptyMap()
            }
            val statuses = LinkedHashMap<String, InstalledArtifactSnapshot>()
            idx?.packs?.forEach { p ->
                statuses[p.id] = installManager.inspectArtifact(p)
            }
            val foundSelfUpdate = idx?.assistant?.takeIf {
                it.packageName == appContext.packageName && it.versionCode > BuildConfig.VERSION_CODE.toLong()
            }
            val customInfo = installManager.inspectCustomPack()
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

            installedApps = apps
            coverageByStyle = cov
            installStatusById = statuses
            selfUpdate = foundSelfUpdate
            customPackSnapshot = customInfo
            waitlist = reconciled
            pendingRefreshAppsCount = pendingRefresh
            iconCacheBytes = withContext(Dispatchers.IO) { assetStore.diskCacheSizeBytes() }

            val err = listOfNotNull(
                indexRes.exceptionOrNull()?.message,
                catRes.exceptionOrNull()?.message,
                mapRes.exceptionOrNull()?.message,
            ).firstOrNull()
            lastError = err
            refreshing = false
            if (!quiet) {
                if (err != null) toast("部分同步失败：$err")
                else toast("已同步 ${idx?.packs?.size ?: 0} 套图标包与本机 ${apps.size} 个应用")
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
        toast("已新建方案「${created.name}」")
    }

    fun deleteRecipe(recipeId: String) {
        if (!studioRepo.deleteRecipe(recipeId)) {
            toast("至少保留一套混搭方案")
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
        updateActiveRecipe { it.copy(primaryStyleId = styleId) }
        val name = catalogData?.packById?.get(styleId)?.name ?: styleId
        toast("已将「$name」设为当前主风格")
    }

    fun setAppOverride(flatComponent: String, override: IconOverride?) {
        updateActiveRecipe { r ->
            val next = LinkedHashMap(r.overrides)
            if (override == null) next.remove(flatComponent) else next[flatComponent] = override
            r.copy(overrides = next)
        }
    }

    fun toggleSeriesGroup(groupId: String) {
        updateActiveRecipe { r ->
            val next = LinkedHashSet(r.enabledSeries)
            if (!next.add(groupId)) next.remove(groupId)
            r.copy(enabledSeries = next)
        }
    }

    fun updateTone(tone: StudioToneConfig) {
        updateActiveRecipe { it.copy(tone = tone) }
    }

    fun updateBackdrop(backdrop: StudioBackdropConfig) {
        updateActiveRecipe { it.copy(backdrop = backdrop) }
    }

    fun importLocalIconForTarget(uri: Uri) {
        val target = pendingLocalIconTarget ?: return
        pendingLocalIconTarget = null
        scope.launch {
            studioRepo.importLocalIconFromUri(uri)
                .onSuccess { fileName ->
                    setAppOverride(target.flatComponent, IconOverride.LocalImage(fileName))
                    toast("已为「${target.label}」设置自定义图片")
                }
                .onFailure { e ->
                    toast("导入图片失败：${e.message ?: "请检查文件"}")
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
                withContext(Dispatchers.Main) { toast("方案「${activeRecipe.name}」已导出") }
            }.onFailure { e ->
                withContext(Dispatchers.Main) { toast("导出方案失败：${e.message}") }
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
                withContext(Dispatchers.Main) { toast("导入方案失败：${e.message ?: "格式无效"}") }
            }
        }
    }

    private fun refreshPendingDelta() {
        val cat = catalogData ?: return
        val map = mappingBundle ?: return
        pendingRefreshAppsCount = customPacker.countPendingRefreshApps(installedApps, activeRecipe, cat, map)
    }

    // --- Packing & Exports ---

    fun cancelPacking() {
        packingCancelFlag.set(true)
    }

    fun buildAndInstallCustomApk(saveCopyUri: Uri? = null) {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步云端目录后再打包")
            return
        }
        if (packingBusy) return
        packingBusy = true
        packingPhase = "正在准备打包…"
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
            lastCustomBuildMeta = customPacker.loadSnapshot()
            pendingRefreshAppsCount = 0

            if (saveCopyUri != null) {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(saveCopyUri, "wt")?.use { out ->
                        built.outputFile.inputStream().use { it.copyTo(out) }
                    }
                }
                toast("已导出自选 APK：${built.message}")
                return@launch
            }

            when (val outcome = installManager.installCustomApk(built.outputFile)) {
                is InstallOutcome.SystemPromptLaunched -> toast("${built.message}，请确认安装")
                is InstallOutcome.NeedsUnknownSourcePermission -> {
                    needsUnknownSourcePrompt = true
                    toast(outcome.message)
                }
                is InstallOutcome.Failed -> toast("安装自选包失败：${outcome.message}")
            }
        }
    }

    fun synthesizeOnlineVivoItz(sendToAssistant: Boolean, destUri: Uri? = null) {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步云端目录")
            return
        }
        if (packingBusy) return
        packingBusy = true
        packingPhase = "正在在线合成 vivo .itz…"
        packingPercent = 0
        packingCancelFlag = AtomicBoolean(false)
        scope.launch {
            val dir = FeedbackFileProvider.directory(appContext)
            val outFile = File(dir, "online_mix_${activeRecipe.primaryStyleId}_${System.currentTimeMillis()}.itz")
            val res = OnlineVivoItzExporter.exportItz(
                context = appContext,
                outputFile = outFile,
                recipe = activeRecipe,
                installedApps = installedApps,
                catalog = cat,
                mapping = map,
                assetStore = assetStore,
                studioRepo = studioRepo,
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
                toast("合成 .itz 失败：${e.message ?: "请重试"}")
                return@launch
            }
            if (destUri != null) {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                        built.outputFile.inputStream().use { it.copyTo(out) }
                    }
                }
                built.outputFile.delete()
                toast("已导出精简 .itz（${built.iconCount} 枚图标）")
            } else if (sendToAssistant) {
                sendItzToThemeAssistant(built.outputFile, built.iconCount)
            }
        }
    }

    private fun sendItzToThemeAssistant(itzFile: File, iconCount: Int) {
        val uri = FeedbackFileProvider.contentUri(appContext, itzFile)
        val intent = Intent("com.alice.toast.assistant.ACTION_IMPORT_THEME").apply {
            setPackage("com.alice.toast.assistant")
            setDataAndType(uri, "application/octet-stream")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            appContext.startActivity(intent)
            toast("已合成 $iconCount 枚图标并发送到吐司主题助手")
        }.onFailure {
            toast("未检测到「吐司主题助手」，可先导出 .itz 或前往官网下载助手")
        }
    }

    fun exportPngZipToUri(destUri: Uri) {
        val cat = catalogData
        val map = mappingBundle
        if (cat == null || map == null) {
            toast("请先同步云端目录")
            return
        }
        if (packingBusy) return
        packingBusy = true
        packingPhase = "正在导出透明 PNG 包…"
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
            res.onSuccess { count -> toast("已导出 $count 枚透明 PNG") }
                .onFailure { e -> toast("导出失败：${e.message ?: "请重试"}") }
        }
    }

    fun exportSingleIconToUri(destUri: Uri) {
        val target = pendingSingleExportIcon ?: return
        pendingSingleExportIcon = null
        scope.launch {
            PngBundleExporter.exportSingleIcon(appContext, destUri, target.first, target.second, target.third, assetStore)
                .onSuccess { toast("已保存高清透明 PNG") }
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
            toast("请先勾选需要反馈的应用")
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
                    toast("未找到邮箱应用，已将 ${result.entryCount} 个应用加入等待适配清单")
                }
            }.onFailure { e ->
                toast("打包反馈失败：${e.message ?: "请重试"}")
            }
        }
    }

    fun removeWaitlistItem(packageName: String) {
        waitlist = feedbackManager.removeFromWaitlist(packageName)
    }

    fun clearIconCache() {
        scope.launch(Dispatchers.IO) {
            val freed = assetStore.clearDiskCache()
            withContext(Dispatchers.Main) {
                iconCacheBytes = 0L
                toast("已清理图标缓存 ${formatBytes(freed)}")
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
