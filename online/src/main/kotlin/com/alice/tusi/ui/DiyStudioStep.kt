package com.alice.tusi.ui

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.OriginalDiyStudioContent
import com.alice.toast.ToastAppearanceBridge
import com.alice.toast.UnifiedBottomStepBar
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeText

private const val MAX_UNDO_ENTRIES = 20
private const val UNDO_COALESCE_MS = 900L

private enum class DiyStageMode(val shortLabel: String) {
    LIGHT("浅"),
    DARK("深"),
    WALLPAPER("壁"),
}

private val WALLPAPER_STAGE_BRUSH = Brush.linearGradient(
    colors = listOf(Color(0xFF1F3B5C), Color(0xFF4B3869), Color(0xFF9E5A5E)),
)
private val LIGHT_STAGE_BRUSH = Brush.linearGradient(
    colors = listOf(Color(0xFFF6F7FA), Color(0xFFECEFF4)),
)
private val DARK_STAGE_BRUSH = Brush.linearGradient(
    colors = listOf(Color(0xFF13161C), Color(0xFF1E222B)),
)

private data class DiyPreviewEntry(
    val label: String,
    val styleId: String?,
    val iconId: String?,
    val kind: IconAssetKind,
    val localFile: String?,
    val brandHex: String?,
    val regionBadge: String?,
    val maskedPackageName: String? = null,
)

/**
 * Step 3: Collapsible/two-pane live preview stage + single-level 5-tab DIY studio.
 */
