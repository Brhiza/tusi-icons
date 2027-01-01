package com.alice.tusi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.CatalogSearchIndex
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconSearchEngine
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.LibrarySearchResult
import com.alice.tusi.catalog.OriginalsCatalogStore
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.catalog.styleOrderIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.OneClickAdaptEngine
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeCheckbox
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField

private enum class AppReplaceFilter(val label: String) {
    PENDING("待适配"),
    ALL("全部"),
    REPLACED("已替换"),
}

private enum class ReplaceSheetTab(val label: String) {
    CROSS_STYLE("跨风格"),
    ORIGINALS("原版"),
    LIBRARY("图库"),
    GENERIC("通用"),
    COMMUNITY("社区"),
}

@Composable
internal fun AppsReplaceTab(
    hub: HubState,
    startPad: Dp,
    endPad: Dp,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val recipe = hub.activeRecipe
    val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
    val origLabel = OriginalsCatalogStore.originalsLabelForStyle(primaryStyle)
    val preferOriginals = recipe.preferOriginalsFor(primaryStyle)

    val sessionHandled = hub.sessionHandledPending[primaryStyle].orEmpty()

    val counts = remember(hub.installedApps, recipe, catalog, mapping, primaryStyle, origLabel) {
        val ov = recipe.overridesFor(primaryStyle)
        var unadapted = 0
        var replaced = 0
        var origHits = 0
        hub.installedApps.forEach { app ->
            if (ov.containsKey(app.flatComponent)) replaced++
            val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
            if (src is ResolvedIconSource.Unadapted) unadapted++
            if (origLabel != null) {
                val did = mapping.resolveDrawable(app.flatComponent, app.packageName)
                val baseId = did?.let { mapping.resolveBaseDrawable(it) }
                if (OriginalsCatalogStore.resolveDefaultOriginalRef(primaryStyle, did, baseId) != null) {
                    origHits++
                }
            }
        }
        Triple(unadapted, replaced, origHits)
    }
    val (unadaptedCount, replacedCount, deviceOrigHits) = counts
    val showPendingTab = unadaptedCount > 0 || sessionHandled.isNotEmpty()

    val visibleFilters = remember(showPendingTab) {
        if (showPendingTab) {
            listOf(AppReplaceFilter.PENDING, AppReplaceFilter.ALL, AppReplaceFilter.REPLACED)
        } else {
            listOf(AppReplaceFilter.ALL, AppReplaceFilter.REPLACED)
        }
    }

    var activeFilter by remember(primaryStyle) {
        mutableStateOf(if (showPendingTab) AppReplaceFilter.PENDING else AppReplaceFilter.ALL)
    }
    LaunchedEffect(showPendingTab) {
        if (!showPendingTab && activeFilter == AppReplaceFilter.PENDING) {
            activeFilter = AppReplaceFilter.ALL
        }
    }

    var showSearch by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var darkPreview by remember { mutableStateOf(false) }

    val searchIndex = remember(catalog) { IconSearchEngine.buildIndex(catalog) }

    val displayedApps by produceState(
        initialValue = emptyList<InstalledAppEntry>(),
        hub.installedApps,
        recipe,
        catalog,
        mapping,
        searchIndex,
        search,
        activeFilter,
        primaryStyle,
        sessionHandled,
    ) {
        val q = search.trim()
        if (q.isNotEmpty()) delay(150L)
        value = withContext(Dispatchers.Default) {
            val ov = recipe.overridesFor(primaryStyle)
            val filtered = hub.installedApps.filter { app ->
                when (activeFilter) {
                    AppReplaceFilter.PENDING -> {
                        val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                        src is ResolvedIconSource.Unadapted || app.flatComponent in sessionHandled
                    }
                    AppReplaceFilter.REPLACED -> ov.containsKey(app.flatComponent)
                    AppReplaceFilter.ALL -> true
                }
            }
            IconSearchEngine.searchInstalledApps(
                apps = filtered,
                query = q,
                catalog = catalog,
                mapping = mapping,
                searchIndex = searchIndex,
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(visibleFilters, key = { it.name }) { filter ->
                    val count = when (filter) {
                        AppReplaceFilter.PENDING -> unadaptedCount
                        AppReplaceFilter.ALL -> hub.installedApps.size
                        AppReplaceFilter.REPLACED -> replacedCount
                    }
                    OrangeChip(
                        label = "${filter.label} $count",
                        selected = activeFilter == filter,
                        minHeight = 28.dp,
                        cornerRadius = 9.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                        onClick = {
                            if (filter != AppReplaceFilter.PENDING && unadaptedCount == 0) {
                                hub.clearSessionHandledPending(primaryStyle)
                            }
                            activeFilter = filter
                        },
                    )
                }
            }
            if (activeFilter != AppReplaceFilter.PENDING) {
                OrangeChip(
                    label = if (darkPreview) "深底" else "浅底",
                    selected = darkPreview,
                    minHeight = 28.dp,
                    cornerRadius = 9.dp,
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                    onClick = { darkPreview = !darkPreview },
                )
            }
            OrangeIconButton(
                onClick = {
                    showSearch = !showSearch
                    if (!showSearch) search = ""
                },
                size = 28.dp,
                modifier = Modifier.size(28.dp),
            ) {
                SearchIcon(tint = if (showSearch) colors.primary else colors.textPrimary, size = 15.dp)
            }
        }

        if (origLabel != null && deviceOrigHits > 0) {
            Spacer(Modifier.height(4.dp))
            OrangeCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad),
                containerColor = if (preferOriginals) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                onClick = { hub.togglePreferOriginals(!preferOriginals) },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        OrangeText(
                            text = "优先$origLabel",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (preferOriginals) colors.primary else colors.textPrimary,
                            maxLines = 1,
                        )
                        OrangeText(
                            text = "命中 $deviceOrigHits 款",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                        )
                    }
                    OrangeCheckbox(
                        checked = preferOriginals,
                        onCheckedChange = { on -> hub.togglePreferOriginals(on) },
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showSearch,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            OrangeTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = "搜索应用、别名、拼音或包名",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 5.dp),
            )
        }

        Spacer(Modifier.height(4.dp))

        if (displayedApps.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(
                    title = if (activeFilter == AppReplaceFilter.PENDING && unadaptedCount == 0) "已全部适配" else "无匹配应用",
                    actionText = if (activeFilter != AppReplaceFilter.ALL) "查看全部" else if (hub.lastAutoAdaptBackup != null) "撤销自动适配" else null,
                    onAction = if (activeFilter != AppReplaceFilter.ALL) {
                        { activeFilter = AppReplaceFilter.ALL }
                    } else if (hub.lastAutoAdaptBackup != null) {
                        { hub.undoLastAutoAdapt() }
                    } else {
                        null
                    },
                )
            }
        } else if (activeFilter == AppReplaceFilter.PENDING) {
            val remainingApps = displayedApps.filter {
                CustomApkPacker.resolveSourceForApp(it, recipe, catalog, mapping) is ResolvedIconSource.Unadapted
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 330.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, top = 0.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                item(key = "pending_batch_cta", span = { GridItemSpan(maxLineSpan) }) {
                    OrangeCard(
                        containerColor = colors.primary.copy(alpha = 0.08f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                OrangeText(
                                    text = if (unadaptedCount > 0) "待适配 $unadaptedCount 款" else "已全部处理，可核对效果",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primary,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (hub.lastAutoAdaptBackup != null) {
                                        OrangeButton(
                                            text = "撤销",
                                            style = OrangeButtonStyle.Ghost,
                                            minHeight = 24.dp,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(24.dp),
                                            onClick = { hub.undoLastAutoAdapt() },
                                        )
                                    }
                                    if (unadaptedCount == 0 && sessionHandled.isNotEmpty()) {
                                        OrangeButton(
                                            text = "完成",
                                            style = OrangeButtonStyle.Ghost,
                                            minHeight = 24.dp,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(24.dp),
                                            onClick = {
                                                hub.clearSessionHandledPending(primaryStyle)
                                                activeFilter = AppReplaceFilter.ALL
                                            },
                                        )
                                    }
                                }
                            }
                            if (remainingApps.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OrangeButton(
                                        text = "申请适配",
                                        minHeight = 30.dp,
                                        cornerRadius = 8.dp,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(30.dp),
                                        onClick = { hub.showFeedbackSheet = true },
                                    )
                                    OrangeButton(
                                        text = "智能匹配",
                                        style = OrangeButtonStyle.Secondary,
                                        minHeight = 30.dp,
                                        cornerRadius = 8.dp,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(30.dp),
                                        onClick = { hub.oneClickAdaptUnadapted() },
                                    )
                                    OrangeButton(
                                        text = "套遮罩",
                                        style = OrangeButtonStyle.Ghost,
                                        minHeight = 30.dp,
                                        cornerRadius = 8.dp,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier.height(30.dp),
                                        onClick = { hub.applyMaskChoicesBatch(remainingApps) },
                                    )
                                }
                            }
                        }
                    }
                }

                items(displayedApps, key = { it.flatComponent }) { app ->
                    val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                    PendingAppRow(
                        hub = hub,
                        app = app,
                        resolvedSrc = src,
                        primaryStyleId = recipe.primaryStyleId,
                        appearanceCode = recipe.appearanceCode,
                        onOpenGeneric = {
                            hub.pendingReplaceInitialTab = 2
                            hub.pendingCompareApp = app
                        },
                        onOpenLibrary = {
                            hub.pendingReplaceInitialTab = 1
                            hub.pendingCompareApp = app
                        },
                        onApplyMask = { hub.applyMaskChoice(app) },
                        onUndo = {
                            hub.setAppOverride(app.flatComponent, null)
                            hub.unmarkHandledInPending(app.flatComponent)
                        },
                        onRowClick = {
                            hub.pendingReplaceInitialTab = -1
                            hub.pendingCompareApp = app
                        },
                    )
                }
            }
        } else {
            val gridBg = if (darkPreview) Color(0xFF14171C) else Color.Transparent
            val badgeBorder = if (darkPreview) Color(0xFF14171C) else colors.pageBackground
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 68.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(gridBg)
                    .orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, top = 2.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                items(displayedApps, key = { it.flatComponent }) { app ->
                    val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                    val hasOverride = recipe.overridesFor(primaryStyle).containsKey(app.flatComponent)
                    val unadapted = src is ResolvedIconSource.Unadapted
                    Column(
                        modifier = Modifier
                            .clip(G2RoundedCornerShape(12.dp))
                            .clickable { hub.pendingCompareApp = app }
                            .padding(horizontal = 2.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            when (src) {
                                is ResolvedIconSource.RemoteAsset -> HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = src.key.styleId,
                                    iconId = src.key.iconId,
                                    kind = src.key.kind,
                                    size = 46.dp,
                                    fallbackText = app.label,
                                    darkPlate = darkPreview,
                                )
                                is ResolvedIconSource.LocalFile -> LocalCustomIconImage(
                                    hub.studioRepo,
                                    src.fileName,
                                    46.dp,
                                )
                                is ResolvedIconSource.MaskedOriginal -> MaskedAppPreviewImage(
                                    packageName = app.packageName,
                                    primaryStyleId = recipe.primaryStyleId,
                                    appearanceCode = recipe.appearanceCode,
                                    size = 46.dp,
                                )
                                else -> SystemAppIconImage(app.packageName, 46.dp)
                            }
                            if (hasOverride) {
                                SelectionCheckBadge(
                                    checked = true,
                                    borderColor = badgeBorder,
                                    modifier = Modifier.offset(x = 3.dp, y = (-3).dp),
                                    size = 16.dp,
                                )
                            } else if (unadapted) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFE07A4B))
                                        .border(1.2.dp, badgeBorder, CircleShape),
                                )
                            }
                        }
                        OrangeText(
                            text = app.label,
                            fontSize = 10.5.sp,
                            color = if (darkPreview) Color(0xFFEDEFF2) else colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingAppRow(
    hub: HubState,
    app: InstalledAppEntry,
    resolvedSrc: ResolvedIconSource,
    primaryStyleId: String,
    appearanceCode: String,
    onOpenGeneric: () -> Unit,
    onOpenLibrary: () -> Unit,
    onApplyMask: () -> Unit,
    onUndo: () -> Unit,
    onRowClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val handled = resolvedSrc !is ResolvedIconSource.Unadapted
    OrangeCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick),
        containerColor = if (handled) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 5.dp),
    ) {
        if (handled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                SystemAppIconImage(app.packageName, 24.dp)
                OrangeText("→", fontSize = 11.sp, color = colors.textTertiary, fontWeight = FontWeight.Bold)
                Box(contentAlignment = Alignment.TopEnd) {
                    when (resolvedSrc) {
                        is ResolvedIconSource.RemoteAsset -> HybridIconImage(
                            assetStore = hub.assetStore,
                            styleId = resolvedSrc.key.styleId,
                            iconId = resolvedSrc.key.iconId,
                            kind = resolvedSrc.key.kind,
                            size = 32.dp,
                            fallbackText = app.label,
                        )
                        is ResolvedIconSource.LocalFile -> LocalCustomIconImage(hub.studioRepo, resolvedSrc.fileName, 32.dp)
                        is ResolvedIconSource.MaskedOriginal -> MaskedAppPreviewImage(
                            packageName = app.packageName,
                            primaryStyleId = primaryStyleId,
                            appearanceCode = appearanceCode,
                            size = 32.dp,
                        )
                        else -> SystemAppIconImage(app.packageName, 32.dp)
                    }
                    SelectionCheckBadge(
                        checked = true,
                        borderColor = colors.cardSurface,
                        modifier = Modifier.offset(x = 3.dp, y = (-3).dp),
                        size = 14.dp,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    OrangeText(
                        text = app.label,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val tag = when (resolvedSrc) {
                        is ResolvedIconSource.MaskedOriginal -> "已套遮罩"
                        is ResolvedIconSource.LocalFile -> "自定义图"
                        is ResolvedIconSource.RemoteAsset -> if (resolvedSrc.key.iconId.startsWith("generic_")) "通用图标" else "图库图标"
                        ResolvedIconSource.KeepOriginal -> "保留原标"
                        ResolvedIconSource.Unadapted -> ""
                    }
                    if (tag.isNotEmpty()) {
                        OrangeText(text = tag, fontSize = 10.sp, color = colors.primary, maxLines = 1)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    OrangeChip(
                        label = "重选",
                        selected = false,
                        minHeight = 26.dp,
                        cornerRadius = 8.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                        onClick = onRowClick,
                    )
                    OrangeChip(
                        label = "撤销",
                        selected = false,
                        containerColor = Color.Transparent,
                        contentColor = colors.primary,
                        borderColor = Color.Transparent,
                        minHeight = 26.dp,
                        cornerRadius = 8.dp,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                        onClick = onUndo,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                SystemAppIconImage(app.packageName, 32.dp)
                OrangeText(
                    text = app.label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    OrangeChip(
                        label = "通用",
                        selected = false,
                        minHeight = 26.dp,
                        cornerRadius = 8.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                        onClick = onOpenGeneric,
                    )
                    OrangeChip(
                        label = "图库",
                        selected = false,
                        minHeight = 26.dp,
                        cornerRadius = 8.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                        onClick = onOpenLibrary,
                    )
                    OrangeChip(
                        label = "遮罩",
                        selected = false,
                        containerColor = Color.Transparent,
                        contentColor = colors.textSecondary,
                        borderColor = Color.Transparent,
                        minHeight = 26.dp,
                        cornerRadius = 8.dp,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                        onClick = onApplyMask,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppIconReplaceSheet(
    hub: HubState,
    app: InstalledAppEntry,
    onPickLocalIcon: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val recipe = hub.activeRecipe
    val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
    val origLabel = OriginalsCatalogStore.originalsLabelForStyle(primaryStyle)
    val origCopyright = OriginalsCatalogStore.originalsCopyrightForStyle(primaryStyle)

    val drawableId = mapping.resolveDrawable(app.flatComponent, app.packageName)
    val baseDrawableId = drawableId?.let { mapping.resolveBaseDrawable(it) }
    val item = drawableId?.let { catalog.itemById[it] ?: catalog.itemById[baseDrawableId] }
    val isSelfDrawable = item == null && drawableId == "toast_self"
    val defaultOrigRef = remember(primaryStyle, drawableId, baseDrawableId, origLabel) {
        if (origLabel != null) OriginalsCatalogStore.resolveDefaultOriginalRef(primaryStyle, drawableId, baseDrawableId)
        else null
    }
    val currentSrc = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)

    val sheetTabs = remember(origLabel) {
        if (origLabel != null) {
            listOf(
                ReplaceSheetTab.CROSS_STYLE,
                ReplaceSheetTab.ORIGINALS,
                ReplaceSheetTab.LIBRARY,
                ReplaceSheetTab.GENERIC,
                ReplaceSheetTab.COMMUNITY,
            )
        } else {
            listOf(
                ReplaceSheetTab.CROSS_STYLE,
                ReplaceSheetTab.LIBRARY,
                ReplaceSheetTab.GENERIC,
                ReplaceSheetTab.COMMUNITY,
            )
        }
    }

    val initialTab = remember(app.flatComponent, hub.pendingReplaceInitialTab, item != null, isSelfDrawable) {
        when (hub.pendingReplaceInitialTab) {
            0 -> ReplaceSheetTab.CROSS_STYLE
            1 -> ReplaceSheetTab.LIBRARY
            2 -> ReplaceSheetTab.GENERIC
            3 -> ReplaceSheetTab.COMMUNITY
            else -> if (item != null || defaultOrigRef != null || isSelfDrawable) ReplaceSheetTab.CROSS_STYLE else ReplaceSheetTab.GENERIC
        }
    }
    var selectedTab by remember(app.flatComponent, initialTab) { mutableStateOf(initialTab) }
    val selectedTabIndex = sheetTabs.indexOf(selectedTab).coerceAtLeast(0)

    var libraryStyleId by remember(recipe.primaryStyleId) { mutableStateOf(recipe.primaryStyleId) }
    var libraryQuery by remember { mutableStateOf("") }
    var originalsQuery by remember { mutableStateOf("") }
    var genericQuery by remember { mutableStateOf("") }
    var communityQuery by remember { mutableStateOf("") }
    val orderedPacks = remember(catalog.packs) { catalog.packs.sortedBy { styleOrderIndex(it.id) } }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = {
            hub.pendingReplaceInitialTab = -1
            hub.pendingCompareApp = null
        },
        title = app.label,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (currentSrc) {
                    is ResolvedIconSource.RemoteAsset -> HybridIconImage(
                        assetStore = hub.assetStore,
                        styleId = currentSrc.key.styleId,
                        iconId = currentSrc.key.iconId,
                        kind = currentSrc.key.kind,
                        size = 52.dp,
                        fallbackText = app.label,
                    )
                    is ResolvedIconSource.LocalFile -> LocalCustomIconImage(hub.studioRepo, currentSrc.fileName, 52.dp)
                    is ResolvedIconSource.MaskedOriginal -> MaskedAppPreviewImage(
                        packageName = app.packageName,
                        primaryStyleId = recipe.primaryStyleId,
                        appearanceCode = recipe.appearanceCode,
                        size = 48.dp,
                    )
                    else -> SystemAppIconImage(app.packageName, 48.dp)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val tagText = when (currentSrc) {
                        is ResolvedIconSource.RemoteAsset -> when (currentSrc.key.kind) {
                            IconAssetKind.ORIGINAL -> OriginalsCatalogStore.originalsLabelForStyle(currentSrc.key.styleId) ?: "原版"
                            IconAssetKind.SERIES -> "${catalog.packById[currentSrc.key.styleId]?.shortName ?: currentSrc.key.styleId}·系"
                            IconAssetKind.MAIN -> catalog.packById[currentSrc.key.styleId]?.shortName ?: currentSrc.key.styleId
                        }
                        is ResolvedIconSource.LocalFile -> "自定义图片"
                        is ResolvedIconSource.MaskedOriginal -> "已套遮罩"
                        ResolvedIconSource.KeepOriginal -> "保留原标"
                        ResolvedIconSource.Unadapted -> "未适配"
                    }
                    OrangeTag(
                        text = tagText,
                        tone = if (currentSrc is ResolvedIconSource.Unadapted) OrangeTagTone.Warning else OrangeTagTone.Primary,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeChip(label = "上传图片", minHeight = 32.dp, onClick = onPickLocalIcon)
                OrangeChip(
                    label = "遮罩",
                    minHeight = 32.dp,
                    onClick = {
                        hub.applyMaskChoice(app)
                        hub.pendingCompareApp = null
                    },
                )
                OrangeChip(
                    label = "保留原标",
                    minHeight = 32.dp,
                    onClick = {
                        hub.setAppOverride(app.flatComponent, IconOverride.KeepOriginal)
                        hub.pendingCompareApp = null
                    },
                )
                if (currentSrc is ResolvedIconSource.RemoteAsset) {
                    OrangeChip(
                        label = "存 PNG",
                        minHeight = 32.dp,
                        onClick = {
                            hub.pendingSingleExportIcon = Triple(
                                currentSrc.key.styleId,
                                currentSrc.key.iconId,
                                currentSrc.key.kind,
                            )
                            hub.pendingCompareApp = null
                            onSaveSingleIcon("${currentSrc.key.styleId}_${currentSrc.key.iconId}.png")
                        },
                    )
                }
                if (recipe.overridesFor(primaryStyle).containsKey(app.flatComponent)) {
                    OrangeChip(
                        label = "恢复默认",
                        selected = true,
                        minHeight = 32.dp,
                        onClick = {
                            hub.setAppOverride(app.flatComponent, null)
                            hub.pendingCompareApp = null
                        },
                    )
                }
            }

            OrangeSegmentedTabRow(
                tabs = sheetTabs.map { it.label },
                selectedIndex = selectedTabIndex,
                onTabSelected = { idx -> sheetTabs.getOrNull(idx)?.let { selectedTab = it } },
                accentSelected = true,
                height = 34.dp,
                cornerRadius = 10.dp,
                modifier = Modifier.fillMaxWidth(),
            )

            when (selectedTab) {
                ReplaceSheetTab.CROSS_STYLE -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll(),
                    ) {
                        if (item == null && defaultOrigRef == null && !isSelfDrawable) {
                            OrangeText(
                                text = "当前应用未收录，可在「图库」「通用」「社区」选择或上传图片",
                                fontSize = 12.5.sp,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(vertical = 20.dp),
                            )
                        } else {
                            val tileShape = G2RoundedCornerShape(12.dp)
                            val crossTiles = buildList<@Composable () -> Unit> {
                                if (origLabel != null && defaultOrigRef != null) {
                                    val isOrigActive = currentSrc is ResolvedIconSource.RemoteAsset &&
                                        currentSrc.key.kind == IconAssetKind.ORIGINAL &&
                                        currentSrc.key.iconId == defaultOrigRef
                                    add {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(tileShape)
                                                .background(if (isOrigActive) colors.primary.copy(alpha = 0.1f) else Color.Transparent)
                                                .border(
                                                    width = if (isOrigActive) 1.5.dp else 0.dp,
                                                    color = if (isOrigActive) colors.primary else Color.Transparent,
                                                    shape = tileShape,
                                                )
                                                .clickable {
                                                    hub.setAppOverride(
                                                        app.flatComponent,
                                                        IconOverride.OriginalIcon(primaryStyle, defaultOrigRef),
                                                    )
                                                    hub.pendingCompareApp = null
                                                }
                                                .padding(horizontal = 3.dp, vertical = 5.dp),
                                        ) {
                                            HybridIconImage(
                                                assetStore = hub.assetStore,
                                                styleId = primaryStyle,
                                                iconId = defaultOrigRef,
                                                kind = IconAssetKind.ORIGINAL,
                                                size = 46.dp,
                                                fallbackText = app.label,
                                            )
                                            OrangeText(
                                                text = origLabel,
                                                fontSize = 10.5.sp,
                                                color = if (isOrigActive) colors.primary else colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                                if (item != null) {
                                    orderedPacks.forEach { p ->
                                        if (item.hasMainIn(p.bitIndex)) {
                                            val isActive = currentSrc is ResolvedIconSource.RemoteAsset &&
                                                currentSrc.key.styleId == p.id &&
                                                currentSrc.key.kind == IconAssetKind.MAIN &&
                                                currentSrc.key.iconId == item.id
                                            add {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(tileShape)
                                                        .background(if (isActive) colors.primary.copy(alpha = 0.1f) else Color.Transparent)
                                                        .border(
                                                            width = if (isActive) 1.5.dp else 0.dp,
                                                            color = if (isActive) colors.primary else Color.Transparent,
                                                            shape = tileShape,
                                                        )
                                                        .clickable {
                                                            hub.setAppOverride(
                                                                app.flatComponent,
                                                                IconOverride.StyleIcon(p.id, item.id, useSeries = false),
                                                            )
                                                            hub.pendingCompareApp = null
                                                        }
                                                        .padding(horizontal = 3.dp, vertical = 5.dp),
                                                ) {
                                                    HybridIconImage(
                                                        assetStore = hub.assetStore,
                                                        styleId = p.id,
                                                        iconId = item.id,
                                                        size = 46.dp,
                                                        fallbackText = p.shortName,
                                                        darkPlate = p.needsDarkBg,
                                                    )
                                                    OrangeText(
                                                        text = p.shortName,
                                                        fontSize = 10.5.sp,
                                                        color = if (isActive) colors.primary else colors.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        textAlign = TextAlign.Center,
                                                        modifier = Modifier.fillMaxWidth(),
                                                    )
                                                }
                                            }
                                            if (item.series != null && item.hasSeriesIn(p.bitIndex)) {
                                                val isSeriesActive = currentSrc is ResolvedIconSource.RemoteAsset &&
                                                    currentSrc.key.styleId == p.id &&
                                                    currentSrc.key.kind == IconAssetKind.SERIES
                                                add {
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(tileShape)
                                                            .background(if (isSeriesActive) colors.primary.copy(alpha = 0.1f) else Color.Transparent)
                                                            .border(
                                                                width = if (isSeriesActive) 1.5.dp else 0.dp,
                                                                color = if (isSeriesActive) colors.primary else Color.Transparent,
                                                                shape = tileShape,
                                                            )
                                                            .clickable {
                                                                hub.setAppOverride(
                                                                    app.flatComponent,
                                                                    IconOverride.StyleIcon(p.id, item.id, useSeries = true),
                                                                )
                                                                hub.pendingCompareApp = null
                                                            }
                                                            .padding(horizontal = 3.dp, vertical = 5.dp),
                                                    ) {
                                                        HybridIconImage(
                                                            assetStore = hub.assetStore,
                                                            styleId = p.id,
                                                            iconId = item.series.stem,
                                                            kind = IconAssetKind.SERIES,
                                                            size = 46.dp,
                                                            fallbackText = p.shortName,
                                                            darkPlate = p.needsDarkBg,
                                                        )
                                                        OrangeText(
                                                            text = "${p.shortName}·系",
                                                            fontSize = 10.5.sp,
                                                            color = if (isSeriesActive) colors.primary else colors.textSecondary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Center,
                                                            modifier = Modifier.fillMaxWidth(),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else if (isSelfDrawable) {
                                    orderedPacks.forEach { p ->
                                        val isActive = currentSrc is ResolvedIconSource.RemoteAsset &&
                                            currentSrc.key.styleId == p.id &&
                                            currentSrc.key.kind == IconAssetKind.MAIN &&
                                            currentSrc.key.iconId == "toast_self"
                                        add {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(tileShape)
                                                    .background(if (isActive) colors.primary.copy(alpha = 0.1f) else Color.Transparent)
                                                    .border(
                                                        width = if (isActive) 1.5.dp else 0.dp,
                                                        color = if (isActive) colors.primary else Color.Transparent,
                                                        shape = tileShape,
                                                    )
                                                    .clickable {
                                                        hub.setAppOverride(
                                                            app.flatComponent,
                                                            IconOverride.StyleIcon(p.id, "toast_self", useSeries = false),
                                                        )
                                                        hub.pendingCompareApp = null
                                                    }
                                                    .padding(horizontal = 3.dp, vertical = 5.dp),
                                            ) {
                                                HybridIconImage(
                                                    assetStore = hub.assetStore,
                                                    styleId = p.id,
                                                    iconId = "toast_self",
                                                    size = 46.dp,
                                                    fallbackText = p.shortName,
                                                    darkPlate = p.needsDarkBg,
                                                )
                                                OrangeText(
                                                    text = p.shortName,
                                                    fontSize = 10.5.sp,
                                                    color = if (isActive) colors.primary else colors.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                crossTiles.chunked(4).forEach { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        row.forEach { cell ->
                                            Box(modifier = Modifier.weight(1f)) { cell() }
                                        }
                                        repeat((4 - row.size).coerceAtLeast(0)) {
                                            Box(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ReplaceSheetTab.ORIGINALS -> {
                    val poolItems = remember(primaryStyle) {
                        OriginalsCatalogStore.allOriginalItemsForStyle(primaryStyle)
                    }
                    val matches by produceState(
                        initialValue = poolItems,
                        poolItems,
                        originalsQuery,
                        defaultOrigRef,
                    ) {
                        val q = originalsQuery.trim()
                        if (q.isNotEmpty()) delay(150L)
                        value = withContext(Dispatchers.Default) {
                            val ranked = IconSearchEngine.searchOriginals(poolItems, q)
                            if (q.isEmpty() && defaultOrigRef != null) {
                                val top = ranked.firstOrNull { it.ref == defaultOrigRef }
                                if (top != null) listOf(top) + ranked.filter { it.ref != defaultOrigRef } else ranked
                            } else {
                                ranked
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeTextField(
                            value = originalsQuery,
                            onValueChange = { originalsQuery = it },
                            placeholder = "搜索${origLabel ?: "原版"}（共 ${poolItems.size} 枚）",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (matches.isEmpty()) {
                            OrangeEmptyState(title = "无匹配原版图标")
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 68.dp),
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(matches, key = { it.ref }) { orig ->
                                    val isCurrent = currentSrc is ResolvedIconSource.RemoteAsset &&
                                        currentSrc.key.kind == IconAssetKind.ORIGINAL &&
                                        currentSrc.key.iconId == orig.ref
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(G2RoundedCornerShape(10.dp))
                                            .background(if (isCurrent) colors.primary.copy(alpha = 0.08f) else Color.Transparent)
                                            .clickable {
                                                hub.setAppOverride(
                                                    app.flatComponent,
                                                    IconOverride.OriginalIcon(primaryStyle, orig.ref),
                                                )
                                                hub.pendingCompareApp = null
                                            }
                                            .padding(4.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.TopEnd) {
                                            HybridIconImage(
                                                assetStore = hub.assetStore,
                                                styleId = primaryStyle,
                                                iconId = orig.ref,
                                                kind = IconAssetKind.ORIGINAL,
                                                size = 44.dp,
                                                fallbackText = orig.name,
                                            )
                                            if (isCurrent) {
                                                SelectionCheckBadge(
                                                    checked = true,
                                                    borderColor = colors.cardSurface,
                                                    modifier = Modifier.offset(x = 3.dp, y = (-3).dp),
                                                    size = 15.dp,
                                                )
                                            }
                                        }
                                        OrangeText(
                                            text = orig.name,
                                            fontSize = 10.5.sp,
                                            color = if (isCurrent) colors.primary else colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                        if (!origCopyright.isNullOrBlank()) {
                            OrangeText(
                                text = origCopyright,
                                fontSize = 10.sp,
                                color = colors.textTertiary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                ReplaceSheetTab.LIBRARY -> {
                    val libraryIndex = remember(catalog) { IconSearchEngine.buildIndex(catalog) }
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeTextField(
                            value = libraryQuery,
                            onValueChange = { libraryQuery = it },
                            placeholder = "搜索名称、别名、拼音或包名",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(orderedPacks, key = { it.id }) { p ->
                                OrangeChip(
                                    label = p.shortName,
                                    selected = p.id == libraryStyleId,
                                    minHeight = 28.dp,
                                    onClick = { libraryStyleId = p.id },
                                )
                            }
                        }
                        val chosenBit = catalog.packBitIndex(libraryStyleId)
                        val chosenMeta = catalog.packById[libraryStyleId]
                        val libResult by produceState(
                            initialValue = LibrarySearchResult(emptyList(), emptyList()),
                            libraryIndex,
                            chosenBit,
                            libraryQuery,
                        ) {
                            val q = libraryQuery.trim()
                            if (q.isNotEmpty()) delay(150L)
                            value = withContext(Dispatchers.Default) {
                                libraryIndex.searchLibrary(
                                    query = q,
                                    chosenBit = chosenBit,
                                    preferredFallbackStyleId = "toast",
                                )
                            }
                        }
                        val matches = libResult.inStyle
                        val otherMatches = libResult.otherStyleMatches
                        if (matches.isEmpty() && otherMatches.isEmpty() && libraryQuery.isNotBlank()) {
                            OrangeEmptyState(title = "未找到匹配图标")
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 68.dp),
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(matches, key = { "in:${it.id}" }) { cand ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(G2RoundedCornerShape(10.dp))
                                            .clickable {
                                                hub.setAppOverride(
                                                    app.flatComponent,
                                                    IconOverride.StyleIcon(libraryStyleId, cand.id, useSeries = false),
                                                )
                                                hub.pendingCompareApp = null
                                            }
                                            .padding(4.dp),
                                    ) {
                                        HybridIconImage(
                                            assetStore = hub.assetStore,
                                            styleId = libraryStyleId,
                                            iconId = cand.id,
                                            size = 44.dp,
                                            fallbackText = cand.name,
                                            darkPlate = chosenMeta?.needsDarkBg == true,
                                        )
                                        OrangeText(
                                            text = cand.name,
                                            fontSize = 10.5.sp,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                                if (otherMatches.isNotEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }, key = "other_header") {
                                        OrangeText(
                                            text = if (matches.isEmpty()) {
                                                "当前风格暂无，其他风格找到 ${otherMatches.size} 枚（点击直接套用）"
                                            } else {
                                                "其他风格还有 ${otherMatches.size} 枚匹配"
                                            },
                                            fontSize = 11.sp,
                                            color = colors.textSecondary,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                                        )
                                    }
                                    items(otherMatches, key = { "other:${it.fallbackStyleId}:${it.item.id}" }) { cross ->
                                        val fbMeta = catalog.packById[cross.fallbackStyleId]
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                            modifier = Modifier
                                                .clip(G2RoundedCornerShape(10.dp))
                                                .clickable {
                                                    hub.setAppOverride(
                                                        app.flatComponent,
                                                        IconOverride.StyleIcon(cross.fallbackStyleId, cross.item.id, useSeries = false),
                                                    )
                                                    hub.pendingCompareApp = null
                                                }
                                                .padding(4.dp),
                                        ) {
                                            HybridIconImage(
                                                assetStore = hub.assetStore,
                                                styleId = cross.fallbackStyleId,
                                                iconId = cross.item.id,
                                                size = 44.dp,
                                                fallbackText = cross.item.name,
                                                darkPlate = fbMeta?.needsDarkBg == true,
                                            )
                                            OrangeText(
                                                text = cross.item.name,
                                                fontSize = 10.5.sp,
                                                color = colors.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                            )
                                            OrangeText(
                                                text = cross.fallbackStyleShortName,
                                                fontSize = 9.5.sp,
                                                color = colors.textTertiary,
                                                maxLines = 1,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ReplaceSheetTab.GENERIC -> {
                    val genericIndex = remember(catalog) { IconSearchEngine.buildIndex(catalog) }
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeTextField(
                            value = genericQuery,
                            onValueChange = { genericQuery = it },
                            placeholder = "搜索通用图标、拼音或分类",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val primaryBit = catalog.packBitIndex(primaryStyle)
                        val hasPrimaryGeneric = remember(catalog, primaryBit) {
                            catalog.genericItems.any { it.hasMainIn(primaryBit) }
                        }
                        val targetStyle = if (hasPrimaryGeneric) primaryStyle else "toast"
                        val targetBit = catalog.packBitIndex(targetStyle)
                        val targetMeta = catalog.packById[targetStyle]
                        val matches by produceState(
                            initialValue = emptyList<com.alice.tusi.catalog.CatalogItem>(),
                            genericIndex,
                            targetBit,
                            genericQuery,
                            app,
                            targetStyle,
                        ) {
                            val q = genericQuery.trim()
                            if (q.isNotEmpty()) delay(150L)
                            value = withContext(Dispatchers.Default) {
                                val base = genericIndex.searchGeneric(q, targetBit)
                                if (q.isEmpty()) {
                                    val suggested = OneClickAdaptEngine.suggestGenericForApp(app, targetStyle, catalog)
                                    if (suggested != null) listOf(suggested) + base.filter { it.id != suggested.id }
                                    else base
                                } else {
                                    base
                                }
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 68.dp),
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(matches, key = { it.id }) { cand ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(G2RoundedCornerShape(10.dp))
                                        .clickable {
                                            hub.setAppOverride(
                                                app.flatComponent,
                                                IconOverride.GenericIcon(targetStyle, cand.id),
                                            )
                                            hub.pendingCompareApp = null
                                        }
                                        .padding(4.dp),
                                ) {
                                    HybridIconImage(
                                        assetStore = hub.assetStore,
                                        styleId = targetStyle,
                                        iconId = cand.id,
                                        size = 44.dp,
                                        fallbackText = cand.name,
                                        darkPlate = targetMeta?.needsDarkBg == true,
                                    )
                                    OrangeText(
                                        text = cand.name,
                                        fontSize = 10.5.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
                ReplaceSheetTab.COMMUNITY -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeTextField(
                            value = communityQuery,
                            onValueChange = { communityQuery = it },
                            placeholder = "搜索社区图标",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val commMatches = remember(hub.communityCatalog, communityQuery, app) {
                            val q = communityQuery.trim().lowercase()
                            val filtered = hub.communityCatalog.icons.filter { icon ->
                                q.isEmpty() || icon.searchBlob().contains(q)
                            }
                            filtered.sortedByDescending { icon ->
                                (icon.packageName.equals(app.packageName, ignoreCase = true)) ||
                                    icon.appName.contains(app.label, ignoreCase = true)
                            }.take(90)
                        }
                        if (commMatches.isEmpty()) {
                            OrangeEmptyState(
                                title = "暂无匹配社区图标",
                                actionText = "刷新社区",
                                onAction = { hub.refreshCommunity(force = true) },
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 68.dp),
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(commMatches, key = { it.id }) { entry ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(G2RoundedCornerShape(10.dp))
                                            .clickable {
                                                hub.applyCommunityIconToApp(entry, app)
                                                hub.pendingCompareApp = null
                                            }
                                            .padding(4.dp),
                                    ) {
                                        CommunityIconImage(
                                            repo = hub.communityRepo,
                                            entry = entry,
                                            size = 44.dp,
                                        )
                                        OrangeText(
                                            text = entry.appName,
                                            fontSize = 10.5.sp,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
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
}
