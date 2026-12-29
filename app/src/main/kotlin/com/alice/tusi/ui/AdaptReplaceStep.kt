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
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.CommunityIconEntry
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.styleOrderIndex
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.OneClickAdaptEngine
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioToneConfig
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeCheckbox
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField

private val REPLACE_MODES = listOf("应用", "系列", "社区")
private val REPLACE_FILTERS = listOf("待适配", "全部", "已适配", "已替换")
private val REPLACE_SHEET_TABS = listOf("跨风格", "图库", "通用", "社区")

/**
 * Step 2: Three unified tabs — 应用 (latest PendingAppMaskRow cards + grid),
 * 系列 (visualized 14 series + region badges + before/after diff), and 社区 (online plaza + apply).
 */
@Composable
internal fun AdaptReplaceStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickLocalIcon: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val layoutDir = LocalLayoutDirection.current
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    var modeTab by remember { mutableIntStateOf(0) }

    if (catalog == null || mapping == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            OrangeEmptyState(
                title = "暂无云端图库",
                actionText = "立即同步",
                onAction = { hub.refreshAll(forceRemote = true) },
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeSegmentedTabRow(
            tabs = REPLACE_MODES,
            selectedIndex = modeTab,
            onTabSelected = { modeTab = it },
            accentSelected = true,
            height = 36.dp,
            cornerRadius = 11.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, top = 10.dp, bottom = 6.dp),
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (modeTab) {
                0 -> AppsReplaceTab(
                    hub = hub,
                    startPad = startPad,
                    endPad = endPad,
                    onPickLocalIcon = onPickLocalIcon,
                )
                1 -> SeriesVisualTab(
                    hub = hub,
                    startPad = startPad,
                    endPad = endPad,
                )
                else -> CommunityPlazaTab(
                    hub = hub,
                    startPad = startPad,
                    endPad = endPad,
                )
            }
        }

        OrangeDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = startPad,
                    end = endPad,
                    top = 10.dp,
                    bottom = contentPadding.calculateBottomPadding() + 10.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(
                text = "上一步",
                style = OrangeButtonStyle.Secondary,
                onClick = onPrev,
            )
            OrangeButton(
                text = "下一步：DIY",
                modifier = Modifier.weight(1f),
                onClick = onNext,
            )
        }
    }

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

    hub.pendingCommunityApply?.let { entry ->
        CommunityIconApplySheet(hub = hub, entry = entry)
    }
}

