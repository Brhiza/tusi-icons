package com.alice.toast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeCenteredContent
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeCheckbox
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeSearchBar
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText

/**
 * Full-screen series selector & live replacement preview.
 */
@Composable
internal fun SeriesPage(
    state: ToastAppState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val colors = OrangeTheme.colors
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val groups = state.seriesIcons.groups()
    val region = state.regionSeries
    val hasRegion = !region.isEmpty()
    val enabled = state.enabledSeries
    val hasAnyGroup = groups.isNotEmpty() || hasRegion
    val allSelected = hasAnyGroup &&
        groups.all { it.id in enabled } &&
        (!hasRegion || RegionSeries.SERIES_ID in enabled)

    var mobileTab by remember { mutableIntStateOf(0) }
    var previewScope by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        state.ensureAppsLoaded()
    }

    val loadedApps = state.apps
    val choices = state.choices
    val prefer = Product.SMARTISAN && state.preferOriginals
    val deviceCounts = remember(loadedApps) {
        val map = HashMap<String, Int>()
        loadedApps?.entries?.forEach { app ->
            val sid = app.seriesId
            if (sid != null) map[sid] = (map[sid] ?: 0) + 1
            if (app.regionBadge != null && app.toast != null) {
                map[RegionSeries.SERIES_ID] = (map[RegionSeries.SERIES_ID] ?: 0) + 1
            }
        }
        map
    }
    val devicePreview = remember(loadedApps, enabled) {
        loadedApps?.entries?.filter { it.isSeriesReplaced(enabled) } ?: emptyList()
    }
    val deviceReplacedCount = remember(devicePreview, choices) {
        devicePreview.count { it.id !in choices }
    }
    val catalogPreview = remember(state.seriesIcons, enabled) {
        state.seriesIcons.entriesFor(enabled)
    }
    val regionChecked = RegionSeries.SERIES_ID in enabled
    val regionCatalogCount = if (hasRegion && regionChecked) region.entries().size else 0
    val q = query.trim().lowercase()

    val summaryBanner: @Composable () -> Unit = {
        OrangeCard(
            containerColor = colors.primary.copy(alpha = 0.08f),
            contentPadding = UiSpace.BannerPadding,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText(
                    text = if (loadedApps != null) {
                        "将替换本机 $deviceReplacedCount 款 · 图库 ${catalogPreview.size + regionCatalogCount} 枚"
                    } else {
                        "已选 ${enabled.size} 类 · 将替换图库 ${catalogPreview.size + regionCatalogCount} 枚"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (embedded && hasAnyGroup) {
                    Spacer(Modifier.width(8.dp))
                    OrangeChip(
                        label = if (allSelected) "全关" else "全选",
                        minHeight = UiHeight.ChipCompact,
                        onClick = { state.toggleAllSeries(!allSelected) },
                    )
                } else {
                    OrangeText("手选优先", fontSize = 11.sp, color = colors.textSecondary)
                }
            }
        }
    }

    val groupsList: @Composable () -> Unit = {
        LazyColumn(
            modifier = Modifier.fillMaxSize().orangeOverScroll(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
        ) {
            if (hasRegion) {
                item(key = "g_region") {
                    val devCnt = deviceCounts[RegionSeries.SERIES_ID] ?: 0
                    val previews = remember(region) { region.previewEntries(5) }
                    OrangeCard(
                        containerColor = if (regionChecked) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                        contentPadding = UiSpace.CardPadding,
                        onClick = { state.toggleSeries(RegionSeries.SERIES_ID, !regionChecked) },
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OrangeText(RegionSeries.SERIES_NAME, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                    OrangeText(
                                        if (loadedApps != null) "本机 $devCnt / 规则 ${region.entries().size}" else "规则 ${region.entries().size}",
                                        fontSize = 11.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                OrangeText("同标多地区应用右下角叠加字铭牌", fontSize = 11.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    previews.forEach { entry ->
                                        val synth = RegionSeries.syntheticId(entry.iconId, entry.badge)
                                        if (synth != null) {
                                            SeriesThumbBox(state, "r/$synth")
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            OrangeCheckbox(checked = regionChecked, onCheckedChange = { state.toggleSeries(RegionSeries.SERIES_ID, it) })
                        }
                    }
                }
            }
            items(groups, key = { "g_${it.id}" }) { group ->
                val checked = group.id in enabled
                val devCnt = deviceCounts[group.id] ?: 0
                OrangeCard(
                    containerColor = if (checked) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                    contentPadding = UiSpace.CardPadding,
                    onClick = { state.toggleSeries(group.id, !checked) },
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OrangeText(group.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                OrangeText(
                                    if (loadedApps != null) "本机 $devCnt / 图库 ${group.count}" else "图库 ${group.count}",
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                group.previewTargets.take(5).forEach { targetId ->
                                    SeriesThumbBox(state, "r/$targetId")
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        OrangeCheckbox(checked = checked, onCheckedChange = { state.toggleSeries(group.id, it) })
                    }
                }
            }
        }
    }

    val previewPane: @Composable () -> Unit = {
        val visibleDevice = remember(devicePreview, q) {
            if (q.isEmpty()) devicePreview
            else devicePreview.filter { it.label.lowercase().contains(q) || it.id.lowercase().contains(q) }
        }
        val visibleCatalog = remember(catalogPreview, q) {
            if (q.isEmpty()) catalogPreview
            else catalogPreview.filter { state.labelForKey("t/${it.iconId}").lowercase().contains(q) || it.iconId.lowercase().contains(q) }
        }
        val visibleRegion = remember(region, regionChecked, q) {
            if (!regionChecked || !hasRegion) emptyList()
            else {
                val all = region.entries()
                if (q.isEmpty()) all
                else all.filter { it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            OrangeSegmentedTabRow(
                tabs = listOf("本机应用 ${devicePreview.size}", "全部图库 ${catalogPreview.size + regionCatalogCount}"),
                selectedIndex = previewScope,
                onTabSelected = { previewScope = it },
                height = UiHeight.SegmentedTab,
                cornerRadius = UiRadius.Card,
                accentSelected = true,
            )
            Spacer(Modifier.height(8.dp))
            OrangeSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = if (previewScope == 0) "搜索已命中应用" else "搜索系列图库",
                useGlass = false,
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                if (previewScope == 0) {
                    if (state.appsLoading) {
                        item(key = "dev_loading") {
                            OrangeText("正在读取本机应用…", fontSize = 12.sp, color = colors.textSecondary, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    } else if (visibleDevice.isEmpty()) {
                        item(key = "dev_empty") {
                            OrangeText(
                                text = if (enabled.isEmpty()) "开启任一系列即可预览本机替换效果。" else "没有匹配的本机应用。",
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    } else {
                        items(visibleDevice, key = { "dp_${it.id}" }) { app ->
                            SeriesPreviewCard(
                                state = state,
                                title = app.label,
                                seriesName = app.effectiveSeriesLabel(enabled),
                                beforeKey = app.key(prefer),
                                afterKey = app.key(prefer, enabled) ?: "r/${app.seriesTarget}",
                                manualKept = app.id in choices,
                            )
                        }
                    }
                } else {
                    if (visibleCatalog.isEmpty() && visibleRegion.isEmpty()) {
                        item(key = "cat_empty") {
                            OrangeText(
                                text = if (enabled.isEmpty()) "开启任一系列即可预览图库替换效果。" else "没有匹配的系列图标。",
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    } else {
                        items(visibleRegion, key = { "rcp_${it.packageName}" }) { entry ->
                            val baseKey = state.seriesIcons.entryFor(entry.iconId)
                                ?.takeIf { it.seriesId in enabled }?.targetId ?: entry.iconId
                            val synth = RegionSeries.syntheticId(baseKey, entry.badge) ?: baseKey
                            SeriesPreviewCard(
                                state = state,
                                title = entry.label.ifEmpty { state.labelForKey("t/${entry.iconId}") },
                                seriesName = RegionSeries.SERIES_NAME,
                                beforeKey = "t/${entry.iconId}",
                                afterKey = "r/$synth",
                                manualKept = false,
                            )
                        }
                        items(visibleCatalog, key = { "cp_${it.iconId}" }) { entry ->
                            SeriesPreviewCard(
                                state = state,
                                title = state.labelForKey("t/${entry.iconId}"),
                                seriesName = entry.seriesName,
                                beforeKey = "t/${entry.iconId}",
                                afterKey = "r/${entry.targetId}",
                                manualKept = false,
                            )
                        }
                    }
                }
            }
        }
    }

    val pageBody: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        if (!hasAnyGroup) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(
                    title = "暂未配置系列映射",
                    description = "当前图标包尚未包含可切换的系列变体。",
                )
            }
        } else if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = UiSpace.TwoPaneMasterWidth,
                masterPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = if (embedded) 0.dp else UiSpace.ScreenHorizontal,
                                end = 12.dp,
                                top = 8.dp,
                                bottom = 12.dp,
                            ),
                    ) {
                        summaryBanner()
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) { groupsList() }
                    }
                },
                detailPane = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = 8.dp,
                                end = if (embedded) 0.dp else UiSpace.ScreenHorizontal,
                                top = 8.dp,
                                bottom = 12.dp,
                            ),
                    ) {
                        previewPane()
                    }
                },
            )
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                OrangeCenteredContent(maxWidth = UiSpace.SubPageMaxWidth) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                horizontal = if (embedded) 0.dp else UiSpace.ScreenHorizontal,
                                vertical = 8.dp,
                            ),
                    ) {
                        summaryBanner()
                        Spacer(Modifier.height(10.dp))
                        OrangeSegmentedTabRow(
                            tabs = listOf("选择系列", "替换预览"),
                            selectedIndex = mobileTab,
                            onTabSelected = { mobileTab = it },
                            accentSelected = true,
                            height = UiHeight.SegmentedTab,
                            cornerRadius = UiRadius.Card,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            if (mobileTab == 0) groupsList() else previewPane()
                        }
                    }
                }
            }
        }
    }

    if (embedded) {
        Column(modifier = Modifier.fillMaxSize(), content = pageBody)
    } else {
        FullWidthSubPageScaffold(
            title = "系列图标",
            contentPadding = contentPadding,
            onBack = onBack,
            actions = {
                if (hasAnyGroup) {
                    OrangeChip(
                        label = if (allSelected) "全关" else "全选",
                        minHeight = UiHeight.Chip,
                        onClick = { state.toggleAllSeries(!allSelected) },
                    )
                }
            },
            content = pageBody,
        )
    }
}

@Composable
private fun SeriesThumbBox(state: ToastAppState, key: String) {
    ToastIconShowcaseBox(
        state = state,
        key = key,
        size = 28.dp,
        iconSize = 23.dp,
        cornerRadius = UiRadius.Compact,
    )
}

@Composable
private fun SeriesPreviewCard(
    state: ToastAppState,
    title: String,
    seriesName: String,
    beforeKey: String?,
    afterKey: String,
    manualKept: Boolean,
) {
    val colors = OrangeTheme.colors
    OrangeCard(contentPadding = UiSpace.CardPadding) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SeriesPreviewIcon(state, beforeKey)
            OrangeText(
                text = "→",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            SeriesPreviewIcon(state, afterKey)
            Spacer(Modifier.width(10.dp))
            OrangeText(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            if (manualKept) {
                OrangeTag("已手选", tone = OrangeTagTone.Neutral)
            } else {
                OrangeTag(seriesName, tone = OrangeTagTone.Primary)
            }
        }
    }
}

@Composable
private fun SeriesPreviewIcon(state: ToastAppState, key: String?) {
    ToastIconShowcaseBox(
        state = state,
        key = key,
        size = 40.dp,
        iconSize = 34.dp,
        cornerRadius = UiRadius.Inner,
    )
}