@Composable
internal fun DiyStudioStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickBackdropImage: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe

    var stageMode by remember { mutableStateOf(DiyStageMode.LIGHT) }
    var compareOriginal by remember { mutableStateOf(false) }
    var compactStageExpanded by remember { mutableStateOf(false) }
    var showRecipeSheet by remember { mutableStateOf(false) }

    val undoStack = remember { mutableStateListOf<String>() }
    var lastPushMs by remember { mutableLongStateOf(0L) }

    fun pushUndoImmediate() {
        val current = recipe.appearanceCode
        if (undoStack.lastOrNull() != current) {
            if (undoStack.size >= MAX_UNDO_ENTRIES) undoStack.removeAt(0)
            undoStack.add(current)
        }
        lastPushMs = SystemClock.elapsedRealtime()
    }

    fun commitAppearanceCode(nextCode: String) {
        val current = recipe.appearanceCode
        if (nextCode == current) return
        val now = SystemClock.elapsedRealtime()
        if (undoStack.isEmpty() || now - lastPushMs > UNDO_COALESCE_MS) {
            if (undoStack.size >= MAX_UNDO_ENTRIES) undoStack.removeAt(0)
            undoStack.add(current)
        }
        lastPushMs = now
        compareOriginal = false
        hub.updateAppearanceCode(nextCode)
    }

    fun undoAppearance() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeAt(undoStack.lastIndex)
        compareOriginal = false
        lastPushMs = 0L
        hub.updateAppearanceCode(prev)
    }

    val startPad = contentPadding.calculateStartPadding(layoutDir) + 12.dp
    val endPad = contentPadding.calculateEndPadding(layoutDir) + 12.dp
    val targetPreviewCount = if (useTwoPane) 40 else 12
    val previewCols = if (useTwoPane) 4 else 6
    val compactIconSize = if (compactStageExpanded) 36.dp else 40.dp

    val previewEntries = remember(hub.installedApps, recipe, catalog, mapping, targetPreviewCount) {
        if (catalog == null || mapping == null) {
            emptyList()
        } else {
            val fromApps = hub.installedApps.mapNotNull { app ->
                when (val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)) {
                    is ResolvedIconSource.RemoteAsset -> DiyPreviewEntry(
                        label = app.label,
                        styleId = src.key.styleId,
                        iconId = src.key.iconId,
                        kind = src.key.kind,
                        localFile = null,
                        brandHex = src.brandHex,
                        regionBadge = src.regionBadge,
                    )
                    is ResolvedIconSource.LocalFile -> DiyPreviewEntry(
                        label = app.label,
                        styleId = null,
                        iconId = null,
                        kind = IconAssetKind.MAIN,
                        localFile = src.fileName,
                        brandHex = src.brandHex,
                        regionBadge = src.regionBadge,
                    )
                    is ResolvedIconSource.MaskedOriginal -> DiyPreviewEntry(
                        label = app.label,
                        styleId = null,
                        iconId = null,
                        kind = IconAssetKind.MAIN,
                        localFile = null,
                        brandHex = null,
                        regionBadge = null,
                        maskedPackageName = app.packageName,
                    )
                    else -> null
                }
            }.distinctBy {
                it.maskedPackageName?.let { pkg -> "mask/$pkg" } ?: it.localFile ?: "${it.styleId}/${it.iconId}"
            }.take(targetPreviewCount)
            if (fromApps.size >= targetPreviewCount) {
                fromApps
            } else {
                val bit = catalog.packBitIndex(recipe.primaryStyleId)
                val used = fromApps.mapNotNull { it.iconId }.toSet()
                val extra = catalog.items.asSequence()
                    .filter { !it.isGeneric && it.hasMainIn(bit) && it.id !in used }
                    .take(targetPreviewCount - fromApps.size)
                    .map {
                        DiyPreviewEntry(
                            label = it.name,
                            styleId = recipe.primaryStyleId,
                            iconId = it.id,
                            kind = IconAssetKind.MAIN,
                            localFile = null,
                            brandHex = mapping.brandColors[it.id],
                            regionBadge = null,
                        )
                    }
                    .toList()
                fromApps + extra
            }
        }
    }

    val sampleEntry = previewEntries.firstOrNull { it.styleId != null && it.iconId != null }
    var sampleBitmap by remember(sampleEntry?.styleId, sampleEntry?.iconId, sampleEntry?.kind) {
        mutableStateOf<Bitmap?>(null)
    }
    LaunchedEffect(sampleEntry?.styleId, sampleEntry?.iconId, sampleEntry?.kind) {
        sampleBitmap = if (sampleEntry?.styleId != null && sampleEntry.iconId != null) {
            hub.assetStore.loadBitmap(
                IconAssetKey(sampleEntry.styleId, sampleEntry.kind, sampleEntry.iconId),
                maxPx = 160,
            )
        } else {
            null
        }
    }

    val activeCode = if (compareOriginal) "" else recipe.appearanceCode
    val isDefault = ToastAppearanceBridge.isDefaultAppearance(recipe.appearanceCode)
    val appearanceSummary = remember(recipe.appearanceCode, recipe.primaryStyleId) {
        ToastAppearanceBridge.summaryFor(recipe.appearanceCode, recipe.primaryStyleId)
    }

    val stageCard: @Composable () -> Unit = {
        val brush = when (stageMode) {
            DiyStageMode.LIGHT -> LIGHT_STAGE_BRUSH
            DiyStageMode.DARK -> DARK_STAGE_BRUSH
            DiyStageMode.WALLPAPER -> WALLPAPER_STAGE_BRUSH
        }
        val darkText = stageMode == DiyStageMode.LIGHT

        OrangeCard(
            modifier = if (useTwoPane) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(if (useTwoPane) 10.dp else 8.dp),
        ) {
            Column(
                modifier = if (useTwoPane) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Single-row compact toolbar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OrangeSegmentedTabRow(
                        tabs = DiyStageMode.entries.map { it.shortLabel },
                        selectedIndex = stageMode.ordinal,
                        onTabSelected = { stageMode = DiyStageMode.entries[it] },
                        accentSelected = false,
                        height = 26.dp,
                        cornerRadius = 8.dp,
                        modifier = Modifier.width(96.dp),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OrangeChip(
                            label = "对比",
                            selected = compareOriginal,
                            minHeight = 26.dp,
                            cornerRadius = 8.dp,
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                            onClick = { compareOriginal = !compareOriginal },
                        )
                        if (undoStack.isNotEmpty()) {
                            OrangeChip(
                                label = "撤销",
                                minHeight = 26.dp,
                                cornerRadius = 8.dp,
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                                modifier = Modifier.height(26.dp),
                                onClick = ::undoAppearance,
                            )
                        }
                        OrangeChip(
                            label = "随机",
                            minHeight = 26.dp,
                            cornerRadius = 8.dp,
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                            onClick = {
                                pushUndoImmediate()
                                compareOriginal = false
                                hub.rollRandomAppearance()
                            },
                        )
                        OrangeChip(
                            label = "配方",
                            minHeight = 26.dp,
                            cornerRadius = 8.dp,
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                            onClick = { showRecipeSheet = true },
                        )
                    }
                }

                // Live preview icon wall
                if (useTwoPane) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(G2RoundedCornerShape(12.dp))
                            .background(brush)
                            .orangeOverScroll(),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(
                            previewEntries,
                            key = { idx, e -> "${idx}_${e.maskedPackageName ?: e.localFile ?: "${e.styleId}_${e.iconId}"}" },
                        ) { _, entry ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                if (entry.maskedPackageName != null) {
                                    MaskedAppPreviewImage(
                                        packageName = entry.maskedPackageName,
                                        primaryStyleId = recipe.primaryStyleId,
                                        appearanceCode = activeCode,
                                        size = 44.dp,
                                    )
                                } else {
                                    TransformedPreviewIcon(
                                        assetStore = hub.assetStore,
                                        studioRepo = hub.studioRepo,
                                        styleId = entry.styleId,
                                        iconId = entry.iconId,
                                        kind = entry.kind,
                                        localFileName = entry.localFile,
                                        appearanceCode = activeCode,
                                        brandHex = entry.brandHex,
                                        regionBadge = if (compareOriginal) null else entry.regionBadge,
                                        size = 44.dp,
                                        outputSize = 128,
                                        fallbackText = entry.label,
                                        darkPlate = false,
                                    )
                                }
                                OrangeText(
                                    text = entry.label,
                                    fontSize = 9.5.sp,
                                    color = if (darkText) Color(0xFF475569) else Color(0xFFE2E8F0),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 1.dp),
                                )
                            }
                        }
                    }
                } else {
                    val visibleEntries = if (compactStageExpanded) previewEntries else previewEntries.take(previewCols)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(G2RoundedCornerShape(12.dp))
                            .background(brush)
                            .animateContentSize()
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            visibleEntries.chunked(previewCols).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                ) {
                                    row.forEach { entry ->
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            if (entry.maskedPackageName != null) {
                                                MaskedAppPreviewImage(
                                                    packageName = entry.maskedPackageName,
                                                    primaryStyleId = recipe.primaryStyleId,
                                                    appearanceCode = activeCode,
                                                    size = compactIconSize,
                                                )
                                            } else {
                                                TransformedPreviewIcon(
                                                    assetStore = hub.assetStore,
                                                    studioRepo = hub.studioRepo,
                                                    styleId = entry.styleId,
                                                    iconId = entry.iconId,
                                                    kind = entry.kind,
                                                    localFileName = entry.localFile,
                                                    appearanceCode = activeCode,
                                                    brandHex = entry.brandHex,
                                                    regionBadge = if (compareOriginal) null else entry.regionBadge,
                                                    size = compactIconSize,
                                                    outputSize = 128,
                                                    fallbackText = entry.label,
                                                    darkPlate = false,
                                                )
                                            }
                                            OrangeText(
                                                text = entry.label,
                                                fontSize = 9.sp,
                                                color = if (darkText) Color(0xFF475569) else Color(0xFFE2E8F0),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(horizontal = 1.dp),
                                            )
                                        }
                                    }
                                    repeat((previewCols - row.size).coerceAtLeast(0)) {
                                        Box(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                // Footer strip: active summary + expand/collapse + reset
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(
                        text = if (compareOriginal) "原图对比中" else "当前：$appearanceSummary",
                        fontSize = 11.sp,
                        color = if (compareOriginal || !isDefault) colors.primary else colors.textTertiary,
                        fontWeight = if (compareOriginal || !isDefault) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!useTwoPane && previewEntries.size > previewCols) {
                        OrangeText(
                            text = if (compactStageExpanded) "收起" else "展开 12",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(6.dp))
                                .clickable { compactStageExpanded = !compactStageExpanded }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                    if (!isDefault) {
                        OrangeText(
                            text = "重置",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(6.dp))
                                .clickable {
                                    pushUndoImmediate()
                                    compareOriginal = false
                                    hub.updateAppearanceCode("")
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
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
                        stageCard()
                    }
                },
                detailPane = {
                    OriginalDiyStudioContent(
                        styleId = recipe.primaryStyleId,
                        appearanceCode = recipe.appearanceCode,
                        unadaptedMask = recipe.unadaptedMask,
                        sampleBitmap = sampleBitmap,
                        sampleIconId = sampleEntry?.iconId,
                        sampleBrandHex = sampleEntry?.brandHex,
                        customPlateVersion = hub.customPlateVersion,
                        startPad = 4.dp,
                        endPad = endPad,
                        onAppearanceCodeChange = ::commitAppearanceCode,
                        onUnadaptedMaskChange = { on -> hub.updateActiveRecipe { it.copy(unadaptedMask = on) } },
                        onPickCustomPlate = onPickBackdropImage,
                        onDeleteCustomPlate = { hub.deleteCustomBackdrop(it) },
                        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                    )
                },
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 6.dp, bottom = 6.dp),
            ) {
                stageCard()
            }
            OriginalDiyStudioContent(
                styleId = recipe.primaryStyleId,
                appearanceCode = recipe.appearanceCode,
                unadaptedMask = recipe.unadaptedMask,
                sampleBitmap = sampleBitmap,
                sampleIconId = sampleEntry?.iconId,
                sampleBrandHex = sampleEntry?.brandHex,
                customPlateVersion = hub.customPlateVersion,
                startPad = startPad,
                endPad = endPad,
                onAppearanceCodeChange = ::commitAppearanceCode,
                onUnadaptedMaskChange = { on -> hub.updateActiveRecipe { it.copy(unadaptedMask = on) } },
                onPickCustomPlate = onPickBackdropImage,
                onDeleteCustomPlate = { hub.deleteCustomBackdrop(it) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }

        UnifiedBottomStepBar(
            prevLabel = "上一步",
            onPrev = onPrev,
            nextLabel = "下一步：导出",
            onNext = onNext,
            contentPadding = PaddingValues(
                start = startPad,
                end = endPad,
                top = 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 8.dp,
            ),
        )
    }

    if (showRecipeSheet) {
        DiyRecipeCodeSheet(
            hub = hub,
            onApplyCode = { parsed ->
                pushUndoImmediate()
                compareOriginal = false
                hub.updateAppearanceCode(parsed)
            },
            onDismiss = { showRecipeSheet = false },
        )
    }
}