@Composable
private fun AppsReplaceTab(
    hub: HubState,
    startPad: androidx.compose.ui.unit.Dp,
    endPad: androidx.compose.ui.unit.Dp,
    onPickLocalIcon: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val recipe = hub.activeRecipe

    val counts = remember(hub.installedApps, recipe, catalog, mapping) {
        val ov = recipe.overridesFor()
        var adapted = 0
        var unadapted = 0
        var replaced = 0
        hub.installedApps.forEach { app ->
            if (ov.containsKey(app.flatComponent)) replaced++
            val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
            if (src is ResolvedIconSource.Unadapted) unadapted++ else adapted++
        }
        Triple(unadapted, adapted, replaced)
    }
    val (unadaptedCount, adaptedCount, replacedCount) = counts

    var filterIdx by remember(recipe.primaryStyleId) {
        mutableIntStateOf(if (unadaptedCount > 0) 0 else 1)
    }
    var showSearch by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var darkPreview by remember { mutableStateOf(false) }

    val displayedApps = remember(hub.installedApps, recipe, catalog, mapping, search, filterIdx) {
        val q = search.trim()
        val ov = recipe.overridesFor()
        hub.installedApps.filter { app ->
            val matchSearch = q.isEmpty() ||
                app.label.contains(q, ignoreCase = true) ||
                app.packageName.contains(q, ignoreCase = true)
            if (!matchSearch) return@filter false
            when (filterIdx) {
                0 -> CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping) is ResolvedIconSource.Unadapted
                2 -> CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping) !is ResolvedIconSource.Unadapted
                3 -> ov.containsKey(app.flatComponent)
                else -> true
            }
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
                items(REPLACE_FILTERS.size) { idx ->
                    val count = when (idx) {
                        0 -> unadaptedCount
                        1 -> hub.installedApps.size
                        2 -> adaptedCount
                        else -> replacedCount
                    }
                    OrangeChip(
                        label = "${REPLACE_FILTERS[idx]} $count",
                        selected = filterIdx == idx,
                        minHeight = 30.dp,
                        onClick = { filterIdx = idx },
                    )
                }
            }
            if (filterIdx != 0) {
                OrangeChip(
                    label = if (darkPreview) "深底" else "浅底",
                    selected = darkPreview,
                    minHeight = 30.dp,
                    onClick = { darkPreview = !darkPreview },
                )
            }
            OrangeIconButton(
                onClick = {
                    showSearch = !showSearch
                    if (!showSearch) search = ""
                },
                size = 32.dp,
            ) {
                SearchIcon(tint = if (showSearch) colors.primary else colors.textPrimary, size = 16.dp)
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
                placeholder = "搜索应用或包名",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 8.dp),
            )
        }

        Spacer(Modifier.height(6.dp))

        if (displayedApps.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(
                    title = if (filterIdx == 0 && unadaptedCount == 0) "已全部适配" else "无匹配应用",
                    actionText = if (filterIdx == 0) "查看全部" else if (hub.lastAutoAdaptBackup != null) "撤销自动适配" else null,
                    onAction = if (filterIdx == 0) {
                        { filterIdx = 1 }
                    } else if (hub.lastAutoAdaptBackup != null) {
                        { hub.undoLastAutoAdapt() }
                    } else {
                        null
                    },
                )
            }
        } else if (filterIdx == 0) {
            // Latest tusi-icons-style PendingAppMaskRow list for unadapted apps
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, top = 4.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "pending_batch_cta") {
                    OrangeCard(
                        containerColor = colors.primary.copy(alpha = 0.08f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                OrangeText(
                                    text = "待适配 $unadaptedCount 款",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primary,
                                )
                                if (hub.lastAutoAdaptBackup != null) {
                                    OrangeButton(
                                        text = "撤销",
                                        style = OrangeButtonStyle.Ghost,
                                        minHeight = 28.dp,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        onClick = { hub.undoLastAutoAdapt() },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OrangeButton(
                                    text = "申请适配",
                                    minHeight = 32.dp,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f),
                                    onClick = { hub.showFeedbackSheet = true },
                                )
                                OrangeButton(
                                    text = "智能匹配",
                                    style = OrangeButtonStyle.Secondary,
                                    minHeight = 32.dp,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f),
                                    onClick = { hub.oneClickAdaptUnadapted() },
                                )
                                OrangeButton(
                                    text = "套遮罩",
                                    style = OrangeButtonStyle.Ghost,
                                    minHeight = 32.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    onClick = { hub.applyMaskChoicesBatch(displayedApps) },
                                )
                            }
                        }
                    }
                }

                items(displayedApps, key = { it.flatComponent }) { app ->
                    PendingAppRow(
                        app = app,
                        onOpenGeneric = {
                            hub.pendingReplaceInitialTab = 2
                            hub.pendingCompareApp = app
                        },
                        onOpenLibrary = {
                            hub.pendingReplaceInitialTab = 1
                            hub.pendingCompareApp = app
                        },
                        onPickAlbum = {
                            hub.pendingLocalIconTarget = app
                            onPickLocalIcon()
                        },
                        onApplyMask = { hub.applyMaskChoice(app) },
                        onRowClick = {
                            hub.pendingReplaceInitialTab = -1
                            hub.pendingCompareApp = app
                        },
                    )
                }
            }
        } else {
            val gridBg = if (darkPreview) Color(0xFF14171C) else Color.Transparent
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 80.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(gridBg)
                    .orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, top = 6.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(displayedApps, key = { it.flatComponent }) { app ->
                    val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                    val hasOverride = recipe.overridesFor().containsKey(app.flatComponent)
                    val unadapted = src is ResolvedIconSource.Unadapted
                    Column(
                        modifier = Modifier
                            .clip(G2RoundedCornerShape(14.dp))
                            .clickable { hub.pendingCompareApp = app }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            when (src) {
                                is ResolvedIconSource.RemoteAsset -> HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = src.key.styleId,
                                    iconId = src.key.iconId,
                                    kind = src.key.kind,
                                    size = 54.dp,
                                    fallbackText = app.label,
                                    darkPlate = darkPreview,
                                )
                                is ResolvedIconSource.LocalFile -> LocalCustomIconImage(
                                    hub.studioRepo,
                                    src.fileName,
                                    54.dp,
                                )
                                is ResolvedIconSource.MaskedOriginal -> MaskedAppPreviewImage(
                                    packageName = app.packageName,
                                    primaryStyleId = recipe.primaryStyleId,
                                    tone = recipe.tone,
                                    backdrop = recipe.backdrop,
                                    size = 54.dp,
                                )
                                else -> SystemAppIconImage(app.packageName, 54.dp)
                            }
                            if (hasOverride) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(colors.primary)
                                        .border(1.5.dp, if (darkPreview) Color(0xFF14171C) else colors.pageBackground, CircleShape),
                                )
                            } else if (unadapted) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFE07A4B))
                                        .border(1.5.dp, if (darkPreview) Color(0xFF14171C) else colors.pageBackground, CircleShape),
                                )
                            }
                        }
                        OrangeText(
                            text = app.label,
                            fontSize = 11.5.sp,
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
    app: InstalledAppEntry,
    onOpenGeneric: () -> Unit,
    onOpenLibrary: () -> Unit,
    onPickAlbum: () -> Unit,
    onApplyMask: () -> Unit,
    onRowClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    OrangeCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick),
        containerColor = colors.cardSurface,
        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                SystemAppIconImage(app.packageName, 42.dp)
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
                        text = app.packageName,
                        fontSize = 10.5.sp,
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            ) {
                OrangeButton(
                    text = "遮罩",
                    style = OrangeButtonStyle.Ghost,
                    minHeight = 28.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    onClick = onApplyMask,
                )
                OrangeChip(
                    label = "通用",
                    selected = false,
                    minHeight = 29.dp,
                    onClick = onOpenGeneric,
                )
                OrangeChip(
                    label = "图库",
                    selected = false,
                    minHeight = 29.dp,
                    onClick = onOpenLibrary,
                )
                OrangeChip(
                    label = "相册",
                    selected = false,
                    minHeight = 29.dp,
                    onClick = onPickAlbum,
                )
            }
        }
    }
}

