package com.alice.toast.assistant.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alice.toast.assistant.BuildConfig
import com.alice.toast.assistant.itz.CloneBadgeMode
import com.alice.toast.assistant.itz.ItzMergeOptions
import com.alice.toast.assistant.itz.ItzMerger
import com.alice.toast.assistant.itz.ItzModule
import com.alice.toast.assistant.itz.ToastApkCapabilities
import com.alice.toast.assistant.itz.ToastApkSynthesizer
import com.alice.toast.assistant.privilege.ChannelKind
import com.alice.toast.assistant.privilege.PrivilegeManager
import com.alice.toast.assistant.privilege.WirelessPairingNotifier
import com.alice.toast.assistant.vendor.ColorOsHelper
import com.alice.toast.assistant.vendor.DetectedDeviceVendor
import com.alice.toast.assistant.vendor.DeviceVendorDetector
import com.alice.toast.assistant.vendor.HwHonorDeployer
import com.alice.toast.assistant.vendor.SafDirectoryStore
import com.alice.toast.assistant.vendor.VendorAdapter
import com.alice.toast.assistant.vendor.VendorAuthRequirement
import com.alice.toast.assistant.vendor.VendorFeatureFlags
import com.alice.toast.assistant.vendor.VendorId
import com.alice.toast.assistant.vendor.VendorRegistry
import iconkit.ThemeArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import com.alice.toast.assistant.vivo.BackupRecord
import com.alice.toast.assistant.vivo.FreeThemePreset
import com.alice.toast.assistant.vivo.InstalledToastPack
import com.alice.toast.assistant.vivo.LibraryThemeItem
import com.alice.toast.assistant.vivo.VivoDiagnosticReport
import com.alice.toast.assistant.vivo.VivoDiagnostics
import com.alice.toast.assistant.vivo.VivoInstaller
import com.alice.toast.assistant.vivo.VivoPaths
import com.alice.toast.assistant.vivo.VivoThemeRepository
import com.alice.toast.assistant.vivo.copyStreamWithLimitAndSha256
import com.alice.toast.assistant.vivo.parsePmListPackages
import com.orange.ui.OrangeSnackbarDuration
import com.orange.ui.OrangeSnackbarHostState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class AssistantState(
    private val context: Context,
    private val scope: CoroutineScope,
    val privilegeManager: PrivilegeManager,
    val snackbarHostState: OrangeSnackbarHostState,
) {
    val repository = VivoThemeRepository(context)
    val installer = VivoInstaller(context, privilegeManager, repository)
    val safStore = SafDirectoryStore(context)
    private val uiPrefs = context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
    val detectedVendor: DetectedDeviceVendor = DeviceVendorDetector.detectCurrentDevice()
    var selectedVendorId by mutableStateOf(
        if (VendorFeatureFlags.MULTI_OEM_ENABLED) detectedVendor.vendorId else VendorId.VIVO,
    )
        private set
    val activeVendor: VendorAdapter
        get() = if (!VendorFeatureFlags.MULTI_OEM_ENABLED) {
            VendorRegistry.adapterForId(VendorId.VIVO)
        } else if (selectedVendorId == detectedVendor.vendorId) {
            VendorRegistry.adapterFor(detectedVendor)
        } else {
            VendorRegistry.adapterForId(selectedVendorId)
        }

    var privilegeState by mutableStateOf(privilegeManager.state.value)
    var forceShowAuthGate by mutableStateOf(false)
    var showConnectionSheet by mutableStateOf(false)
    var showFreeThemesSheet by mutableStateOf(false)
    var showVendorSheet by mutableStateOf(false)
    var safTreeReadyByVendor by mutableStateOf<Map<VendorId, Boolean>>(emptyMap())
    var hasDirectStorageAccess by mutableStateOf(HwHonorDeployer.hasDirectStorageAccess(context))
    var adwCompatiblePacks by mutableStateOf<Set<String>>(emptySet())
    var lastVendorExportMessage by mutableStateOf("")
    private var wasReady = privilegeState.isReady
    private var refreshAllJob: Job? = null
    private var diagJob: Job? = null

    val showAuthGate: Boolean
        get() = if (!VendorFeatureFlags.MULTI_OEM_ENABLED) {
            !privilegeState.isReady
        } else {
            forceShowAuthGate ||
                (selectedVendorId == VendorId.VIVO &&
                    activeVendor.authRequirement == VendorAuthRequirement.REQUIRED_FOR_INSTALL &&
                    !privilegeState.isReady)
        }

    var libraryThemes by mutableStateOf<List<LibraryThemeItem>>(emptyList())
    var selectedThemeId by mutableStateOf<String?>(null)
    var showDetailOnCompact by mutableStateOf(false)

    var selectedModules by mutableStateOf<Set<ItzModule>>(ItzModule.entries.toSet() - ItzModule.STATUS_BAR)
    var includeDynamicIcons by mutableStateOf(false)
    var preserveDarkIcons by mutableStateOf(true)
    var customCloneBadgePreviewFile by mutableStateOf<File?>(repository.customCloneBadgePreviewFile())
        private set
    var cloneBadgeMode by mutableStateOf(loadInitialCloneBadgeMode())
        private set
    var vivoOsTarget by mutableStateOf(
        ToastApkSynthesizer.normalizeVivoOsTarget(uiPrefs.getString(KEY_VIVO_OS_TARGET, null)),
    )
        private set
    var colorOsTarget by mutableStateOf(
        ToastApkSynthesizer.normalizeColorOsTarget(uiPrefs.getString(KEY_COLOR_OS_TARGET, null)),
    )
        private set
    var miuiOsTarget by mutableStateOf(
        ToastApkSynthesizer.normalizeMiuiOsTarget(uiPrefs.getString(KEY_MIUI_OS_TARGET, null)),
    )
        private set
    val detectedColorOsVersion: String = ColorOsHelper.readColorOsEditorVersion()
    val detectedVivoOsChipLabel: String
        get() = "自动（${if (ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(diagnostics.osProfile)) "4–6" else "7+"}）"
    val detectedColorOsChipLabel: String
        get() = "自动（${detectedColorOsVersion.removeSuffix("000").ifBlank { detectedColorOsVersion }}）"

    var targetFileName by mutableStateOf(VivoPaths.DEFAULT_TARGET_NAME)

    var backups by mutableStateOf<List<BackupRecord>>(emptyList())
    var installedPacks by mutableStateOf<List<InstalledToastPack>>(emptyList())
    var diagnostics by mutableStateOf(VivoDiagnosticReport())

    var busy by mutableStateOf(false)
    var busyMessage by mutableStateOf("")
    var pairingPortInput by mutableStateOf("")
    var pairingCodeInput by mutableStateOf("")
    var manualConnectPortInput by mutableStateOf("")
    var isDiscoveringPairingPort by mutableStateOf(false)
    private var lastAutoFilledPairingPort: String? = null
    private var pairingDiscoveryTimeoutJob: Job? = null
    private var userEditedApplyOptions = false

    val selectedTheme: LibraryThemeItem?
        get() = libraryThemes.firstOrNull { it.id == selectedThemeId }

    val backupForSelectedTarget: BackupRecord?
        get() {
            val sanitized = VivoPaths.sanitizeItzFileName(targetFileName)
            val resolvedDir = diagnostics.dwdEntries.firstOrNull { it.fileName == sanitized }?.remoteDir
                ?: diagnostics.activeDwdDir
            val remotePath = "${resolvedDir.trimEnd('/')}/$sanitized"
            return backupForRemotePath(remotePath)
        }

    val hasBackupForSelectedTarget: Boolean
        get() = backupForSelectedTarget != null

    fun backupForRemotePath(remotePath: String): BackupRecord? =
        backups.firstOrNull { it.remotePath == remotePath && it.existedBefore && !it.backupFileName.isNullOrBlank() }

    fun hasBackupForRemotePath(remotePath: String): Boolean =
        backupForRemotePath(remotePath) != null

    fun defaultModulesFor(item: LibraryThemeItem): Set<ItzModule> {
        val source = item.report.modules.ifEmpty { setOf(ItzModule.ICONS) }
        val withoutStatusBar = source - ItzModule.STATUS_BAR
        return withoutStatusBar.ifEmpty { source }
    }

    fun hasCustomApplyOptions(item: LibraryThemeItem): Boolean {
        val source = item.report.modules.ifEmpty { setOf(ItzModule.ICONS) }
        val defaultModules = defaultModulesFor(item)
        val activeSelected = source intersect selectedModules
        val defaultDynamic = item.report.hasDynamicIcons && diagnostics.osProfile.dynamicIconsDefault
        return activeSelected != defaultModules ||
            (item.report.hasDynamicIcons && includeDynamicIcons != defaultDynamic) ||
            (item.report.hasDarkIcons && !preserveDarkIcons) ||
            cloneBadgeMode != CloneBadgeMode.OFFICIAL
    }

    private fun loadInitialCloneBadgeMode(): CloneBadgeMode {
        val saved = uiPrefs.getString(KEY_CLONE_BADGE_MODE, null)
        val mode = CloneBadgeMode.entries.firstOrNull { it.name == saved } ?: CloneBadgeMode.OFFICIAL
        return if (mode == CloneBadgeMode.CUSTOM && customCloneBadgePreviewFile == null) {
            CloneBadgeMode.OFFICIAL
        } else {
            mode
        }
    }

    init {
        privilegeManager.state
            .onEach { next ->
                val becameReady = !wasReady && next.isReady
                wasReady = next.isReady
                privilegeState = next
                val discovered = next.wirelessAdb.discoveredPairingPort
                if (discovered != null) {
                    val discoveredText = discovered.toString()
                    if (pairingPortInput.isBlank() || pairingPortInput == lastAutoFilledPairingPort) {
                        pairingPortInput = discoveredText
                        lastAutoFilledPairingPort = discoveredText
                    }
                    if (isDiscoveringPairingPort && !next.isReady) {
                        WirelessPairingNotifier.showPairingInputNotification(context, discovered)
                    }
                }
                if (becameReady) {
                    forceShowAuthGate = false
                    if (isDiscoveringPairingPort) {
                        stopPairingDiscoveryInternal()
                    }
                    refreshAll()
                }
            }
            .launchIn(scope)

        refreshAll()
        scope.launch {
            privilegeManager.root.trySilentRestore()
        }
        scope.launch(Dispatchers.IO) {
            runCatching { repository.cleanupStaleTempFiles() }
        }
    }

    fun refreshAll() {
        diagJob?.cancel()
        refreshAllJob?.cancel()
        refreshAllJob = scope.launch {
            privilegeManager.refresh()
            libraryThemes = repository.listLibraryThemes()
            if (selectedThemeId == null && libraryThemes.isNotEmpty()) {
                selectTheme(libraryThemes.first(), openDetail = false)
            } else if (selectedThemeId != null && libraryThemes.none { it.id == selectedThemeId }) {
                val fallback = libraryThemes.firstOrNull()
                if (fallback != null) {
                    selectTheme(fallback, openDetail = false)
                } else {
                    selectedThemeId = null
                    showDetailOnCompact = false
                }
            }

            backups = repository.listBackups()
            repository.consumeBackupsWarning()?.let { showMessage(it, isLong = true) }
            installedPacks = repository.scanInstalledToastPacks(privilegeManager)
            if (VendorFeatureFlags.MULTI_OEM_ENABLED) {
                adwCompatiblePacks = ColorOsHelper.detectAdwCompatiblePackages(
                    context,
                    installedPacks.map { it.packageName },
                )
                refreshSafStatus()
            }
            diagnostics = VivoDiagnostics.run(context, privilegeManager)
            if (diagnostics.isExportOnlyMode) {
                showFreeThemesSheet = false
            }
            syncTargetFromDiagnostics()
            syncDynamicIconsDefaultFromDiagnostics()
        }
    }

    fun refreshDiagnostics(force: Boolean = false) {
        refreshDirectStorageAccess()
        if (!force && refreshAllJob?.isActive == true) return
        diagJob?.cancel()
        diagJob = scope.launch {
            privilegeManager.refresh()
            diagnostics = VivoDiagnostics.run(context, privilegeManager)
            if (diagnostics.isExportOnlyMode) {
                showFreeThemesSheet = false
            }
            syncTargetFromDiagnostics()
            syncDynamicIconsDefaultFromDiagnostics()
        }
    }

    private fun syncDynamicIconsDefaultFromDiagnostics() {
        if (userEditedApplyOptions) return
        val item = selectedTheme ?: return
        includeDynamicIcons = item.report.hasDynamicIcons && diagnostics.osProfile.dynamicIconsDefault
    }

    private fun syncTargetFromDiagnostics() {
        val entries = diagnostics.dwdEntries
        if (entries.isEmpty()) return
        val sanitizedCurrent = VivoPaths.sanitizeItzFileName(targetFileName)
        if (entries.none { it.fileName == sanitizedCurrent }) {
            val firstItz = entries.firstOrNull { it.fileName.lowercase().endsWith(".itz") }
            if (firstItz != null) {
                targetFileName = firstItz.fileName
            }
        }
    }

    fun selectTheme(item: LibraryThemeItem, openDetail: Boolean = true) {
        if (selectedThemeId != item.id) {
            selectedThemeId = item.id
            userEditedApplyOptions = false
            selectedModules = defaultModulesFor(item)
            includeDynamicIcons = item.report.hasDynamicIcons && diagnostics.osProfile.dynamicIconsDefault
            preserveDarkIcons = true
        }
        if (openDetail) {
            showDetailOnCompact = true
        }
    }

    fun resetApplyOptionsForSelected() {
        val item = selectedTheme ?: return
        userEditedApplyOptions = false
        selectedModules = defaultModulesFor(item)
        includeDynamicIcons = item.report.hasDynamicIcons && diagnostics.osProfile.dynamicIconsDefault
        preserveDarkIcons = true
        cloneBadgeMode = CloneBadgeMode.OFFICIAL
        uiPrefs.edit().putString(KEY_CLONE_BADGE_MODE, CloneBadgeMode.OFFICIAL.name).apply()
    }

    fun toggleModule(module: ItzModule) {
        userEditedApplyOptions = true
        selectedModules = if (module in selectedModules) {
            selectedModules - module
        } else {
            when (module) {
                ItzModule.STATUS_BAR -> (selectedModules - ItzModule.SYSTEM_UI) + ItzModule.STATUS_BAR
                ItzModule.SYSTEM_UI -> (selectedModules - ItzModule.STATUS_BAR) + ItzModule.SYSTEM_UI
                else -> selectedModules + module
            }
        }
    }

    fun toggleDynamicIcons() {
        userEditedApplyOptions = true
        includeDynamicIcons = !includeDynamicIcons
    }

    fun togglePreserveDarkIcons() {
        userEditedApplyOptions = true
        preserveDarkIcons = !preserveDarkIcons
    }

    fun selectCloneBadgeMode(mode: CloneBadgeMode) {
        userEditedApplyOptions = true
        cloneBadgeMode = mode
        uiPrefs.edit().putString(KEY_CLONE_BADGE_MODE, mode.name).apply()
    }

    fun selectVivoOsTarget(target: String) {
        val normalized = ToastApkSynthesizer.normalizeVivoOsTarget(target)
        vivoOsTarget = normalized
        uiPrefs.edit().putString(KEY_VIVO_OS_TARGET, normalized).apply()
    }

    fun selectColorOsTarget(target: String) {
        val normalized = ToastApkSynthesizer.normalizeColorOsTarget(target)
        colorOsTarget = normalized
        uiPrefs.edit().putString(KEY_COLOR_OS_TARGET, normalized).apply()
    }

    fun selectMiuiOsTarget(target: String) {
        val normalized = ToastApkSynthesizer.normalizeMiuiOsTarget(target)
        miuiOsTarget = normalized
        uiPrefs.edit().putString(KEY_MIUI_OS_TARGET, normalized).apply()
    }

    fun importCustomCloneBadge(uri: Uri) {
        scope.launch {
            runBusy("正在处理自定义分身角标…") {
                repository.saveCustomCloneBadge(uri)
                    .onSuccess { preview ->
                        customCloneBadgePreviewFile = preview
                        userEditedApplyOptions = true
                        cloneBadgeMode = CloneBadgeMode.CUSTOM
                        uiPrefs.edit().putString(KEY_CLONE_BADGE_MODE, CloneBadgeMode.CUSTOM.name).apply()
                        showMessage("已保存自定义分身角标")
                    }
                    .onFailure { err ->
                        showMessage(err.message ?: "保存自定义分身角标失败", isLong = true)
                    }
            }
        }
    }

    fun clearCustomCloneBadge() {
        repository.clearCustomCloneBadge()
        customCloneBadgePreviewFile = null
        if (cloneBadgeMode == CloneBadgeMode.CUSTOM) {
            cloneBadgeMode = CloneBadgeMode.OFFICIAL
            uiPrefs.edit().putString(KEY_CLONE_BADGE_MODE, CloneBadgeMode.OFFICIAL.name).apply()
        }
        showMessage("已清除自定义分身角标")
    }

    fun importThemeUri(uri: Uri, switchToThemeTab: Boolean = true) {
        scope.launch {
            runBusy("正在导入主题包…") {
                val result = repository.importThemeFromUri(uri)
                result.onSuccess { outcome ->
                    libraryThemes = repository.listLibraryThemes()
                    selectTheme(outcome.item, openDetail = switchToThemeTab)
                    val msg = if (outcome.alreadyExisted) {
                        "「${outcome.item.report.displayTitle}」已在主题库中"
                    } else {
                        "已导入「${outcome.item.report.displayTitle}」"
                    }
                    showMessage(msg)
                }.onFailure { err ->
                    showMessage(err.message ?: "导入失败", isLong = true)
                }
            }
        }
    }

    fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val action = intent.action ?: return
        val uri: Uri = when (action) {
            Intent.ACTION_VIEW, "com.alice.toast.assistant.ACTION_IMPORT_THEME" ->
                intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                } ?: intent.data
            }
            else -> null
        } ?: return

        val type = intent.type.orEmpty().lowercase()
        val path = uri.toString().lowercase()
        when {
            type == "application/vnd.android.package-archive" || path.endsWith(".apk") ->
                showMessage(
                    if (VendorFeatureFlags.MULTI_OEM_ENABLED) {
                        "仅支持导入主题包文件（.itz / .hwt / .hnt / .theme）"
                    } else {
                        "仅支持导入 .itz 主题包文件"
                    },
                )
            path.endsWith(".hwt") -> {
                if (VendorFeatureFlags.MULTI_OEM_ENABLED) {
                    switchVendor(VendorId.HUAWEI)
                    exportLocalVendorArchiveToHwHonor(uri, VendorId.HUAWEI, useHonorSandbox = false)
                } else {
                    showMessage("当前版本仅支持导入 vivo .itz 主题包")
                }
            }
            path.endsWith(".hnt") -> {
                if (VendorFeatureFlags.MULTI_OEM_ENABLED) {
                    switchVendor(VendorId.HONOR)
                    exportLocalVendorArchiveToHwHonor(uri, VendorId.HONOR, useHonorSandbox = false)
                } else {
                    showMessage("当前版本仅支持导入 vivo .itz 主题包")
                }
            }
            path.endsWith(".theme") -> {
                if (VendorFeatureFlags.MULTI_OEM_ENABLED) {
                    switchVendor(VendorId.OPPO)
                    showMessage("已切换至 ColorOS 模式；建议使用原生吐司图标包获得永久零试用效果", isLong = true)
                } else {
                    showMessage("当前版本仅支持导入 vivo .itz 主题包")
                }
            }
            else -> importThemeUri(uri, switchToThemeTab = true)
        }
    }

    fun refreshDirectStorageAccess() {
        hasDirectStorageAccess = HwHonorDeployer.hasDirectStorageAccess(context)
    }

    fun openDirectStorageSettings() {
        if (!HwHonorDeployer.openManageAllFilesSettings(context)) {
            showMessage("无法打开系统权限设置，请手动开启文件访问权限", isLong = true)
        }
    }

    private fun refreshSafStatus() {
        refreshDirectStorageAccess()
        safTreeReadyByVendor = mapOf(
            VendorId.HUAWEI to (safStore.getPersistedTreeUri(VendorId.HUAWEI) != null),
            VendorId.HONOR to (safStore.getPersistedTreeUri(VendorId.HONOR) != null),
        )
    }

    fun switchVendor(vendorId: VendorId) {
        if (!VendorFeatureFlags.MULTI_OEM_ENABLED) {
            selectedVendorId = VendorId.VIVO
            showVendorSheet = false
            return
        }
        selectedVendorId = vendorId
        showVendorSheet = false
        if (vendorId != VendorId.VIVO) {
            forceShowAuthGate = false
        }
        refreshSafStatus()
    }

    fun onSafTreePicked(vendorId: VendorId, uri: Uri) {
        safStore.saveTreeUri(vendorId, uri)
        refreshSafStatus()
        val dir = HwHonorDeployer.relativeDirFor(vendorId)
        val ok = safTreeReadyByVendor[vendorId] == true
        showMessage(if (ok) "已授权 $dir/，后续可一键写入" else "未获得写入权限，请重新选择 $dir/ 目录", isLong = !ok)
    }

    fun clearSafTree(vendorId: VendorId) {
        safStore.clearTreeUri(vendorId)
        refreshSafStatus()
        showMessage("已清除 ${HwHonorDeployer.relativeDirFor(vendorId)}/ 目录授权")
    }

    fun openHwHonorThemeManager(vendorId: VendorId) {
        if (!HwHonorDeployer.openThemeManager(context, vendorId)) {
            val label = if (vendorId == VendorId.HONOR) "荣耀主题" else "华为主题"
            showMessage("未检测到${label}应用")
        }
    }

    fun openColorOsIconSettings() {
        val result = ColorOsHelper.openIconCustomizationSettings(context)
        lastVendorExportMessage = result.guideMessage
        showMessage(result.guideMessage, isLong = true)
    }

    fun exportLocalVendorArchiveToHwHonor(
        uri: Uri,
        vendorId: VendorId,
        useHonorSandbox: Boolean,
    ) {
        scope.launch {
            val ext = HwHonorDeployer.extensionFor(vendorId)
            runBusy("正在校验并写入 .$ext 主题…") {
                val rawName = resolveDisplayName(uri) ?: "toast_theme.$ext"
                val tmp = File(context.cacheDir, "vendor_${System.currentTimeMillis()}.$ext")
                try {
                    val copied = withContext(Dispatchers.IO) {
                        val input = context.contentResolver.openInputStream(uri) ?: return@withContext false
                        input.use { src ->
                            copyStreamWithLimitAndSha256(
                                src = src,
                                dest = tmp,
                                maxBytes = VivoThemeRepository.MAX_IMPORT_BYTES,
                                subject = "主题包",
                            )
                        }
                        true
                    }
                    if (!copied) {
                        showMessage("无法读取所选主题文件，请重试", isLong = true)
                        return@runBusy
                    }
                    val res = if (vendorId == VendorId.HONOR && useHonorSandbox) {
                        HwHonorDeployer.deployHonorViaPrivilege(tmp, rawName, privilegeManager)
                    } else {
                        HwHonorDeployer.deployPublicDirectory(context, vendorId, tmp, rawName, safStore, privilegeManager)
                    }
                    lastVendorExportMessage = res.message
                    showMessage(res.message, isLong = true)
                } catch (t: Throwable) {
                    showMessage("写入失败：${t.message ?: t.javaClass.simpleName}", isLong = true)
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    fun synthesizeAndDeployHwHonor(
        pack: InstalledToastPack,
        vendorId: VendorId,
        useHonorSandbox: Boolean,
    ) {
        val format = if (vendorId == VendorId.HONOR) ThemeArchive.Format.HNT else ThemeArchive.Format.HWT
        scope.launch {
            runBusy("正在从「${pack.label}」合成 .${format.suffix}…") {
                val tmp = File(context.cacheDir, "synth_${System.currentTimeMillis()}.${format.suffix}")
                try {
                    val synth = ToastApkSynthesizer.synthesizeTheme(
                        context = context,
                        pack = pack,
                        format = format,
                        outputFile = tmp,
                        deviceOnly = true,
                        includeDynamicIcons = resolveApkIncludeDynamicIcons(pack),
                        onProgress = { busyMessage = it },
                    )
                    if (!synth.ok) {
                        showMessage(synth.message, isLong = true)
                        return@runBusy
                    }
                    val rawName = "${pack.packageName.removePrefix("com.alice.")}.${format.suffix}"
                    val res = if (vendorId == VendorId.HONOR && useHonorSandbox) {
                        HwHonorDeployer.deployHonorViaPrivilege(tmp, rawName, privilegeManager)
                    } else {
                        HwHonorDeployer.deployPublicDirectory(context, vendorId, tmp, rawName, safStore, privilegeManager)
                    }
                    lastVendorExportMessage = res.message
                    showMessage(res.message, isLong = true)
                } catch (t: Throwable) {
                    showMessage("合成写入失败：${t.message ?: t.javaClass.simpleName}", isLong = true)
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    fun synthesizeColorThemeToUri(pack: InstalledToastPack, destUri: Uri) {
        scope.launch {
            runBusy("正在合成 ColorOS .theme…") {
                val tmp = File(context.cacheDir, "synth_color_${System.currentTimeMillis()}.theme")
                try {
                    val editorVersion = ToastApkSynthesizer.resolveColorOsEditorTarget(
                        target = colorOsTarget,
                        detectedVersion = detectedColorOsVersion,
                    )
                    val synth = ToastApkSynthesizer.synthesizeTheme(
                        context = context,
                        pack = pack,
                        format = ThemeArchive.Format.COLOR,
                        outputFile = tmp,
                        deviceOnly = true,
                        includeDynamicIcons = resolveApkIncludeDynamicIcons(pack),
                        colorEditorVersion = editorVersion,
                        onProgress = { busyMessage = it },
                    )
                    if (!synth.ok) {
                        showMessage(synth.message, isLong = true)
                        return@runBusy
                    }
                    withContext(Dispatchers.IO) {
                        val out = context.contentResolver.openOutputStream(destUri, "wt")
                            ?: throw IllegalStateException("无法打开导出位置，请重新选择")
                        out.use { dst ->
                            tmp.inputStream().use { src -> src.copyTo(dst) }
                            dst.flush()
                        }
                    }
                    val msg = "已导出 .theme（${synth.writtenIcons} 枚图标，EditorVersion $editorVersion）。提示：ColorOS 12–17 建议优先直接应用原生吐司图标包（零试用）；主题商店 17.27+ 已收紧本地 .theme 导入权限"
                    lastVendorExportMessage = msg
                    showMessage(msg, isLong = true)
                } catch (t: Throwable) {
                    showMessage("导出失败：${t.message ?: t.javaClass.simpleName}", isLong = true)
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return c.getString(idx)
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    fun suggestedExportFileName(): String {
        val item = selectedTheme
        val rawStem = item?.report?.displayTitle?.takeIf { it.isNotBlank() }
            ?: item?.report?.fileName?.removeSuffix(".itz")?.removeSuffix(".ITZ")
            ?: "theme"
        val cleanStem = rawStem.removeSuffix(".itz").removeSuffix(".ITZ").trim().ifBlank { "theme" }
        return VivoPaths.sanitizeItzFileName("${cleanStem}_已整理.itz")
    }

    fun exportSelectedThemeToUri(destUri: Uri) {
        val item = selectedTheme ?: run {
            showMessage("请先选择一套 .itz 主题")
            return
        }
        val sourceModules = item.report.modules.ifEmpty { setOf(ItzModule.ICONS) }
        val selectedBadgeMode = cloneBadgeMode
        val baseOptions = ItzMergeOptions(
            selectedModules = selectedModules,
            includeDynamicIcons = includeDynamicIcons,
            preserveDarkIcons = preserveDarkIcons,
            cloneBadgeMode = selectedBadgeMode,
        )
        if (baseOptions.effectiveModules(sourceModules).isEmpty()) {
            showMessage("请至少选择一项要导出的内容")
            return
        }
        scope.launch {
            runBusy("正在整理并导出 .itz…") {
                val tempOut = File(context.cacheDir, "merged_export_${java.util.UUID.randomUUID().toString().replace("-", "")}.itz")
                try {
                    val customOverlays = if (baseOptions.applyIcons && selectedBadgeMode == CloneBadgeMode.CUSTOM) {
                        withContext(Dispatchers.IO) { repository.loadCustomCloneBadgeOverlays() }
                    } else {
                        emptyMap()
                    }
                    if (baseOptions.applyIcons && selectedBadgeMode == CloneBadgeMode.CUSTOM && customOverlays.isEmpty()) {
                        customCloneBadgePreviewFile = null
                        cloneBadgeMode = CloneBadgeMode.OFFICIAL
                        uiPrefs.edit().putString(KEY_CLONE_BADGE_MODE, CloneBadgeMode.OFFICIAL.name).apply()
                        showMessage("请先选择自定义分身角标图片", isLong = true)
                        return@runBusy
                    }
                    val installedPackages = if (baseOptions.applyIcons && privilegeState.isReady) {
                        resolveInstalledPackagesForExport()
                    } else {
                        null
                    }
                    val effectiveOptions = baseOptions.copy(
                        installedPackages = installedPackages,
                        customCloneBadgeOverlays = customOverlays,
                    )
                    val (mr, outputBytes) = withContext(Dispatchers.IO) {
                        val report = ItzMerger.exportStandaloneItz(
                            sourceItz = item.file,
                            outputFile = tempOut,
                            options = effectiveOptions,
                        )
                        val complianceError = ItzMerger.verifyBBKThemeCompliance(tempOut, baseTemplate = null)
                        if (complianceError != null) {
                            throw IllegalStateException("导出合规校验未通过：$complianceError")
                        }
                        val writtenSize = tempOut.length()
                        val out = context.contentResolver.openOutputStream(destUri, "wt")
                            ?: throw IllegalStateException("无法打开导出位置，请重新选择")
                        out.use { dst ->
                            tempOut.inputStream().use { src -> src.copyTo(dst) }
                            dst.flush()
                        }
                        report to writtenSize
                    }
                    showMessage(
                        buildString {
                            append("已导出 .itz（${VivoPaths.formatBytes(outputBytes)}）")
                            val totalIcons = mr.includedIconCount + mr.skippedIconCount
                            if (mr.skippedIconCount > 0 && totalIcons > 0) {
                                append(" · 本机图标 ${mr.includedIconCount}/$totalIcons 枚")
                            } else if (mr.includedIconCount > 0) {
                                append(" · 图标 ${mr.includedIconCount} 枚")
                            }
                            if (mr.appliedModules.isNotEmpty()) {
                                append(" · ${mr.appliedModules.joinToString("/") { it.label }}")
                            }
                            if (baseOptions.applyIcons && selectedBadgeMode != CloneBadgeMode.FOLLOW_THEME) {
                                append(" · 分身角标：${selectedBadgeMode.label}")
                            }
                            if (baseOptions.applyIcons && installedPackages == null) {
                                append(" · 已保留全量图标")
                            }
                            if (diagnostics.isExportOnlyMode) {
                                append("。请自行用第三方导入工具或降级方式导入")
                            }
                        },
                        isLong = true,
                    )
                } catch (t: Throwable) {
                    showMessage("导出失败：${t.message ?: t.javaClass.simpleName}", isLong = true)
                } finally {
                    tempOut.delete()
                }
            }
        }
    }

    private suspend fun resolveInstalledPackagesForExport(): Set<String>? = withContext(Dispatchers.IO) {
        val executor = privilegeManager.activeExecutor() ?: return@withContext null
        val pmResult = runCatching { executor.exec("pm list packages") }.getOrNull() ?: return@withContext null
        if (!pmResult.ok) return@withContext null
        val parsed = parsePmListPackages(pmResult.stdout)
        if (parsed.size < 10) return@withContext null
        val merged = LinkedHashSet<String>(parsed)
        runCatching {
            context.packageManager.getInstalledPackages(0).forEach { info ->
                val name = info.packageName?.trim().orEmpty()
                if (name.isNotEmpty()) merged += name.lowercase()
            }
        }
        merged
    }

    fun deleteTheme(item: LibraryThemeItem) {
        if (busy) {
            showMessage("当前正在处理中，请稍后再移除")
            return
        }
        repository.deleteTheme(item)
        if (selectedThemeId == item.id) {
            selectedThemeId = null
            showDetailOnCompact = false
        }
        refreshAll()
        showMessage("已移除「${item.report.displayTitle}」")
    }

    fun deploySelectedTheme(openIThemeAfter: Boolean) {
        val item = selectedTheme ?: run {
            showMessage("请先选择一套 .itz 主题")
            return
        }
        if (!privilegeState.isReady) {
            showMessage("请先连接 Shizuku、Root 或无线调试", isLong = true)
            return
        }
        if (!diagnostics.canReplacePlaceholder) {
            showMessage(
                if (diagnostics.isExportOnlyMode) {
                    "当前为免 Root 仅导出模式，请使用「导出精简 .itz」或切换至 Root 通道"
                } else {
                    "当前通道无法写入占位目录，请先刷新检测或检查通道"
                },
                isLong = true,
            )
            return
        }

        val selectedBadgeMode = cloneBadgeMode
        val mergeOptions = ItzMergeOptions(
            selectedModules = selectedModules,
            includeDynamicIcons = includeDynamicIcons,
            preserveDarkIcons = preserveDarkIcons,
            cloneBadgeMode = selectedBadgeMode,
        )
        val sourceModules = item.report.modules.ifEmpty { setOf(ItzModule.ICONS) }
        if (mergeOptions.effectiveModules(sourceModules).isEmpty()) {
            showMessage("请至少选择一项要应用的内容")
            return
        }

        val sanitized = VivoPaths.sanitizeItzFileName(targetFileName)
        val rawResolvedDir = diagnostics.dwdEntries.firstOrNull { it.fileName == sanitized }?.remoteDir
            ?: diagnostics.activeDwdDir
        val resolvedDir = VivoPaths.validateAllowedDwdDir(rawResolvedDir, diagnostics.userId)
        if (resolvedDir == null) {
            showMessage("目标目录不在允许的 vivo 主题目录白名单内，已拒绝写入", isLong = true)
            return
        }

        scope.launch {
            runBusy("准备写入…") {
                val customOverlays = if (mergeOptions.applyIcons && selectedBadgeMode == CloneBadgeMode.CUSTOM) {
                    withContext(Dispatchers.IO) { repository.loadCustomCloneBadgeOverlays() }
                } else {
                    emptyMap()
                }
                if (mergeOptions.applyIcons && selectedBadgeMode == CloneBadgeMode.CUSTOM && customOverlays.isEmpty()) {
                    customCloneBadgePreviewFile = null
                    cloneBadgeMode = CloneBadgeMode.OFFICIAL
                    uiPrefs.edit().putString(KEY_CLONE_BADGE_MODE, CloneBadgeMode.OFFICIAL.name).apply()
                    showMessage("请先选择自定义分身角标图片", isLong = true)
                    return@runBusy
                }
                val res = installer.deployItz(
                    themeFile = item.file,
                    rawTargetName = targetFileName,
                    targetDir = resolvedDir,
                    mergeOptions = mergeOptions.copy(customCloneBadgeOverlays = customOverlays),
                    onProgress = { busyMessage = it },
                )
                backups = repository.listBackups()
                diagnostics = VivoDiagnostics.run(context, privilegeManager)
                syncTargetFromDiagnostics()
                showMessage(res.message, isLong = !res.ok)
                if (res.ok && openIThemeAfter) {
                    if (!installer.openIThemeLocalThemes()) {
                        showMessage("已写入，但未找到 i主题应用")
                    }
                }
            }
        }
    }

    fun restoreBackup(record: BackupRecord) {
        if (!privilegeState.isReady) {
            showMessage("请先连接 Shizuku、Root 或无线调试")
            return
        }
        if (!diagnostics.canReplacePlaceholder) {
            showMessage("当前通道无权写入占位目录，请切换至 Root 通道后再还原备份", isLong = true)
            return
        }
        scope.launch {
            runBusy("正在还原 ${record.targetFileName}…") {
                installer.restoreBackup(record)
                    .onSuccess { msg ->
                        backups = repository.listBackups()
                        diagnostics = VivoDiagnostics.run(context, privilegeManager)
                        showMessage(msg)
                    }
                    .onFailure { err ->
                        showMessage(err.message ?: "还原失败", isLong = true)
                    }
            }
        }
    }

    fun requestRootAccess() {
        scope.launch {
            runBusy("正在请求 Root 授权…") {
                privilegeManager.root.requestAccess()
                    .onSuccess { ver ->
                        privilegeManager.setPreferredChannel(ChannelKind.ROOT)
                        diagnostics = VivoDiagnostics.run(context, privilegeManager)
                        syncTargetFromDiagnostics()
                        showMessage("Root 通道已就绪（$ver）")
                    }
                    .onFailure { err ->
                        showMessage(err.message ?: "Root 授权失败", isLong = true)
                    }
            }
        }
    }

    fun disconnectRoot() {
        privilegeManager.root.disconnect()
        refreshDiagnostics()
        showMessage("已断开 Root 通道")
    }

    fun openFreeThemePreset(preset: FreeThemePreset) {
        targetFileName = preset.expectedFileName
        showFreeThemesSheet = false
        if (installer.openFreeThemeDetail(preset)) {
            showMessage("下载「${preset.name}」后勿应用，返回助手即自动识别", isLong = true)
        } else {
            showMessage("未检测到 i主题（com.bbk.theme）")
        }
    }

    fun selectFreeThemePreset(preset: FreeThemePreset) {
        targetFileName = preset.expectedFileName
        showFreeThemesSheet = false
        showMessage("已选用占位：${preset.name}")
    }

    fun openIThemeFreeSearch() {
        showFreeThemesSheet = false
        if (!installer.openIThemeSearch("免费")) {
            showMessage("未检测到 i主题（com.bbk.theme）")
        }
    }

    fun requestShizukuPermission() {
        privilegeManager.shizuku.requestPermission()
            .onSuccess {
                privilegeManager.setPreferredChannel(ChannelKind.SHIZUKU)
            }
            .onFailure { err ->
                showMessage(err.message ?: "无法请求 Shizuku 权限", isLong = true)
            }
    }

    fun togglePairingDiscovery() {
        if (isDiscoveringPairingPort) {
            stopPairingDiscoveryInternal()
        } else {
            privilegeManager.wirelessAdb.startPairingPortDiscovery()
            isDiscoveringPairingPort = true
            val currentDiscovered = privilegeState.wirelessAdb.discoveredPairingPort
            if (currentDiscovered != null) {
                WirelessPairingNotifier.showPairingInputNotification(context, currentDiscovered)
            }
            pairingDiscoveryTimeoutJob?.cancel()
            pairingDiscoveryTimeoutJob = scope.launch {
                delay(PAIRING_DISCOVERY_TIMEOUT_MS)
                if (isDiscoveringPairingPort) {
                    stopPairingDiscoveryInternal()
                    showMessage("配对端口监听已超时停止，如需配对请重新开启")
                }
            }
            showMessage("正在自动监听无线调试配对端口…")
        }
    }

    private fun stopPairingDiscoveryInternal() {
        pairingDiscoveryTimeoutJob?.cancel()
        pairingDiscoveryTimeoutJob = null
        privilegeManager.wirelessAdb.stopPairingPortDiscovery()
        isDiscoveringPairingPort = false
    }

    fun stopPairingDiscoveryIfActive() {
        if (isDiscoveringPairingPort || pairingDiscoveryTimeoutJob != null) {
            stopPairingDiscoveryInternal()
        }
    }

    fun buildDiagnosticSummaryText(): String = VivoDiagnostics.formatDiagnosticSummary(
        report = diagnostics,
        appVersion = BuildConfig.VERSION_NAME,
        channelLabel = privilegeState.activeChannel.label,
        backupCount = backups.size,
    )

    fun pairWirelessAdb() {
        val port = pairingPortInput.trim().toIntOrNull()
        val code = pairingCodeInput.trim()
        if (port == null) {
            showMessage("请填写配对端口（可先打开无线调试自动发现）")
            return
        }
        scope.launch {
            runBusy("正在配对并连接无线调试…") {
                privilegeManager.wirelessAdb.pairAndConnect(port, code)
                    .onSuccess {
                        stopPairingDiscoveryInternal()
                        pairingPortInput = ""
                        pairingCodeInput = ""
                        lastAutoFilledPairingPort = null
                        privilegeManager.setPreferredChannel(ChannelKind.WIRELESS_ADB)
                        diagnostics = VivoDiagnostics.run(context, privilegeManager)
                        showMessage("无线调试配对并连接成功")
                    }
                    .onFailure { err ->
                        showMessage(err.message ?: "配对失败", isLong = true)
                    }
            }
        }
    }

    fun autoConnectWirelessAdb() {
        val manualText = manualConnectPortInput.trim()
        val manualPort = if (manualText.isEmpty()) {
            null
        } else {
            manualText.toIntOrNull()?.takeIf { it in 1..65535 } ?: run {
                showMessage("手动连接端口无效（应在 1–65535 之间）")
                return
            }
        }
        scope.launch {
            runBusy("正在连接无线调试…") {
                privilegeManager.wirelessAdb.autoConnect(manualPort)
                    .onSuccess {
                        stopPairingDiscoveryInternal()
                        privilegeManager.setPreferredChannel(ChannelKind.WIRELESS_ADB)
                        diagnostics = VivoDiagnostics.run(context, privilegeManager)
                        showMessage("无线调试已连接")
                    }
                    .onFailure { err ->
                        showMessage(err.message ?: "连接失败", isLong = true)
                    }
            }
        }
    }

    fun disconnectWirelessAdb() {
        scope.launch {
            privilegeManager.wirelessAdb.disconnect()
            refreshDiagnostics()
            showMessage("已断开无线调试")
        }
    }

    fun openITheme() {
        if (!installer.openITheme()) {
            showMessage("未检测到 i主题（com.bbk.theme）")
        }
    }

    fun openIThemeLocalThemes() {
        if (!installer.openIThemeLocalThemes()) {
            showMessage("未检测到 i主题（com.bbk.theme）")
        }
    }

    fun openShizuku() {
        if (!installer.openShizukuApp()) {
            showMessage("未安装 Shizuku，可直接使用下方无线调试")
        }
    }

    fun openShizukuBatterySettings() {
        if (!installer.openShizukuAppDetails()) {
            showMessage("请前往系统设置 → 应用管理 → Shizuku 开启允许后台高耗电")
        }
    }

    fun openDeveloperSettings() {
        if (!installer.openDeveloperSettings()) {
            showMessage("请手动前往系统设置 → 开发者选项 → 无线调试")
        }
    }

    fun openAuthGate() {
        forceShowAuthGate = if (!VendorFeatureFlags.MULTI_OEM_ENABLED) {
            !privilegeState.isReady
        } else {
            true
        }
    }

    fun openToastPack(packageName: String) {
        if (!installer.openApp(packageName)) {
            showMessage("无法打开该图标包")
        }
    }

    fun synthesizeFromToastPack(pack: InstalledToastPack) {
        scope.launch {
            runBusy("正在从「${pack.label}」合成图标…") {
                val tempOut = java.io.File(
                    context.cacheDir,
                    "synth_${System.currentTimeMillis()}_${pack.packageName.replace('.', '_')}.itz",
                )
                try {
                    val result = ToastApkSynthesizer.synthesizeVivoItz(
                        context = context,
                        pack = pack,
                        outputFile = tempOut,
                        deviceOnly = true,
                        includeDynamicIcons = resolveApkIncludeDynamicIcons(pack),
                        vivoLegacy1x1ClockHands = ToastApkSynthesizer.resolveVivoLegacy1x1ClockHands(
                            target = vivoOsTarget,
                            osProfile = diagnostics.osProfile,
                        ),
                        onProgress = { busyMessage = it },
                    )
                    if (!result.ok) {
                        showMessage(result.message, isLong = true)
                        return@runBusy
                    }
                    val slug = pack.packageName.removePrefix("com.alice.").replace('.', '_')
                    val importRes = repository.importSynthesizedFile(tempOut, "toast_${slug}.itz")
                    importRes.onSuccess { outcome ->
                        libraryThemes = repository.listLibraryThemes()
                        selectTheme(outcome.item, openDetail = true)
                        showMessage(
                            "已从「${pack.label}」合成 ${result.writtenIcons} 枚本机图标（${VivoPaths.formatBytes(result.outputBytes)}）",
                            isLong = true,
                        )
                    }.onFailure { err ->
                        showMessage(err.message ?: "合成入库失败", isLong = true)
                    }
                } catch (t: Throwable) {
                    showMessage("合成失败：${t.message ?: t.javaClass.simpleName}", isLong = true)
                } finally {
                    if (tempOut.exists()) tempOut.delete()
                }
            }
        }
    }

    fun showMessage(message: String, isLong: Boolean = false) {
        scope.launch {
            snackbarHostState.showSnackbar(
                message = message,
                duration = if (isLong) OrangeSnackbarDuration.Long else OrangeSnackbarDuration.Short,
            )
        }
    }

    private suspend fun runBusy(initialMessage: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        busyMessage = initialMessage
        try {
            block()
        } finally {
            busy = false
            busyMessage = ""
        }
    }

    companion object {
        private const val PAIRING_DISCOVERY_TIMEOUT_MS = 180_000L
        private const val UI_PREFS_NAME = "assistant_ui_prefs"
        private const val KEY_CLONE_BADGE_MODE = "clone_badge_mode"
        private const val KEY_VIVO_OS_TARGET = "vivo_os_target"
        private const val KEY_COLOR_OS_TARGET = "color_os_target"
        private const val KEY_MIUI_OS_TARGET = "miui_os_target"
    }
}

internal fun resolveApkIncludeDynamicIcons(
    pack: InstalledToastPack,
    inspect: (File, String) -> ToastApkCapabilities = ToastApkSynthesizer::inspectApk,
): Boolean {
    if (pack.sourceDir.isBlank()) return false
    return inspect(File(pack.sourceDir), pack.packageName).hasDynamicIcons
}
