package com.alice.tusi

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.ToastAppearanceBridge
import com.alice.toast.TusiToastOverlay
import com.alice.toast.WizardStepperBar
import com.alice.toast.wizardStepTransition
import com.alice.tusi.packer.ThemeExportTarget
import com.alice.tusi.ui.AboutToolsSheet
import com.alice.tusi.ui.AdaptReplaceStep
import com.alice.tusi.ui.DiyStudioStep
import com.alice.tusi.ui.ExportCenterScreen
import com.alice.tusi.ui.FeedbackPickerSheet
import com.alice.tusi.ui.HubState
import com.alice.tusi.ui.OfflinePacksPage
import com.alice.tusi.ui.RefreshIcon
import com.alice.tusi.ui.SelfUpdateSheet
import com.alice.tusi.ui.SponsorSheet
import com.alice.tusi.ui.StyleSelectStep
import com.alice.tusi.ui.TusiThemeShell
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

private val WIZARD_STEPS = listOf("风格", "替换", "DIY", "导出")

class MainActivity : ComponentActivity() {
    private var activeHubState: HubState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )

        setContent {
            TusiThemeShell(this) {
                val scope = rememberCoroutineScope()
                val snackbarHostState = rememberOrangeSnackbarHostState()
                val hubState = remember {
                    HubState(
                        context = applicationContext,
                        scope = scope,
                        snackbarHostState = snackbarHostState,
                    )
                }
                var pendingThemeTarget by remember { mutableStateOf<ThemeExportTarget?>(null) }

                LaunchedEffect(hubState) {
                    activeHubState = hubState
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
                    contract = ActivityResultContracts.CreateDocument("application/json"),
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
                    val target = pendingThemeTarget
                    pendingThemeTarget = null
                    if (uri != null && target != null) {
                        hubState.exportOnlineTheme(target = target, destUri = uri)
                    }
                }

                val exportMagiskOrPngLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/zip"),
                ) { uri ->
                    val target = pendingThemeTarget
                    pendingThemeTarget = null
                    if (uri != null) {
                        if (target == ThemeExportTarget.MAGISK) {
                            hubState.exportOnlineTheme(target = ThemeExportTarget.MAGISK, destUri = uri)
                        } else {
                            hubState.exportPngZipToUri(uri)
                        }
                    }
                }

                val colors = OrangeTheme.colors
                val layoutDir = LocalLayoutDirection.current
                val hasAboutBadge = hubState.selfUpdate != null || hubState.arrivedWaitlistCount > 0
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
                    val step = hubState.currentStep.coerceIn(0, WIZARD_STEPS.lastIndex)
                    val recipe = hubState.activeRecipe
                    val replaceCount = recipe.overridesFor().size + recipe.enabledSeriesFor().size
                    val diyModified = !ToastAppearanceBridge.isDefaultAppearance(recipe.appearanceCode)
                    val hasPackUpdates = hubState.updatablePacks.isNotEmpty()

                    BackHandler(enabled = hubState.showOfflinePacksSheet || hubState.currentStep > 0) {
                        if (hubState.showOfflinePacksSheet) {
                            hubState.showOfflinePacksSheet = false
                        } else {
                            hubState.currentStep = (hubState.currentStep - 1).coerceAtLeast(0)
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(safeContentInsets),
                        ) {
                            // Top/horizontal safe areas are applied once on the outer Column.
                            OrangeTopAppBar(
                                title = "吐司图标",
                                compact = true,
                                applyStatusBarsPadding = false,
                                actions = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable { hubState.refreshAll(forceRemote = true) }
                                                .padding(6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            RefreshIcon(
                                                tint = if (hubState.refreshing) colors.primary else colors.textTertiary,
                                                size = 15.dp,
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(G2RoundedCornerShape(8.dp))
                                                .clickable { hubState.showOfflinePacksSheet = true }
                                                .padding(horizontal = 7.dp, vertical = 5.dp),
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
                                                        .offset(x = 4.dp, y = (-2).dp)
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(colors.primary),
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(G2RoundedCornerShape(8.dp))
                                                .clickable { hubState.showSponsorSheet = true }
                                                .padding(horizontal = 7.dp, vertical = 5.dp),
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
                                                .clip(G2RoundedCornerShape(8.dp))
                                                .clickable {
                                                    hubState.refreshCacheSize()
                                                    hubState.showAboutSheet = true
                                                }
                                                .padding(horizontal = 7.dp, vertical = 5.dp),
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
                                                        .offset(x = 4.dp, y = (-2).dp)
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
                                steps = WIZARD_STEPS,
                                currentStep = step,
                                onSelectStep = { hubState.currentStep = it },
                                stepBadges = listOf(null, replaceCount.takeIf { it > 0 }?.toString(), null, null),
                                stepDots = if (diyModified) setOf(2) else emptySet(),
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
                                    0 -> StyleSelectStep(
                                        hub = hubState,
                                        contentPadding = stepPadding,
                                        onNext = { hubState.currentStep = 1 },
                                    )
                                    1 -> AdaptReplaceStep(
                                        hub = hubState,
                                        contentPadding = stepPadding,
                                        onPickLocalIcon = { pickLocalIconLauncher.launch(arrayOf("image/*")) },
                                        onSaveSingleIcon = { suggested -> exportSingleIconLauncher.launch(suggested) },
                                        onPrev = { hubState.currentStep = 0 },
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
                                            pendingThemeTarget = target
                                            if (target == ThemeExportTarget.MAGISK) {
                                                exportMagiskOrPngLauncher.launch(suggested)
                                            } else {
                                                exportThemeLauncher.launch(suggested)
                                            }
                                        },
                                        onExportPngZip = { suggested ->
                                            pendingThemeTarget = ThemeExportTarget.PNG_ZIP
                                            exportMagiskOrPngLauncher.launch(suggested)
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
                                onImportRecipe = { importRecipeLauncher.launch(arrayOf("application/json", "*/*")) },
                            )
                        }

                        if (hubState.showSelfUpdateSheet) {
                            SelfUpdateSheet(hub = hubState)
                        }

                        if (hubState.showFeedbackSheet) {
                            FeedbackPickerSheet(hub = hubState)
                        }

                        if (hubState.showOfflinePacksSheet) {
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
                                text = "安装更新或自选包需要允许「吐司图标」安装未知应用。",
                                color = colors.textSecondary,
                            )
                        }

                        // Render compact translucent toast pill just above the bottom action bar.
                        TusiToastOverlay(
                            hostState = snackbarHostState,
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
    }

    override fun onResume() {
        super.onResume()
        activeHubState?.refreshLocalState()
        activeHubState?.retryPendingInstallIfPermitted()
    }
}
