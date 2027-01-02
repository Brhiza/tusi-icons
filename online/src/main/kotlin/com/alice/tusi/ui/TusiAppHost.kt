package com.alice.tusi.ui

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.alice.toast.ToastAppearanceBridge
import com.alice.toast.TusiToastOverlay
import com.alice.toast.WizardStepperBar
import com.alice.toast.wizardStepTransition
import com.alice.tusi.design.RefreshIcon
import com.alice.tusi.design.TusiThemeShell
import com.alice.tusi.packer.DirectThemeDirectoryWriter
import com.alice.tusi.packer.ThemeExportTarget
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeAdaptiveScaffold
import com.orange.navigation.OrangeNavLayoutMode
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar
import com.orange.ui.rememberOrangeSnackbarHostState

private val ONLINE_WIZARD_STEPS = listOf("风格", "替换", "DIY", "导出")
private val OFFLINE_WIZARD_STEPS = listOf("替换", "DIY", "导出")

/**
 * Unified Compose app shell shared by `tusi-app` (4-step online hub)
 * and bundled offline icon packs (3-step wizard with Step 0 "风格" hidden).
 */
@Composable
fun TusiAppHost(
    activity: ComponentActivity,
    config: AppShellConfig = AppShellConfig(),
    onHubStateReady: (HubState) -> Unit = {},
) {
    val applicationContext = activity.applicationContext
    TusiThemeShell(activity) {
        val snackbarHostState = rememberOrangeSnackbarHostState()
        val hubState = remember(activity, config.fixedStyleId, config.isOfflinePack) {
            val typedFactory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                    val savedState = extras.createSavedStateHandle()
                    val holder = ScopedHubViewModel()
                    holder.hubState = HubState(
                        context = applicationContext,
                        scope = holder.viewModelScope,
                        snackbarHostState = snackbarHostState,
                        config = config,
                        savedStateHandle = savedState,
                    )
                    return holder as T
                }
            }
            val vm = ViewModelProvider(activity, typedFactory)[ScopedHubViewModel::class.java]
            vm.hubState
        }

        SideEffect {
            hubState.snackbarHostState = snackbarHostState
        }
        LaunchedEffect(hubState) {
            onHubStateReady(hubState)
        }

        val pickLocalIconLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) hubState.importLocalIconForTarget(uri)
        }

        val pickBackdropImageLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) hubState.importCustomBackdropFromUri(uri)
        }

        val exportRecipeLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/zip"),
        ) { uri ->
            if (uri != null) hubState.exportActiveRecipeToUri(uri)
        }

        val importRecipeLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) hubState.importRecipeFromUri(uri)
        }

        val exportSingleIconLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("image/png"),
        ) { uri ->
            if (uri != null) hubState.exportSingleIconToUri(uri)
        }

        val exportThemeLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
        ) { uri ->
            val targetName = hubState.pendingThemeTargetName
            hubState.pendingThemeTargetName = null
            val target = targetName?.let { n -> ThemeExportTarget.entries.firstOrNull { it.name == n } }
            if (uri != null && target != null) {
                hubState.exportOnlineTheme(target = target, destUri = uri)
            }
        }

        val requestLegacyStorageLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            hubState.onLegacyStoragePermissionResult(granted)
        }

        val exportMagiskOrPngLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/zip"),
        ) { uri ->
            val targetName = hubState.pendingThemeTargetName
            hubState.pendingThemeTargetName = null
            val target = targetName?.let { n -> ThemeExportTarget.entries.firstOrNull { it.name == n } }
            if (uri != null && target != null) {
                when (target) {
                    ThemeExportTarget.MAGISK -> hubState.exportOnlineTheme(target = ThemeExportTarget.MAGISK, destUri = uri)
                    ThemeExportTarget.PNG_ZIP -> hubState.exportPngZipToUri(uri)
                    else -> Unit
                }
            }
        }

        val colors = OrangeTheme.colors
        val hasAboutBadge = hubState.selfUpdate != null || hubState.arrivedWaitlistCount > 0
        val hasPackUpdates = config.showOfflinePacksManager && hubState.updatablePacks.isNotEmpty()
        val unusedBottomSnackbarState = rememberOrangeSnackbarHostState()

        OrangeAdaptiveScaffold(
            navItems = emptyList(),
            selectedIndex = 0,
            onSelect = {},
            navLayoutMode = OrangeNavLayoutMode.FloatingBottomBar,
            snackbarHostState = unusedBottomSnackbarState,
        ) { _ ->
            val safeContentInsets = WindowInsets.systemBars
                .union(WindowInsets.displayCutout)
                .union(WindowInsets.ime)
            val stepPadding = PaddingValues(0.dp)
            val startPad = 12.dp
            val endPad = 12.dp
            val minStep = if (config.showStyleSelectStep) 0 else 1
            val step = hubState.currentStep.coerceIn(minStep, 3)
            val wizardSteps = if (config.showStyleSelectStep) ONLINE_WIZARD_STEPS else OFFLINE_WIZARD_STEPS
            val displayedStep = if (config.showStyleSelectStep) step else (step - 1).coerceIn(0, 2)
            val recipe = hubState.activeRecipe
            val replaceCount = recipe.overridesFor().size + recipe.enabledSeriesFor().size
            val diyModified = !ToastAppearanceBridge.isDefaultAppearance(recipe.appearanceCode)
            val stepBadges = if (config.showStyleSelectStep) {
                listOf(null, replaceCount.takeIf { it > 0 }?.toString(), null, null)
            } else {
                listOf(replaceCount.takeIf { it > 0 }?.toString(), null, null)
            }
            val stepDots = if (diyModified) {
                setOf(if (config.showStyleSelectStep) 2 else 1)
            } else {
                emptySet()
            }

            BackHandler(enabled = hubState.showOfflinePacksSheet || step > minStep) {
                if (hubState.showOfflinePacksSheet) {
                    hubState.showOfflinePacksSheet = false
                } else {
                    hubState.currentStep = (step - 1).coerceAtLeast(minStep)
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(safeContentInsets),
                ) {
                    OrangeTopAppBar(
                        title = config.appTitle,
                        compact = true,
                        applyStatusBarsPadding = false,
                        actions = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                if (config.showOnlineRefresh) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) { hubState.refreshAll(forceRemote = true) }
                                            .semantics { contentDescription = "刷新图库" },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        RefreshIcon(
                                            tint = if (hubState.refreshing) colors.primary else colors.textSecondary,
                                            size = 18.dp,
                                        )
                                    }
                                }
                                if (config.showOfflinePacksManager) {
                                    Box(
                                        modifier = Modifier
                                            .sizeIn(minHeight = 40.dp)
                                            .clip(G2RoundedCornerShape(8.dp))
                                            .clickable(role = Role.Button) { hubState.showOfflinePacksSheet = true }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        OrangeText(
                                            text = "离线版",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                        )
                                        if (hasPackUpdates) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .offset(x = 5.dp, y = (-2).dp)
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.primary),
                                            )
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .sizeIn(minHeight = 40.dp)
                                        .clip(G2RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button) { hubState.showSponsorSheet = true }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    OrangeText(
                                        text = "赞赏",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .sizeIn(minHeight = 40.dp)
                                        .clip(G2RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button) {
                                            if (!config.useLocalAssetsOnly) hubState.refreshCacheSize()
                                            hubState.showAboutSheet = true
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    OrangeText(
                                        text = "关于",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                    )
                                    if (hasAboutBadge) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 5.dp, y = (-2).dp)
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(colors.primary),
                                        )
                                    }
                                }
                            }
                        },
                    )

                    if (hubState.refreshing) {
                        OrangeLinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = startPad, end = endPad),
                        )
                        Spacer(Modifier.height(6.dp))
                    }

                    WizardStepperBar(
                        steps = wizardSteps,
                        currentStep = displayedStep,
                        onSelectStep = { idx ->
                            hubState.currentStep = if (config.showStyleSelectStep) idx else idx + 1
                        },
                        stepBadges = stepBadges,
                        stepDots = stepDots,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPad, end = endPad),
                    )
                    OrangeDivider()

                    AnimatedContent(
                        targetState = step,
                        transitionSpec = { wizardStepTransition(initialState, targetState) },
                        label = "tusi_step_switch",
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { active ->
                        when (active) {
                            0 -> if (config.showStyleSelectStep) {
                                StyleSelectStep(
                                    hub = hubState,
                                    contentPadding = stepPadding,
                                    onNext = { hubState.currentStep = 1 },
                                )
                            } else {
                                AdaptReplaceStep(
                                    hub = hubState,
                                    contentPadding = stepPadding,
                                    onPickLocalIcon = { pickLocalIconLauncher.launch(arrayOf("image/*")) },
                                    onSaveSingleIcon = { suggested -> exportSingleIconLauncher.launch(suggested) },
                                    onPrev = null,
                                    onNext = { hubState.currentStep = 2 },
                                )
                            }
                            1 -> AdaptReplaceStep(
                                hub = hubState,
                                contentPadding = stepPadding,
                                onPickLocalIcon = { pickLocalIconLauncher.launch(arrayOf("image/*")) },
                                onSaveSingleIcon = { suggested -> exportSingleIconLauncher.launch(suggested) },
                                onPrev = if (config.showStyleSelectStep) ({ hubState.currentStep = 0 }) else null,
                                onNext = { hubState.currentStep = 2 },
                            )
                            2 -> DiyStudioStep(
                                hub = hubState,
                                contentPadding = stepPadding,
                                onPickBackdropImage = { pickBackdropImageLauncher.launch(arrayOf("image/*")) },
                                onPrev = { hubState.currentStep = 1 },
                                onNext = { hubState.currentStep = 3 },
                            )
                            else -> ExportCenterScreen(
                                hub = hubState,
                                contentPadding = stepPadding,
                                onPrev = { hubState.currentStep = 2 },
                                onExportThemeFile = { target, suggested ->
                                    hubState.pendingThemeTargetName = target.name
                                    if (target == ThemeExportTarget.MAGISK) {
                                        exportMagiskOrPngLauncher.launch(suggested)
                                    } else {
                                        exportThemeLauncher.launch(suggested)
                                    }
                                },
                                onExportPngZip = { suggested ->
                                    hubState.pendingThemeTargetName = ThemeExportTarget.PNG_ZIP.name
                                    exportMagiskOrPngLauncher.launch(suggested)
                                },
                                onDirectExportVendorTheme = { target ->
                                    hubState.requestDirectVendorExport(target)
                                },
                            )
                        }
                    }
                }

                if (hubState.showSponsorSheet) {
                    SponsorSheet(hub = hubState)
                }

                if (hubState.showAboutSheet) {
                    AboutToolsSheet(
                        hub = hubState,
                        onExportRecipe = { suggested -> exportRecipeLauncher.launch(suggested) },
                        onImportRecipe = { importRecipeLauncher.launch(arrayOf("application/zip", "application/json", "*/*")) },
                    )
                }

                if (hubState.showSelfUpdateSheet) {
                    SelfUpdateSheet(hub = hubState)
                }

                if (hubState.showFeedbackSheet) {
                    FeedbackPickerSheet(hub = hubState)
                }

                if (config.showOfflinePacksManager && hubState.showOfflinePacksSheet) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(colors.pageBackground)
                            .windowInsetsPadding(safeContentInsets),
                    ) {
                        OfflinePacksPage(
                            hub = hubState,
                            onBack = { hubState.showOfflinePacksSheet = false },
                        )
                    }
                }

                OrangeDialog(
                    visible = hubState.needsUnknownSourcePrompt,
                    onDismissRequest = { hubState.needsUnknownSourcePrompt = false },
                    title = "允许安装应用",
                    confirmText = "去设置",
                    onConfirm = {
                        hubState.needsUnknownSourcePrompt = false
                        hubState.installManager.openUnknownSourceSettings()
                    },
                    dismissText = "取消",
                    onDismiss = { hubState.needsUnknownSourcePrompt = false },
                ) {
                    OrangeText(
                        text = "安装更新或图标包 APK 需要允许「${config.appTitle}」安装未知应用。授权返回后将自动继续安装。",
                        color = colors.textSecondary,
                    )
                }

                val promptTarget = hubState.directStoragePromptTarget
                val promptRelDir = promptTarget?.let { DirectThemeDirectoryWriter.directRelativeDirFor(it) }.orEmpty()
                val promptBody = if (DirectThemeDirectoryWriter.requiresManageAllFilesSettings()) {
                    "开启「所有文件访问权限」后，可将 .${promptTarget?.extension.orEmpty()} 主题直接写入内部存储 $promptRelDir/，无需手动复制；不想授权可点「改用另存为」。"
                } else {
                    "授予存储权限后，可将 .${promptTarget?.extension.orEmpty()} 主题直接写入内部存储 $promptRelDir/，无需手动复制；不想授权可点「改用另存为」。"
                }
                OrangeDialog(
                    visible = promptTarget != null,
                    onDismissRequest = { hubState.directStoragePromptTarget = null },
                    title = "授权写入 $promptRelDir/",
                    confirmText = "去授权",
                    onConfirm = {
                        val target = promptTarget ?: return@OrangeDialog
                        hubState.directStoragePromptTarget = null
                        hubState.pendingDirectStorageExportTarget = target
                        if (DirectThemeDirectoryWriter.requiresManageAllFilesSettings()) {
                            if (!DirectThemeDirectoryWriter.openManageAllFilesSettings(activity)) {
                                hubState.pendingDirectStorageExportTarget = null
                                hubState.toast("无法打开权限页，可改用「另存为」")
                            }
                        } else {
                            requestLegacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        }
                    },
                    dismissText = "改用另存为",
                    onDismiss = {
                        val target = promptTarget
                        hubState.directStoragePromptTarget = null
                        if (target != null) {
                            hubState.pendingThemeTargetName = target.name
                            exportThemeLauncher.launch(target.suggestedFileName(hubState.activeRecipe.primaryStyleId))
                        }
                    },
                ) {
                    OrangeText(
                        text = promptBody,
                        color = colors.textSecondary,
                    )
                }

                val mismatchPkg = hubState.certMismatchPackage
                OrangeDialog(
                    visible = mismatchPkg != null,
                    onDismissRequest = { hubState.certMismatchPackage = null },
                    title = "需要先卸载旧图标包",
                    confirmText = "去卸载",
                    onConfirm = {
                        val pkg = mismatchPkg
                        hubState.certMismatchPackage = null
                        if (pkg != null) hubState.installManager.openAppDetails(pkg)
                    },
                    dismissText = "稍后",
                    onDismiss = { hubState.certMismatchPackage = null },
                ) {
                    OrangeText(
                        text = "检测到已安装的图标包签名不一致（重装本应用后会产生新签名密钥）。请先卸载旧版图标包，返回后会自动继续安装。",
                        color = colors.textSecondary,
                    )
                }

                TusiToastOverlay(
                    hostState = snackbarHostState,
                    actionLabel = hubState.toastActionLabel,
                    onAction = hubState.toastActionCallback,
                    onDismiss = hubState::clearToastAction,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(
                            WindowInsets.navigationBars
                                .union(WindowInsets.displayCutout)
                                .union(WindowInsets.ime)
                                .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                        )
                        .padding(bottom = 58.dp, start = 20.dp, end = 20.dp),
                )
            }
        }
    }
}

private class ScopedHubViewModel : ViewModel() {
    lateinit var hubState: HubState
    override fun onCleared() {
        if (::hubState.isInitialized) hubState.onCleared()
        super.onCleared()
    }
}