@Composable
private fun SeriesVisualTab(
    hub: HubState,
    startPad: androidx.compose.ui.unit.Dp,
    endPad: androidx.compose.ui.unit.Dp,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val recipe = hub.activeRecipe
    val primaryBit = catalog.packBitIndex(recipe.primaryStyleId)
    val primaryMeta = catalog.packById[recipe.primaryStyleId]
    val darkBg = primaryMeta?.needsDarkBg == true

    var viewMode by remember { mutableIntStateOf(0) } // 0=系列开关, 1=效果对比
    var detailSeriesId by remember { mutableStateOf<String?>(null) } // "__region__" or group.id
    val hasRegion = mapping.regionByPackage.isNotEmpty()
    val groups = catalog.seriesGroups
    val styleSeries = recipe.enabledSeriesFor()
    val allSelected = groups.isNotEmpty() &&
        groups.all { it.id in styleSeries } &&
        (!hasRegion || recipe.enableRegionBadge)

    // Preview strips on series cards ONLY show apps actually installed on this phone.
    val installedGroupPreviews = remember(hub.installedApps, catalog, mapping, primaryBit) {
        val map = LinkedHashMap<String, MutableList<Pair<String, String>>>()
        val seen = HashSet<String>()
        hub.installedApps.forEach { app ->
            val did = mapping.resolveDrawable(app.flatComponent, app.packageName) ?: return@forEach
            val item = catalog.itemById[did] ?: catalog.itemById[mapping.resolveBaseDrawable(did)] ?: return@forEach
            val ref = item.series ?: return@forEach
            if (!item.hasSeriesIn(primaryBit)) return@forEach
            val list = map.getOrPut(ref.groupId) { mutableListOf() }
            if (list.size < 6 && seen.add("${ref.groupId}:${ref.stem}")) {
                list.add(ref.stem to app.label)
            }
        }
        map
    }
    val installedRegionRules = remember(hub.installedApps, mapping) {
        val list = mutableListOf<Pair<com.alice.tusi.catalog.RegionSeriesRule, String>>()
        val seen = HashSet<String>()
        hub.installedApps.forEach { app ->
            val rule = mapping.regionByPackage[app.packageName] ?: return@forEach
            if (list.size < 6 && seen.add("${rule.baseDrawableId}:${rule.badge}")) {
                list.add(rule to app.label)
            }
        }
        list
    }
    val deviceSeriesHits = remember(hub.installedApps, catalog, mapping, primaryBit) {
        val map = LinkedHashMap<String, Int>()
        hub.installedApps.forEach { app ->
            val did = mapping.resolveDrawable(app.flatComponent, app.packageName) ?: return@forEach
            val item = catalog.itemById[did] ?: catalog.itemById[mapping.resolveBaseDrawable(did)] ?: return@forEach
            item.series?.let { ref ->
                if (item.hasSeriesIn(primaryBit)) {
                    map[ref.groupId] = (map[ref.groupId] ?: 0) + 1
                }
            }
            if (mapping.regionByPackage.containsKey(app.packageName)) {
                map["__region__"] = (map["__region__"] ?: 0) + 1
            }
        }
        map
    }
    val sortedGroups = remember(groups, deviceSeriesHits) {
        groups.withIndex().sortedWith(
            compareByDescending<IndexedValue<com.alice.tusi.catalog.SeriesGroupMeta>> { (deviceSeriesHits[it.value.id] ?: 0) > 0 }
                .thenBy { it.index },
        ).map { it.value }
    }

    val diffEntries = remember(hub.installedApps, recipe, catalog, mapping) {
        hub.installedApps.mapNotNull { app ->
            val did = mapping.resolveDrawable(app.flatComponent, app.packageName) ?: return@mapNotNull null
            val item = catalog.itemById[did] ?: catalog.itemById[mapping.resolveBaseDrawable(did)] ?: return@mapNotNull null
            val regionRule = if (recipe.enableRegionBadge) mapping.regionByPackage[app.packageName] else null
            val seriesRef = item.series?.takeIf { it.groupId in styleSeries && item.hasSeriesIn(primaryBit) }
            if (regionRule == null && seriesRef == null) return@mapNotNull null
            val brandHex = mapping.brandColors[item.id]
            Triple(
                app,
                item to (regionRule?.badge to brandHex),
                seriesRef,
            )
        }
    }

    val totalDeviceHits = diffEntries.size

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeCard(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad, top = 2.dp),
            containerColor = colors.primary.copy(alpha = 0.08f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeText(
                    text = "本机命中 $totalDeviceHits 款 · 已选 ${styleSeries.size + if (recipe.enableRegionBadge) 1 else 0} 类",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                OrangeChip(
                    label = if (allSelected) "全关" else "全选",
                    minHeight = 28.dp,
                    onClick = { hub.toggleAllSeries(!allSelected) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        OrangeSegmentedTabRow(
            tabs = listOf("系列开关", "效果对比 $totalDeviceHits"),
            selectedIndex = viewMode,
            onTabSelected = { viewMode = it },
            height = 32.dp,
            cornerRadius = 10.dp,
            accentSelected = true,
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad),
        )
        Spacer(Modifier.height(8.dp))

        if (viewMode == 0) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasRegion) {
                    item(key = "series_region") {
                        val checked = recipe.enableRegionBadge
                        val devCnt = deviceSeriesHits["__region__"] ?: 0
                        OrangeCard(
                            containerColor = if (checked) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                            contentPadding = PaddingValues(12.dp),
                            onClick = { detailSeriesId = "__region__" },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        OrangeText("地区系列", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                        OrangeText(
                                            "本机 $devCnt / 规则 ${mapping.regionByPackage.size}",
                                            fontSize = 11.sp,
                                            color = colors.textSecondary,
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    OrangeText(
                                        "同标多地区应用右下角叠加字铭牌",
                                        fontSize = 11.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.height(7.dp))
                                    if (installedRegionRules.isNotEmpty()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            installedRegionRules.forEach { (rule, appLabel) ->
                                                TransformedPreviewIcon(
                                                    assetStore = hub.assetStore,
                                                    studioRepo = hub.studioRepo,
                                                    styleId = recipe.primaryStyleId,
                                                    iconId = rule.baseDrawableId,
                                                    tone = StudioToneConfig(),
                                                    backdrop = StudioBackdropConfig(),
                                                    brandHex = mapping.brandColors[rule.baseDrawableId],
                                                    regionBadge = rule.badge,
                                                    size = 36.dp,
                                                    outputSize = 96,
                                                    fallbackText = appLabel,
                                                    darkPlate = darkBg,
                                                )
                                            }
                                        }
                                    } else {
                                        OrangeText(
                                            text = "本机未安装 · 点此查看全部 ${mapping.regionByPackage.size}",
                                            fontSize = 11.sp,
                                            color = colors.textTertiary,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                OrangeCheckbox(
                                    checked = checked,
                                    onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(enableRegionBadge = on) } },
                                )
                            }
                        }
                    }
                }

                items(sortedGroups, key = { "sg_${it.id}" }) { group ->
                    val checked = group.id in styleSeries
                    val devCnt = deviceSeriesHits[group.id] ?: 0
                    val installedPreviews = installedGroupPreviews[group.id].orEmpty()
                    OrangeCard(
                        containerColor = if (checked) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                        contentPadding = PaddingValues(12.dp),
                        onClick = { detailSeriesId = group.id },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    OrangeText(group.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                    OrangeText(
                                        "本机 $devCnt / 图库 ${group.count}",
                                        fontSize = 11.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                                Spacer(Modifier.height(7.dp))
                                if (installedPreviews.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        installedPreviews.forEach { (stem, appLabel) ->
                                            HybridIconImage(
                                                assetStore = hub.assetStore,
                                                styleId = recipe.primaryStyleId,
                                                iconId = stem,
                                                kind = IconAssetKind.SERIES,
                                                size = 36.dp,
                                                fallbackText = appLabel,
                                                darkPlate = darkBg,
                                            )
                                        }
                                    }
                                } else {
                                    OrangeText(
                                        text = "本机未安装 · 点此查看全部 ${group.count}",
                                        fontSize = 11.sp,
                                        color = colors.textTertiary,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            OrangeCheckbox(
                                checked = checked,
                                onCheckedChange = { hub.toggleSeriesGroup(group.id) },
                            )
                        }
                    }
                }
            }
        } else {
            if (diffEntries.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    OrangeEmptyState(
                        title = "暂无系列对比",
                        description = "在「系列开关」启用任一系列即可预览前后对比",
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                    contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(diffEntries, key = { "df_${it.first.flatComponent}" }) { (app, itemAndRegion, seriesRef) ->
                        val (item, regionAndBrand) = itemAndRegion
                        val (badge, brandHex) = regionAndBrand
                        val manualKept = recipe.overridesFor().containsKey(app.flatComponent)
                        OrangeCard(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = recipe.primaryStyleId,
                                    iconId = item.id,
                                    size = 42.dp,
                                    fallbackText = app.label,
                                    darkPlate = darkBg,
                                )
                                OrangeText("→", fontSize = 15.sp, color = colors.textTertiary, fontWeight = FontWeight.Bold)
                                if (badge != null) {
                                    TransformedPreviewIcon(
                                        assetStore = hub.assetStore,
                                        studioRepo = hub.studioRepo,
                                        styleId = recipe.primaryStyleId,
                                        iconId = seriesRef?.stem ?: item.id,
                                        kind = if (seriesRef != null) IconAssetKind.SERIES else IconAssetKind.MAIN,
                                        tone = StudioToneConfig(),
                                        backdrop = StudioBackdropConfig(),
                                        brandHex = brandHex,
                                        regionBadge = badge,
                                        size = 42.dp,
                                        outputSize = 96,
                                        fallbackText = app.label,
                                        darkPlate = darkBg,
                                    )
                                } else if (seriesRef != null) {
                                    HybridIconImage(
                                        assetStore = hub.assetStore,
                                        styleId = recipe.primaryStyleId,
                                        iconId = seriesRef.stem,
                                        kind = IconAssetKind.SERIES,
                                        size = 42.dp,
                                        fallbackText = app.label,
                                        darkPlate = darkBg,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(app.label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OrangeTag(
                                            text = if (badge != null) "地区·$badge" else (seriesRef?.groupName ?: "系列"),
                                            tone = OrangeTagTone.Primary,
                                        )
                                        if (manualKept) {
                                            OrangeTag(text = "手选优先", tone = OrangeTagTone.Neutral)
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

    detailSeriesId?.let { sid ->
        SeriesDetailSheet(
            hub = hub,
            seriesId = sid,
            darkBg = darkBg,
            onDismiss = { detailSeriesId = null },
        )
    }
}

private data class SeriesDetailRow(
    val key: String,
    val label: String,
    val iconId: String,
    val badge: String?,
    val brandHex: String?,
    val installed: Boolean,
)

@Composable
private fun SeriesDetailSheet(
    hub: HubState,
    seriesId: String,
    darkBg: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val recipe = hub.activeRecipe
    val primaryBit = catalog.packBitIndex(recipe.primaryStyleId)
    val isRegion = seriesId == "__region__"
    val groupMeta = if (isRegion) null else catalog.seriesGroups.firstOrNull { it.id == seriesId }
    val title = if (isRegion) "地区系列" else (groupMeta?.name ?: seriesId)
    val enabled = if (isRegion) recipe.enableRegionBadge else seriesId in recipe.enabledSeriesFor()

    val installedPkgs = remember(hub.installedApps) { hub.installedApps.map { it.packageName }.toSet() }
    val installedDrawableIds = remember(hub.installedApps, catalog, mapping) {
        hub.installedApps.mapNotNull { app ->
            val did = mapping.resolveDrawable(app.flatComponent, app.packageName) ?: return@mapNotNull null
            mapping.resolveBaseDrawable(did)
        }.toSet()
    }

    val allRows = remember(seriesId, catalog, mapping, installedPkgs, installedDrawableIds, primaryBit) {
        if (isRegion) {
            mapping.regionByPackage.values.map { rule ->
                SeriesDetailRow(
                    key = "r_${rule.packageName}",
                    label = rule.displayName.ifBlank { rule.packageName },
                    iconId = rule.baseDrawableId,
                    badge = rule.badge,
                    brandHex = mapping.brandColors[rule.baseDrawableId],
                    installed = rule.packageName in installedPkgs,
                )
            }.sortedByDescending { it.installed }
        } else {
            catalog.items.mapNotNull { item ->
                val ref = item.series ?: return@mapNotNull null
                if (ref.groupId != seriesId || !item.hasSeriesIn(primaryBit)) return@mapNotNull null
                SeriesDetailRow(
                    key = "s_${item.id}",
                    label = item.name,
                    iconId = ref.stem,
                    badge = null,
                    brandHex = null,
                    installed = item.id in installedDrawableIds,
                )
            }.sortedByDescending { it.installed }
        }
    }

    val installedCount = remember(allRows) { allRows.count { it.installed } }
    var scopeTab by remember { mutableIntStateOf(0) } // 0=全部, 1=本机已装
    var query by remember { mutableStateOf("") }

    val visible = remember(allRows, scopeTab, query) {
        val q = query.trim()
        allRows.filter { row ->
            (scopeTab == 0 || row.installed) &&
                (q.isEmpty() || row.label.contains(q, ignoreCase = true) || row.iconId.contains(q, ignoreCase = true))
        }
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        title = title,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeText(
                    text = "共 ${allRows.size} 枚 · 本机已装 $installedCount",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                OrangeButton(
                    text = if (enabled) "已启用 · 关闭" else "启用该系列",
                    style = if (enabled) OrangeButtonStyle.Secondary else OrangeButtonStyle.Primary,
                    minHeight = 30.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    onClick = {
                        if (isRegion) hub.updateActiveRecipe { it.copy(enableRegionBadge = !enabled) }
                        else hub.toggleSeriesGroup(seriesId)
                    },
                )
            }
            OrangeSegmentedTabRow(
                tabs = listOf("全部 ${allRows.size}", "本机已装 $installedCount"),
                selectedIndex = scopeTab,
                onTabSelected = { scopeTab = it },
                height = 32.dp,
                cornerRadius = 10.dp,
                accentSelected = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OrangeTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索系列图标",
                modifier = Modifier.fillMaxWidth(),
            )
            if (visible.isEmpty()) {
                OrangeEmptyState(
                    title = if (scopeTab == 1 && installedCount == 0) "本机未安装该系列应用" else "无匹配图标",
                    actionText = if (scopeTab == 1) "查看全部" else null,
                    onAction = if (scopeTab == 1) ({ scopeTab = 0 }) else null,
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 74.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(visible, key = { it.key }) { row ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                if (isRegion && row.badge != null) {
                                    TransformedPreviewIcon(
                                        assetStore = hub.assetStore,
                                        studioRepo = hub.studioRepo,
                                        styleId = recipe.primaryStyleId,
                                        iconId = row.iconId,
                                        tone = StudioToneConfig(),
                                        backdrop = StudioBackdropConfig(),
                                        brandHex = row.brandHex,
                                        regionBadge = row.badge,
                                        size = 48.dp,
                                        outputSize = 96,
                                        fallbackText = row.label,
                                        darkPlate = darkBg,
                                    )
                                } else {
                                    HybridIconImage(
                                        assetStore = hub.assetStore,
                                        styleId = recipe.primaryStyleId,
                                        iconId = row.iconId,
                                        kind = IconAssetKind.SERIES,
                                        size = 48.dp,
                                        fallbackText = row.label,
                                        darkPlate = darkBg,
                                    )
                                }
                                if (row.installed) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(colors.primary),
                                    )
                                }
                            }
                            OrangeText(
                                text = row.label,
                                fontSize = 10.5.sp,
                                color = colors.textSecondary,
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
}

@Composable
private fun CommunityPlazaTab(
    hub: HubState,
    startPad: androidx.compose.ui.unit.Dp,
    endPad: androidx.compose.ui.unit.Dp,
) {
    val colors = OrangeTheme.colors
    val comm = hub.communityCatalog
    var styleFilter by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    val filtered = remember(comm, styleFilter, query) {
        val q = query.trim().lowercase()
        comm.icons.filter { icon ->
            (styleFilter == null || icon.style == styleFilter) &&
                (q.isEmpty() || icon.searchBlob().contains(q))
        }.sortedWith(
            compareByDescending<CommunityIconEntry> { it.featured }
                .thenByDescending { it.approvedAt }
                .thenByDescending { it.popularity },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OrangeTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索社区图标或作者",
                modifier = Modifier.weight(1f),
            )
            OrangeIconButton(
                onClick = { hub.refreshCommunity(force = true) },
                size = 36.dp,
            ) {
                RefreshIcon(tint = if (hub.communityLoading) colors.primary else colors.textPrimary, size = 17.dp)
            }
        }

        if (comm.styles.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = startPad, end = endPad),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "comm_all") {
                    OrangeChip(
                        label = "全部 ${comm.icons.size}",
                        selected = styleFilter == null,
                        minHeight = 28.dp,
                        onClick = { styleFilter = null },
                    )
                }
                items(comm.styles.entries.toList(), key = { "cs_${it.key}" }) { (k, label) ->
                    OrangeChip(
                        label = label,
                        selected = styleFilter == k,
                        minHeight = 28.dp,
                        onClick = { styleFilter = k },
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(
                    title = if (hub.communityLoading) "正在同步社区广场" else if (comm.icons.isEmpty()) "暂无社区图标" else "无匹配结果",
                    actionText = if (comm.icons.isEmpty()) "同步社区" else "查看全部",
                    onAction = {
                        if (comm.icons.isEmpty()) hub.refreshCommunity(force = true)
                        else {
                            styleFilter = null
                            query = ""
                        }
                    },
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 80.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, top = 4.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(filtered, key = { it.id }) { entry ->
                    Column(
                        modifier = Modifier
                            .clip(G2RoundedCornerShape(14.dp))
                            .clickable { hub.pendingCommunityApply = entry }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            CommunityIconImage(
                                repo = hub.communityRepo,
                                entry = entry,
                                size = 54.dp,
                            )
                            if (entry.featured) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colors.primary),
                                )
                            }
                        }
                        OrangeText(
                            text = entry.appName,
                            fontSize = 11.5.sp,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OrangeText(
                            text = entry.authorName,
                            fontSize = 9.5.sp,
                            color = colors.textTertiary,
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
private fun CommunityIconApplySheet(
    hub: HubState,
    entry: CommunityIconEntry,
) {
    val colors = OrangeTheme.colors
    val matchedApp = remember(hub.installedApps, entry) {
        hub.installedApps.firstOrNull { app ->
            (entry.component.isNotEmpty() && app.flatComponent.equals(entry.component, ignoreCase = true)) ||
                (entry.packageName.isNotEmpty() && app.packageName.equals(entry.packageName, ignoreCase = true)) ||
                app.label.equals(entry.appName, ignoreCase = true)
        }
    }
    var appQuery by remember { mutableStateOf("") }
    val filteredApps = remember(hub.installedApps, appQuery) {
        val q = appQuery.trim()
        if (q.isEmpty()) hub.installedApps.take(40)
        else hub.installedApps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }.take(40)
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.pendingCommunityApply = null },
        title = entry.appName,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CommunityIconImage(repo = hub.communityRepo, entry = entry, size = 60.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OrangeTag(text = entry.styleLabel, tone = OrangeTagTone.Primary)
                        if (entry.featured) OrangeTag(text = "精选", tone = OrangeTagTone.Success)
                    }
                    OrangeText("作者：${entry.authorName}", fontSize = 12.sp, color = colors.textSecondary)
                    if (entry.note.isNotEmpty()) {
                        OrangeText(entry.note, fontSize = 11.5.sp, color = colors.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (matchedApp != null) {
                OrangeButton(
                    text = "应用到「${matchedApp.label}」",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { hub.applyCommunityIconToApp(entry, matchedApp) },
                )
            }

            OrangeText("替换其他本机应用", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
            OrangeTextField(
                value = appQuery,
                onValueChange = { appQuery = it },
                placeholder = "搜索本机应用",
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filteredApps, key = { it.flatComponent }) { app ->
                    OrangeCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = { hub.applyCommunityIconToApp(entry, app) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SystemAppIconImage(app.packageName, 34.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText(app.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                OrangeText(app.packageName, fontSize = 10.5.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OrangeText("应用", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppIconReplaceSheet(
    hub: HubState,
    app: InstalledAppEntry,
    onPickLocalIcon: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val recipe = hub.activeRecipe
    val drawableId = mapping.resolveDrawable(app.flatComponent, app.packageName)
    val item = drawableId?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
    val currentSrc = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)

    val initialTab = if (hub.pendingReplaceInitialTab in 0..3) hub.pendingReplaceInitialTab
    else if (item != null) 0 else 2
    var sheetTab by remember(app.flatComponent, initialTab) {
        mutableIntStateOf(initialTab)
    }
    var libraryStyleId by remember(recipe.primaryStyleId) { mutableStateOf(recipe.primaryStyleId) }
    var libraryQuery by remember { mutableStateOf("") }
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
                        tone = recipe.tone,
                        backdrop = recipe.backdrop,
                        size = 52.dp,
                    )
                    else -> SystemAppIconImage(app.packageName, 52.dp)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    OrangeText(text = app.packageName, fontSize = 11.5.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tagText = when (currentSrc) {
                        is ResolvedIconSource.RemoteAsset -> catalog.packById[currentSrc.key.styleId]?.shortName ?: currentSrc.key.styleId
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
                if (recipe.overridesFor().containsKey(app.flatComponent)) {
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
                tabs = REPLACE_SHEET_TABS,
                selectedIndex = sheetTab,
                onTabSelected = { sheetTab = it },
                accentSelected = true,
                height = 34.dp,
                cornerRadius = 10.dp,
                modifier = Modifier.fillMaxWidth(),
            )

            when (sheetTab) {
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll(),
                    ) {
                        if (item == null) {
                            OrangeText(
                                text = "当前应用未收录，可在「图库」「通用」「社区」选择或上传图片",
                                fontSize = 12.5.sp,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(vertical = 20.dp),
                            )
                        } else {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                orderedPacks.forEach { p ->
                                    if (item.hasMainIn(p.bitIndex)) {
                                        val isActive = currentSrc is ResolvedIconSource.RemoteAsset &&
                                            currentSrc.key.styleId == p.id &&
                                            currentSrc.key.kind == IconAssetKind.MAIN &&
                                            currentSrc.key.iconId == item.id
                                        val tileShape = G2RoundedCornerShape(12.dp)
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier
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
                                                .padding(6.dp),
                                        ) {
                                            HybridIconImage(
                                                assetStore = hub.assetStore,
                                                styleId = p.id,
                                                iconId = item.id,
                                                size = 48.dp,
                                                fallbackText = p.shortName,
                                                darkPlate = p.needsDarkBg,
                                            )
                                            OrangeText(text = p.shortName, fontSize = 11.sp, color = if (isActive) colors.primary else colors.textSecondary)
                                        }
                                        if (item.series != null && item.hasSeriesIn(p.bitIndex)) {
                                            val isSeriesActive = currentSrc is ResolvedIconSource.RemoteAsset &&
                                                currentSrc.key.styleId == p.id &&
                                                currentSrc.key.kind == IconAssetKind.SERIES
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier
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
                                                    .padding(6.dp),
                                            ) {
                                                HybridIconImage(
                                                    assetStore = hub.assetStore,
                                                    styleId = p.id,
                                                    iconId = item.series.stem,
                                                    kind = IconAssetKind.SERIES,
                                                    size = 48.dp,
                                                    fallbackText = p.shortName,
                                                    darkPlate = p.needsDarkBg,
                                                )
                                                OrangeText(text = "${p.shortName}·系", fontSize = 11.sp, color = if (isSeriesActive) colors.primary else colors.textSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeTextField(
                            value = libraryQuery,
                            onValueChange = { libraryQuery = it },
                            placeholder = "搜索图库图标",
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
                        val matches = remember(catalog, libraryStyleId, libraryQuery) {
                            val q = libraryQuery.trim()
                            catalog.items.filter { cand ->
                                cand.hasMainIn(chosenBit) &&
                                    (q.isEmpty() || cand.name.contains(q, ignoreCase = true) ||
                                        cand.id.contains(q, ignoreCase = true) ||
                                        cand.aliases.any { it.contains(q, ignoreCase = true) })
                            }.take(120)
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
                        }
                    }
                }
                2 -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeTextField(
                            value = genericQuery,
                            onValueChange = { genericQuery = it },
                            placeholder = "搜索通用图标",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val primaryBit = catalog.packBitIndex(recipe.primaryStyleId)
                        val hasPrimaryGeneric = remember(catalog, primaryBit) {
                            catalog.genericItems.any { it.hasMainIn(primaryBit) }
                        }
                        val targetStyle = if (hasPrimaryGeneric) recipe.primaryStyleId else "toast"
                        val targetBit = catalog.packBitIndex(targetStyle)
                        val targetMeta = catalog.packById[targetStyle]
                        val matches = remember(catalog, targetBit, genericQuery, app, targetStyle) {
                            val q = genericQuery.trim()
                            val base = catalog.genericItems.filter { cand ->
                                (targetBit < 0 || cand.hasMainIn(targetBit)) &&
                                    (q.isEmpty() || cand.name.contains(q, ignoreCase = true) ||
                                        cand.id.contains(q, ignoreCase = true) ||
                                        cand.aliases.any { it.contains(q, ignoreCase = true) })
                            }
                            if (q.isEmpty()) {
                                val suggested = OneClickAdaptEngine.suggestGenericForApp(app, targetStyle, catalog)
                                if (suggested != null) listOf(suggested) + base.filter { it.id != suggested.id }
                                else base
                            } else {
                                base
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
                else -> {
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
