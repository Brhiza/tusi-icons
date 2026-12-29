package com.alice.toast

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.glass.OrangeGlassLevel
import com.orange.glass.orangeGlass
import com.orange.ui.OrangeBannerTip
import com.orange.ui.OrangeBannerTone
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSearchBar
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import java.util.Locale

/** Main single-canvas workbench: switches smoothly between My Apps (default) and full Library with live appearance preview. */
@Composable
internal fun WorkbenchScreen(
    state: ToastAppState,
    contentPadding: PaddingValues,
    onPickImageFile: (CustomUiApps.Entry) -> Unit,
    onQuickUploadLocal: (List<Pair<CustomUiApps.Entry, String>>) -> Unit,
    onMasterWidthChanged: (Dp) -> Unit = {},
) {
    val colors = OrangeTheme.colors
    val isExpanded = OrangeTheme.windowInfo.useTwoPaneLayout
    val layoutDir = LocalLayoutDirection.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val activeApp = state.selectedApp
    val activeIcon = state.selectedIcon
    val activeCommunity = state.selectedCommunityIcon
    val hasActiveDetail = isExpanded && (
        (state.workbenchView == WorkbenchView.MY_APPS && activeApp != null) ||
            (state.workbenchView == WorkbenchView.LIBRARY && activeIcon != null) ||
            (state.workbenchView == WorkbenchView.COMMUNITY && activeCommunity != null)
        )

    BackHandler(enabled = hasActiveDetail) {
        when (state.workbenchView) {
            WorkbenchView.MY_APPS -> state.selectedApp = null
            WorkbenchView.LIBRARY -> state.selectedIcon = null
            WorkbenchView.COMMUNITY -> state.selectedCommunityIcon = null
        }
    }

    val masterSlot = remember(state, isExpanded, onPickImageFile, onQuickUploadLocal, onMasterWidthChanged) {
        movableContentOf { showSide: Boolean, pad: PaddingValues ->
            WorkbenchMasterPane(
                state = state,
                contentPadding = pad,
                isExpanded = isExpanded,
                showSideDetail = showSide,
                onPickImageFile = onPickImageFile,
                onQuickUploadLocal = onQuickUploadLocal,
                onMasterWidthChanged = onMasterWidthChanged,
            )
        }
    }

    if (!isExpanded) {
        masterSlot(false, contentPadding)
    } else {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                masterSlot(hasActiveDetail, contentPadding)
            }
            AnimatedVisibility(
                visible = hasActiveDetail,
                enter = fadeIn() + expandHorizontally(expandFrom = Alignment.End),
                exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.End),
            ) {
                val detailKey = "${state.workbenchView.name}:${activeApp?.id.orEmpty()}:${activeIcon?.id.orEmpty()}:${activeCommunity?.id.orEmpty()}"
                Row(modifier = Modifier.fillMaxHeight()) {
                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .fillMaxHeight()
                            .background(colors.divider),
                    )
                    Box(
                        modifier = Modifier
                            .width(356.dp)
                            .fillMaxHeight()
                            .background(
                                if (state.liveSystemWallpaperActive) colors.pageBackground.copy(alpha = 0.92f)
                                else colors.pageBackground,
                            )
                            .padding(
                                top = contentPadding.calculateTopPadding() + 2.dp,
                                start = 14.dp,
                                end = contentPadding.calculateEndPadding(layoutDir) + UiSpace.ScreenHorizontal,
                                bottom = navBottom,
                            ),
                    ) {
                        key(detailKey) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .orangeOverScroll()
                                    .padding(bottom = 12.dp),
                            ) {
                                when {
                                    state.workbenchView == WorkbenchView.MY_APPS && activeApp != null -> AppDetailPanel(
                                        state = state,
                                        app = activeApp,
                                        onPickImageFile = onPickImageFile,
                                        onDismiss = null,
                                        onCloseDetail = { state.selectedApp = null },
                                    )
                                    state.workbenchView == WorkbenchView.LIBRARY && activeIcon != null -> IconDetailPanel(
                                        state = state,
                                        icon = activeIcon,
                                        onDismiss = null,
                                        onCloseDetail = { state.selectedIcon = null },
                                    )
                                    state.workbenchView == WorkbenchView.COMMUNITY && activeCommunity != null -> CommunityIconDetailPanel(
                                        state = state,
                                        icon = activeCommunity,
                                        onDismiss = null,
                                        onCloseDetail = { state.selectedCommunityIcon = null },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchMasterPane(
    state: ToastAppState,
    contentPadding: PaddingValues,
    isExpanded: Boolean,
    showSideDetail: Boolean,
    onPickImageFile: (CustomUiApps.Entry) -> Unit,
    onQuickUploadLocal: (List<Pair<CustomUiApps.Entry, String>>) -> Unit,
    onMasterWidthChanged: (Dp) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val density = LocalDensity.current
    var searchOpen by remember { mutableStateOf(false) }

    val loadedApps = state.apps
    val prefer = Product.SMARTISAN && state.preferOriginals
    val choices = state.choices
    val appCounts = remember(loadedApps, prefer, choices) {
        val entries = loadedApps?.entries.orEmpty()
        val pending = entries.count { it.needsAdaptation(it.id in choices, prefer) }
        Triple(entries.size, pending, choices.size)
    }
    val (allCount, pendingCount, customCount) = appCounts
    val feedbackBadge = pendingCount + state.redrawItems.size

    val origCategories = state.libraryCategories
    val combinedLibraryTabs = remember(origCategories, state.availableLibraryModes) {
        libraryCombinedTabs(state)
    }
    val libraryTabLabels = remember(combinedLibraryTabs) {
        combinedLibraryTabs.map { (mode, sec) -> if (mode == LibraryMode.ORIGINAL) sec else mode.label }
    }
    val effectiveLibrarySection = if (state.libraryMode == LibraryMode.ORIGINAL) state.librarySection else TOAST_ALL
    val selectedLibraryTabIdx = combinedLibraryTabs.indexOfFirst { (mode, sec) ->
        mode == state.libraryMode && (mode != LibraryMode.ORIGINAL || sec == effectiveLibrarySection)
    }.coerceAtLeast(0)

    val communityStyles = remember(state.communityCatalog) {
        communityStyleOptions(state.communityCatalog)
    }
    val selectedCommunityStyleIdx = communityStyles.indexOfFirst { it.first == state.communityStyleFilter }.coerceAtLeast(0)

    BackHandler(enabled = searchOpen) {
        when (state.workbenchView) {
            WorkbenchView.MY_APPS -> state.appsQuery = ""
            WorkbenchView.LIBRARY -> state.libraryQuery = ""
            WorkbenchView.COMMUNITY -> state.communityQuery = ""
        }
        searchOpen = false
    }

    LaunchedEffect(state.workbenchView, state.appsQuery, state.libraryQuery, state.communityQuery) {
        val activeQuery = when (state.workbenchView) {
            WorkbenchView.MY_APPS -> state.appsQuery
            WorkbenchView.LIBRARY -> state.libraryQuery
            WorkbenchView.COMMUNITY -> state.communityQuery
        }
        if (activeQuery.isNotEmpty()) searchOpen = true
        if (state.workbenchView == WorkbenchView.COMMUNITY) state.ensureCommunityLoaded()
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val innerContentPadding = PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDir),
        top = contentPadding.calculateTopPadding(),
        end = contentPadding.calculateEndPadding(layoutDir),
        bottom = (contentPadding.calculateBottomPadding() - navBottom).coerceAtLeast(0.dp),
    )

    val startPad = contentPadding.calculateStartPadding(layoutDir) + UiSpace.ScreenHorizontal
    val endPad = if (showSideDetail) 12.dp else contentPadding.calculateEndPadding(layoutDir) + UiSpace.ScreenHorizontal
    val liveActive = state.liveSystemWallpaperActive
    val liveScrim = remember(state.wallpaperPaletteColors) {
        val valid = state.wallpaperPaletteColors.filter { it != 0 }
        val avgLum = if (valid.isEmpty()) 0.35 else valid.sumOf { IconBackdrop.relativeLuminance(it) } / valid.size
        if (avgLum > 0.55) Color(0x660B1426) else Color(0x380B1426)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (liveActive) Modifier.background(liveScrim) else Modifier)
            .onSizeChanged { size ->
                if (showSideDetail) onMasterWidthChanged(with(density) { size.width.toDp() })
            }
            .padding(bottom = navBottom),
    ) {
        // Unified flat-bottom header integrating brand, view switch, tonal actions, and sub-tab filters
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (liveActive) colors.pageBackground.copy(alpha = 0.90f) else colors.pageBackground),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        top = contentPadding.calculateTopPadding() + 2.dp,
                        start = startPad,
                        end = endPad,
                    ),
            ) {
                // Row 1: Brand & flush circular/pill actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ToastIconImage(
                        loader = state.iconLoader,
                        key = "t/toast_self",
                        tone = null,
                        size = 26.dp,
                    )
                    OrangeText(
                        text = Product.NAME,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 19.sp,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(if (feedbackBadge > 0) colors.primary.copy(alpha = 0.14f) else colors.buttonGrayFill)
                            .clickable(enabled = !state.exportBusy) { state.openFeedback(redrawOnly = false) }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ToastFeedbackIcon(
                            size = 15.dp,
                            tint = if (feedbackBadge > 0) colors.primary else colors.textPrimary,
                        )
                        if (feedbackBadge > 0) {
                            OrangeText(
                                text = "$feedbackBadge",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                                maxLines = 1,
                            )
                        }
                    }

                    FlushIconButton(
                        onClick = {
                            if (searchOpen) {
                                when (state.workbenchView) {
                                    WorkbenchView.MY_APPS -> state.appsQuery = ""
                                    WorkbenchView.LIBRARY -> state.libraryQuery = ""
                                    WorkbenchView.COMMUNITY -> state.communityQuery = ""
                                }
                                searchOpen = false
                            } else {
                                searchOpen = true
                            }
                        },
                        size = 34.dp,
                        selected = searchOpen,
                    ) {
                        if (searchOpen) {
                            ToastCloseIcon(size = 15.dp, tint = colors.primary)
                        } else {
                            ToastSearchIcon(size = 16.dp, tint = colors.textPrimary)
                        }
                    }

                    FlushIconButton(
                        onClick = { state.openAbout() },
                        size = 34.dp,
                        badgeColor = if (state.hasPendingUpdateReminder) colors.primary else null,
                    ) {
                        ToastInfoIcon(size = 16.dp, tint = colors.textPrimary)
                    }
                }

                Spacer(Modifier.height(4.dp))

                val wideHeader = isExpanded && !showSideDetail
                if (wideHeader) {
                    // Unfolded full-width: keep primary view switch and quick actions side-by-side on one slim row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OrangeSegmentedTabRow(
                            tabs = WorkbenchView.entries.map { it.label },
                            selectedIndex = state.workbenchView.ordinal,
                            onTabSelected = { state.workbenchView = WorkbenchView.entries[it] },
                            height = 36.dp,
                            cornerRadius = UiRadius.Card,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.workbenchView != WorkbenchView.COMMUNITY) {
                            AppearanceQuickBar(state = state, modifier = Modifier.weight(1.15f))
                        } else {
                            CommunityQuickBar(state = state, modifier = Modifier.weight(1.15f))
                        }
                    }
                    if (searchOpen) {
                        Spacer(Modifier.height(6.dp))
                        OrangeSearchBar(
                            query = when (state.workbenchView) {
                                WorkbenchView.MY_APPS -> state.appsQuery
                                WorkbenchView.LIBRARY -> state.libraryQuery
                                WorkbenchView.COMMUNITY -> state.communityQuery
                            },
                            onQueryChange = {
                                when (state.workbenchView) {
                                    WorkbenchView.MY_APPS -> state.appsQuery = it
                                    WorkbenchView.LIBRARY -> state.libraryQuery = it
                                    WorkbenchView.COMMUNITY -> state.communityQuery = it
                                }
                            },
                            placeholder = when (state.workbenchView) {
                                WorkbenchView.MY_APPS -> "搜索应用"
                                WorkbenchView.LIBRARY -> "搜索图标或分类"
                                WorkbenchView.COMMUNITY -> "搜索社区图标或作者"
                            },
                            useGlass = false,
                        )
                    }
                } else {
                    // Compact / split: single primary segmented switch, then tonal action strip
                    OrangeSegmentedTabRow(
                        tabs = WorkbenchView.entries.map { it.label },
                        selectedIndex = state.workbenchView.ordinal,
                        onTabSelected = { state.workbenchView = WorkbenchView.entries[it] },
                        height = 36.dp,
                        cornerRadius = UiRadius.Card,
                    )

                    if (searchOpen) {
                        Spacer(Modifier.height(6.dp))
                        OrangeSearchBar(
                            query = when (state.workbenchView) {
                                WorkbenchView.MY_APPS -> state.appsQuery
                                WorkbenchView.LIBRARY -> state.libraryQuery
                                WorkbenchView.COMMUNITY -> state.communityQuery
                            },
                            onQueryChange = {
                                when (state.workbenchView) {
                                    WorkbenchView.MY_APPS -> state.appsQuery = it
                                    WorkbenchView.LIBRARY -> state.libraryQuery = it
                                    WorkbenchView.COMMUNITY -> state.communityQuery = it
                                }
                            },
                            placeholder = when (state.workbenchView) {
                                WorkbenchView.MY_APPS -> "搜索应用"
                                WorkbenchView.LIBRARY -> "搜索图标或分类"
                                WorkbenchView.COMMUNITY -> "搜索社区图标或作者"
                            },
                            useGlass = false,
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    if (state.workbenchView != WorkbenchView.COMMUNITY) {
                        AppearanceQuickBar(state = state)
                    } else {
                        CommunityQuickBar(state = state)
                    }
                }

                Spacer(Modifier.height(if (wideHeader) 2.dp else 4.dp))

                // Integrated editorial underline sub-tabs (flush on bottom hairline)
                when (state.workbenchView) {
                    WorkbenchView.MY_APPS -> WorkbenchSubTabStrip(
                        tabs = listOf(
                            "全部 $allCount",
                            "待适配 $pendingCount",
                            "已自选 $customCount",
                        ),
                        selectedIndex = state.appsFilter.ordinal,
                        onTabSelected = { state.appsFilter = AppsFilter.entries[it] },
                        equalWidth = !wideHeader,
                    )
                    WorkbenchView.LIBRARY -> WorkbenchSubTabStrip(
                        tabs = libraryTabLabels,
                        selectedIndex = selectedLibraryTabIdx,
                        onTabSelected = { idx ->
                            val (mode, sec) = combinedLibraryTabs[idx]
                            state.libraryMode = mode
                            state.librarySection = sec
                        },
                        equalWidth = false,
                    )
                    WorkbenchView.COMMUNITY -> WorkbenchSubTabStrip(
                        tabs = communityStyles.map { it.second },
                        selectedIndex = selectedCommunityStyleIdx,
                        onTabSelected = { idx ->
                            val nextStyle = communityStyles[idx].first
                            state.communityStyleFilter = nextStyle
                            if (state.communityAuthorFilterId != null &&
                                state.communityCatalog.icons.none {
                                    it.authorId == state.communityAuthorFilterId && (nextStyle == null || it.style == nextStyle)
                                }
                            ) {
                                state.communityAuthorFilterId = null
                            }
                        },
                        equalWidth = false,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.divider),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = startPad, end = endPad),
        ) {
            when (state.workbenchView) {
                WorkbenchView.MY_APPS -> MyAppsContent(
                    state = state,
                    contentPadding = innerContentPadding,
                    isExpanded = isExpanded,
                    wideGrid = isExpanded && !showSideDetail,
                    onPickImageFile = onPickImageFile,
                    onSelectApp = { app ->
                        if (state.exportBusy) {
                            state.toast("正在导出中，请先等待完成或取消")
                        } else {
                            state.selectedApp = app
                            if (!isExpanded) state.showAppDetailSheet = true
                        }
                    },
                )
                WorkbenchView.LIBRARY -> LibraryContent(
                    state = state,
                    contentPadding = innerContentPadding,
                    isExpanded = isExpanded,
                    wideGrid = isExpanded && !showSideDetail,
                    onIconClick = { icon ->
                        state.selectedIcon = icon
                        if (!isExpanded) state.showIconDetailSheet = true
                    },
                )
                WorkbenchView.COMMUNITY -> CommunityContent(
                    state = state,
                    contentPadding = innerContentPadding,
                    isExpanded = isExpanded,
                    onQuickUploadLocal = onQuickUploadLocal,
                    onIconClick = { icon ->
                        state.selectedCommunityIcon = icon
                        if (!isExpanded) state.showCommunityDetailSheet = true
                    },
                )
            }
        }
    }
}

