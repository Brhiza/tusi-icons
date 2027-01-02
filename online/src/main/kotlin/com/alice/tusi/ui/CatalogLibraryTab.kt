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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.CatalogItem
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconSearchEngine
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.OriginalIconItem
import com.alice.tusi.catalog.OriginalsCatalogStore
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.catalog.styleOrderIndex
import com.alice.tusi.design.SearchIcon
import com.alice.tusi.studio.IconOverride
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

sealed interface LibraryPreviewSelection {
    data class CatalogEntry(val styleId: String, val item: CatalogItem) : LibraryPreviewSelection
    data class OriginalEntry(val styleId: String, val item: OriginalIconItem) : LibraryPreviewSelection
}

private sealed class LibraryCategoryFilter(val key: String) {
    data object All : LibraryCategoryFilter("__all__")
    data object Generic : LibraryCategoryFilter("__generic__")
    data object Originals : LibraryCategoryFilter("__originals__")
    data class Category(val name: String) : LibraryCategoryFilter("cat:$name")
}

private data class LibraryChipMeta(
    val filter: LibraryCategoryFilter,
    val label: String,
    val count: Int,
)

private data class LibraryStyleSummary(
    val totalCount: Int,
    val genericCount: Int,
    val chips: List<LibraryChipMeta>,
)

