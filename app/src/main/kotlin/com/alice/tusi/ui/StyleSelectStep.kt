package com.alice.tusi.ui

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.styleOrderIndex
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeText

private fun sampleIconsForStyle(
    styleId: String,
    installedApps: List<InstalledAppEntry>,
    catalog: CatalogData,
    mapping: MappingBundle,
    count: Int,
): List<Pair<String, String>> {
    val bit = catalog.packBitIndex(styleId)
    val fromInstalled = installedApps.mapNotNull { app ->
        val did = mapping.resolveDrawable(app.flatComponent, app.packageName) ?: return@mapNotNull null
        val item = catalog.itemById[did] ?: catalog.itemById[mapping.resolveBaseDrawable(did)] ?: return@mapNotNull null
        if (item.hasMainIn(bit)) item.id to app.label else null
    }.distinctBy { it.first }.take(count)
    if (fromInstalled.size >= count) return fromInstalled
    val needed = count - fromInstalled.size
    val used = fromInstalled.map { it.first }.toSet()
    val fromCatalog = catalog.items.asSequence()
        .filter { !it.isGeneric && it.hasMainIn(bit) && it.id !in used }
        .take(needed)
        .map { it.id to it.name }
        .toList()
    return fromInstalled + fromCatalog
}

/**
 * Step 1: Pick a favorite icon style with a 12-icon desktop preview wall for the active style
 * and 8 real preview icons inside every style card.
 */