@Composable
private fun AppearanceQuickBar(
    state: ToastAppState,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val backdrop = state.effectiveBackdrop()
    val global = state.effectiveGlobalTone()
    val overrideCount = state.toneProfile.overrideCount()
    val customized = (if (state.hasBackdropStudio) backdrop.isEnabled else backdrop.hasOverlay()) ||
        global.hasColorOrFx() ||
        global.scale != IconTone.DEFAULT_SCALE ||
        overrideCount > 0
    val styleText = shortAppearanceSummary(backdrop, global, state.hasBackdropStudio)
    val summaryText = buildString {
        if (!customized) {
            append("预设 · 调色 · 大小")
        } else {
            append(styleText)
            if (global.scale != IconTone.DEFAULT_SCALE) append(" · ${global.scale}%")
            if (overrideCount > 0) append(" · 微调 ${overrideCount} 枚")
        }
    }
    val entryShape = G2RoundedCornerShape(UiRadius.Card)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(UiHeight.QuickBar),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(UiHeight.ActionButton)
                .clip(entryShape)
                .background(if (customized) colors.primary.copy(alpha = 0.11f) else colors.inputSurface)
                .clickable(enabled = !state.exportBusy) { state.openAppearanceStudio() }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ToastTuneIcon(
                size = 16.dp,
                tint = if (customized) colors.primary else colors.textPrimary,
            )
            OrangeText(
                text = "外观工坊",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (customized) colors.primary else colors.textPrimary,
                maxLines = 1,
            )
            OrangeText(
                text = summaryText,
                fontSize = 11.5.sp,
                fontWeight = if (customized) FontWeight.Medium else FontWeight.Normal,
                color = if (customized) colors.primary.copy(alpha = 0.85f) else colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            ToastChevronRightIcon(
                size = 14.dp,
                tint = if (customized) colors.primary.copy(alpha = 0.8f) else colors.textTertiary,
            )
        }
        if (!state.seriesIcons.isEmpty()) {
            OrangeChip(
                label = if (state.enabledSeries.isEmpty()) "系列" else "系列 ${state.enabledSeries.size}",
                selected = state.enabledSeries.isNotEmpty(),
                enabled = !state.exportBusy,
                minHeight = UiHeight.ActionButton,
                cornerRadius = UiRadius.Card,
                onClick = { state.openSeriesCenter() },
            )
        }
        if (Product.SMARTISAN) {
            OrangeChip(
                label = if (state.preferOriginals) "原版·开" else "原版",
                selected = state.preferOriginals,
                enabled = !state.exportBusy,
                minHeight = UiHeight.ActionButton,
                cornerRadius = UiRadius.Card,
                onClick = { state.setPreferOriginalsValue(!state.preferOriginals) },
            )
        }
    }
}

