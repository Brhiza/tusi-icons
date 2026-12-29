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
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.IconOverride
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField

private val REPLACE_FILTERS = listOf("未适配", "全部", "已适配", "已替换")
private val REPLACE_SHEET_TABS = listOf("跨风格", "图库", "通用")

/**
 * Step 1: Pick a favorite icon style with live coverage counts and real sample icons.
 */
@Composable
internal fun StyleSelectStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onNext: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe
    val packs = hub.remoteIndex?.packs.orEmpty()
    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin

    if (catalog == null || mapping == null || packs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = startPad, end = endPad, bottom = contentPadding.calculateBottomPadding()),
            contentAlignment = Alignment.Center,
        ) {
            OrangeEmptyState(
                title = if (hub.refreshing) "正在同步云端图库" else "暂无云端图库",
                description = hub.lastError ?: "联网后同步全部风格索引",
                actionText = "立即同步",
                onAction = { hub.refreshAll(forceRemote = true) },
            )
        }
        return
    }

    val unadaptedCount = remember(hub.installedApps, recipe, catalog, mapping) {
        hub.installedApps.count {
            CustomApkPacker.resolveSourceForApp(it, recipe, catalog, mapping) is ResolvedIconSource.Unadapted
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .orangeOverScroll(),
            contentPadding = PaddingValues(start = startPad, end = endPad, top = 12.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(packs, key = { it.styleId }) { pack ->
                val selected = pack.styleId == recipe.primaryStyleId
                val cov = hub.coverageByStyle[pack.styleId]
                val packMeta = catalog.packById[pack.styleId]
                val packBit = catalog.packBitIndex(pack.styleId)
                val previewIds = remember(pack.styleId, hub.installedApps, catalog, mapping) {
                    val fromInstalled = hub.installedApps.mapNotNull { app ->
                        val did = mapping.resolveDrawable(app.flatComponent, app.packageName) ?: return@mapNotNull null
                        val item = catalog.itemById[did] ?: catalog.itemById[mapping.resolveBaseDrawable(did)] ?: return@mapNotNull null
                        if (item.hasMainIn(packBit)) item.id to item.name else null
                    }.distinctBy { it.first }.take(4)
                    if (fromInstalled.size >= 4) fromInstalled
                    else (fromInstalled + catalog.items.filter { it.hasMainIn(packBit) }.take(8).map { it.id to it.name })
                        .distinctBy { it.first }
                        .take(4)
                }

                OrangeCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (selected) Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(16.dp))
                            else Modifier,
                        ),
                    containerColor = if (selected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                    contentPadding = PaddingValues(12.dp),
                    onClick = { hub.setPrimaryStyle(pack.styleId) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RemoteUrlImage(
                                url = pack.iconUrl,
                                contentDescription = pack.shortName,
                                maxPx = 96,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(G2RoundedCornerShape(9.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText(
                                    text = pack.shortName,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (selected) colors.primary else colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (cov != null && cov.totalApps > 0) {
                                    OrangeText(
                                        text = "${cov.adaptedCount}/${cov.totalApps}",
                                        fontSize = 11.sp,
                                        color = if (selected) colors.primary.copy(alpha = 0.85f) else colors.textTertiary,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (selected) {
                                CheckIcon(tint = colors.primary, size = 16.dp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            previewIds.forEach { (id, name) ->
                                HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = pack.styleId,
                                    iconId = id,
                                    size = 30.dp,
                                    fallbackText = name,
                                    darkPlate = packMeta?.needsDarkBg == true,
                                )
                            }
                        }
                    }
                }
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
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(
                text = if (unadaptedCount > 0) "下一步 · 处理 $unadaptedCount 个未适配" else "下一步",
                modifier = Modifier.fillMaxWidth(),
                onClick = onNext,
            )
        }
    }
}

/**
 * Step 2: Prompt unadapted apps, offer one-click auto adaptation (with undo),
 * and allow replacing any app via cross-style, full library, generic icons, or uploaded image.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdaptReplaceStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickLocalIcon: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe
    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin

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

    val counts = remember(hub.installedApps, recipe, catalog, mapping) {
        var adapted = 0
        var unadapted = 0
        var replaced = 0
        hub.installedApps.forEach { app ->
            if (recipe.overrides.containsKey(app.flatComponent)) replaced++
            val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
            if (src is ResolvedIconSource.Unadapted) unadapted++ else adapted++
        }
        Triple(unadapted, adapted, replaced)
    }
    val unadaptedCount = counts.first
    val adaptedCount = counts.second
    val replacedCount = counts.third

    var filterIdx by remember(recipe.primaryStyleId) {
        mutableIntStateOf(if (unadaptedCount > 0) 0 else 1)
    }
    var showSearch by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var darkPreview by remember { mutableStateOf(false) }

    val displayedApps = remember(hub.installedApps, recipe, catalog, mapping, search, filterIdx) {
        val q = search.trim()
        hub.installedApps.filter { app ->
            val matchSearch = q.isEmpty() ||
                app.label.contains(q, ignoreCase = true) ||
                app.packageName.contains(q, ignoreCase = true)
            if (!matchSearch) return@filter false
            when (filterIdx) {
                0 -> CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping) is ResolvedIconSource.Unadapted
                2 -> CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping) !is ResolvedIconSource.Unadapted
                3 -> recipe.overrides.containsKey(app.flatComponent)
                else -> true
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact status + one-click adapt banner
        OrangeCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, top = 10.dp),
            containerColor = if (unadaptedCount > 0) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    OrangeText(
                        text = if (unadaptedCount > 0) "未适配 $unadaptedCount 个应用" else "全部 ${hub.installedApps.size} 个应用已适配",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (unadaptedCount > 0) colors.primary else colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hub.lastAutoAdaptBackup != null) {
                    OrangeButton(
                        text = "撤销",
                        style = OrangeButtonStyle.Ghost,
                        minHeight = 30.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        onClick = { hub.undoLastAutoAdapt() },
                    )
                }
                if (unadaptedCount > 0) {
                    OrangeButton(
                        text = "提交反馈",
                        style = OrangeButtonStyle.Ghost,
                        minHeight = 30.dp,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        onClick = { hub.showFeedbackSheet = true },
                    )
                    OrangeButton(
                        text = "一键适配",
                        minHeight = 30.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        onClick = { hub.oneClickAdaptUnadapted() },
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Filter chips + search & preview background toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad),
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
            OrangeChip(
                label = if (darkPreview) "深底" else "浅底",
                selected = darkPreview,
                minHeight = 30.dp,
                onClick = { darkPreview = !darkPreview },
            )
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

        Spacer(Modifier.height(8.dp))

        if (displayedApps.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                OrangeEmptyState(
                    title = if (filterIdx == 0 && unadaptedCount == 0) "已全部适配" else "无匹配应用",
                    actionText = if (filterIdx == 0) "查看全部" else null,
                    onAction = if (filterIdx == 0) ({ filterIdx = 1 }) else null,
                )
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
                    val hasOverride = recipe.overrides.containsKey(app.flatComponent)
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

    var sheetTab by remember(app.flatComponent, item != null) {
        mutableIntStateOf(if (item != null) 0 else 1)
    }
    var libraryStyleId by remember(recipe.primaryStyleId) { mutableStateOf(recipe.primaryStyleId) }
    var libraryQuery by remember { mutableStateOf("") }
    var genericQuery by remember { mutableStateOf("") }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.pendingCompareApp = null },
        title = app.label,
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
                    else -> SystemAppIconImage(app.packageName, 52.dp)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    OrangeText(text = app.packageName, fontSize = 11.5.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tagText = when (currentSrc) {
                        is ResolvedIconSource.RemoteAsset -> catalog.packById[currentSrc.key.styleId]?.shortName ?: currentSrc.key.styleId
                        is ResolvedIconSource.LocalFile -> "自定义图片"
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
                if (recipe.overrides.containsKey(app.flatComponent)) {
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
                                text = "当前应用未收录，可在「图库」「通用」选择或上传图片",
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
                                catalog.packs.forEach { p ->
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
                            items(catalog.packs, key = { it.id }) { p ->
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
                else -> {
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
                        val matches = remember(catalog, targetBit, genericQuery) {
                            val q = genericQuery.trim()
                            catalog.genericItems.filter { cand ->
                                (targetBit < 0 || cand.hasMainIn(targetBit)) &&
                                    (q.isEmpty() || cand.name.contains(q, ignoreCase = true) ||
                                        cand.id.contains(q, ignoreCase = true) ||
                                        cand.aliases.any { it.contains(q, ignoreCase = true) })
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
            }
        }
    }
}
