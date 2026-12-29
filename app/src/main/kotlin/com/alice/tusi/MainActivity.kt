package com.alice.tusi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.alice.tusi.packer.ThemeExportTarget
import com.alice.tusi.ui.ExportCenterScreen
import com.alice.tusi.ui.HubState
import com.alice.tusi.ui.NavDeployIcon
import com.alice.tusi.ui.NavGridIcon
import com.alice.tusi.ui.NavProfileIcon
import com.alice.tusi.ui.SettingsAndMoreScreen
import com.alice.tusi.ui.StudioWorkbenchScreen
import com.alice.tusi.ui.TusiThemeShell
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeAdaptiveScaffold
import com.orange.navigation.OrangeNavItem
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeText
import com.orange.ui.rememberOrangeSnackbarHostState

class MainActivity : ComponentActivity() {
    private var activeHubState: HubState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

                val exportCustomApkLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive"),
                ) { uri ->
                    if (uri != null) hubState.buildAndInstallCustomApk(saveCopyUri = uri)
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
                val navItems = remember(hubState.totalUpdateCount, hubState.arrivedWaitlistCount, hubState.pendingRefreshAppsCount) {
                    listOf(
                        OrangeNavItem(
                            id = "icons",
                            label = "图标",
                            icon = { selected ->
                                NavGridIcon(
                                    tint = if (selected) colors.primary else colors.textSecondary,
                                    selected = selected,
                                )
                            },
                        ),
                        OrangeNavItem(
                            id = "export",
                            label = "导出",
                            showBadgeDot = hubState.pendingRefreshAppsCount > 0,
                            icon = { selected ->
                                NavDeployIcon(
                                    tint = if (selected) colors.primary else colors.textSecondary,
                                    selected = selected,
                                )
                            },
                        ),
                        OrangeNavItem(
                            id = "more",
                            label = "更多",
                            badgeCount = hubState.totalUpdateCount,
                            showBadgeDot = hubState.totalUpdateCount == 0 && hubState.arrivedWaitlistCount > 0,
                            icon = { selected ->
                                NavProfileIcon(
                                    tint = if (selected) colors.primary else colors.textSecondary,
                                    selected = selected,
                                )
                            },
                        ),
                    )
                }

                OrangeAdaptiveScaffold(
                    navItems = navItems,
                    selectedIndex = hubState.selectedTab.coerceIn(0, 2),
                    onSelect = { hubState.selectedTab = it },
                    snackbarHostState = snackbarHostState,
                ) { contentPadding ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        AnimatedContent(
                            targetState = hubState.selectedTab.coerceIn(0, 2),
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "tusi_tab_switch",
                        ) { tab ->
                            when (tab) {
                                0 -> StudioWorkbenchScreen(
                                    hub = hubState,
                                    contentPadding = contentPadding,
                                    onPickLocalIcon = { pickLocalIconLauncher.launch(arrayOf("image/*")) },
                                    onSaveSingleIcon = { suggested -> exportSingleIconLauncher.launch(suggested) },
                                )
                                1 -> ExportCenterScreen(
                                    hub = hubState,
                                    contentPadding = contentPadding,
                                    onExportThemeFile = { target, suggested ->
                                        pendingThemeTarget = target
                                        if (target == ThemeExportTarget.MAGISK) {
                                            exportMagiskOrPngLauncher.launch(suggested)
                                        } else {
                                            exportThemeLauncher.launch(suggested)
                                        }
                                    },
                                    onSaveCustomApk = { suggested -> exportCustomApkLauncher.launch(suggested) },
                                    onExportPngZip = { suggested ->
                                        pendingThemeTarget = ThemeExportTarget.PNG_ZIP
                                        exportMagiskOrPngLauncher.launch(suggested)
                                    },
                                )
                                else -> SettingsAndMoreScreen(
                                    hub = hubState,
                                    contentPadding = contentPadding,
                                    onExportRecipe = { suggested -> exportRecipeLauncher.launch(suggested) },
                                    onImportRecipe = { importRecipeLauncher.launch(arrayOf("application/json", "*/*")) },
                                )
                            }
                        }

                        OrangeDialog(
                            visible = hubState.needsUnknownSourcePrompt,
                            onDismissRequest = { hubState.needsUnknownSourcePrompt = false },
                            title = "允许安装自选图标包",
                            confirmText = "去设置",
                            onConfirm = {
                                hubState.needsUnknownSourcePrompt = false
                                hubState.installManager.openUnknownSourceSettings()
                            },
                            dismissText = "取消",
                            onDismiss = { hubState.needsUnknownSourcePrompt = false },
                        ) {
                            OrangeText(
                                text = "安装本机生成的「吐司自选图标包」需要允许安装未知应用。",
                                color = colors.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        activeHubState?.refreshLocalState()
    }
}
