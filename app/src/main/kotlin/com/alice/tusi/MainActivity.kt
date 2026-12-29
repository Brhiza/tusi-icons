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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.alice.tusi.ui.HubPacksScreen
import com.alice.tusi.ui.HubProfileScreen
import com.alice.tusi.ui.HubState
import com.alice.tusi.ui.MixStudioScreen
import com.alice.tusi.ui.NavDeployIcon
import com.alice.tusi.ui.NavGridIcon
import com.alice.tusi.ui.NavMixIcon
import com.alice.tusi.ui.NavProfileIcon
import com.alice.tusi.ui.PackDeployScreen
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

                val exportOnlineItzLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
                ) { uri ->
                    if (uri != null) hubState.synthesizeOnlineVivoItz(sendToAssistant = false, destUri = uri)
                }

                val exportPngZipLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/zip"),
                ) { uri ->
                    if (uri != null) hubState.exportPngZipToUri(uri)
                }

                val colors = OrangeTheme.colors
                val navItems = remember(hubState.totalUpdateCount, hubState.arrivedWaitlistCount) {
                    listOf(
                        OrangeNavItem(
                            id = "packs",
                            label = "图标包",
                            badgeCount = hubState.totalUpdateCount,
                            icon = { selected ->
                                NavGridIcon(
                                    tint = if (selected) colors.primary else colors.textSecondary,
                                    selected = selected,
                                )
                            },
                        ),
                        OrangeNavItem(
                            id = "mix",
                            label = "混搭",
                            icon = { selected ->
                                NavMixIcon(
                                    tint = if (selected) colors.primary else colors.textSecondary,
                                    selected = selected,
                                )
                            },
                        ),
                        OrangeNavItem(
                            id = "deploy",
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
                            id = "profile",
                            label = "我的",
                            showBadgeDot = hubState.arrivedWaitlistCount > 0,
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
                    selectedIndex = hubState.selectedTab,
                    onSelect = { hubState.selectedTab = it },
                    snackbarHostState = snackbarHostState,
                ) { contentPadding ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        AnimatedContent(
                            targetState = hubState.selectedTab,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "hub_tab_switch",
                        ) { tab ->
                            when (tab) {
                                0 -> HubPacksScreen(hub = hubState, contentPadding = contentPadding)
                                1 -> MixStudioScreen(
                                    hub = hubState,
                                    contentPadding = contentPadding,
                                    onPickLocalIcon = { pickLocalIconLauncher.launch(arrayOf("image/*")) },
                                    onExportRecipe = { suggested -> exportRecipeLauncher.launch(suggested) },
                                    onImportRecipe = { importRecipeLauncher.launch(arrayOf("application/json", "*/*")) },
                                    onSaveSingleIcon = { suggested -> exportSingleIconLauncher.launch(suggested) },
                                )
                                2 -> PackDeployScreen(
                                    hub = hubState,
                                    contentPadding = contentPadding,
                                    onExportCustomApk = { suggested -> exportCustomApkLauncher.launch(suggested) },
                                    onExportOnlineItz = { suggested -> exportOnlineItzLauncher.launch(suggested) },
                                    onExportPngZip = { suggested -> exportPngZipLauncher.launch(suggested) },
                                )
                                else -> HubProfileScreen(
                                    hub = hubState,
                                    contentPadding = contentPadding,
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
                                text = "安装由本机生成的「吐司自选图标包」需要系统允许本应用安装未知应用。",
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
