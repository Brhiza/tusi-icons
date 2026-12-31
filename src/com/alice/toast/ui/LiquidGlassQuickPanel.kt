package com.alice.toast

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeText
import kotlin.math.ceil
import kotlin.math.roundToInt

private val RAINBOW_HUE_COLORS = listOf(
    Color(0xFFFF3B30),
    Color(0xFFFF9500),
    Color(0xFFFFCC00),
    Color(0xFF34C759),
    Color(0xFF00C7BE),
    Color(0xFF007AFF),
    Color(0xFFAF52DE),
    Color(0xFFFF2D55),
    Color(0xFFFF3B30),
)

/**
 * iOS 27-inspired intuitive quick controls rendered above the inline preset grid
 * inside Appearance Studio `默认` mode. Automatically folds away Liquid Glass detail
 * cards when a non-Liquid-Glass preset is selected so presets stay front and center.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LiquidGlassQuickPanel(
    state: ToastAppState,
    hasBackdrop: Boolean,
    backdrop: IconBackdrop,
    tone: IconTone,
    sampleKey: String,
    onCommitGesture: () -> Unit,
    onApplyPairLive: (IconBackdrop, IconTone) -> Unit,
    onApplyPair: (IconBackdrop, IconTone) -> Unit,
    onPickWallpaper: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val snap = remember(backdrop, tone, hasBackdrop) {
        LiquidGlassQuickModel.inspect(backdrop, tone, hasBackdrop)
    }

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

    fun emitSnapshot(next: LiquidGlassQuickSnapshot, live: Boolean) {
        val (nb, nt) = LiquidGlassQuickModel.apply(next, backdrop, tone, hasBackdrop)
        if (live) onApplyPairLive(nb, nt) else onApplyPair(nb, nt)
    }

    val activeMode = snap.mode
    val activeVariant = snap.variant
    val activeWithPlate = if (hasBackdrop) snap.withPlate else false
    val activeFrost = if (snap.isLiquidGlassActive) snap.frost else savedFrost
    val activeHue = if (snap.mode == LiquidGlassMode.TINTED && snap.isLiquidGlassActive) snap.hue else savedHue
    val activeIntensity = if (snap.mode == LiquidGlassMode.TINTED && snap.isLiquidGlassActive) snap.intensity else savedIntensity
    val isOriginalOnly = !hasBackdrop && snap.isLiquidGlassActive &&
        activeMode == LiquidGlassMode.DEFAULT && activeVariant == 1

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. Top row: 4 visual iOS 27 mode cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiquidGlassMode.entries.forEach { mode ->
                val selected = snap.isLiquidGlassActive && activeMode == mode
                val previewVar = if (selected) activeVariant else variantFor(mode)
                val (pvBd, pvTone) = remember(mode, previewVar, activeHue, activeIntensity, activeFrost, hasBackdrop, activeWithPlate) {
                    LiquidGlassQuickModel.previewPair(
                        mode = mode,
                        variant = previewVar,
                        hue = activeHue,
                        intensity = activeIntensity,
                        frost = activeFrost,
                        hasBackdrop = hasBackdrop,
                        withPlate = if (hasBackdrop) activeWithPlate else false,
                    )
                }
                val darkStage = mode == LiquidGlassMode.DARK ||
                    mode == LiquidGlassMode.TINTED ||
                    (mode == LiquidGlassMode.CLEAR && previewVar == 1)
                LiquidModePreviewCard(
                    loader = state.iconLoader,
                    sampleKey = sampleKey,
                    label = mode.label,
                    backdrop = if (hasBackdrop && pvBd.hasPlate()) pvBd else null,
                    tone = pvTone,
                    tuning = state.glassIconTuning,
                    brandColors = state.brandColors,
                    darkStage = darkStage,
                    selected = selected,
                    onClick = {
                        val targetVar = variantFor(mode)
                        val targetPlate = if (hasBackdrop) {
                            if (snap.isLiquidGlassActive) snap.withPlate else savedWithPlate
                        } else false
                        emitSnapshot(
                            LiquidGlassQuickSnapshot(
                                mode = mode,
                                variant = targetVar,
                                frost = activeFrost,
                                hue = activeHue,
                                intensity = activeIntensity,
                                withPlate = targetPlate,
                                largeIcons = snap.largeIcons,
                            ),
                            live = false,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 2. Clean floating-white-pill sub-variant switch (only while Liquid Glass is active)
        val subLabels = remember(activeMode, hasBackdrop) {
            LiquidGlassQuickModel.subVariantLabels(activeMode, hasBackdrop)
        }
        if (snap.isLiquidGlassActive && subLabels.size >= 2) {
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
                    emitSnapshot(
                        LiquidGlassQuickSnapshot(
                            mode = activeMode,
                            variant = idx,
                            frost = activeFrost,
                            hue = activeHue,
                            intensity = activeIntensity,
                            withPlate = activeWithPlate,
                            largeIcons = snap.largeIcons,
                        ),
                        live = false,
                    )
                },
                accentSelected = false,
                height = 32.dp,
                cornerRadius = UiRadius.Inner,
            )
        }

        // 3. Single checkerboard-to-frost glass transparency slider
        if (snap.isLiquidGlassActive && !isOriginalOnly) {
            OrangeCard(
                containerColor = colors.cardSurface,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OrangeText(
                        text = "玻璃质感",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    OrangeText(
                        text = "$activeFrost%",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                    if (activeFrost != LiquidGlassQuickModel.DEFAULT_FROST) {
                        Spacer(Modifier.width(8.dp))
                        OrangeChip(
                            label = "复位",
                            minHeight = 24.dp,
                            onClick = {
                                savedFrost = LiquidGlassQuickModel.DEFAULT_FROST
                                emitSnapshot(
                                    LiquidGlassQuickSnapshot(
                                        mode = activeMode,
                                        variant = activeVariant,
                                        frost = LiquidGlassQuickModel.DEFAULT_FROST,
                                        hue = activeHue,
                                        intensity = activeIntensity,
                                        withPlate = activeWithPlate,
                                        largeIcons = snap.largeIcons,
                                    ),
                                    live = false,
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                LiquidGradientSlider(
                    label = "玻璃质感",
                    value = activeFrost.toFloat(),
                    valueRange = 0f..100f,
                    valueText = "$activeFrost%",
                    trackColors = listOf(
                        Color(0x00FFFFFF),
                        Color(0x88CBD5E1),
                        Color(0xEBF1F5F9),
                    ),
                    showCheckerboard = true,
                    defaultFraction = 0.5f,
                    onDragStart = onCommitGesture,
                    onValueChange = { v ->
                        val nextFrost = v.roundToInt().coerceIn(0, 100)
                        savedFrost = nextFrost
                        emitSnapshot(
                            LiquidGlassQuickSnapshot(
                                mode = activeMode,
                                variant = activeVariant,
                                frost = nextFrost,
                                hue = activeHue,
                                intensity = activeIntensity,
                                withPlate = activeWithPlate,
                                largeIcons = snap.largeIcons,
                            ),
                            live = true,
                        )
                    },
                )
                Spacer(Modifier.height(3.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    OrangeText("清透", fontSize = 10.5.sp, color = colors.textTertiary, modifier = Modifier.weight(1f))
                    OrangeText("磨砂", fontSize = 10.5.sp, color = colors.textTertiary)
                }
            }
        }

        // 4. Tinted dual gradient bars + wallpaper eyedropper swatches
        if (snap.isLiquidGlassActive && activeMode == LiquidGlassMode.TINTED) {
            val pureHueColor = remember(activeHue) {
                Color(LiquidGlassQuickModel.hsvToRgb(activeHue, 0.78f, 0.96f))
            }
            val activeTintPreview = remember(activeHue, activeIntensity) {
                Color(LiquidGlassQuickModel.deriveTintedColors(activeHue, activeIntensity, airy = false)[0])
            }
            OrangeCard(
                containerColor = colors.cardSurface,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(
                        text = "色相",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(16.dp)
                            .background(activeTintPreview, CircleShape)
                            .border(1.dp, colors.textPrimary.copy(alpha = 0.25f), CircleShape),
                    )
                    OrangeText(
                        text = "${activeHue.roundToInt()}°",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
                Spacer(Modifier.height(5.dp))
                LiquidGradientSlider(
                    label = "色相",
                    value = activeHue,
                    valueRange = 0f..360f,
                    valueText = "${activeHue.roundToInt()}°",
                    trackColors = RAINBOW_HUE_COLORS,
                    onDragStart = onCommitGesture,
                    onValueChange = { h ->
                        savedHue = h
                        emitSnapshot(
                            LiquidGlassQuickSnapshot(
                                mode = LiquidGlassMode.TINTED,
                                variant = activeVariant,
                                frost = activeFrost,
                                hue = h,
                                intensity = activeIntensity,
                                withPlate = activeWithPlate,
                                largeIcons = snap.largeIcons,
                            ),
                            live = true,
                        )
                    },
                )

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OrangeText(
                        text = "浓郁度",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    OrangeText(
                        text = "$activeIntensity%",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
                Spacer(Modifier.height(5.dp))
                LiquidGradientSlider(
                    label = "浓郁度",
                    value = activeIntensity.toFloat(),
                    valueRange = 0f..100f,
                    valueText = "$activeIntensity%",
                    trackColors = listOf(Color(0xFFDDE3EC), pureHueColor),
                    onDragStart = onCommitGesture,
                    onValueChange = { v ->
                        val nextInt = v.roundToInt().coerceIn(0, 100)
                        savedIntensity = nextInt
                        emitSnapshot(
                            LiquidGlassQuickSnapshot(
                                mode = LiquidGlassMode.TINTED,
                                variant = activeVariant,
                                frost = activeFrost,
                                hue = activeHue,
                                intensity = nextInt,
                                withPlate = activeWithPlate,
                                largeIcons = snap.largeIcons,
                            ),
                            live = true,
                        )
                    },
                )

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(
                        text = "壁纸吸色",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textSecondary,
                    )
                    if (state.wallpaperPaletteColors.isNotEmpty()) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            state.wallpaperPaletteColors.take(6).forEachIndexed { idx, argb ->
                                val swatchHsv = remember(argb) { LiquidGlassQuickModel.rgbToHsv(argb) }
                                val selected = kotlin.math.abs(swatchHsv[0] - activeHue) < 8f && swatchHsv[1] > 0.1f
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            val nextH = if (swatchHsv[1] > 0.05f) swatchHsv[0] else activeHue
                                            val nextI = ((swatchHsv[1] - 0.15f) / 0.65f * 100f).roundToInt().coerceIn(25, 100)
                                            savedHue = nextH
                                            savedIntensity = nextI
                                            emitSnapshot(
                                                LiquidGlassQuickSnapshot(
                                                    mode = LiquidGlassMode.TINTED,
                                                    variant = activeVariant,
                                                    frost = activeFrost,
                                                    hue = nextH,
                                                    intensity = nextI,
                                                    withPlate = activeWithPlate,
                                                    largeIcons = snap.largeIcons,
                                                ),
                                                live = false,
                                            )
                                        }
                                        .semantics { contentDescription = "壁纸色 ${idx + 1}" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Box(Modifier.size(26.dp).border(2.dp, colors.textPrimary, CircleShape))
                                    }
                                    Box(
                                        Modifier
                                            .size(20.dp)
                                            .background(Color(argb), CircleShape)
                                            .border(1.dp, colors.textPrimary.copy(alpha = 0.24f), CircleShape),
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    OrangeChip(
                        label = "换壁纸",
                        minHeight = UiHeight.ChipCompact,
                        onClick = onPickWallpaper,
                    )
                }
            }
        }

        // 5. Contextual quick card when Dark Neon Glass preset is active
        if (tone.fgStyle == IconTone.FG_NEON_GLASS) {
            NeonGlassQuickCard(
                hasBackdrop = hasBackdrop,
                backdrop = backdrop,
                tone = tone,
                onApplyPair = onApplyPair,
            )
        }

        // 6. Explicit dual-state inline toggles (unambiguous at a glance)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniDualToggle(
                leftLabel = "标准",
                rightLabel = "大图",
                rightSelected = snap.largeIcons,
                onSelectRight = { isLarge ->
                    if (isLarge != snap.largeIcons) {
                        if (snap.isLiquidGlassActive) {
                            emitSnapshot(
                                LiquidGlassQuickSnapshot(
                                    mode = activeMode,
                                    variant = activeVariant,
                                    frost = activeFrost,
                                    hue = activeHue,
                                    intensity = activeIntensity,
                                    withPlate = activeWithPlate,
                                    largeIcons = isLarge,
                                ),
                                live = false,
                            )
                        } else {
                            onApplyPair(
                                backdrop,
                                tone.copy(scale = if (isLarge) LiquidGlassQuickModel.LARGE_ICON_SCALE else LiquidGlassQuickModel.STANDARD_ICON_SCALE),
                            )
                        }
                    }
                },
            )
            if (hasBackdrop && snap.isLiquidGlassActive) {
                MiniDualToggle(
                    leftLabel = "有底",
                    rightLabel = "无底",
                    rightSelected = !activeWithPlate,
                    onSelectRight = { bare ->
                        val nextPlate = !bare
                        if (nextPlate != activeWithPlate) {
                            savedWithPlate = nextPlate
                            emitSnapshot(
                                LiquidGlassQuickSnapshot(
                                    mode = activeMode,
                                    variant = activeVariant,
                                    frost = activeFrost,
                                    hue = activeHue,
                                    intensity = activeIntensity,
                                    withPlate = nextPlate,
                                    largeIcons = snap.largeIcons,
                                ),
                                live = false,
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MiniDualToggle(
    leftLabel: String,
    rightLabel: String,
    rightSelected: Boolean,
    onSelectRight: (Boolean) -> Unit,
) {
    val colors = OrangeTheme.colors
    val trackShape = G2RoundedCornerShape(UiRadius.Inner)
    val pillShape = G2RoundedCornerShape(7.dp)
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(trackShape)
            .background(colors.divider.copy(alpha = 0.55f))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false to leftLabel, true to rightLabel).forEach { (isRight, text) ->
            val selected = isRight == rightSelected
            Box(
                modifier = Modifier
                    .height(26.dp)
                    .clip(pillShape)
                    .background(if (selected) colors.cardSurface else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(0.5.dp, colors.divider, pillShape) else Modifier,
                    )
                    .clickable(role = Role.RadioButton) { onSelectRight(isRight) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                OrangeText(
                    text = text,
                    fontSize = 11.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NeonGlassQuickCard(
    hasBackdrop: Boolean,
    backdrop: IconBackdrop,
    tone: IconTone,
    onApplyPair: (IconBackdrop, IconTone) -> Unit,
) {
    val colors = OrangeTheme.colors
    val modeIdx = when (tone.colorHarmony) {
        IconTone.HARMONY_NEON_VAPOR -> 1
        IconTone.HARMONY_WALLPAPER -> 2
        IconTone.HARMONY_CYBER_COOL -> 3
        else -> 0
    }
    OrangeCard(
        containerColor = colors.cardSurface,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeText(
                    text = "暗黑霓虹玻",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                if (hasBackdrop) {
                    val hasPlate = backdrop.hasPlate()
                    OrangeChip(
                        label = if (hasPlate) "有底板" else "无底板",
                        selected = hasPlate,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            val nextBd = if (hasPlate) {
                                IconBackdrop.NONE.copy(official = backdrop.official, local = backdrop.local)
                            } else {
                                IconBackdrop.IOS_NEON_DARK_PLATE.copy(official = backdrop.official, local = backdrop.local)
                            }
                            onApplyPair(nextBd, tone)
                        },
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
                    onApplyPair(backdrop, nextTone)
                },
                accentSelected = false,
                height = 30.dp,
                cornerRadius = UiRadius.Inner,
            )
            if (modeIdx == 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OrangeText(
                        text = "同应用不闪烁 · 点按钮重洗整屏",
                        fontSize = 11.5.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    OrangeChip(
                        label = "换一组配色",
                        selected = true,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            onApplyPair(backdrop, tone.copy(fgLightAngle = (tone.fgLightAngle + 37) % 360))
                        },
                    )
                }
            } else if (modeIdx == 2) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NEON_GLASS_PALETTES.forEach { pal ->
                        val selected = tone.fgCustomColor == pal.startColor && tone.fgSecondaryColor == pal.endColor
                        OrangeChip(
                            label = pal.name,
                            selected = selected,
                            minHeight = UiHeight.ChipCompact,
                            onClick = {
                                onApplyPair(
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
private fun LiquidModePreviewCard(
    loader: IconLoader,
    sampleKey: String,
    label: String,
    backdrop: IconBackdrop?,
    tone: IconTone,
    tuning: GlassIconTuning,
    brandColors: BrandColorTable,
    darkStage: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val cardShape = G2RoundedCornerShape(UiRadius.Card)
    val stageShape = G2RoundedCornerShape(UiRadius.Inner)
    val brandHint = remember(sampleKey, brandColors) {
        if (!brandColors.isEmpty()) brandColors.colorForKey(sampleKey) else 0
    }
    val tunedBd = remember(sampleKey, backdrop?.cacheKey(), tuning, brandHint) {
        val base = if (backdrop != null && !tuning.isEmpty) tuning.applyBackdrop(sampleKey, backdrop) else backdrop
        if (base != null && base.tintOverride == 0 && brandHint != 0) base.withTintOverride(brandHint) else base
    }
    val tunedTone = remember(sampleKey, tone.cacheKey(), tunedBd?.cacheKey(), tuning, brandHint) {
        val base = tone.copy(scale = IconTone.DEFAULT_SCALE)
        val t = if (!tuning.isEmpty) tuning.applyTone(sampleKey, base, tunedBd) ?: base else base
        if (t.brandHint == 0 && brandHint != 0) t.withBrandHint(brandHint) else t
    }

    Column(
        modifier = modifier
            .clip(cardShape)
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) colors.primary else colors.divider, cardShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clip(stageShape)
                .background(if (darkStage) GlassShowcaseBrush else GlassLightShowcaseBrush),
            contentAlignment = Alignment.Center,
        ) {
            ToastIconImage(
                loader = loader,
                key = sampleKey,
                tone = tunedTone,
                size = 38.dp,
                backdrop = tunedBd,
            )
        }
        Spacer(Modifier.height(3.dp))
        OrangeText(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.primary else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LiquidGradientSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    trackColors: List<Color>,
    showCheckerboard: Boolean = false,
    defaultFraction: Float? = null,
    onDragStart: () -> Unit,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val density = LocalDensity.current
    val thumbSize = 22.dp
    val thumbPx = with(density) { thumbSize.toPx() }
    val cellPx = with(density) { 5.5.dp.toPx() }
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val travelPx = (trackWidthPx - thumbPx).coerceAtLeast(1f)

    val currentOnStart by rememberUpdatedState(onDragStart)
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentTravel by rememberUpdatedState(travelPx)
    val currentStart by rememberUpdatedState(valueRange.start)
    val currentSpan by rememberUpdatedState(span)

    fun mapX(x: Float): Float {
        val f = ((x - thumbPx * 0.5f) / currentTravel).coerceIn(0f, 1f)
        return currentStart + f * currentSpan
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { trackWidthPx = it.width }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    currentOnStart()
                    currentOnChange(mapX(offset.x))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        currentOnStart()
                        currentOnChange(mapX(offset.x))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        currentOnChange(mapX(change.position.x))
                    },
                )
            }
            .semantics {
                contentDescription = label
                stateDescription = valueText
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(CircleShape)
                .background(if (showCheckerboard) Color(0xFFFFFFFF) else Color.Transparent),
        ) {
            if (showCheckerboard) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val cols = ceil(size.width / cellPx).toInt()
                    val rows = ceil(size.height / cellPx).toInt()
                    val dark = Color(0xFFD5DCE6)
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            if ((r + c) and 1 == 1) {
                                drawRect(
                                    color = dark,
                                    topLeft = Offset(c * cellPx, r * cellPx),
                                    size = Size(cellPx, cellPx),
                                )
                            }
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Brush.horizontalGradient(trackColors))
                    .border(1.dp, colors.textPrimary.copy(alpha = 0.14f), CircleShape),
            )
        }
        if (defaultFraction != null && trackWidthPx > 0) {
            val tickX = (thumbPx * 0.5f + defaultFraction.coerceIn(0f, 1f) * travelPx).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(tickX - 1, 0) }
                    .width(2.dp)
                    .height(10.dp)
                    .background(colors.textPrimary.copy(alpha = 0.28f), CircleShape),
            )
        }
        if (trackWidthPx > 0) {
            val thumbOffsetX = (fraction * travelPx).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetX, 0) }
                    .size(thumbSize)
                    .background(Color.White, CircleShape)
                    .border(1.5.dp, colors.textPrimary.copy(alpha = 0.24f), CircleShape),
            )
        }
    }
}