@Composable
internal fun CatalogLibraryTab(
    hub: HubState,
    startPad: Dp,
    endPad: Dp,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val primaryStyle = normalizeStyleId(hub.activeRecipe.primaryStyleId)
    val orderedPacks = remember(catalog.packs) { catalog.packs.sortedBy { styleOrderIndex(it.id) } }
    val hasMultiStyle = orderedPacks.size > 1

    var selectedStyleId by remember(primaryStyle) { mutableStateOf(primaryStyle) }
    val chosenMeta = catalog.packById[selectedStyleId]
    val chosenBit = catalog.packBitIndex(selectedStyleId)
    val origLabel = remember(selectedStyleId) { OriginalsCatalogStore.originalsLabelForStyle(selectedStyleId) }
    val origCopyright = remember(selectedStyleId) { OriginalsCatalogStore.originalsCopyrightForStyle(selectedStyleId) }
    val origItems by produceState(
        initialValue = emptyList<OriginalIconItem>(),
        selectedStyleId,
        origLabel,
    ) {
        value = if (origLabel != null) {
            withContext(Dispatchers.Default) {
                OriginalsCatalogStore.allOriginalItemsForStyle(selectedStyleId)
            }
        } else {
            emptyList()
        }
    }

    val searchIndex = remember(catalog) { IconSearchEngine.buildIndex(catalog) }

    val styleSummary by produceState(
        initialValue = LibraryStyleSummary(0, 0, emptyList()),
        catalog,
        chosenBit,
        origLabel,
        origItems,
    ) {
        value = withContext(Dispatchers.Default) {
            if (chosenBit < 0) {
                return@withContext LibraryStyleSummary(0, 0, emptyList())
            }
            var total = 0
            var genericCount = 0
            val catCounts = LinkedHashMap<String, Int>()
            for (item in catalog.items) {
                if (!item.hasMainIn(chosenBit)) continue
                total++
                if (item.isGeneric) {
                    genericCount++
                } else {
                    val cat = item.category.ifBlank { "其他" }
                    catCounts[cat] = (catCounts[cat] ?: 0) + 1
                }
            }
            val chips = ArrayList<LibraryChipMeta>(catCounts.size + 3)
            chips.add(LibraryChipMeta(LibraryCategoryFilter.All, "全部", total))
            if (genericCount > 0) {
                chips.add(LibraryChipMeta(LibraryCategoryFilter.Generic, "通用", genericCount))
            }
            if (origLabel != null && origItems.isNotEmpty()) {
                chips.add(LibraryChipMeta(LibraryCategoryFilter.Originals, origLabel, origItems.size))
            }
            catCounts.entries
                .sortedByDescending { it.value }
                .forEach { (cat, cnt) ->
                    if (genericCount > 0 && cat == "通用") return@forEach
                    chips.add(LibraryChipMeta(LibraryCategoryFilter.Category(cat), cat, cnt))
                }
            LibraryStyleSummary(total, genericCount, chips)
        }
    }

    var activeFilter by remember { mutableStateOf<LibraryCategoryFilter>(LibraryCategoryFilter.All) }
    LaunchedEffect(styleSummary.chips) {
        if (styleSummary.chips.isNotEmpty() && styleSummary.chips.none { it.filter == activeFilter }) {
            activeFilter = LibraryCategoryFilter.All
        }
    }

    var showSearch by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val darkPreview = hub.sharedDarkPreview
    val useDarkPlate = darkPreview || chosenMeta?.needsDarkBg == true

    val displayedCatalogItems by produceState(
        initialValue = emptyList<CatalogItem>(),
        searchIndex,
        chosenBit,
        selectedStyleId,
        activeFilter,
        search,
    ) {
        if (activeFilter == LibraryCategoryFilter.Originals) {
            value = emptyList()
            return@produceState
        }
        val q = search.trim()
        if (q.isNotEmpty()) delay(150L)
        value = withContext(Dispatchers.Default) {
            when (val f = activeFilter) {
                LibraryCategoryFilter.All -> searchIndex.searchLibrary(
                    query = q,
                    chosenBit = chosenBit,
                    preferredFallbackStyleId = selectedStyleId,
                    maxOtherStyle = 0,
                ).inStyle
                LibraryCategoryFilter.Generic -> searchIndex.searchGeneric(q, chosenBit)
                is LibraryCategoryFilter.Category -> searchIndex.searchLibrary(
                    query = q,
                    chosenBit = chosenBit,
                    preferredFallbackStyleId = selectedStyleId,
                    maxOtherStyle = 0,
                ).inStyle.filter { !it.isGeneric && it.category.ifBlank { "其他" } == f.name }
                LibraryCategoryFilter.Originals -> emptyList()
            }
        }
    }

    val displayedOriginals by produceState(
        initialValue = emptyList<OriginalIconItem>(),
        origItems,
        activeFilter,
        search,
    ) {
        if (activeFilter != LibraryCategoryFilter.Originals) {
            value = emptyList()
            return@produceState
        }
        val q = search.trim()
        if (q.isNotEmpty()) delay(150L)
        value = withContext(Dispatchers.Default) {
            IconSearchEngine.searchOriginals(origItems, q)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (hasMultiStyle) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 2.dp, bottom = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(orderedPacks, key = { "lib_style_${it.id}" }) { pack ->
                    OrangeChip(
                        label = pack.shortName,
                        selected = selectedStyleId == pack.id,
                        minHeight = 28.dp,
                        cornerRadius = 9.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                        onClick = { selectedStyleId = pack.id },
                    )
                }
            }
        }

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
                items(styleSummary.chips, key = { it.filter.key }) { chip ->
                    OrangeChip(
                        label = "${chip.label} ${chip.count}",
                        selected = activeFilter == chip.filter,
                        minHeight = 28.dp,
                        cornerRadius = 9.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                        onClick = { activeFilter = chip.filter },
                    )
                }
            }
            OrangeChip(
                label = if (darkPreview) "深底" else "浅底",
                selected = darkPreview,
                minHeight = 30.dp,
                cornerRadius = 9.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp),
                onClick = { hub.sharedDarkPreview = !hub.sharedDarkPreview },
            )
            OrangeIconButton(
                onClick = {
                    showSearch = !showSearch
                    if (!showSearch) search = ""
                },
                size = 38.dp,
                modifier = Modifier.size(38.dp).semantics { contentDescription = "搜索图库" },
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
                placeholder = "搜索名称、别名、拼音或包名",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 5.dp),
            )
        }

        Spacer(Modifier.height(4.dp))

        val isOriginalsMode = activeFilter == LibraryCategoryFilter.Originals
        val isEmpty = if (isOriginalsMode) displayedOriginals.isEmpty() else displayedCatalogItems.isEmpty()
        val gridBg = if (darkPreview) Color(0xFF14171C) else Color.Transparent

        if (isEmpty) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(
                    title = "无匹配图标",
                    actionText = if (search.isNotBlank() || activeFilter != LibraryCategoryFilter.All) "重置筛选" else null,
                    onAction = if (search.isNotBlank() || activeFilter != LibraryCategoryFilter.All) {
                        {
                            search = ""
                            activeFilter = LibraryCategoryFilter.All
                        }
                    } else {
                        null
                    },
                )
            }
        } else {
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
                if (isOriginalsMode) {
                    items(displayedOriginals, key = { "orig:${selectedStyleId}:${it.ref}" }) { orig ->
                        Column(
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(12.dp))
                                .clickable {
                                    hub.pendingLibrarySelection = LibraryPreviewSelection.OriginalEntry(
                                        styleId = selectedStyleId,
                                        item = orig,
                                    )
                                }
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            HybridIconImage(
                                assetStore = hub.assetStore,
                                styleId = selectedStyleId,
                                iconId = orig.ref,
                                kind = IconAssetKind.ORIGINAL,
                                size = 46.dp,
                                fallbackText = orig.name,
                                darkPlate = darkPreview,
                            )
                            OrangeText(
                                text = orig.name,
                                fontSize = 10.5.sp,
                                color = if (darkPreview) Color(0xFFEDEFF2) else colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (!origCopyright.isNullOrBlank()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "orig_copyright") {
                            OrangeText(
                                text = origCopyright,
                                fontSize = 10.sp,
                                color = if (darkPreview) Color(0xFF9EA4B0) else colors.textTertiary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            )
                        }
                    }
                } else {
                    items(displayedCatalogItems, key = { "cat:${selectedStyleId}:${it.id}" }) { item ->
                        Column(
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(12.dp))
                                .clickable {
                                    hub.pendingLibrarySelection = LibraryPreviewSelection.CatalogEntry(
                                        styleId = selectedStyleId,
                                        item = item,
                                    )
                                }
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            HybridIconImage(
                                assetStore = hub.assetStore,
                                styleId = selectedStyleId,
                                iconId = item.id,
                                size = 46.dp,
                                fallbackText = item.name,
                                darkPlate = useDarkPlate,
                            )
                            OrangeText(
                                text = item.name,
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
}

@Composable
internal fun LibraryIconDetailSheet(
    hub: HubState,
    selection: LibraryPreviewSelection,
    onSaveSingleIcon: (String) -> Unit,
) {
    val title = when (selection) {
        is LibraryPreviewSelection.CatalogEntry -> selection.item.name
        is LibraryPreviewSelection.OriginalEntry -> selection.item.name
    }
    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.pendingLibrarySelection = null },
        title = title,
    ) {
        LibraryIconDetailPanel(
            hub = hub,
            selection = selection,
            inlineMode = false,
            onSaveSingleIcon = onSaveSingleIcon,
            onClose = { hub.pendingLibrarySelection = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryIconDetailPanel(
    hub: HubState,
    selection: LibraryPreviewSelection,
    inlineMode: Boolean,
    onSaveSingleIcon: (String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return

    val styleId = when (selection) {
        is LibraryPreviewSelection.CatalogEntry -> normalizeStyleId(selection.styleId)
        is LibraryPreviewSelection.OriginalEntry -> normalizeStyleId(selection.styleId)
    }
    val packMeta = catalog.packById[styleId]
    val packBit = catalog.packBitIndex(styleId)
    val darkPlate = packMeta?.needsDarkBg == true

    val selectionKey = when (selection) {
        is LibraryPreviewSelection.CatalogEntry -> "c:${selection.styleId}:${selection.item.id}"
        is LibraryPreviewSelection.OriginalEntry -> "o:${selection.styleId}:${selection.item.ref}"
    }
    var useSeriesVariant by remember(selectionKey) { mutableStateOf(false) }

    val hasSeriesVariant = selection is LibraryPreviewSelection.CatalogEntry &&
        selection.item.series != null &&
        selection.item.hasSeriesIn(packBit)
    val effectiveUseSeries = hasSeriesVariant && useSeriesVariant

    val previewKind: IconAssetKind
    val previewIconId: String
    val displayName: String
    val pkgSummary: String
    val tags: List<Pair<String, OrangeTagTone>>
    when (selection) {
        is LibraryPreviewSelection.CatalogEntry -> {
            val item = selection.item
            previewKind = if (effectiveUseSeries) IconAssetKind.SERIES else IconAssetKind.MAIN
            previewIconId = if (effectiveUseSeries) item.series!!.stem else item.id
            displayName = item.name
            pkgSummary = item.packages.take(3).joinToString(" · ")
            tags = buildList {
                add((packMeta?.shortName ?: styleId) to OrangeTagTone.Primary)
                if (item.isGeneric) {
                    add("通用" to OrangeTagTone.Neutral)
                } else if (item.category.isNotBlank()) {
                    add(item.category to OrangeTagTone.Neutral)
                }
                if (item.tier.isNotBlank()) {
                    add(item.tier to OrangeTagTone.Neutral)
                }
                if (effectiveUseSeries) {
                    add("系列" to OrangeTagTone.Success)
                }
            }
        }
        is LibraryPreviewSelection.OriginalEntry -> {
            val orig = selection.item
            previewKind = IconAssetKind.ORIGINAL
            previewIconId = orig.ref
            displayName = orig.name
            pkgSummary = ""
            tags = buildList {
                add((OriginalsCatalogStore.originalsLabelForStyle(styleId) ?: "经典原版") to OrangeTagTone.Primary)
                if (orig.category.isNotBlank()) {
                    add(orig.category to OrangeTagTone.Neutral)
                }
            }
        }
    }

    val matchedApp = remember(hub.installedApps, mapping, selection) {
        when (selection) {
            is LibraryPreviewSelection.CatalogEntry -> {
                val item = selection.item
                val pkgSet = item.packages.toHashSet()
                hub.installedApps.firstOrNull { app ->
                    val did = mapping.resolveDrawable(app.flatComponent, app.packageName)
                    val baseId = did?.let { mapping.resolveBaseDrawable(it) }
                    did == item.id || baseId == item.id || app.packageName in pkgSet
                }
            }
            is LibraryPreviewSelection.OriginalEntry -> {
                val targetId = selection.item.defaultTargetId ?: return@remember null
                hub.installedApps.firstOrNull { app ->
                    val did = mapping.resolveDrawable(app.flatComponent, app.packageName)
                    val baseId = did?.let { mapping.resolveBaseDrawable(it) }
                    did == targetId || baseId == targetId
                }
            }
        }
    }

    fun applyTo(app: InstalledAppEntry) {
        val override = when (selection) {
            is LibraryPreviewSelection.OriginalEntry -> IconOverride.OriginalIcon(styleId, selection.item.ref)
            is LibraryPreviewSelection.CatalogEntry -> if (selection.item.isGeneric) {
                IconOverride.GenericIcon(styleId, selection.item.id)
            } else {
                IconOverride.StyleIcon(styleId, selection.item.id, useSeries = effectiveUseSeries)
            }
        }
        hub.setAppOverride(
            flatComponent = app.flatComponent,
            override = override,
            showUndo = true,
            appLabel = app.label,
        )
        if (!inlineMode) onClose()
    }

    var appQuery by remember(selectionKey) { mutableStateOf("") }
    val filteredApps by produceState(
        initialValue = emptyList<InstalledAppEntry>(),
        hub.installedApps,
        appQuery,
    ) {
        val q = appQuery.trim()
        value = withContext(Dispatchers.Default) {
            if (q.isEmpty()) {
                hub.installedApps.take(40)
            } else {
                hub.installedApps.filter {
                    it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
                }.take(60)
            }
        }
    }

    val containerModifier = if (inlineMode) {
        Modifier.fillMaxSize().padding(bottom = 6.dp)
    } else {
        Modifier.fillMaxWidth().heightIn(max = 580.dp).padding(bottom = 12.dp)
    }
    val tileShape = G2RoundedCornerShape(12.dp)

    Column(
        modifier = containerModifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HybridIconImage(
                assetStore = hub.assetStore,
                styleId = styleId,
                iconId = previewIconId,
                kind = previewKind,
                size = 60.dp,
                fallbackText = displayName,
                darkPlate = darkPlate && previewKind != IconAssetKind.ORIGINAL,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (inlineMode) {
                    OrangeText(
                        text = displayName,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    tags.forEach { (label, tone) ->
                        OrangeTag(text = label, tone = tone)
                    }
                }
                if (pkgSummary.isNotEmpty()) {
                    OrangeText(
                        text = pkgSummary,
                        fontSize = 11.sp,
                        color = colors.textTertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (inlineMode) {
                OrangeChip(label = "收起", minHeight = 32.dp, onClick = onClose)
            }
        }

        if (hasSeriesVariant) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(
                    Triple(false, "主图", selection.item.id to IconAssetKind.MAIN),
                    Triple(true, "系列", selection.item.series!!.stem to IconAssetKind.SERIES),
                ).forEach { (isSer, label, target) ->
                    val active = effectiveUseSeries == isSer
                    Row(
                        modifier = Modifier
                            .clip(tileShape)
                            .background(if (active) colors.primary.copy(alpha = 0.1f) else colors.cardSurface)
                            .border(
                                width = if (active) 1.5.dp else 0.5.dp,
                                color = if (active) colors.primary else colors.divider,
                                shape = tileShape,
                            )
                            .clickable { useSeriesVariant = isSer }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HybridIconImage(
                            assetStore = hub.assetStore,
                            styleId = styleId,
                            iconId = target.first,
                            kind = target.second,
                            size = 28.dp,
                            fallbackText = label,
                            darkPlate = darkPlate,
                        )
                        OrangeText(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) colors.primary else colors.textSecondary,
                        )
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OrangeChip(
                label = "保存为透明 PNG",
                minHeight = 34.dp,
                onClick = {
                    hub.pendingSingleExportIcon = Triple(styleId, previewIconId, previewKind)
                    if (!inlineMode) onClose()
                    onSaveSingleIcon("${styleId}_${previewIconId}.png")
                },
            )
        }

        if (matchedApp != null) {
            OrangeButton(
                text = "应用到「${matchedApp.label}」",
                modifier = Modifier.fillMaxWidth(),
                onClick = { applyTo(matchedApp) },
            )
        }

        OrangeText(
            text = "替换其他本机应用",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textSecondary,
        )
        OrangeTextField(
            value = appQuery,
            onValueChange = { appQuery = it },
            placeholder = "搜索本机应用",
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(
            modifier = if (inlineMode) {
                Modifier.fillMaxWidth().weight(1f).orangeOverScroll()
            } else {
                Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll()
            },
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(filteredApps, key = { it.flatComponent }) { app ->
                OrangeCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    onClick = { applyTo(app) },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SystemAppIconImage(app.packageName, 32.dp)
                        OrangeText(
                            text = app.label,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        OrangeText("应用", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