@Composable
private fun CommunityQuickBar(
    state: ToastAppState,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val entryShape = G2RoundedCornerShape(UiRadius.Card)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(UiHeight.QuickBar),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(UiHeight.ActionButton)
                .clip(entryShape)
                .background(colors.primary.copy(alpha = 0.11f))
                .clickable { state.openCommunitySubmit() }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ToastUploadIcon(size = 16.dp, tint = colors.primary)
            OrangeText(
                text = "上传图标",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
                maxLines = 1,
            )
            OrangeText(
                text = "投稿适配 · 分享作品",
                fontSize = 11.5.sp,
                color = colors.primary.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            ToastChevronRightIcon(size = 14.dp, tint = colors.primary.copy(alpha = 0.8f))
        }
        OrangeChip(
            label = "榜单",
            minHeight = UiHeight.ActionButton,
            cornerRadius = UiRadius.Card,
            onClick = { state.showCommunityLeaderboardSheet = true },
        )
        FlushIconButton(
            onClick = { state.refreshCommunityRemote() },
            enabled = !state.communityRefreshing,
            size = UiHeight.ActionButton,
            shape = G2RoundedCornerShape(UiRadius.Card),
        ) {
            ToastRefreshIcon(
                size = 16.dp,
                tint = if (state.communityRefreshing) colors.textTertiary else colors.textPrimary,
            )
        }
    }
}

