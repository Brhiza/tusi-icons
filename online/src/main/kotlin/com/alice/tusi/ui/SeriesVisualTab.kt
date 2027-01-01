package com.alice.tusi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.RegionSeriesRule
import com.alice.tusi.catalog.SeriesGroupMeta
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioToneConfig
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
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField

private const val REGION_SERIES_ID = "__region__"

@Composable
internal fun SeriesVisualTab(
    hub: HubState,
    startPad: Dp,
    endPad: Dp,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val recipe = hub.activeRecipe
    val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
    val primaryBit = catalog.packBitIndex(primaryStyle)
    val primaryMeta = catalog.packById[primaryStyle]
    val darkBg = primaryMeta?.needsDarkBg == true

    var viewMode by remember { mutableIntStateOf(0) } // 0=系列开关, 1=效果对比
    var detailSeriesId by remember { mutableStateOf<String?>(null) }
    val hasRegion = mapping.regionByPackage.isNotEmpty()
    val groups = catalog.seriesGroups
    val styleSeries = recipe.enabledSeriesFor(primaryStyle)
    val allSelected = groups.isNotEmpty() && groups.all { it.id in styleSeries }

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
        val list = mutableListOf<Pair<RegionSeriesRule, String>>()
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
                map[REGION_SERIES_ID] = (map[REGION_SERIES_ID] ?: 0) + 1
            }
        }
        map
    }
    val sortedGroups = remember(groups, deviceSeriesHits) {
        groups.withIndex().sortedWith(
            compareByDescending<IndexedValue<SeriesGroupMeta>> { (deviceSeriesHits[it.value.id] ?: 0) > 0 }
                .thenBy { it.index },
        ).map { it.value }
    }

    // Effective series/region replacements (includes whole-group toggles AND per-app single picks).
    val diffEntries = remember(hub.installedApps, recipe, catalog, mapping, primaryStyle, primaryBit) {
        val ov = recipe.overridesFor(primaryStyle)
        hub.installedApps.mapNotNull { app ->
            val did = mapping.resolveDrawable(app.flatComponent, app.packageName)
            val baseItem = did?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
            val resolved = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
            val appOverride = ov[app.flatComponent]

            val isSingleSeriesPick = appOverride is IconOverride.StyleIcon &&
                appOverride.useSeries &&
                normalizeStyleId(appOverride.styleId) == primaryStyle &&
                resolved is ResolvedIconSource.RemoteAsset &&
                resolved.key.kind == IconAssetKind.SERIES
            val isGroupSeriesHit = appOverride == null &&
                resolved is ResolvedIconSource.RemoteAsset &&
                resolved.key.kind == IconAssetKind.SERIES
            val regionRule = if (recipe.isRegionBadgeEnabledFor(app.packageName)) {
                mapping.regionByPackage[app.packageName]
            } else {
                null
            }
            if (!isSingleSeriesPick && !isGroupSeriesHit && regionRule == null) return@mapNotNull null

            val targetItem = if (appOverride is IconOverride.StyleIcon && appOverride.useSeries) {
                catalog.itemById[appOverride.iconId] ?: baseItem
            } else {
                baseItem
            }
            val seriesStem = if (isSingleSeriesPick || isGroupSeriesHit) {
                (resolved as ResolvedIconSource.RemoteAsset).key.iconId
            } else {
                null
            }
            val beforeIconId = baseItem?.id ?: targetItem?.id ?: return@mapNotNull null
            val tagLabel = when {
                regionRule != null -> "地区·${regionRule.badge}"
                isSingleSeriesPick -> "单选·${targetItem?.series?.groupName ?: "系列"}"
                else -> targetItem?.series?.groupName ?: "系列"
            }
            SeriesDiffRow(
                app = app,
                beforeIconId = beforeIconId,
                afterIconId = seriesStem ?: regionRule?.baseDrawableId ?: beforeIconId,
                afterIsSeries = seriesStem != null,
                badge = regionRule?.badge,
                brandHex = mapping.brandColors[beforeIconId],
                tagLabel = tagLabel,
                isSinglePick = isSingleSeriesPick || (regionRule != null && recipe.regionOverrides[app.packageName] == true),
            )
        }
    }

    val singlePickGroupCounts = remember(hub.installedApps, recipe, catalog, mapping, primaryStyle) {
        val ov = recipe.overridesFor(primaryStyle)
        val counts = LinkedHashMap<String, Int>()
        hub.installedApps.forEach { app ->
            val appOv = ov[app.flatComponent]
            if (appOv is IconOverride.StyleIcon && appOv.useSeries && normalizeStyleId(appOv.styleId) == primaryStyle) {
                val gId = catalog.itemById[appOv.iconId]?.series?.groupId ?: return@forEach
                counts[gId] = (counts[gId] ?: 0) + 1
            }
        }
        counts
    }
    val regionEnabledCount = remember(hub.installedApps, recipe, mapping) {
        hub.installedApps.count { app ->
            mapping.regionByPackage.containsKey(app.packageName) && recipe.isRegionBadgeEnabledFor(app.packageName)
        }
    }

    val totalDeviceHits = diffEntries.size
    val activeCategoryCount = styleSeries.size +
        singlePickGroupCounts.keys.count { it !in styleSeries } +
        if (regionEnabledCount > 0 || recipe.enableRegionBadge) 1 else 0

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeCard(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad, top = 2.dp),
            containerColor = colors.primary.copy(alpha = 0.08f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    OrangeText(
                        text = "本机生效 $totalDeviceHits 款 · 已选 $activeCategoryCount 类",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    OrangeText(
                        text = "系列 = 把银行、地图等同类应用统一成一套造型",
                        fontSize = 10.5.sp,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OrangeChip(
                    label = if (allSelected) "全关系列" else "全选系列",
                    minHeight = 30.dp,
                    cornerRadius = 8.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp),
                    onClick = { hub.toggleAllSeries(!allSelected) },
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        OrangeSegmentedTabRow(
            tabs = listOf("系列开关", "效果对比 $totalDeviceHits"),
            selectedIndex = viewMode,
            onTabSelected = { viewMode = it },
            height = 28.dp,
            cornerRadius = 9.dp,
            accentSelected = true,
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad),
        )
        Spacer(Modifier.height(4.dp))

        if (viewMode == 0) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 320.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (hasRegion) {
                    item(key = "series_region") {
                        val checked = recipe.enableRegionBadge
                        val devCnt = deviceSeriesHits[REGION_SERIES_ID] ?: 0
                        OrangeCard(
                            containerColor = if (checked || regionEnabledCount > 0) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp),
                            onClick = { detailSeriesId = REGION_SERIES_ID },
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
                                        OrangeText(
                                            text = "地区系列",
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        OrangeText(
                                            "本机 $devCnt / 规则 ${mapping.regionByPackage.size}",
                                            fontSize = 11.sp,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (!checked && regionEnabledCount > 0) {
                                            OrangeTag(text = "已单独选 $regionEnabledCount", tone = OrangeTagTone.Primary)
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    if (installedRegionRules.isNotEmpty()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            installedRegionRules.forEach { (rule, appLabel) ->
                                                TransformedPreviewIcon(
                                                    assetStore = hub.assetStore,
                                                    studioRepo = hub.studioRepo,
                                                    styleId = primaryStyle,
                                                    iconId = rule.baseDrawableId,
                                                    appearanceCode = "",
                                                    brandHex = mapping.brandColors[rule.baseDrawableId],
                                                    regionBadge = rule.badge,
                                                    size = 32.dp,
                                                    outputSize = 96,
                                                    fallbackText = appLabel,
                                                    darkPlate = darkBg,
                                                )
                                            }
                                        }
                                    } else {
                                        OrangeText(
                                            text = "本机未装 · 点此查看全部 ${mapping.regionByPackage.size}",
                                            fontSize = 10.5.sp,
                                            color = colors.textTertiary,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(6.dp))
                                OrangeCheckbox(
                                    checked = checked,
                                    onCheckedChange = { on -> hub.setGlobalRegionBadge(on) },
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                        }
                    }
                }

                items(sortedGroups, key = { "sg_${it.id}" }) { group ->
                    val checked = group.id in styleSeries
                    val singleCnt = singlePickGroupCounts[group.id] ?: 0
                    val devCnt = deviceSeriesHits[group.id] ?: 0
                    val installedPreviews = installedGroupPreviews[group.id].orEmpty()
                    OrangeCard(
                        containerColor = if (checked || singleCnt > 0) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp),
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
                                    OrangeText(
                                        text = group.name,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    OrangeText(
                                        "本机 $devCnt / 图库 ${group.count}",
                                        fontSize = 11.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!checked && singleCnt > 0) {
                                        OrangeTag(text = "已单独选 $singleCnt", tone = OrangeTagTone.Primary)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                if (installedPreviews.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        installedPreviews.forEach { (stem, appLabel) ->
                                            HybridIconImage(
                                                assetStore = hub.assetStore,
                                                styleId = primaryStyle,
                                                iconId = stem,
                                                kind = IconAssetKind.SERIES,
                                                size = 32.dp,
                                                fallbackText = appLabel,
                                                darkPlate = darkBg,
                                            )
                                        }
                                    }
                                } else {
                                    OrangeText(
                                        text = "本机未装 · 点此查看全部 ${group.count}",
                                        fontSize = 10.5.sp,
                                        color = colors.textTertiary,
                                    )
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            OrangeCheckbox(
                                checked = checked,
                                onCheckedChange = { hub.toggleSeriesGroup(group.id) },
                                modifier = Modifier.size(36.dp),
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
                        description = "在「系列开关」启用整组或点开单独勾选图标",
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 320.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                    contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(diffEntries, key = { "df_${it.app.flatComponent}" }) { row ->
                        OrangeCard(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = primaryStyle,
                                    iconId = row.beforeIconId,
                                    size = 36.dp,
                                    fallbackText = row.app.label,
                                    darkPlate = darkBg,
                                )
                                OrangeText("→", fontSize = 15.sp, color = colors.textTertiary, fontWeight = FontWeight.Bold)
                                if (row.badge != null) {
                                    TransformedPreviewIcon(
                                        assetStore = hub.assetStore,
                                        studioRepo = hub.studioRepo,
                                        styleId = primaryStyle,
                                        iconId = row.afterIconId,
                                        kind = if (row.afterIsSeries) IconAssetKind.SERIES else IconAssetKind.MAIN,
                                        appearanceCode = "",
                                        brandHex = row.brandHex,
                                        regionBadge = row.badge,
                                        size = 36.dp,
                                        outputSize = 96,
                                        fallbackText = row.app.label,
                                        darkPlate = darkBg,
                                    )
                                } else {
                                    HybridIconImage(
                                        assetStore = hub.assetStore,
                                        styleId = primaryStyle,
                                        iconId = row.afterIconId,
                                        kind = IconAssetKind.SERIES,
                                        size = 36.dp,
                                        fallbackText = row.app.label,
                                        darkPlate = darkBg,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(row.app.label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OrangeTag(
                                            text = row.tagLabel,
                                            tone = OrangeTagTone.Primary,
                                        )
                                        if (row.isSinglePick) {
                                            OrangeTag(text = "单独", tone = OrangeTagTone.Neutral)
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

private data class SeriesDiffRow(
    val app: InstalledAppEntry,
    val beforeIconId: String,
    val afterIconId: String,
    val afterIsSeries: Boolean,
    val badge: String?,
    val brandHex: String?,
    val tagLabel: String,
    val isSinglePick: Boolean,
)

private data class SeriesDetailRow(
    val key: String,
    val itemId: String,
    val label: String,
    val iconId: String,
    val packageName: String?,
    val badge: String?,
    val brandHex: String?,
    val installedApps: List<InstalledAppEntry>,
    val isReplaced: Boolean,
) {
    val installed: Boolean get() = installedApps.isNotEmpty()
}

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
    val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
    val primaryBit = catalog.packBitIndex(primaryStyle)
    val isRegion = seriesId == REGION_SERIES_ID
    val groupMeta = if (isRegion) null else catalog.seriesGroups.firstOrNull { it.id == seriesId }
    val title = if (isRegion) "地区系列" else (groupMeta?.name ?: seriesId)
    val enabled = if (isRegion) recipe.enableRegionBadge else seriesId in recipe.enabledSeriesFor(primaryStyle)

    val appsByPkg = remember(hub.installedApps) {
        hub.installedApps.groupBy { it.packageName }
    }
    val appsByBaseDrawable = remember(hub.installedApps, mapping) {
        val map = LinkedHashMap<String, MutableList<InstalledAppEntry>>()
        hub.installedApps.forEach { app ->
            val did = mapping.resolveDrawable(app.flatComponent, app.packageName) ?: return@forEach
            val base = mapping.resolveBaseDrawable(did)
            map.getOrPut(base) { mutableListOf() }.add(app)
        }
        map
    }

    val allRows = remember(seriesId, recipe, catalog, mapping, appsByPkg, appsByBaseDrawable, primaryStyle, primaryBit) {
        if (isRegion) {
            mapping.regionByPackage.values.map { rule ->
                val matched = appsByPkg[rule.packageName].orEmpty()
                val replaced = matched.isNotEmpty() && recipe.isRegionBadgeEnabledFor(rule.packageName)
                SeriesDetailRow(
                    key = "r_${rule.packageName}",
                    itemId = rule.baseDrawableId,
                    label = rule.displayName.ifBlank { rule.packageName },
                    iconId = rule.baseDrawableId,
                    packageName = rule.packageName,
                    badge = rule.badge,
                    brandHex = mapping.brandColors[rule.baseDrawableId],
                    installedApps = matched,
                    isReplaced = replaced,
                )
            }.sortedWith(compareByDescending<SeriesDetailRow> { it.isReplaced }.thenByDescending { it.installed })
        } else {
            catalog.items.mapNotNull { item ->
                val ref = item.series ?: return@mapNotNull null
                if (ref.groupId != seriesId || !item.hasSeriesIn(primaryBit)) return@mapNotNull null
                val matched = appsByBaseDrawable[item.id].orEmpty()
                val replaced = matched.any { app ->
                    val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                    src is ResolvedIconSource.RemoteAsset &&
                        src.key.styleId == primaryStyle &&
                        src.key.kind == IconAssetKind.SERIES &&
                        src.key.iconId == ref.stem
                }
                SeriesDetailRow(
                    key = "s_${item.id}",
                    itemId = item.id,
                    label = item.name,
                    iconId = ref.stem,
                    packageName = null,
                    badge = null,
                    brandHex = null,
                    installedApps = matched,
                    isReplaced = replaced,
                )
            }.sortedWith(compareByDescending<SeriesDetailRow> { it.isReplaced }.thenByDescending { it.installed })
        }
    }

    val installedCount = remember(allRows) { allRows.count { it.installed } }
    val replacedCount = remember(allRows) { allRows.count { it.isReplaced } }
    var scopeTab by remember { mutableIntStateOf(0) } // 0=全部, 1=本机已装
    var query by remember { mutableStateOf("") }
    var applyTargetRow by remember { mutableStateOf<SeriesDetailRow?>(null) }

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
                    text = "共 ${allRows.size} 枚 · 本机已装 $installedCount · 已选 $replacedCount",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                OrangeButton(
                    text = if (enabled) "关闭整组" else "启用整组",
                    style = if (enabled) OrangeButtonStyle.Secondary else OrangeButtonStyle.Primary,
                    minHeight = 30.dp,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    onClick = {
                        if (isRegion) hub.setGlobalRegionBadge(!enabled)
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
                        val tileShape = G2RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .clip(tileShape)
                                .background(if (row.isReplaced) colors.primary.copy(alpha = 0.08f) else Color.Transparent)
                                .border(
                                    width = if (row.isReplaced) 1.dp else 0.dp,
                                    color = if (row.isReplaced) colors.primary.copy(alpha = 0.55f) else Color.Transparent,
                                    shape = tileShape,
                                )
                                .clickable {
                                    if (row.installed) {
                                        if (isRegion) {
                                            val pkg = row.packageName ?: return@clickable
                                            hub.toggleSingleRegionForPackage(pkg)
                                        } else {
                                            hub.toggleSingleSeriesForApps(row.installedApps, seriesId, row.itemId)
                                        }
                                    } else {
                                        if (isRegion) {
                                            hub.toast("本机未安装该地区应用")
                                        } else {
                                            applyTargetRow = row
                                        }
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                if (isRegion && row.badge != null) {
                                    TransformedPreviewIcon(
                                        assetStore = hub.assetStore,
                                        studioRepo = hub.studioRepo,
                                        styleId = primaryStyle,
                                        iconId = row.iconId,
                                        appearanceCode = "",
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
                                        styleId = primaryStyle,
                                        iconId = row.iconId,
                                        kind = IconAssetKind.SERIES,
                                        size = 48.dp,
                                        fallbackText = row.label,
                                        darkPlate = darkBg,
                                    )
                                }
                                if (row.isReplaced || row.installed) {
                                    SelectionCheckBadge(
                                        checked = row.isReplaced,
                                        borderColor = colors.cardSurface,
                                        modifier = Modifier.offset(x = 3.dp, y = (-3).dp),
                                        size = 18.dp,
                                    )
                                }
                            }
                            OrangeText(
                                text = row.label,
                                fontSize = 10.5.sp,
                                color = if (row.isReplaced) colors.primary else colors.textSecondary,
                                fontWeight = if (row.isReplaced) FontWeight.SemiBold else FontWeight.Normal,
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

    applyTargetRow?.let { row ->
        SeriesApplyTargetSheet(
            hub = hub,
            row = row,
            primaryStyle = primaryStyle,
            darkBg = darkBg,
            onDismiss = { applyTargetRow = null },
        )
    }
}

@Composable
private fun SeriesApplyTargetSheet(
    hub: HubState,
    row: SeriesDetailRow,
    primaryStyle: String,
    darkBg: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = OrangeTheme.colors
    var appQuery by remember { mutableStateOf("") }
    val filteredApps = remember(hub.installedApps, appQuery) {
        val q = appQuery.trim()
        if (q.isEmpty()) hub.installedApps.take(50)
        else hub.installedApps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }.take(50)
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        title = "套用到本机应用",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HybridIconImage(
                    assetStore = hub.assetStore,
                    styleId = primaryStyle,
                    iconId = row.iconId,
                    kind = IconAssetKind.SERIES,
                    size = 44.dp,
                    fallbackText = row.label,
                    darkPlate = darkBg,
                )
                OrangeText(
                    text = "选择要使用「${row.label}」系列图标的应用",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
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
                        onClick = {
                            hub.setAppOverride(
                                app.flatComponent,
                                IconOverride.StyleIcon(primaryStyle, row.itemId, useSeries = true),
                            )
                            onDismiss()
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SystemAppIconImage(app.packageName, 32.dp)
                            OrangeText(app.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            OrangeText("套用", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
