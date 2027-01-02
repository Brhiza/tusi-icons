package com.alice.tusi.ui

import com.alice.tusi.design.CheckIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alice.toast.UnifiedBottomStepBar
import com.alice.tusi.catalog.normalizeStyleId
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeSegmentedTabRow

private val REPLACE_MODES = listOf("应用", "图库", "系列", "社区")

/**
 * Step 2: Unified tabs — 应用 (apps + originals toggle + pending cards),
 * 图库 (full catalog + generic + originals browsing),
 * 系列 (visualized 14 series + region badges + per-app toggle + diff), and 社区 (shown when available).
 */
@Composable
internal fun AdaptReplaceStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickLocalIcon: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
    onPrev: (() -> Unit)?,
    onNext: () -> Unit,
) {
    val layoutDir = LocalLayoutDirection.current
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val startPad = contentPadding.calculateStartPadding(layoutDir) + 12.dp
    val endPad = contentPadding.calculateEndPadding(layoutDir) + 12.dp
    val modeTab = hub.replaceModeTab

    if (catalog == null || mapping == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (hub.config.isOfflinePack) {
                val err = hub.lastError
                if (err != null && !hub.refreshing) {
                    OrangeEmptyState(
                        title = "本地图库加载失败",
                        description = err,
                        actionText = "重试",
                        onAction = { hub.refreshAll(forceRemote = false) },
                    )
                } else {
                    OrangeEmptyState(title = "正在加载本地图库...")
                }
            } else {
                OrangeEmptyState(
                    title = "暂无云端图库",
                    actionText = "立即同步",
                    onAction = { hub.refreshAll(forceRemote = true) },
                )
            }
        }
        return
    }

    val singleStyle = catalog.packs.size <= 1
    val primaryStyle = normalizeStyleId(hub.activeRecipe.primaryStyleId)
    val hasCommunity = remember(hub.communityCatalog.icons, singleStyle, primaryStyle) {
        if (singleStyle) {
            hub.communityCatalog.icons.any { normalizeStyleId(it.style) == primaryStyle }
        } else {
            hub.communityCatalog.icons.isNotEmpty()
        }
    }
    val replaceModes = remember(hasCommunity) {
        if (hasCommunity) REPLACE_MODES else listOf("应用", "图库", "系列")
    }
    val effectiveModeTab = modeTab.coerceIn(0, replaceModes.lastIndex)

    val masterContent: @Composable (Dp, Dp) -> Unit = { sPad, ePad ->
        Column(modifier = Modifier.fillMaxSize()) {
            OrangeSegmentedTabRow(
                tabs = replaceModes,
                selectedIndex = effectiveModeTab,
                onTabSelected = { next ->
                    if (next != 0) hub.pendingCompareApp = null
                    if (next != 1) hub.pendingLibrarySelection = null
                    hub.replaceModeTab = next
                },
                accentSelected = true,
                height = 32.dp,
                cornerRadius = 10.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = sPad, end = ePad, top = 4.dp, bottom = 3.dp),
            )

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (effectiveModeTab) {
                    0 -> AppsReplaceTab(
                        hub = hub,
                        startPad = sPad,
                        endPad = ePad,
                    )
                    1 -> CatalogLibraryTab(
                        hub = hub,
                        startPad = sPad,
                        endPad = ePad,
                    )
                    2 -> SeriesVisualTab(
                        hub = hub,
                        startPad = sPad,
                        endPad = ePad,
                    )
                    else -> CommunityPlazaTab(
                        hub = hub,
                        startPad = sPad,
                        endPad = ePad,
                    )
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = 420.dp,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                masterPane = { masterContent(startPad, 6.dp) },
                detailPane = {
                    val selectedLibrary = hub.pendingLibrarySelection
                    val selectedApp = hub.pendingCompareApp
                    if (effectiveModeTab == 1) {
                        if (selectedLibrary != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(start = 6.dp, end = endPad, top = 6.dp, bottom = 4.dp),
                            ) {
                                LibraryIconDetailPanel(
                                    hub = hub,
                                    selection = selectedLibrary,
                                    inlineMode = true,
                                    onSaveSingleIcon = onSaveSingleIcon,
                                    onClose = { hub.pendingLibrarySelection = null },
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(end = endPad),
                                contentAlignment = Alignment.Center,
                            ) {
                                OrangeEmptyState(
                                    title = "点选左侧图标预览或应用",
                                    description = "展开屏下可直接在右侧保存 PNG 或替换本机应用",
                                )
                            }
                        }
                    } else if (selectedApp != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 6.dp, end = endPad, top = 6.dp, bottom = 4.dp),
                        ) {
                            AppIconReplacePanel(
                                hub = hub,
                                app = selectedApp,
                                inlineMode = true,
                                onPickLocalIcon = {
                                    hub.pendingLocalIconTarget = selectedApp
                                    onPickLocalIcon()
                                },
                                onSaveSingleIcon = onSaveSingleIcon,
                                onClose = {
                                    hub.pendingReplaceInitialTab = -1
                                    hub.pendingCompareApp = null
                                },
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(end = endPad),
                            contentAlignment = Alignment.Center,
                        ) {
                            OrangeEmptyState(
                                title = "点选左侧应用更换图标",
                                description = "展开屏下可直接在右侧对比、搜索与替换",
                            )
                        }
                    }
                },
            )
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                masterContent(startPad, endPad)
            }
        }

        UnifiedBottomStepBar(
            prevLabel = if (onPrev != null) "上一步" else null,
            onPrev = onPrev,
            nextLabel = "下一步：DIY",
            onNext = onNext,
            contentPadding = PaddingValues(
                start = startPad,
                end = endPad,
                top = 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 8.dp,
            ),
        )
    }

    if (!useTwoPane) {
        hub.pendingCompareApp?.let { app ->
            AppIconReplaceSheet(
                hub = hub,
                app = app,
                onPickLocalIcon = {
                    hub.pendingLocalIconTarget = app
                    hub.pendingCompareApp = null
                    onPickLocalIcon()
                },
                onSaveSingleIcon = onSaveSingleIcon,
            )
        }
        hub.pendingLibrarySelection?.let { sel ->
            LibraryIconDetailSheet(
                hub = hub,
                selection = sel,
                onSaveSingleIcon = onSaveSingleIcon,
            )
        }
    }

    hub.pendingCommunityApply?.let { entry ->
        CommunityIconApplySheet(hub = hub, entry = entry)
    }
}

/**
 * Reusable top-right checkmark badge for selectable / replaced icons.
 * When checked: filled primary circle with crisp white checkmark.
 * When unchecked: translucent ring indicating tappable toggle.
 */
@Composable
internal fun SelectionCheckBadge(
    checked: Boolean,
    borderColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val colors = OrangeTheme.colors
    if (checked) {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(colors.primary)
                .border(1.5.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            CheckIcon(tint = Color.White, size = size * 0.58f)
        }
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(borderColor.copy(alpha = 0.85f))
                .border(1.5.dp, colors.textTertiary.copy(alpha = 0.5f), CircleShape),
        )
    }
}