@Composable
private fun WorkbenchStateContainer(
    liveWallpaper: Boolean,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (liveWallpaper) {
            OrangeCard(
                containerColor = OrangeTheme.colors.cardSurface.copy(alpha = 0.90f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    content()
                }
            }
        } else {
            content()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopIconCell(
    state: ToastAppState,
    label: String,
    key: String?,
    fallbackComponent: String? = null,
    useGlassWall: Boolean,
    lightText: Boolean,
    highlighted: Boolean,
    multiSelect: Boolean = false,
    checked: Boolean = false,
    dotColor: Color? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors
    val tone = state.effectiveToneFor(key)
    val rowBackdrop = state.effectiveBackdropFor(key)
    val cellBg = if (highlighted) {
        if (useGlassWall && lightText) Color.White.copy(alpha = 0.18f) else colors.primary.copy(alpha = 0.12f)
    } else {
        Color.Transparent
    }
    Column(
        modifier = Modifier
            .clip(G2RoundedCornerShape(UiRadius.Card))
            .background(cellBg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.size(58.dp), contentAlignment = Alignment.Center) {
            when {
                key != null && !useGlassWall && useDarkShowcase(rowBackdrop, tone) -> {
                    GlassShowcaseSurface(
                        state = state,
                        allowLiveWindow = false,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(G2RoundedCornerShape(UiRadius.Inner)),
                        contentAlignment = Alignment.Center,
                    ) {
                        ToastIconImage(
                            loader = state.iconLoader,
                            key = key,
                            tone = tone,
                            size = 48.dp,
                            backdrop = rowBackdrop,
                        )
                    }
                }
                key != null -> ToastIconImage(
                    loader = state.iconLoader,
                    key = key,
                    tone = tone,
                    size = 54.dp,
                    backdrop = rowBackdrop,
                )
                fallbackComponent != null -> LauncherDrawableImage(
                    component = fallbackComponent,
                    size = 52.dp,
                    loader = state.iconLoader,
                )
            }

            if (multiSelect) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(
                            if (checked) colors.primary
                            else colors.pageBackground.copy(alpha = 0.72f),
                        )
                        .border(
                            width = 1.2.dp,
                            color = if (checked) colors.primary else colors.textTertiary,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        OrangeText(
                            text = "✓",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimary,
                            lineHeight = 11.sp,
                        )
                    }
                }
            } else if (dotColor != null) {
                val dotBorder = if (useGlassWall && lightText) Color(0xCC0B1426) else colors.pageBackground
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .border(1.dp, dotBorder, CircleShape),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        OrangeText(
            text = label,
            fontSize = 11.5.sp,
            color = if (useGlassWall && lightText) Color.White else colors.textPrimary,
            style = if (useGlassWall && lightText) GlassWallpaperLabelStyle else androidx.compose.ui.text.TextStyle.Default,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private data class AppsFilterResult(
    val visible: List<CustomUiApps.Entry>,
    val pendingIds: Set<String>,
    val allCount: Int,
    val pendingCount: Int,
    val customCount: Int,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PendingAppMaskRow(
    state: ToastAppState,
    app: CustomUiApps.Entry,
    useGlassWall: Boolean,
    highlighted: Boolean,
    multiSelect: Boolean,
    checked: Boolean,
    onPickImageFile: (CustomUiApps.Entry) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val pkgName = remember(app.id) {
        val slash = app.id.indexOf('/')
        if (slash > 0) app.id.substring(0, slash) else app.id
    }
    val cardColor = when {
        highlighted -> colors.primary.copy(alpha = 0.12f)
        useGlassWall -> colors.cardSurface.copy(alpha = 0.90f)
        else -> colors.cardSurface
    }
    val capsuleShape = G2RoundedCornerShape(UiRadius.Inner)
    OrangeCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (highlighted) Modifier.border(1.2.dp, colors.primary, G2RoundedCornerShape(UiRadius.Card))
                else Modifier,
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        containerColor = cardColor,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (multiSelect) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(if (checked) colors.primary else Color.Transparent)
                        .border(
                            width = 1.2.dp,
                            color = if (checked) colors.primary else colors.textTertiary,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        OrangeText(
                            text = "✓",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimary,
                            lineHeight = 11.sp,
                        )
                    }
                }
            }
            LauncherDrawableImage(
                component = app.id,
                size = 42.dp,
                loader = state.iconLoader,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                OrangeText(
                    text = app.label,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                OrangeText(
                    text = pkgName,
                    fontSize = 10.5.sp,
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier
                        .height(UiHeight.ChipCompact)
                        .clip(capsuleShape)
                        .background(colors.primary.copy(alpha = 0.08f))
                        .border(1.dp, colors.primary.copy(alpha = 0.24f), capsuleShape)
                        .clickable(enabled = !state.exportBusy) { state.applyMaskChoice(app) }
                        .padding(start = 3.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MaskedAppPreviewImage(
                        component = app.id,
                        state = state,
                        size = 24.dp,
                    )
                    OrangeText(
                        text = "遮罩",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                OrangeChip(
                    label = "选图",
                    selected = false,
                    minHeight = UiHeight.ChipCompact,
                    enabled = !state.exportBusy,
                    onClick = { state.openQuickPicker(app) },
                )
                OrangeChip(
                    label = "相册",
                    selected = false,
                    minHeight = UiHeight.ChipCompact,
                    enabled = !state.exportBusy,
                    onClick = { onPickImageFile(app) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MyAppsContent(
    state: ToastAppState,
    contentPadding: PaddingValues,
    isExpanded: Boolean,
    wideGrid: Boolean = false,
    onPickImageFile: (CustomUiApps.Entry) -> Unit,
    onSelectApp: (CustomUiApps.Entry) -> Unit,
) {
    val colors = OrangeTheme.colors
    val loaded = state.apps
    val prefer = Product.SMARTISAN && state.preferOriginals
    val choices = state.choices
    val debouncedAppsQuery by produceState(initialValue = state.appsQuery, key1 = state.appsQuery) {
        if (state.appsQuery.isNotEmpty()) delay(120L)
        value = state.appsQuery
    }
    val q = debouncedAppsQuery.trim().lowercase(Locale.ROOT)
    var multiSelect by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(multiSelect) {
        state.myAppsMultiSelect = multiSelect
    }
    DisposableEffect(Unit) {
        onDispose { state.myAppsMultiSelect = false }
    }

    BackHandler(enabled = multiSelect) {
        multiSelect = false
        selectedIds = emptySet()
    }

    val filterResult by produceState(
        initialValue = AppsFilterResult(emptyList(), emptySet(), 0, 0, choices.size),
        loaded,
        prefer,
        choices,
        state.appsFilter,
        q,
    ) {
        if (loaded == null) {
            value = AppsFilterResult(emptyList(), emptySet(), 0, 0, choices.size)
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            var pending = 0
            val pIds = HashSet<String>()
            val out = ArrayList<CustomUiApps.Entry>()
            for (app in loaded.entries) {
                val saved = app.id in choices
                val needs = app.needsAdaptation(saved, prefer)
                if (needs) {
                    pending++
                    pIds.add(app.id)
                }
                val pass = when (state.appsFilter) {
                    AppsFilter.ALL -> true
                    AppsFilter.PENDING -> needs
                    AppsFilter.CUSTOM -> saved
                }
                if (pass && (q.isEmpty() || app.keywords.contains(q))) out.add(app)
            }
            AppsFilterResult(out, pIds, loaded.entries.size, pending, choices.size)
        }
    }
    val (visible, pendingIds, _, _, _) = filterResult

    Column(modifier = Modifier.fillMaxSize()) {
        when {
            state.appsLoading -> {
                WorkbenchStateContainer(state.liveSystemWallpaperActive) {
                    OrangeText("正在读取手机应用…", fontSize = 14.sp, color = colors.textSecondary)
                }
            }
            state.appsError != null -> {
                WorkbenchStateContainer(state.liveSystemWallpaperActive) {
                    OrangeEmptyState(
                        title = "应用列表读取失败",
                        description = state.appsError,
                        actionText = "重新扫描",
                        onAction = { state.ensureAppsLoaded(force = true) },
                    )
                }
            }
            visible.isEmpty() -> {
                WorkbenchStateContainer(state.liveSystemWallpaperActive) {
                    OrangeEmptyState(
                        title = "没有符合条件的应用",
                        description = if (q.isNotEmpty()) "试试其他关键词。" else "切换筛选标签查看全部应用。",
                        icon = { ToastAppsIcon(size = 28.dp, tint = colors.textTertiary) },
                        actionText = if (q.isNotEmpty()) "去系统包查找" else null,
                        onAction = if (q.isNotEmpty()) ({ state.openSystemPackages(state.appsQuery) }) else null,
                    )
                }
            }
            else -> {
                val useGlassWall = state.effectiveShowcaseActive()
                val lightText = state.showcaseUsesLightText()
                val boxedGlassWall = useGlassWall && !state.liveSystemWallpaperActive
                val showcaseShape = G2RoundedCornerShape(UiRadius.Card)
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    val isPendingList = state.appsFilter == AppsFilter.PENDING
                    val contentBody: @Composable () -> Unit = {
                        if (isPendingList) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .orangeOverScroll(),
                                contentPadding = PaddingValues(
                                    start = if (boxedGlassWall) 8.dp else 0.dp,
                                    end = if (boxedGlassWall) 8.dp else 0.dp,
                                    top = 10.dp,
                                    bottom = if (boxedGlassWall) 12.dp else contentPadding.calculateBottomPadding() + (if (multiSelect) 84.dp else 20.dp),
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (pendingIds.isNotEmpty() && !multiSelect) {
                                    item(key = "pending_batch_cta", contentType = "cta") {
                                        OrangeCard(
                                            containerColor = if (useGlassWall) colors.cardSurface.copy(alpha = 0.90f) else colors.primary.copy(alpha = 0.08f),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                OrangeText(
                                                    text = "待适配 ${pendingIds.size} 款",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.primary,
                                                    maxLines = 1,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                OrangeButton(
                                                    onClick = { state.applyMaskChoicesBatch(visible) },
                                                    enabled = !state.exportBusy && visible.isNotEmpty(),
                                                    style = OrangeButtonStyle.Secondary,
                                                    minHeight = 32.dp,
                                                    cornerRadius = UiRadius.Inner,
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                ) {
                                                    OrangeText("全部套遮罩", fontSize = 12.sp, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
                                                }
                                                OrangeButton(
                                                    onClick = { state.openFeedback(redrawOnly = false, preselectedAppIds = pendingIds) },
                                                    enabled = !state.exportBusy,
                                                    style = OrangeButtonStyle.Primary,
                                                    minHeight = 32.dp,
                                                    cornerRadius = UiRadius.Inner,
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                ) {
                                                    OrangeText("申请适配", fontSize = 12.sp, color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                        }
                                    }
                                }
                                listItems(visible, key = { it.id }, contentType = { "pending_row" }) { app ->
                                    val isSelected = state.selectedApp?.id == app.id && isExpanded
                                    val isChecked = app.id in selectedIds
                                    PendingAppMaskRow(
                                        state = state,
                                        app = app,
                                        useGlassWall = useGlassWall,
                                        highlighted = (multiSelect && isChecked) || isSelected,
                                        multiSelect = multiSelect,
                                        checked = isChecked,
                                        onPickImageFile = onPickImageFile,
                                        onClick = {
                                            if (multiSelect) {
                                                selectedIds = if (isChecked) selectedIds - app.id else selectedIds + app.id
                                            } else {
                                                onSelectApp(app)
                                            }
                                        },
                                        onLongClick = {
                                            if (!multiSelect) {
                                                multiSelect = true
                                                selectedIds = setOf(app.id)
                                            }
                                        },
                                    )
                                }
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = if (wideGrid) 84.dp else 78.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .orangeOverScroll(),
                                contentPadding = PaddingValues(
                                    start = if (boxedGlassWall) 8.dp else 0.dp,
                                    end = if (boxedGlassWall) 8.dp else 0.dp,
                                    top = 10.dp,
                                    bottom = if (boxedGlassWall) 12.dp else contentPadding.calculateBottomPadding() + (if (multiSelect) 84.dp else 20.dp),
                                ),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (state.appsFilter == AppsFilter.CUSTOM && choices.isNotEmpty() && !multiSelect) {
                                    item(key = "custom_clear_cta", span = { GridItemSpan(maxLineSpan) }, contentType = "cta") {
                                        OrangeCard(
                                            containerColor = if (useGlassWall) colors.cardSurface.copy(alpha = 0.88f) else colors.destructive.copy(alpha = 0.08f),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                OrangeText(
                                                    text = "已自定义 ${choices.size} 款应用图标",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.textPrimary,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                OrangeButton(
                                                    onClick = { state.showClearAllChoicesConfirm = true },
                                                    enabled = !state.exportBusy,
                                                    style = OrangeButtonStyle.Destructive,
                                                    minHeight = 32.dp,
                                                    cornerRadius = UiRadius.Inner,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                ) {
                                                    OrangeText("全部恢复默认", fontSize = 12.sp, color = colors.destructive, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                        }
                                    }
                                }

                                items(visible, key = { it.id }, contentType = { "app_cell" }) { app ->
                                    val saved = app.id in choices
                                    val seriesHit = !saved && app.isSeriesReplaced(state.enabledSeries)
                                    val key = if (saved) choices[app.id] else app.key(prefer, state.enabledSeries)
                                    val hasOverride = state.toneProfile.hasOverride(key)
                                    val markedRedraw = key != null && key.startsWith("t/") && state.hasRedraw(key.substring(2))
                                    val isSelected = state.selectedApp?.id == app.id && isExpanded
                                    val isChecked = app.id in selectedIds
                                    val dotColor = when {
                                        markedRedraw || key == null -> colors.destructive
                                        saved || hasOverride || seriesHit -> colors.primary
                                        else -> null
                                    }
                                    DesktopIconCell(
                                        state = state,
                                        label = app.label,
                                        key = key,
                                        fallbackComponent = app.id,
                                        useGlassWall = useGlassWall,
                                        lightText = lightText,
                                        highlighted = (multiSelect && isChecked) || isSelected,
                                        multiSelect = multiSelect,
                                        checked = isChecked,
                                        dotColor = dotColor,
                                        onClick = {
                                            if (multiSelect) {
                                                selectedIds = if (isChecked) selectedIds - app.id else selectedIds + app.id
                                            } else {
                                                onSelectApp(app)
                                            }
                                        },
                                        onLongClick = {
                                            if (!multiSelect) {
                                                multiSelect = true
                                                selectedIds = setOf(app.id)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (boxedGlassWall) {
                        GlassShowcaseSurface(
                            state = state,
                            allowLiveWindow = false,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 8.dp, bottom = if (multiSelect) 84.dp else contentPadding.calculateBottomPadding() + 8.dp)
                                .clip(showcaseShape)
                                .border(
                                    1.dp,
                                    if (lightText) Color.White.copy(alpha = 0.14f) else colors.divider,
                                    showcaseShape,
                                ),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            contentBody()
                        }
                    } else {
                        contentBody()
                    }

                    if (multiSelect) {
                        val barShape = G2RoundedCornerShape(UiRadius.Card)
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .padding(bottom = contentPadding.calculateBottomPadding() + 10.dp)
                                .orangeGlass(
                                    level = OrangeGlassLevel.L2,
                                    shape = barShape,
                                    cornerRadius = UiRadius.Card,
                                )
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrangeText(
                                    text = "已选 ${selectedIds.size} 款",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeButton(
                                    onClick = {
                                        multiSelect = false
                                        selectedIds = emptySet()
                                    },
                                    style = OrangeButtonStyle.Secondary,
                                    minHeight = 34.dp,
                                    cornerRadius = UiRadius.Inner,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    OrangeText("取消", fontSize = 12.sp, color = colors.buttonGrayText)
                                }
                                OrangeButton(
                                    onClick = {
                                        val snap = selectedIds
                                        multiSelect = false
                                        selectedIds = emptySet()
                                        state.openFeedback(redrawOnly = false, preselectedAppIds = snap)
                                    },
                                    enabled = selectedIds.isNotEmpty(),
                                    style = OrangeButtonStyle.Primary,
                                    minHeight = 34.dp,
                                    cornerRadius = UiRadius.Inner,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                ) {
                                    OrangeText("申请适配", fontSize = 12.sp, color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun libraryCombinedTabs(state: ToastAppState): List<Pair<LibraryMode, String>> = buildList {
    add(LibraryMode.ORIGINAL to TOAST_ALL)
    add(LibraryMode.GENERIC to TOAST_ALL)
    if (Product.SMARTISAN) add(LibraryMode.SMARTISAN to TOAST_ALL)
    add(LibraryMode.FAVORITES to TOAST_ALL)
    state.libraryCategories.forEach { add(LibraryMode.ORIGINAL to it) }
}

@Composable
private fun LibraryContent(
    state: ToastAppState,
    contentPadding: PaddingValues,
    isExpanded: Boolean,
    onIconClick: (ToastIconEntry) -> Unit,
    showCategoryTabs: Boolean = false,
    wideGrid: Boolean = false,
) {
    val colors = OrangeTheme.colors
    val combinedTabs = remember(state.libraryCategories, state.availableLibraryModes) {
        libraryCombinedTabs(state)
    }
    val tabLabels = remember(combinedTabs) {
        combinedTabs.map { (mode, sec) -> if (mode == LibraryMode.ORIGINAL) sec else mode.label }
    }
    val effectiveSection = if (state.libraryMode == LibraryMode.ORIGINAL) state.librarySection else TOAST_ALL
    val selectedCombinedIdx = combinedTabs.indexOfFirst { (mode, sec) ->
        mode == state.libraryMode && (mode != LibraryMode.ORIGINAL || sec == effectiveSection)
    }.coerceAtLeast(0)
    val debouncedQuery by produceState(initialValue = state.libraryQuery, key1 = state.libraryQuery) {
        if (state.libraryQuery.isNotEmpty()) delay(150L)
        value = state.libraryQuery
    }
    val items by produceState<List<ToastIconEntry>>(
        initialValue = emptyList(),
        state.library,
        state.libraryMode,
        effectiveSection,
        debouncedQuery,
        state.favVersion,
    ) {
        value = withContext(Dispatchers.Default) {
            state.filteredLibrary(state.libraryMode, effectiveSection, debouncedQuery)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (showCategoryTabs && tabLabels.size > 1) {
            WorkbenchSubTabStrip(
                tabs = tabLabels,
                selectedIndex = selectedCombinedIdx,
                onTabSelected = { idx ->
                    val (mode, sec) = combinedTabs[idx]
                    state.libraryMode = mode
                    state.librarySection = sec
                },
                equalWidth = false,
            )
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.divider))
        }
        if (Product.SMARTISAN && state.libraryMode == LibraryMode.SMARTISAN) {
            Spacer(Modifier.height(8.dp))
            OrangeBannerTip(message = TOAST_COPYRIGHT, tone = OrangeBannerTone.Info)
        }

        when {
            state.libraryLoading -> {
                WorkbenchStateContainer(state.liveSystemWallpaperActive) {
                    OrangeText("正在读取图标…", color = colors.textSecondary, fontSize = 14.sp)
                }
            }
            state.libraryError != null -> {
                WorkbenchStateContainer(state.liveSystemWallpaperActive) {
                    OrangeEmptyState(
                        title = "图标读取失败",
                        description = state.libraryError,
                        actionText = "重试",
                        onAction = { state.loadLibraryAsync() },
                    )
                }
            }
            items.isEmpty() -> {
                WorkbenchStateContainer(state.liveSystemWallpaperActive) {
                    OrangeEmptyState(
                        title = if (state.libraryMode == LibraryMode.FAVORITES) "还没有收藏图标" else "没有找到图标",
                        description = if (state.libraryMode == LibraryMode.FAVORITES) "点开任意图标即可收藏到这里。" else "试试切换分类或更换关键词。",
                        icon = { ToastGridIcon(size = 28.dp, tint = colors.textTertiary) },
                    )
                }
            }
            else -> {
                val activeBackdrop = state.effectiveBackdrop()
                val useGlassWall = state.effectiveShowcaseActive() &&
                    !(state.libraryMode == LibraryMode.SMARTISAN && !activeBackdrop.official && !state.effectiveGlobalTone().official)
                val boxedGlassWall = useGlassWall && !state.liveSystemWallpaperActive
                val lightText = state.showcaseUsesLightText()
                val showcaseShape = G2RoundedCornerShape(UiRadius.Card)
                val gridBody: @Composable () -> Unit = {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = if (wideGrid) 84.dp else 78.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .orangeOverScroll(),
                        contentPadding = PaddingValues(
                            start = if (boxedGlassWall) 8.dp else 0.dp,
                            end = if (boxedGlassWall) 8.dp else 0.dp,
                            top = 10.dp,
                            bottom = if (boxedGlassWall) 12.dp else contentPadding.calculateBottomPadding() + 20.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items,
                            key = { "${state.libraryMode}:${it.officialOnly}:${it.id}:${it.original}" },
                            contentType = { "icon_cell" },
                        ) { icon ->
                            val isOrig = state.isOriginal(icon)
                            val key = state.libraryPreviewKey(icon)
                            val hasOverride = state.toneProfile.hasOverride(key)
                            val markedRedraw = !isOrig && state.hasRedraw(icon.id)
                            val isSelected = state.selectedIcon?.id == icon.id && isExpanded
                            val dotColor = when {
                                markedRedraw -> colors.destructive
                                hasOverride -> colors.primary
                                else -> null
                            }
                            DesktopIconCell(
                                state = state,
                                label = icon.shortLabel,
                                key = key,
                                useGlassWall = useGlassWall,
                                lightText = lightText,
                                highlighted = isSelected,
                                dotColor = dotColor,
                                onClick = { onIconClick(icon) },
                            )
                        }
                    }
                }
                if (boxedGlassWall) {
                    GlassShowcaseSurface(
                        state = state,
                        allowLiveWindow = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 8.dp)
                            .clip(showcaseShape)
                            .border(
                                1.dp,
                                if (lightText) Color.White.copy(alpha = 0.14f) else colors.divider,
                                showcaseShape,
                            ),
                        contentAlignment = Alignment.TopStart,
                    ) {
                        gridBody()
                    }
                } else {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        gridBody()
                    }
                }
            }
        }
    }
}

/** Minimal pure library picker screen used when launched from a third-party launcher's icon picker intent. */
@Composable
internal fun LauncherPickerScreen(
    state: ToastAppState,
    contentPadding: PaddingValues,
    onPickForLauncher: (ToastIconEntry) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.pageBackground)
            .padding(
                start = contentPadding.calculateStartPadding(layoutDir) + 16.dp,
                top = contentPadding.calculateTopPadding() + 4.dp,
                end = contentPadding.calculateEndPadding(layoutDir) + 16.dp,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(UiHeight.TopBar),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToastIconImage(state.iconLoader, "t/toast_self", null, 28.dp)
            OrangeText(
                text = "选择图标",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            val origCount = remember(state.library) { state.library.count { !it.officialOnly } }
            OrangeTag(text = "$origCount", tone = OrangeTagTone.Neutral)
        }
        Spacer(Modifier.height(6.dp))
        OrangeSearchBar(
            query = state.libraryQuery,
            onQueryChange = { state.libraryQuery = it },
            placeholder = "搜索图标、分类或包名",
            useGlass = false,
        )
        Spacer(Modifier.height(6.dp))
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            LibraryContent(
                state = state,
                contentPadding = contentPadding,
                isExpanded = false,
                onIconClick = onPickForLauncher,
                showCategoryTabs = true,
            )
        }
    }
}
