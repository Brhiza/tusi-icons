package com.alice.toast

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeSwitch
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import kotlin.math.abs
import kotlin.math.roundToInt

private val BACKDROP_STUDIO_TABS = listOf("预设", "底板", "本体", "上层", "调色")
private val TONE_STUDIO_TABS = listOf("预设", "本体", "上层", "调色")

private data class DiyPresetEntry(
    val id: String,
    val rawPresetId: String,
    val name: String,
    val categoryKey: String,
    val backdrop: IconBackdrop,
    val tone: IconTone,
    val darkStage: Boolean,
    val isFilterPreset: Boolean,
)

/**
 * Canonical single-level DIY studio shared by `tusi-icons` and `tusi-app`.
 * Zero dependencies on `ToastAppState`, `HubState`, `IconLoader`, or `com.alice.tusi`.
 */
@Composable
internal fun DiyStudioContent(
    styleId: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    renderer: DiySampleRenderer,
    customPlates: List<BackdropImageStore.CustomPlateInfo>,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    modifier: Modifier = Modifier,
    hasBackdrop: Boolean = true,
    startPad: Dp = 0.dp,
    endPad: Dp = 0.dp,
    initialTab: Int = 0,
    onApplyPreset: ((IconBackdrop, IconTone, isFilterPreset: Boolean) -> Unit)? = null,
    unadaptedMask: Boolean? = null,
    onUnadaptedMaskChange: ((Boolean) -> Unit)? = null,
    onPickCustomPlate: () -> Unit = {},
    onDeleteCustomPlate: (String) -> Unit = {},
    favoritePresetIds: Set<String> = emptySet(),
    onToggleFavoritePreset: ((String) -> Unit)? = null,
    savedPresets: List<AppearanceRecipe.SavedPreset> = emptyList(),
    onSelectSavedPreset: ((AppearanceRecipe.SavedPreset) -> Unit)? = null,
    lockedLayers: Set<Int> = emptySet(),
    onToggleLockLayer: ((Int) -> Unit)? = null,
    extraColorBottomContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors

    val baseTabs = if (hasBackdrop) BACKDROP_STUDIO_TABS else TONE_STUDIO_TABS
    var activeTab by remember(initialTab, hasBackdrop) { mutableIntStateOf(initialTab.coerceIn(0, baseTabs.lastIndex)) }
    var presetCat by remember(hasBackdrop) { mutableStateOf("ALL") }
    var onlyFavorites by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var presetQuery by remember { mutableStateOf("") }

    val allPresets = remember(styleId, hasBackdrop) {
        val rawBd = if (hasBackdrop) {
            activeBackdropPresets().map { p ->
                DiyPresetEntry(
                    id = "b_${p.id}",
                    rawPresetId = p.id,
                    name = if (!p.backdrop.hasPlate() && p.backdrop.plateOverlay == IconBackdrop.OVERLAY_NONE && p.tone.isDefault) "原味默认" else p.name,
                    categoryKey = p.category.name,
                    backdrop = p.backdrop,
                    tone = p.tone,
                    darkStage = p.darkCardStage,
                    isFilterPreset = false,
                )
            }
        } else {
            emptyList()
        }
        val rawTn = activeUniversalTonePresets().map { p ->
            val bd = if (p.overlay != IconBackdrop.OVERLAY_NONE) {
                IconBackdrop.NONE.withOverlay(p.overlay, p.overlayStrength)
            } else {
                IconBackdrop.NONE
            }
            DiyPresetEntry(
                id = "t_${p.id}",
                rawPresetId = p.id,
                name = if (!bd.hasPlate() && bd.plateOverlay == IconBackdrop.OVERLAY_NONE && p.tone.isDefault) "原味默认" else p.name,
                categoryKey = if (hasBackdrop) "FILTER" else p.category.name,
                backdrop = bd,
                tone = p.tone,
                darkStage = p.darkCardStage,
                isFilterPreset = true,
            )
        }
        fun visualKey(e: DiyPresetEntry): String {
            val tn = e.tone
            return "${e.backdrop.cacheKey()}|${tn.brightness}|${tn.warmth}|${tn.saturation}|${tn.contrast}|" +
                "${tn.fgStyle}|${tn.fgCustomColor}|${tn.fgSecondaryColor}|${tn.fgTint}|${tn.fgEmboss}|" +
                "${tn.fgGlow}|${tn.fgShadow}|${tn.colorHarmony}|${tn.colorHarmonyStrength}|${tn.preShadows}|${tn.effectMix}"
        }
        val seenNames = HashSet<String>()
        val seenVisuals = HashSet<String>()
        val deduped = ArrayList<DiyPresetEntry>()
        val ordered = (rawBd + rawTn).sortedByDescending { it.name == "原味默认" }
        ordered.forEach { entry ->
            val vKey = visualKey(entry)
            if (entry.name !in seenNames && vKey !in seenVisuals) {
                seenNames.add(entry.name)
                seenVisuals.add(vKey)
                deduped.add(entry)
            }
        }
        deduped
    }

    val presetCategories = remember(allPresets, styleId, hasBackdrop) {
        buildList {
            add("ALL" to "全部")
            if (hasBackdrop) {
                GlassLookCategory.entries.forEach { cat ->
                    if (cat != GlassLookCategory.ALL && allPresets.any { !it.isFilterPreset && it.categoryKey == cat.name }) {
                        add(cat.name to cat.label)
                    }
                }
                if (allPresets.any { it.isFilterPreset }) {
                    add("FILTER" to "滤镜调色")
                }
            } else {
                activeToneCategories().forEach { cat ->
                    if (cat != ToneLookCategory.ALL && allPresets.any { it.categoryKey == cat.name }) {
                        add(cat.name to cat.label)
                    }
                }
            }
        }
    }

    val quickFiltered = remember(allPresets, presetCat, presetQuery, onlyFavorites, favoritePresetIds, hasBackdrop) {
        val q = presetQuery.trim()
        val matched = allPresets.filter { p ->
            val catOk = when (presetCat) {
                "ALL" -> true
                "FILTER" -> hasBackdrop && p.isFilterPreset
                else -> if (hasBackdrop) (!p.isFilterPreset && p.categoryKey == presetCat) else (p.categoryKey == presetCat)
            }
            val favOk = !onlyFavorites || p.rawPresetId in favoritePresetIds
            catOk && favOk && (q.isEmpty() || p.name.contains(q, ignoreCase = true))
        }
        if (presetCat == "ALL" && !onlyFavorites && q.isEmpty() && favoritePresetIds.isNotEmpty()) {
            matched.filter { it.rawPresetId in favoritePresetIds } + matched.filterNot { it.rawPresetId in favoritePresetIds }
        } else {
            matched
        }
    }

    val liquidSnap = remember(backdrop, tone, hasBackdrop) {
        LiquidGlassQuickModel.inspect(backdrop, tone, hasBackdrop = hasBackdrop)
    }

    val tabLabels = remember(baseTabs, lockedLayers) {
        baseTabs.mapIndexed { idx, label -> if (idx in lockedLayers) "$label·锁" else label }
    }

    val emit: (IconBackdrop, IconTone) -> Unit = { nextBd, nextTone ->
        onEmit(nextBd, nextTone)
    }

    val showSavedInline = savedPresets.isNotEmpty() &&
        onSelectSavedPreset != null &&
        presetCat == "ALL" &&
        !onlyFavorites &&
        presetQuery.isBlank()

    Column(modifier = modifier.fillMaxSize()) {
        OrangeSegmentedTabRow(
            tabs = tabLabels,
            selectedIndex = activeTab,
            onTabSelected = { activeTab = it },
            accentSelected = true,
            height = 32.dp,
            cornerRadius = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, bottom = 7.dp),
        )

        if (activeTab == 0) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 78.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "diy_liquid_card", span = { GridItemSpan(maxLineSpan) }) {
                    DiyLiquidQuickCard(
                        hasBackdrop = hasBackdrop,
                        backdrop = backdrop,
                        tone = tone,
                        snap = liquidSnap,
                        renderer = renderer,
                        onEmit = emit,
                    )
                }

                item(key = "diy_neon_card", span = { GridItemSpan(maxLineSpan) }) {
                    AnimatedVisibility(
                        visible = tone.fgStyle == IconTone.FG_NEON_GLASS,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        DiyNeonGlassQuickCard(
                            hasBackdrop = hasBackdrop,
                            backdrop = backdrop,
                            tone = tone,
                            onEmit = emit,
                        )
                    }
                }

                item(key = "diy_quick_prefs", span = { GridItemSpan(maxLineSpan) }) {
                    OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    text = "大小",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                )
                                OrangeSegmentedTabRow(
                                    tabs = listOf("标准", "大图"),
                                    selectedIndex = if (liquidSnap.largeIcons) 1 else 0,
                                    onTabSelected = { idx ->
                                        val isLarge = idx == 1
                                        if (isLarge != liquidSnap.largeIcons) {
                                            if (liquidSnap.isLiquidGlassActive) {
                                                val next = liquidSnap.copy(largeIcons = isLarge)
                                                val (nb, nt) = LiquidGlassQuickModel.apply(next, backdrop, tone, hasBackdrop = hasBackdrop)
                                                emit(nb, nt)
                                            } else {
                                                val scale = if (isLarge) LiquidGlassQuickModel.LARGE_ICON_SCALE
                                                else LiquidGlassQuickModel.STANDARD_ICON_SCALE
                                                emit(backdrop, tone.copy(scale = scale))
                                            }
                                        }
                                    },
                                    accentSelected = false,
                                    height = 26.dp,
                                    cornerRadius = 8.dp,
                                    modifier = Modifier.width(100.dp),
                                )
                            }
                            if (unadaptedMask != null && onUnadaptedMaskChange != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.clickable { onUnadaptedMaskChange(!unadaptedMask) },
                                ) {
                                    OrangeText(
                                        text = "未适配遮罩",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                    )
                                    OrangeSwitch(
                                        checked = unadaptedMask,
                                        onCheckedChange = onUnadaptedMaskChange,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "diy_presets_header", span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 1.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OrangeText(
                                text = "风格预设",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                            )
                            OrangeText(
                                text = "${quickFiltered.size} 款",
                                fontSize = 11.sp,
                                color = colors.textTertiary,
                            )
                            Spacer(Modifier.weight(1f))
                            if (onToggleFavoritePreset != null) {
                                OrangeChip(
                                    label = if (favoritePresetIds.isEmpty()) "收藏" else "收藏 ${favoritePresetIds.size}",
                                    selected = onlyFavorites,
                                    minHeight = 25.dp,
                                    cornerRadius = 8.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    onClick = { onlyFavorites = !onlyFavorites },
                                )
                            }
                            OrangeIconButton(
                                onClick = {
                                    showSearch = !showSearch
                                    if (!showSearch) presetQuery = ""
                                },
                                size = 26.dp,
                            ) {
                                DiySearchIcon(
                                    tint = if (showSearch) colors.primary else colors.textPrimary,
                                    size = 14.dp,
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(presetCategories, key = { "cat_${it.first}" }) { (key, label) ->
                                OrangeChip(
                                    label = label,
                                    selected = presetCat == key,
                                    minHeight = 25.dp,
                                    onClick = {
                                        onlyFavorites = false
                                        presetCat = key
                                    },
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = showSearch,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            OrangeTextField(
                                value = presetQuery,
                                onValueChange = { presetQuery = it },
                                placeholder = "搜索预设（共 ${allPresets.size} 款）",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                if (showSavedInline) {
                    items(savedPresets, key = { "saved_${it.id}" }) { saved ->
                        val previewBd = if (hasBackdrop) saved.backdrop
                        else if (saved.backdrop.hasOverlay()) {
                            IconBackdrop.NONE.withOverlay(saved.backdrop.plateOverlay, saved.backdrop.plateOverlayStrength)
                        } else {
                            IconBackdrop.NONE
                        }
                        DiyRenderedSampleCard(
                            label = saved.name,
                            selected = saved.matches(backdrop, tone),
                            darkStage = IconBackdrop.needsDarkPreview(saved.backdrop, saved.tone),
                            renderer = renderer,
                            backdrop = previewBd,
                            tone = saved.tone.copy(scale = IconTone.DEFAULT_SCALE),
                            onClick = { onSelectSavedPreset?.invoke(saved) },
                        )
                    }
                }

                items(quickFiltered, key = { "p_${it.id}" }) { p ->
                    val selected = remember(backdrop, tone, p) {
                        if (p.isFilterPreset) {
                            !backdrop.hasPlate() &&
                                backdrop.plateOverlay == p.backdrop.plateOverlay &&
                                tone.matchesPreset(p.tone)
                        } else {
                            p.backdrop.matchesPreset(backdrop) &&
                                p.tone.fgStyle == tone.fgStyle &&
                                p.tone.fgCustomColor == tone.fgCustomColor &&
                                p.tone.colorHarmony == tone.colorHarmony
                        }
                    }
                    DiyRenderedSampleCard(
                        label = p.name,
                        selected = selected,
                        darkStage = p.darkStage,
                        renderer = renderer,
                        backdrop = p.backdrop,
                        tone = p.tone,
                        favorite = p.rawPresetId in favoritePresetIds,
                        onToggleFavorite = onToggleFavoritePreset?.let { toggle -> { toggle(p.rawPresetId) } },
                        onClick = {
                            if (onApplyPreset != null) {
                                onApplyPreset(p.backdrop, p.tone, p.isFilterPreset)
                            } else {
                                val mergedTone = p.tone.copy(scale = tone.scale)
                                val mergedBd = if (p.isFilterPreset && backdrop.hasPlate()) {
                                    backdrop.withOverlay(p.backdrop.plateOverlay, p.backdrop.plateOverlayStrength)
                                } else {
                                    p.backdrop
                                }
                                emit(mergedBd, mergedTone)
                            }
                        },
                    )
                }
            }
        } else if (hasBackdrop) {
            when (activeTab) {
                1 -> DiyBackdropTab(
                    backdrop = backdrop,
                    tone = tone,
                    renderer = renderer,
                    customPlates = customPlates,
                    startPad = startPad,
                    endPad = endPad,
                    onEmit = emit,
                    onPickCustomPlate = onPickCustomPlate,
                    onDeleteCustomPlate = onDeleteCustomPlate,
                    locked = 1 in lockedLayers,
                    onToggleLock = onToggleLockLayer?.let { fn -> { fn(1) } },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                2 -> DiyForegroundTab(
                    styleId = styleId,
                    backdrop = backdrop,
                    tone = tone,
                    renderer = renderer,
                    startPad = startPad,
                    endPad = endPad,
                    onEmit = emit,
                    locked = 2 in lockedLayers,
                    onToggleLock = onToggleLockLayer?.let { fn -> { fn(2) } },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                3 -> DiyOverlayTab(
                    backdrop = backdrop,
                    tone = tone,
                    renderer = renderer,
                    startPad = startPad,
                    endPad = endPad,
                    onEmit = emit,
                    locked = 3 in lockedLayers,
                    onToggleLock = onToggleLockLayer?.let { fn -> { fn(3) } },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                else -> DiyColorTab(
                    backdrop = backdrop,
                    tone = tone,
                    startPad = startPad,
                    endPad = endPad,
                    onEmit = emit,
                    unadaptedMask = unadaptedMask,
                    onUnadaptedMaskChange = onUnadaptedMaskChange,
                    extraBottomContent = extraColorBottomContent,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        } else {
            when (activeTab) {
                1 -> DiyForegroundTab(
                    styleId = styleId,
                    backdrop = backdrop,
                    tone = tone,
                    renderer = renderer,
                    startPad = startPad,
                    endPad = endPad,
                    onEmit = emit,
                    locked = 1 in lockedLayers,
                    onToggleLock = onToggleLockLayer?.let { fn -> { fn(1) } },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                2 -> DiyOverlayTab(
                    backdrop = backdrop,
                    tone = tone,
                    renderer = renderer,
                    startPad = startPad,
                    endPad = endPad,
                    onEmit = emit,
                    locked = 2 in lockedLayers,
                    onToggleLock = onToggleLockLayer?.let { fn -> { fn(2) } },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                else -> DiyColorTab(
                    backdrop = backdrop,
                    tone = tone,
                    startPad = startPad,
                    endPad = endPad,
                    onEmit = emit,
                    locked = 3 in lockedLayers,
                    onToggleLock = onToggleLockLayer?.let { fn -> { fn(3) } },
                    unadaptedMask = unadaptedMask,
                    onUnadaptedMaskChange = onUnadaptedMaskChange,
                    extraBottomContent = extraColorBottomContent,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiyNeonGlassQuickCard(
    hasBackdrop: Boolean,
    backdrop: IconBackdrop,
    tone: IconTone,
    onEmit: (IconBackdrop, IconTone) -> Unit,
) {
    val colors = OrangeTheme.colors
    val modeIdx = when (tone.colorHarmony) {
        IconTone.HARMONY_NEON_VAPOR -> 1
        IconTone.HARMONY_WALLPAPER -> 2
        IconTone.HARMONY_CYBER_COOL -> 3
        else -> 0
    }
    OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeText(
                    text = "暗黑霓虹玻",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                Spacer(Modifier.weight(1f))
                if (hasBackdrop) {
                    val hasPlate = backdrop.hasPlate()
                    OrangeSegmentedTabRow(
                        tabs = listOf("有底", "无底"),
                        selectedIndex = if (hasPlate) 0 else 1,
                        onTabSelected = { idx ->
                            val wantPlate = idx == 0
                            if (wantPlate != hasPlate) {
                                val nextBd = if (wantPlate) {
                                    IconBackdrop.IOS_NEON_DARK_PLATE.copy(official = backdrop.official, local = backdrop.local)
                                } else {
                                    IconBackdrop.NONE.copy(official = backdrop.official, local = backdrop.local)
                                }
                                onEmit(nextBd, tone)
                            }
                        },
                        accentSelected = false,
                        height = 26.dp,
                        cornerRadius = 8.dp,
                        modifier = Modifier.width(96.dp),
                    )
                }
            }
            OrangeSegmentedTabRow(
                tabs = listOf("原色流光", "随机混搭", "固定渐变", "原色发光"),
                selectedIndex = modeIdx,
                onTabSelected = { idx ->
                    val nextTone = when (idx) {
                        1 -> tone.copy(colorHarmony = IconTone.HARMONY_NEON_VAPOR, colorHarmonyStrength = 100)
                        2 -> {
                            val rainbow = NEON_GLASS_PALETTES[0]
                            val keepCurrent = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                            tone.copy(
                                colorHarmony = IconTone.HARMONY_WALLPAPER,
                                colorHarmonyStrength = 100,
                                fgCustomColor = if (keepCurrent) tone.fgCustomColor else rainbow.startColor,
                                fgSecondaryColor = if (keepCurrent) tone.fgSecondaryColor else rainbow.endColor,
                            )
                        }
                        3 -> tone.copy(colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100)
                        else -> tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    }
                    onEmit(backdrop, nextTone)
                },
                accentSelected = false,
                height = 29.dp,
                cornerRadius = 8.dp,
            )
            if (modeIdx == 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OrangeText(
                        text = "同应用不闪烁 · 点按钮重洗整屏",
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    OrangeChip(
                        label = "换一组配色",
                        selected = true,
                        minHeight = 25.dp,
                        onClick = {
                            onEmit(backdrop, tone.copy(fgLightAngle = (tone.fgLightAngle + 37) % 360))
                        },
                    )
                }
            } else if (modeIdx == 2) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    NEON_GLASS_PALETTES.forEach { pal ->
                        val selected = tone.fgCustomColor == pal.startColor && tone.fgSecondaryColor == pal.endColor
                        OrangeChip(
                            label = pal.name,
                            selected = selected,
                            minHeight = 25.dp,
                            onClick = {
                                onEmit(
                                    backdrop,
                                    tone.copy(
                                        colorHarmony = IconTone.HARMONY_WALLPAPER,
                                        colorHarmonyStrength = 100,
                                        fgCustomColor = pal.startColor,
                                        fgSecondaryColor = pal.endColor,
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiyLiquidQuickCard(
    hasBackdrop: Boolean,
    backdrop: IconBackdrop,
    tone: IconTone,
    snap: LiquidGlassQuickSnapshot,
    renderer: DiySampleRenderer,
    onEmit: (IconBackdrop, IconTone) -> Unit,
) {
    val colors = OrangeTheme.colors

    var savedHue by remember { mutableFloatStateOf(snap.hue) }
    var savedIntensity by remember { mutableIntStateOf(snap.intensity) }
    var savedFrost by remember { mutableIntStateOf(snap.frost) }
    var savedDefaultVar by remember { mutableIntStateOf(0) }
    var savedDarkVar by remember { mutableIntStateOf(0) }
    var savedClearVar by remember { mutableIntStateOf(0) }
    var savedTintedVar by remember { mutableIntStateOf(0) }
    var savedWithPlate by remember(hasBackdrop) { mutableStateOf(if (hasBackdrop) snap.withPlate else false) }

    LaunchedEffect(snap) {
        if (snap.isLiquidGlassActive) {
            savedFrost = snap.frost
            if (hasBackdrop) savedWithPlate = snap.withPlate
            when (snap.mode) {
                LiquidGlassMode.DEFAULT -> savedDefaultVar = snap.variant
                LiquidGlassMode.DARK -> savedDarkVar = snap.variant
                LiquidGlassMode.CLEAR -> savedClearVar = snap.variant
                LiquidGlassMode.TINTED -> {
                    savedTintedVar = snap.variant
                    savedHue = snap.hue
                    savedIntensity = snap.intensity
                }
            }
        }
    }

    fun variantFor(mode: LiquidGlassMode): Int = when (mode) {
        LiquidGlassMode.DEFAULT -> savedDefaultVar
        LiquidGlassMode.DARK -> savedDarkVar
        LiquidGlassMode.CLEAR -> savedClearVar
        LiquidGlassMode.TINTED -> savedTintedVar
    }

    fun applySnap(next: LiquidGlassQuickSnapshot) {
        val (nb, nt) = LiquidGlassQuickModel.apply(next, backdrop, tone, hasBackdrop = hasBackdrop)
        onEmit(nb, nt)
    }

    val activeMode = snap.mode
    val activeVariant = snap.variant
    val activeWithPlate = if (!hasBackdrop) false else if (snap.isLiquidGlassActive) snap.withPlate else savedWithPlate
    val activeFrost = if (snap.isLiquidGlassActive) snap.frost else savedFrost
    val activeHue = if (snap.mode == LiquidGlassMode.TINTED && snap.isLiquidGlassActive) snap.hue else savedHue
    val activeIntensity = if (snap.mode == LiquidGlassMode.TINTED && snap.isLiquidGlassActive) snap.intensity else savedIntensity

    val subLabels = remember(activeMode, hasBackdrop) {
        LiquidGlassQuickModel.subVariantLabels(activeMode, hasBackdrop = hasBackdrop)
    }

    OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeText(
                    text = "液态玻璃",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                if (snap.isLiquidGlassActive) {
                    OrangeTag(text = "已启用", tone = OrangeTagTone.Primary)
                }
                Spacer(Modifier.weight(1f))
                if (hasBackdrop && snap.isLiquidGlassActive) {
                    OrangeSegmentedTabRow(
                        tabs = listOf("有底", "无底"),
                        selectedIndex = if (activeWithPlate) 0 else 1,
                        onTabSelected = { idx ->
                            val nextPlate = idx == 0
                            if (nextPlate != activeWithPlate) {
                                savedWithPlate = nextPlate
                                applySnap(
                                    LiquidGlassQuickSnapshot(
                                        mode = activeMode,
                                        variant = activeVariant,
                                        frost = activeFrost,
                                        hue = activeHue,
                                        intensity = activeIntensity,
                                        withPlate = nextPlate,
                                        largeIcons = snap.largeIcons,
                                    ),
                                )
                            }
                        },
                        accentSelected = false,
                        height = 26.dp,
                        cornerRadius = 8.dp,
                        modifier = Modifier.width(96.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LiquidGlassMode.entries.forEach { mode ->
                    val selected = snap.isLiquidGlassActive && activeMode == mode
                    val pvVar = if (selected) activeVariant else variantFor(mode)
                    val (pvBd, pvTone) = remember(mode, pvVar, activeHue, activeIntensity, activeFrost, hasBackdrop, activeWithPlate) {
                        LiquidGlassQuickModel.previewPair(
                            mode = mode,
                            variant = pvVar,
                            hue = activeHue,
                            intensity = activeIntensity,
                            frost = activeFrost,
                            hasBackdrop = hasBackdrop,
                            withPlate = activeWithPlate,
                        )
                    }
                    val darkStage = mode == LiquidGlassMode.DARK ||
                        mode == LiquidGlassMode.TINTED ||
                        (mode == LiquidGlassMode.CLEAR && pvVar == 1)
                    Box(modifier = Modifier.weight(1f)) {
                        DiyRenderedSampleCard(
                            label = mode.label,
                            selected = selected,
                            darkStage = darkStage,
                            stageBrush = if (mode == LiquidGlassMode.CLEAR && pvVar == 0) CLEAR_GLASS_STAGE_BRUSH else null,
                            renderer = renderer,
                            backdrop = pvBd,
                            tone = pvTone,
                            onClick = {
                                applySnap(
                                    LiquidGlassQuickSnapshot(
                                        mode = mode,
                                        variant = variantFor(mode),
                                        frost = activeFrost,
                                        hue = activeHue,
                                        intensity = activeIntensity,
                                        withPlate = activeWithPlate,
                                        largeIcons = snap.largeIcons,
                                    ),
                                )
                            },
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = snap.isLiquidGlassActive,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (subLabels.size >= 2) {
                        OrangeSegmentedTabRow(
                            tabs = subLabels,
                            selectedIndex = activeVariant.coerceIn(0, subLabels.lastIndex),
                            onTabSelected = { idx ->
                                when (activeMode) {
                                    LiquidGlassMode.DEFAULT -> savedDefaultVar = idx
                                    LiquidGlassMode.DARK -> savedDarkVar = idx
                                    LiquidGlassMode.CLEAR -> savedClearVar = idx
                                    LiquidGlassMode.TINTED -> savedTintedVar = idx
                                }
                                applySnap(
                                    LiquidGlassQuickSnapshot(
                                        mode = activeMode,
                                        variant = idx,
                                        frost = activeFrost,
                                        hue = activeHue,
                                        intensity = activeIntensity,
                                        withPlate = activeWithPlate,
                                        largeIcons = snap.largeIcons,
                                    ),
                                )
                            },
                            accentSelected = false,
                            height = 29.dp,
                            cornerRadius = 8.dp,
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val frostModified = activeFrost != LiquidGlassQuickModel.DEFAULT_FROST
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OrangeText(
                                text = "玻璃质感",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .clip(G2RoundedCornerShape(6.dp))
                                    .background(if (frostModified) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                                    .then(
                                        if (frostModified) {
                                            Modifier.clickable {
                                                savedFrost = LiquidGlassQuickModel.DEFAULT_FROST
                                                applySnap(
                                                    LiquidGlassQuickSnapshot(
                                                        mode = activeMode,
                                                        variant = activeVariant,
                                                        frost = LiquidGlassQuickModel.DEFAULT_FROST,
                                                        hue = activeHue,
                                                        intensity = activeIntensity,
                                                        withPlate = activeWithPlate,
                                                        largeIcons = snap.largeIcons,
                                                    ),
                                                )
                                            }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                OrangeText(
                                    text = "$activeFrost%",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (frostModified) colors.primary else colors.textPrimary,
                                )
                            }
                        }
                        DiyLiquidGradientSlider(
                            label = "玻璃质感",
                            value = activeFrost.toFloat(),
                            valueRange = 0f..100f,
                            valueText = "$activeFrost%",
                            trackColors = listOf(Color(0x00FFFFFF), Color(0x88CBD5E1), Color(0xEBF1F5F9)),
                            showCheckerboard = true,
                            defaultFraction = 0.5f,
                            onValueChange = { v ->
                                val nextFrost = v.roundToInt().coerceIn(0, 100)
                                savedFrost = nextFrost
                                applySnap(
                                    LiquidGlassQuickSnapshot(
                                        mode = activeMode,
                                        variant = activeVariant,
                                        frost = nextFrost,
                                        hue = activeHue,
                                        intensity = activeIntensity,
                                        withPlate = activeWithPlate,
                                        largeIcons = snap.largeIcons,
                                    ),
                                )
                            },
                        )
                        Row(modifier = Modifier.fillMaxWidth()) {
                            OrangeText("清透", fontSize = 10.sp, color = colors.textTertiary, modifier = Modifier.weight(1f))
                            OrangeText("磨砂", fontSize = 10.sp, color = colors.textTertiary)
                        }
                    }

                    if (activeMode == LiquidGlassMode.TINTED) {
                        val pureHueColor = remember(activeHue) {
                            Color(LiquidGlassQuickModel.hsvToRgb(activeHue, 0.78f, 0.96f))
                        }
                        val dotColor = remember(activeHue, activeIntensity) {
                            Color(LiquidGlassQuickModel.deriveTintedColors(activeHue, activeIntensity, airy = false)[0])
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    text = "色相",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    Modifier
                                        .size(14.dp)
                                        .background(dotColor, CircleShape)
                                        .border(1.dp, colors.textPrimary.copy(alpha = 0.24f), CircleShape),
                                )
                                OrangeText(
                                    text = "${activeHue.roundToInt()}°",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                )
                            }
                            DiyLiquidGradientSlider(
                                label = "色相",
                                value = activeHue,
                                valueRange = 0f..360f,
                                valueText = "${activeHue.roundToInt()}°",
                                trackColors = TUSI_RAINBOW_HUE_COLORS,
                                onValueChange = { h ->
                                    savedHue = h
                                    applySnap(
                                        LiquidGlassQuickSnapshot(
                                            mode = LiquidGlassMode.TINTED,
                                            variant = activeVariant,
                                            frost = activeFrost,
                                            hue = h,
                                            intensity = activeIntensity,
                                            withPlate = activeWithPlate,
                                            largeIcons = snap.largeIcons,
                                        ),
                                    )
                                },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OrangeText(
                                    text = "浓郁度",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeText(
                                    text = "$activeIntensity%",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                )
                            }
                            DiyLiquidGradientSlider(
                                label = "浓郁度",
                                value = activeIntensity.toFloat(),
                                valueRange = 0f..100f,
                                valueText = "$activeIntensity%",
                                trackColors = listOf(Color(0xFFDDE3EC), pureHueColor),
                                onValueChange = { v ->
                                    val nextInt = v.roundToInt().coerceIn(0, 100)
                                    savedIntensity = nextInt
                                    applySnap(
                                        LiquidGlassQuickSnapshot(
                                            mode = LiquidGlassMode.TINTED,
                                            variant = activeVariant,
                                            frost = activeFrost,
                                            hue = activeHue,
                                            intensity = nextInt,
                                            withPlate = activeWithPlate,
                                            largeIcons = snap.largeIcons,
                                        ),
                                    )
                                },
                            )
                            DiyColorSwatchRow(
                                selected = QUICK_SWATCH_COLORS.firstOrNull { argb ->
                                    val hsv = LiquidGlassQuickModel.rgbToHsv(argb)
                                    abs(hsv[0] - activeHue) < 8f && hsv[1] > 0.1f
                                } ?: -1,
                                onSelect = { argb ->
                                    val hsv = LiquidGlassQuickModel.rgbToHsv(argb)
                                    val nextH = if (hsv[1] > 0.05f) hsv[0] else activeHue
                                    val nextI = ((hsv[1] - 0.15f) / 0.65f * 100f).roundToInt().coerceIn(25, 100)
                                    savedHue = nextH
                                    savedIntensity = nextI
                                    applySnap(
                                        LiquidGlassQuickSnapshot(
                                            mode = LiquidGlassMode.TINTED,
                                            variant = activeVariant,
                                            frost = activeFrost,
                                            hue = nextH,
                                            intensity = nextI,
                                            withPlate = activeWithPlate,
                                            largeIcons = snap.largeIcons,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
