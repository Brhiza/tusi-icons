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
import com.alice.tusi.studio.StudioBackdropPreset
import com.alice.tusi.studio.StudioToneConfig
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.preference.OrangePreferenceCategory
import com.orange.preference.OrangePreferenceDivider
import com.orange.preference.OrangeSwitchPreference
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeSlider
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import com.orange.ui.OrangeTopAppBar
import kotlin.math.roundToInt

private val WORKBENCH_MODES = listOf("本机应用", "全部图库")
private val APP_FILTERS = listOf("全部", "已适配", "未适配", "已替换")

@Composable
internal fun StudioWorkbenchScreen(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickLocalIcon: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    var modeTab by remember { mutableIntStateOf(0) }
    var filterIdx by remember { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var darkPreview by remember { mutableStateOf(false) }
    var onlyGeneric by remember { mutableStateOf(false) }

    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe
    val packs = hub.remoteIndex?.packs.orEmpty()
    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "吐司图标",
            compact = true,
            applyStatusBarsPadding = false,
            actions = {
                OrangeIconButton(
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) search = ""
                    },
                    size = 36.dp,
                ) {
                    SearchIcon(tint = if (showSearch) colors.primary else colors.textPrimary)
                }
                OrangeIconButton(
                    onClick = { hub.showAppearanceSheet = true },
                    size = 36.dp,
                ) {
                    TuneIcon(tint = colors.textPrimary)
                }
                OrangeIconButton(
                    onClick = { hub.refreshAll(forceRemote = true) },
                    size = 36.dp,
                ) {
                    RefreshIcon(tint = colors.textPrimary)
                }
            },
        )

        if (hub.refreshing) {
            OrangeLinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OrangeSpacing.CardHorizontalMargin),
            )
            Spacer(Modifier.height(6.dp))
        }

        // Style capsule rail
        if (packs.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = OrangeSpacing.CardHorizontalMargin),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(packs, key = { it.styleId }) { pack ->
                    val selected = pack.styleId == recipe.primaryStyleId
                    val cov = hub.coverageByStyle[pack.styleId]
                    val shape = G2RoundedCornerShape(14.dp)
                    Row(
                        modifier = Modifier
                            .height(44.dp)
                            .clip(shape)
                            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.cardSurface)
                            .border(
                                width = if (selected) 1.5.dp else 0.5.dp,
                                color = if (selected) colors.primary else colors.divider,
                                shape = shape,
                            )
                            .clickable { hub.setPrimaryStyle(pack.styleId) }
                            .padding(start = 7.dp, end = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        RemoteUrlImage(
                            url = pack.iconUrl,
                            contentDescription = pack.shortName,
                            maxPx = 96,
                            modifier = Modifier
                                .size(28.dp)
                                .clip(G2RoundedCornerShape(8.dp)),
                        )
                        Column(verticalArrangement = Arrangement.Center) {
                            OrangeText(
                                text = pack.shortName,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) colors.primary else colors.textPrimary,
                                maxLines = 1,
                            )
                            if (cov != null && cov.totalApps > 0) {
                                OrangeText(
                                    text = "${cov.adaptedCount}/${cov.totalApps}",
                                    fontSize = 10.sp,
                                    color = if (selected) colors.primary.copy(alpha = 0.85f) else colors.textTertiary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Fixed-height mode & preview bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OrangeSpacing.CardHorizontalMargin),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OrangeSegmentedTabRow(
                tabs = WORKBENCH_MODES,
                selectedIndex = modeTab,
                onTabSelected = { modeTab = it },
                accentSelected = true,
                height = 38.dp,
                cornerRadius = 12.dp,
                modifier = Modifier.weight(1f),
            )
            OrangeChip(
                label = if (darkPreview) "深底" else "浅底",
                selected = darkPreview,
                minHeight = 36.dp,
                onClick = { darkPreview = !darkPreview },
            )
        }

        AnimatedVisibility(
            visible = showSearch,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            OrangeTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = if (modeTab == 0) "搜索应用或包名" else "搜索图标名或别名",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OrangeSpacing.CardHorizontalMargin, vertical = 8.dp),
            )
        }

        Spacer(Modifier.height(8.dp))

        if (catalog == null || mapping == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(
                    title = if (hub.refreshing) "正在同步云端图库" else "暂无云端图库",
                    description = hub.lastError ?: "联网后同步全部风格索引",
                    actionText = "立即同步",
                    onAction = { hub.refreshAll(forceRemote = true) },
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            return@Column
        }

        if (modeTab == 0) {
            // Compact filter chips row
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = OrangeSpacing.CardHorizontalMargin),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(APP_FILTERS.size) { idx ->
                    val label = APP_FILTERS[idx]
                    val count = remember(hub.installedApps, recipe, catalog, mapping, idx) {
                        when (idx) {
                            0 -> hub.installedApps.size
                            1 -> hub.installedApps.count {
                                CustomApkPacker.resolveSourceForApp(it, recipe, catalog, mapping) !is ResolvedIconSource.Unadapted
                            }
                            2 -> hub.installedApps.count {
                                CustomApkPacker.resolveSourceForApp(it, recipe, catalog, mapping) is ResolvedIconSource.Unadapted
                            }
                            else -> hub.installedApps.count { recipe.overrides.containsKey(it.flatComponent) }
                        }
                    }
                    OrangeChip(
                        label = "$label $count",
                        selected = filterIdx == idx,
                        minHeight = 30.dp,
                        onClick = { filterIdx = idx },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            val displayedApps = remember(hub.installedApps, recipe, catalog, mapping, search, filterIdx) {
                val q = search.trim()
                hub.installedApps.filter { app ->
                    val matchSearch = q.isEmpty() ||
                        app.label.contains(q, ignoreCase = true) ||
                        app.packageName.contains(q, ignoreCase = true)
                    if (!matchSearch) return@filter false
                    when (filterIdx) {
                        1 -> CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping) !is ResolvedIconSource.Unadapted
                        2 -> CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping) is ResolvedIconSource.Unadapted
                        3 -> recipe.overrides.containsKey(app.flatComponent)
                        else -> true
                    }
                }
            }

            if (displayedApps.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    OrangeEmptyState(
                        title = "无匹配应用",
                        description = "调整筛选或搜索词",
                    )
                }
            } else {
                val gridBg = if (darkPreview) Color(0xFF14171C) else Color.Transparent
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 80.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .background(gridBg)
                        .orangeOverScroll(),
                    contentPadding = PaddingValues(
                        start = startPad,
                        end = endPad,
                        top = 6.dp,
                        bottom = contentPadding.calculateBottomPadding() + 20.dp,
                    ),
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
        } else {
            // Library mode
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = OrangeSpacing.CardHorizontalMargin),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeChip(
                    label = "全部",
                    selected = !onlyGeneric,
                    minHeight = 30.dp,
                    onClick = { onlyGeneric = false },
                )
                OrangeChip(
                    label = "通用 ${catalog.genericItems.size}",
                    selected = onlyGeneric,
                    minHeight = 30.dp,
                    onClick = { onlyGeneric = true },
                )
            }
            Spacer(Modifier.height(8.dp))

            val primaryBit = catalog.packBitIndex(recipe.primaryStyleId)
            val displayedIcons = remember(catalog, onlyGeneric, search, recipe.primaryStyleId) {
                val q = search.trim()
                catalog.items.filter { item ->
                    (!onlyGeneric || item.isGeneric) &&
                        item.hasMainIn(primaryBit) &&
                        (q.isEmpty() || item.name.contains(q, ignoreCase = true) ||
                            item.id.contains(q, ignoreCase = true) ||
                            item.aliases.any { it.contains(q, ignoreCase = true) })
                }.take(240)
            }
            val gridBg = if (darkPreview) Color(0xFF14171C) else Color.Transparent
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 80.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .background(gridBg)
                    .orangeOverScroll(),
                contentPadding = PaddingValues(
                    start = startPad,
                    end = endPad,
                    top = 6.dp,
                    bottom = contentPadding.calculateBottomPadding() + 20.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(displayedIcons, key = { it.id }) { item ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(G2RoundedCornerShape(14.dp))
                            .clickable {
                                hub.pendingSingleExportIcon = Triple(recipe.primaryStyleId, item.id, IconAssetKind.MAIN)
                                onSaveSingleIcon("${recipe.primaryStyleId}_${item.id}.png")
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        HybridIconImage(
                            assetStore = hub.assetStore,
                            styleId = recipe.primaryStyleId,
                            iconId = item.id,
                            size = 54.dp,
                            fallbackText = item.name,
                            darkPlate = darkPreview,
                        )
                        OrangeText(
                            text = item.name,
                            fontSize = 11.5.sp,
                            color = if (darkPreview) Color(0xFFEDEFF2) else colors.textSecondary,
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

    hub.pendingCompareApp?.let { app ->
        CrossStyleCompareSheet(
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

    if (hub.showAppearanceSheet) {
        AppearanceControlSheet(hub = hub)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceControlSheet(hub: HubState) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val recipe = hub.activeRecipe

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.showAppearanceSheet = false },
        title = "外观与系列",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OrangePreferenceCategory(title = "底板") {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioBackdropPreset.entries.forEach { preset ->
                        OrangeChip(
                            label = preset.label,
                            selected = recipe.backdrop.preset == preset,
                            minHeight = 32.dp,
                            onClick = { hub.updateBackdrop(recipe.backdrop.copy(preset = preset)) },
                        )
                    }
                }
                if (recipe.backdrop.isEnabled) {
                    OrangePreferenceDivider()
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        OrangeText(
                            text = "前景比例 ${recipe.backdrop.foregroundScalePercent}%",
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                        )
                        OrangeSlider(
                            value = recipe.backdrop.foregroundScalePercent.toFloat(),
                            valueRange = 55f..100f,
                            onValueChange = {
                                hub.updateBackdrop(recipe.backdrop.copy(foregroundScalePercent = it.roundToInt()))
                            },
                        )
                    }
                }
            }

            OrangePreferenceCategory(title = "调色与尺寸") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OrangeText("缩放 ${recipe.tone.scalePercent}%", fontSize = 12.sp, color = colors.textSecondary)
                        OrangeButton(
                            text = "重置",
                            style = OrangeButtonStyle.Ghost,
                            minHeight = 26.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            onClick = { hub.updateTone(StudioToneConfig()) },
                        )
                    }
                    OrangeSlider(
                        value = recipe.tone.scalePercent.toFloat(),
                        valueRange = 70f..120f,
                        onValueChange = { hub.updateTone(recipe.tone.copy(scalePercent = it.roundToInt())) },
                    )
                    OrangeText("亮度 ${recipe.tone.brightness}", fontSize = 12.sp, color = colors.textSecondary)
                    OrangeSlider(
                        value = recipe.tone.brightness.toFloat(),
                        valueRange = -40f..40f,
                        bipolarCenter = 0f,
                        onValueChange = { hub.updateTone(recipe.tone.copy(brightness = it.roundToInt())) },
                    )
                    OrangeText("饱和度 ${recipe.tone.saturation}%", fontSize = 12.sp, color = colors.textSecondary)
                    OrangeSlider(
                        value = recipe.tone.saturation.toFloat(),
                        valueRange = 0f..160f,
                        onValueChange = { hub.updateTone(recipe.tone.copy(saturation = it.roundToInt())) },
                    )
                    OrangeText("冷暖 ${recipe.tone.warmth}", fontSize = 12.sp, color = colors.textSecondary)
                    OrangeSlider(
                        value = recipe.tone.warmth.toFloat(),
                        valueRange = -30f..30f,
                        bipolarCenter = 0f,
                        onValueChange = { hub.updateTone(recipe.tone.copy(warmth = it.roundToInt())) },
                    )
                }
            }

            if (catalog.seriesGroups.isNotEmpty()) {
                OrangePreferenceCategory(title = "系列图标") {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        catalog.seriesGroups.forEach { group ->
                            OrangeChip(
                                label = group.name,
                                selected = group.id in recipe.enabledSeries,
                                minHeight = 32.dp,
                                onClick = { hub.toggleSeriesGroup(group.id) },
                            )
                        }
                    }
                }
            }

            OrangePreferenceCategory(title = "开关") {
                OrangeSwitchPreference(
                    title = "地区字铭牌",
                    summary = "省移动 / 农信等叠加右下角短字",
                    checked = recipe.enableRegionBadge,
                    onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(enableRegionBadge = on) } },
                )
                OrangePreferenceDivider()
                OrangeSwitchPreference(
                    title = "未适配自动遮罩",
                    summary = "未收录应用套用统一底板",
                    checked = recipe.unadaptedMask,
                    onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(unadaptedMask = on) } },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CrossStyleCompareSheet(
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

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.pendingCompareApp = null },
        title = app.label,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        size = 56.dp,
                        fallbackText = app.label,
                    )
                    is ResolvedIconSource.LocalFile -> LocalCustomIconImage(hub.studioRepo, currentSrc.fileName, 56.dp)
                    else -> SystemAppIconImage(app.packageName, 56.dp)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    OrangeText(text = app.packageName, fontSize = 11.5.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val tagText = when (currentSrc) {
                        is ResolvedIconSource.RemoteAsset -> catalog.packById[currentSrc.key.styleId]?.shortName ?: currentSrc.key.styleId
                        is ResolvedIconSource.LocalFile -> "自定义图片"
                        ResolvedIconSource.KeepOriginal -> "原标"
                        ResolvedIconSource.Unadapted -> "未适配"
                    }
                    OrangeTag(text = tagText, tone = if (currentSrc is ResolvedIconSource.Unadapted) OrangeTagTone.Warning else OrangeTagTone.Primary)
                }
            }

            if (item != null) {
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
                                    size = 50.dp,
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
                                        size = 50.dp,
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

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeChip(label = "本地图片", minHeight = 34.dp, onClick = onPickLocalIcon)
                OrangeChip(
                    label = "保留原标",
                    minHeight = 34.dp,
                    onClick = {
                        hub.setAppOverride(app.flatComponent, IconOverride.KeepOriginal)
                        hub.pendingCompareApp = null
                    },
                )
                if (currentSrc is ResolvedIconSource.RemoteAsset) {
                    OrangeChip(
                        label = "存 PNG",
                        minHeight = 34.dp,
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
                        minHeight = 34.dp,
                        onClick = {
                            hub.setAppOverride(app.flatComponent, null)
                            hub.pendingCompareApp = null
                        },
                    )
                }
            }
        }
    }
}