@Composable
internal fun StyleSelectStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onNext: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe
    val rawPacks = hub.remoteIndex?.packs.orEmpty()
    val packs = remember(rawPacks) {
        rawPacks.sortedBy { styleOrderIndex(it.styleId) }
    }
    val startPad = contentPadding.calculateStartPadding(layoutDir) + 12.dp
    val endPad = contentPadding.calculateEndPadding(layoutDir) + 12.dp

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

    val primaryMeta = catalog.packById[recipe.primaryStyleId]
    var darkWall by remember(recipe.primaryStyleId) {
        mutableStateOf(primaryMeta?.needsDarkBg == true)
    }

    val wallCount = if (useTwoPane) 40 else 12
    val wallIcons = remember(recipe.primaryStyleId, hub.installedApps, catalog, mapping, wallCount) {
        sampleIconsForStyle(recipe.primaryStyleId, hub.installedApps, catalog, mapping, count = wallCount)
    }
    val wallCols = if (useTwoPane) 4 else 6
    val wallIconSize = if (useTwoPane) 44.dp else 34.dp

    val unadaptedCount = remember(hub.installedApps, recipe, catalog, mapping) {
        hub.installedApps.count {
            CustomApkPacker.resolveSourceForApp(it, recipe, catalog, mapping) is ResolvedIconSource.Unadapted
        }
    }
    val activeCov = hub.coverageByStyle[recipe.primaryStyleId]

    val previewWallCard: @Composable () -> Unit = {
        OrangeCard(
            modifier = if (useTwoPane) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(if (useTwoPane) 10.dp else 8.dp),
        ) {
            Column(
                modifier = if (useTwoPane) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        OrangeText(
                            text = "${primaryMeta?.shortName ?: recipe.primaryStyleId}预览",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (activeCov != null && activeCov.totalApps > 0) {
                            OrangeText(
                                text = "已适配 ${activeCov.adaptedCount}/${activeCov.totalApps}",
                                fontSize = 11.5.sp,
                                color = colors.primary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        val hasPackUpd = hub.updatablePacks.isNotEmpty()
                        OrangeChip(
                            label = if (hasPackUpd) "整包·更新" else "整包",
                            selected = hasPackUpd,
                            minHeight = 26.dp,
                            cornerRadius = 8.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                            onClick = { hub.showOfflinePacksSheet = true },
                        )
                        OrangeChip(
                            label = if (darkWall) "深底" else "浅底",
                            selected = darkWall,
                            minHeight = 26.dp,
                            cornerRadius = 8.dp,
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                            onClick = { darkWall = !darkWall },
                        )
                    }
                }

                val wallBg = if (darkWall) Color(0xFF14171C) else colors.pageBackground
                if (useTwoPane) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(G2RoundedCornerShape(11.dp))
                            .background(wallBg)
                            .orangeOverScroll(),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(wallIcons, key = { it.first }) { (iconId, label) ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = recipe.primaryStyleId,
                                    iconId = iconId,
                                    size = wallIconSize,
                                    fallbackText = label,
                                    darkPlate = false,
                                )
                                OrangeText(
                                    text = label,
                                    fontSize = 10.sp,
                                    color = if (darkWall) Color(0xFFDDE2EB) else colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 1.dp),
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(G2RoundedCornerShape(11.dp))
                            .background(wallBg)
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        wallIcons.chunked(wallCols).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                row.forEach { (iconId, label) ->
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        HybridIconImage(
                                            assetStore = hub.assetStore,
                                            styleId = recipe.primaryStyleId,
                                            iconId = iconId,
                                            size = wallIconSize,
                                            fallbackText = label,
                                            darkPlate = false,
                                        )
                                        OrangeText(
                                            text = label,
                                            fontSize = 9.5.sp,
                                            color = if (darkWall) Color(0xFFDDE2EB) else colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 1.dp),
                                        )
                                    }
                                }
                                repeat((wallCols - row.size).coerceAtLeast(0)) {
                                    Box(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val styleCardsGrid: @Composable (Modifier, PaddingValues) -> Unit = { gridMod, pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 152.dp),
            modifier = gridMod.orangeOverScroll(),
            contentPadding = pad,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            items(packs, key = { it.styleId }) { pack ->
                val selected = pack.styleId == recipe.primaryStyleId
                val cov = hub.coverageByStyle[pack.styleId]
                val packMeta = catalog.packById[pack.styleId]
                val previewIds = remember(pack.styleId, hub.installedApps, catalog, mapping) {
                    sampleIconsForStyle(pack.styleId, hub.installedApps, catalog, mapping, count = 8)
                }

                OrangeCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (selected) Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(16.dp))
                            else Modifier,
                        ),
                    containerColor = if (selected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                    contentPadding = PaddingValues(8.dp),
                    onClick = { hub.setPrimaryStyle(pack.styleId) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            RemoteUrlImage(
                                url = pack.iconUrl,
                                contentDescription = pack.shortName,
                                maxPx = 96,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(G2RoundedCornerShape(8.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText(
                                    text = pack.shortName,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (selected) colors.primary else colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (cov != null && cov.totalApps > 0) {
                                    OrangeText(
                                        text = "${cov.adaptedCount}/${cov.totalApps}",
                                        fontSize = 10.5.sp,
                                        color = if (selected) colors.primary.copy(alpha = 0.85f) else colors.textTertiary,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (selected) {
                                CheckIcon(tint = colors.primary, size = 16.dp)
                            }
                        }

                        val cardPlateBg = if (packMeta?.needsDarkBg == true) Color(0xFF181C23) else Color.Transparent
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (packMeta?.needsDarkBg == true) {
                                        Modifier.clip(G2RoundedCornerShape(10.dp)).background(cardPlateBg).padding(vertical = 6.dp, horizontal = 4.dp)
                                    } else {
                                        Modifier
                                    },
                                ),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            previewIds.chunked(4).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                ) {
                                    row.forEach { (id, name) ->
                                        HybridIconImage(
                                            assetStore = hub.assetStore,
                                            styleId = pack.styleId,
                                            iconId = id,
                                            size = 30.dp,
                                            fallbackText = name,
                                            darkPlate = false,
                                        )
                                    }
                                    repeat((4 - row.size).coerceAtLeast(0)) {
                                        Box(modifier = Modifier.size(30.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = 370.dp,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                masterPane = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = startPad, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        previewWallCard()
                    }
                },
                detailPane = {
                    styleCardsGrid(
                        Modifier.fillMaxSize(),
                        PaddingValues(start = 4.dp, end = endPad, top = 8.dp, bottom = 10.dp),
                    )
                },
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 10.dp, bottom = 8.dp),
            ) {
                previewWallCard()
            }
            styleCardsGrid(
                Modifier.weight(1f).fillMaxWidth(),
                PaddingValues(start = startPad, end = endPad, top = 2.dp, bottom = 14.dp),
            )
        }

        OrangeDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = startPad,
                    end = endPad,
                    top = 6.dp,
                    bottom = contentPadding.calculateBottomPadding() + 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(
                text = if (unadaptedCount > 0) "下一步 · 处理 $unadaptedCount 个未适配" else "下一步",
                minHeight = 38.dp,
                modifier = Modifier.fillMaxWidth().height(38.dp),
                onClick = onNext,
            )
        }
    }
}
