package com.alice.toast

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeEdgeFade
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCheckbox
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeSlider
import com.orange.ui.OrangeText
import kotlin.math.roundToInt

/** Single luminance threshold used to choose light/dark foreground contrast across appearance controls. */
internal object ColorContrastPolicy {
    fun isBright(argb: Int): Boolean = IconBackdrop.relativeLuminance(argb) > 0.56
}

internal fun formatAngleLabel(angle: Int): String = when (((angle % 360) + 360) % 360) {
    0 -> "0° 上"
    45 -> "45° 右上"
    90 -> "90° 右"
    135 -> "135° 右下"
    180 -> "180° 下"
    225 -> "225° 左下"
    270 -> "270° 左"
    315 -> "315° 左上"
    else -> "${((angle % 360) + 360) % 360}°"
}

@Composable
internal fun StudioSectionTitle(label: String) {
    OrangeText(
        label,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = OrangeTheme.colors.textSecondary,
        modifier = Modifier.padding(top = 10.dp, bottom = 5.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackdropChoiceRow(options: List<Pair<String, Int>>, selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (label, value) ->
            OrangeChip(
                label = label,
                selected = selected == value,
                onClick = { onSelect(value) },
                minHeight = UiHeight.Chip,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackdropColorSwatches(selected: Int, onSelect: (Int) -> Unit) {
    val colors = OrangeTheme.colors
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BRAND_COLORS.forEach { (label, value) ->
            val checked = selected == value
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .selectable(selected = checked, role = Role.RadioButton, onClick = { onSelect(value) })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                if (checked) {
                    Box(Modifier.size(34.dp).border(2.dp, colors.textPrimary, CircleShape))
                }
                Box(
                    Modifier
                        .size(26.dp)
                        .background(Color(value), CircleShape)
                        .border(1.dp, colors.textPrimary.copy(alpha = .20f), CircleShape),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackdropColorPicker(
    selected: Int,
    defaultColor: Int = IconBackdrop.DEFAULT_CUSTOM_COLOR,
    wallpaperColors: List<Int> = emptyList(),
    compact: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val colors = OrangeTheme.colors
    val hsv = remember(selected) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(selected, it) }
    }
    val defHsv = remember(defaultColor) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(defaultColor, it) }
    }
    var savedHue by remember { mutableFloatStateOf(hsv[0]) }
    var expandHsv by remember(compact) { mutableStateOf(!compact) }
    LaunchedEffect(selected) {
        if (hsv[1] > 0.02f) savedHue = hsv[0]
    }
    val displayHue = if (hsv[1] > 0.02f) hsv[0] else savedHue

    Column(modifier = Modifier.fillMaxWidth()) {
        if (wallpaperColors.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeText(
                    "壁纸取色",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textSecondary,
                )
                wallpaperColors.forEachIndexed { idx, value ->
                    val checked = selected == value
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .selectable(selected = checked, role = Role.RadioButton, onClick = {
                                val nextHsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(value, nextHsv)
                                if (nextHsv[1] > 0.02f) savedHue = nextHsv[0]
                                onSelect(value)
                            })
                            .semantics { contentDescription = "壁纸色 ${idx + 1}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (checked) {
                            Box(Modifier.size(28.dp).border(2.dp, colors.textPrimary, CircleShape))
                        }
                        Box(
                            Modifier
                                .size(22.dp)
                                .background(Color(value), CircleShape)
                                .border(1.dp, colors.textPrimary.copy(alpha = .24f), CircleShape),
                        )
                    }
                }
            }
        }
        BackdropColorSwatches(selected) { swatch ->
            val nextHsv = FloatArray(3)
            android.graphics.Color.colorToHSV(swatch, nextHsv)
            if (nextHsv[1] > 0.02f) savedHue = nextHsv[0]
            onSelect(swatch)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (compact) Modifier.clickable { expandHsv = !expandHsv } else Modifier)
                .padding(top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(18.dp)
                    .background(Color(selected), CircleShape)
                    .border(1.dp, colors.textPrimary.copy(alpha = .24f), CircleShape),
            )
            OrangeText(
                if (compact) "自调色值 ${String.format("#%06X", selected and 0xFFFFFF)}"
                else String.format("#%06X", selected and 0xFFFFFF),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (compact) colors.primary else colors.textSecondary,
                modifier = if (compact) Modifier.weight(1f) else Modifier,
            )
            if (compact) {
                if (expandHsv) ToastChevronUpIcon(size = 14.dp, tint = colors.primary)
                else ToastChevronDownIcon(size = 14.dp, tint = colors.primary)
            }
        }
        if (expandHsv) {
            ToneSliderRow("色相", "${displayHue.roundToInt()}°", displayHue, 0f..360f, defHsv[0]) { h ->
                savedHue = h
                onSelect(android.graphics.Color.HSVToColor(floatArrayOf(h, hsv[1].coerceAtLeast(0.08f), hsv[2].coerceAtLeast(0.10f))))
            }
            ToneSliderRow("饱和度", "${(hsv[1] * 100f).roundToInt()}%", hsv[1] * 100f, 0f..100f, defHsv[1] * 100f) { s ->
                onSelect(android.graphics.Color.HSVToColor(floatArrayOf(displayHue, s / 100f, hsv[2])))
            }
            ToneSliderRow("明度", "${(hsv[2] * 100f).roundToInt()}%", hsv[2] * 100f, 10f..100f, defHsv[2] * 100f) { v ->
                onSelect(android.graphics.Color.HSVToColor(floatArrayOf(displayHue, hsv[1], v / 100f)))
            }
        }
    }
}

@Composable
internal fun BackdropCheckbox(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = modifier.clickable { onChange(!checked) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrangeCheckbox(checked = checked, onCheckedChange = onChange)
        Spacer(Modifier.width(8.dp))
        OrangeText(label, fontSize = 13.sp, color = OrangeTheme.colors.textPrimary)
    }
}

@Composable
internal fun BackdropSlider(
    label: String,
    value: Int,
    defaultValue: Int,
    range: IntRange = 0..100,
    onChange: (Int) -> Unit,
) {
    ToneSliderRow(
        label = label,
        valueText = "$value%",
        value = value.toFloat(),
        range = range.first.toFloat()..range.last.toFloat(),
        defaultValue = defaultValue.toFloat(),
    ) { onChange(it.roundToInt()) }
}

@Composable
internal fun ToneSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    defaultValue: Float,
    onChange: (Float) -> Unit,
) {
    val colors = OrangeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrangeText(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(72.dp),
        )
        OrangeSlider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            bipolarCenter = defaultValue,
            onDoubleTapReset = { onChange(defaultValue) },
            modifier = Modifier.weight(1f),
        )
        OrangeText(
            valueText,
            fontSize = 12.sp,
            color = colors.textSecondary,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(62.dp),
        )
    }
}

/** Shared brightness / warmth / saturation / contrast sliders (plus optional scale). */
@Composable
internal fun ToneColorSliders(
    tone: IconTone,
    includeScale: Boolean = false,
    onChange: (IconTone) -> Unit,
) {
    if (includeScale) {
        val sliderScale = tone.scale.coerceIn(IconTone.MIN_SCALE, IconTone.USER_MAX_SCALE)
        ToneSliderRow(
            "大小",
            "${sliderScale}%",
            sliderScale.toFloat(),
            IconTone.MIN_SCALE.toFloat()..IconTone.USER_MAX_SCALE.toFloat(),
            IconTone.DEFAULT_SCALE.toFloat(),
        ) { onChange(tone.copy(scale = it.roundToInt())) }
    }
    ToneSliderRow(
        "暗部提亮",
        "${if (tone.preShadows > 0) "+" else ""}${tone.preShadows}",
        tone.preShadows.toFloat(),
        -50f..50f,
        0f,
    ) { onChange(tone.copy(preShadows = it.roundToInt())) }
    ToneSliderRow(
        "亮度",
        "${if (tone.brightness > 0) "+" else ""}${tone.brightness}",
        tone.brightness.toFloat(),
        -30f..30f,
        0f,
    ) { onChange(tone.copy(brightness = it.roundToInt())) }
    ToneSliderRow(
        "冷暖",
        if (tone.warmth == 0) "0" else if (tone.warmth < 0) "冷 ${-tone.warmth}" else "暖 ${tone.warmth}",
        tone.warmth.toFloat(),
        -40f..40f,
        0f,
    ) { onChange(tone.copy(warmth = it.roundToInt())) }
    ToneSliderRow(
        "饱和度",
        "${tone.saturation}%",
        tone.saturation.toFloat(),
        0f..160f,
        100f,
    ) { onChange(tone.copy(saturation = it.roundToInt())) }
    ToneSliderRow(
        "对比度",
        "${if (tone.contrast > 0) "+" else ""}${tone.contrast}",
        tone.contrast.toFloat(),
        -30f..30f,
        0f,
    ) { onChange(tone.copy(contrast = it.roundToInt())) }
}

/** Shared foreground opacity / material tint / emboss / glow / shadow controls. */
@Composable
internal fun ForegroundFxSliders(
    tone: IconTone,
    backdrop: IconBackdrop,
    hasPlate: Boolean,
    showOpacity: Boolean,
    tintLabel: String,
    embossLabel: String = "立体浮雕",
    glowLabel: String = "品牌辉光",
    onChange: (IconTone) -> Unit,
) {
    if (showOpacity) {
        BackdropSlider(
            "不透明度",
            tone.fgOpacity,
            IconTone.DEFAULT_FG_OPACITY,
            IconTone.MIN_FG_OPACITY..IconTone.MAX_FG_OPACITY,
        ) { onChange(tone.copy(fgOpacity = it)) }
    }
    val displayedFg = if (!hasPlate && tone.fgStyle == IconTone.FG_AUTO) IconTone.FG_ORIGINAL else tone.fgStyle
    val canMixEffect = displayedFg > IconTone.FG_ORIGINAL ||
        (tone.colorHarmony > IconTone.HARMONY_NONE && tone.colorHarmonyStrength > 0) ||
        tone.fgEmboss > 0
    if (canMixEffect) {
        BackdropSlider("效果强度", tone.effectMix, IconTone.DEFAULT_EFFECT_MIX) {
            onChange(tone.copy(effectMix = it))
        }
    }
    val resolvedTintLabel = when (displayedFg) {
        IconTone.FG_LINE_NEON -> "线条粗细"
        IconTone.FG_DUOTONE_REMAP -> "复古扫描线"
        IconTone.FG_METAL_REMAP -> "金属光泽"
        IconTone.FG_ACCENT_REMAP -> "点睛鲜艳"
        IconTone.FG_STICKER_BORDER -> "边框浓淡"
        IconTone.FG_DOT_MATRIX -> "灯珠亮度"
        IconTone.FG_MINIMAL_IOS18 -> "暗卡明度"
        IconTone.FG_VOXEL_Y2K -> "壳体透度"
        IconTone.FG_SDF_RELIGHT -> "材质光泽"
        IconTone.FG_EXTRUDE_3D -> "侧壁着色"
        IconTone.FG_CEL_GOUACHE -> "色块概括"
        IconTone.FG_RISOGRAPH -> "油墨颗粒"
        IconTone.FG_HALFTONE_DITHER -> "网点↔抖动"
        IconTone.FG_GRADIENT_MAP -> "色带重心"
        IconTone.FG_LIQUID_GLASS -> "通透折射"
        IconTone.FG_NEON_GLASS -> "霓虹浓郁"
        else -> tintLabel
    }
    val resolvedEmbossLabel = when (displayedFg) {
        IconTone.FG_LINE_NEON -> "灯管白芯"
        IconTone.FG_DUOTONE_REMAP -> "像素锐度"
        IconTone.FG_METAL_REMAP -> "拉丝浮雕"
        IconTone.FG_ACCENT_REMAP -> "壳体层次"
        IconTone.FG_STICKER_BORDER -> "镭射光泽"
        IconTone.FG_DOT_MATRIX -> "点阵锐度"
        IconTone.FG_MINIMAL_IOS18 -> "边沿高光"
        IconTone.FG_VOXEL_Y2K -> "棱边提亮"
        IconTone.FG_SDF_RELIGHT -> "立体隆起"
        IconTone.FG_EXTRUDE_3D -> "挤出厚度"
        IconTone.FG_CEL_GOUACHE -> "墨线勾边"
        IconTone.FG_RISOGRAPH -> "错版偏移"
        IconTone.FG_HALFTONE_DITHER -> "颗粒尺寸"
        IconTone.FG_GRADIENT_MAP -> "立体微雕"
        IconTone.FG_LIQUID_GLASS -> "棱边高光"
        IconTone.FG_NEON_GLASS -> "顶棱高光"
        else -> embossLabel
    }
    val resolvedGlowLabel = when (displayedFg) {
        IconTone.FG_LINE_NEON -> "霓虹辉光"
        IconTone.FG_DUOTONE_REMAP -> "荧光余辉"
        IconTone.FG_METAL_REMAP -> "边缘微光"
        IconTone.FG_ACCENT_REMAP -> "按键微光"
        IconTone.FG_STICKER_BORDER -> "贴纸辉光"
        IconTone.FG_DOT_MATRIX -> "灯珠光晕"
        IconTone.FG_MINIMAL_IOS18 -> "图标微光"
        IconTone.FG_VOXEL_Y2K -> "果冻辉光"
        IconTone.FG_SDF_RELIGHT -> "边缘微光"
        IconTone.FG_EXTRUDE_3D -> "轮廓辉光"
        IconTone.FG_CEL_GOUACHE -> "画面柔光"
        IconTone.FG_RISOGRAPH -> "荧光微光"
        IconTone.FG_HALFTONE_DITHER -> "微光"
        IconTone.FG_GRADIENT_MAP -> "高光辉光"
        IconTone.FG_LIQUID_GLASS -> "焦散微光"
        IconTone.FG_NEON_GLASS -> "霓虹光晕"
        else -> glowLabel
    }
    if (displayedFg != IconTone.FG_ORIGINAL || tone.isOutlineStyle()) {
        BackdropSlider(resolvedTintLabel, tone.fgTint, IconTone.DEFAULT_FG_TINT) {
            onChange(tone.copy(fgTint = it))
        }
    }
    BackdropSlider(resolvedEmbossLabel, tone.fgEmboss, 0) {
        onChange(tone.copy(fgEmboss = it))
    }
    BackdropSlider(resolvedGlowLabel, tone.fgGlow, 0) {
        onChange(tone.copy(fgGlow = it))
    }
    val resolvedShadow = tone.resolvedFgShadow(backdrop)
    val defaultShadow = if (hasPlate) IconBackdrop.defaultFgShadow(backdrop.style) else 0
    ToneSliderRow(
        "前景投影",
        "$resolvedShadow%",
        resolvedShadow.toFloat(),
        0f..100f,
        defaultShadow.toFloat(),
    ) { value ->
        val next = value.roundToInt()
        onChange(tone.copy(fgShadow = if (hasPlate && next == defaultShadow) IconTone.FG_SHADOW_AUTO else next))
    }
}

@Composable
internal fun DuotonePaletteStrip(
    selectedStart: Int,
    selectedEnd: Int,
    palettes: List<DuotonePalette> = DUOTONE_PALETTES,
    onSelect: (DuotonePalette) -> Unit,
) {
    val colors = OrangeTheme.colors
    val rowState = rememberLazyListState()
    val pillShape = remember { G2RoundedCornerShape(UiRadius.Card) }
    LazyRow(
        state = rowState,
        modifier = Modifier
            .fillMaxWidth()
            .orangeEdgeFade(
                fadeStart = rowState.canScrollBackward,
                fadeEnd = rowState.canScrollForward,
                fadeWidth = 20.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(palettes, key = { it.name }) { pal ->
            val checked = selectedStart == pal.startColor && selectedEnd == pal.endColor
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(if (checked) colors.primary.copy(alpha = 0.14f) else colors.inputSurface)
                    .then(
                        if (checked) Modifier.border(1.dp, colors.primary.copy(alpha = 0.5f), pillShape)
                        else Modifier,
                    )
                    .clickable { onSelect(pal) }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(pal.startColor), Color(pal.endColor))))
                        .border(1.dp, colors.textPrimary.copy(alpha = 0.2f), CircleShape),
                )
                OrangeText(
                    pal.name,
                    fontSize = 11.sp,
                    fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                    color = if (checked) colors.primary else colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun MonetQuickColorStrip(
    selected: Int,
    wallpaperColors: List<Int>,
    onSelect: (Int) -> Unit,
) {
    val colors = OrangeTheme.colors
    val rowState = rememberLazyListState()
    val palette = remember(wallpaperColors) {
        buildList {
            wallpaperColors.forEachIndexed { idx, c -> add("壁纸色 ${idx + 1}" to c) }
            MONET_QUICK_COLORS.forEach { (label, c) ->
                if (none { it.second == c }) add(label to c)
            }
        }
    }
    LazyRow(
        state = rowState,
        modifier = Modifier
            .fillMaxWidth()
            .orangeEdgeFade(
                fadeStart = rowState.canScrollBackward,
                fadeEnd = rowState.canScrollForward,
                fadeWidth = 20.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(palette, key = { "${it.first}_${it.second}" }) { (label, value) ->
            val checked = selected == value
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .selectable(selected = checked, role = Role.RadioButton, onClick = { onSelect(value) })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                if (checked) {
                    Box(Modifier.size(28.dp).border(2.dp, colors.textPrimary, CircleShape))
                }
                Box(
                    Modifier
                        .size(22.dp)
                        .background(Color(value), CircleShape)
                        .border(1.dp, colors.textPrimary.copy(alpha = 0.24f), CircleShape),
                )
            }
        }
    }
}

/** Shared palette table lookup for foreground crafts supporting dual/remapped colors. */
internal fun palettesForForegroundStyle(fgStyle: Int): List<DuotonePalette> = when (fgStyle) {
    IconTone.FG_METAL_RELIEF -> METAL_RELIEF_PALETTES
    IconTone.FG_DUOTONE_REMAP -> MAC84_PALETTES
    IconTone.FG_METAL_REMAP -> BLACKGOLD_PALETTES
    IconTone.FG_ACCENT_REMAP -> BRAUN_PALETTES
    IconTone.FG_STICKER_BORDER -> STICKER_PALETTES
    IconTone.FG_DOT_MATRIX -> DOTMATRIX_PALETTES
    IconTone.FG_MINIMAL_IOS18 -> MINIMAL_PALETTES
    IconTone.FG_VOXEL_Y2K -> VOXEL_Y2K_PALETTES
    IconTone.FG_RISOGRAPH -> RISO_INK_PALETTES
    IconTone.FG_GRADIENT_MAP -> GRADIENT_MAP_PALETTES
    IconTone.FG_HALFTONE_DITHER -> MAC84_PALETTES
    IconTone.FG_LIQUID_GLASS -> LIQUID_GLASS_PALETTES
    IconTone.FG_NEON_GLASS -> NEON_GLASS_PALETTES
    else -> DUOTONE_PALETTES
}

/** Shared foreground material color-picker controls. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ForegroundMaterialSection(
    state: ToastAppState,
    tone: IconTone,
    title: String = "配色微调",
    onUpdateTone: (IconTone) -> Unit,
) {
    var editFgEnd by remember(tone.fgStyle) { mutableStateOf(false) }
    val hasPickerBlock = tone.fgStyle == IconTone.FG_MONO_CUSTOM ||
        tone.fgStyle == IconTone.FG_OUTLINE_CUSTOM ||
        (tone.fgStyle == IconTone.FG_LINE_NEON && tone.colorHarmony == IconTone.HARMONY_WALLPAPER) ||
        tone.fgStyle == IconTone.FG_DUOTONE ||
        tone.fgStyle == IconTone.FG_METAL_RELIEF ||
        tone.fgStyle == IconTone.FG_DUOTONE_REMAP ||
        tone.fgStyle == IconTone.FG_METAL_REMAP ||
        tone.fgStyle == IconTone.FG_ACCENT_REMAP ||
        tone.fgStyle == IconTone.FG_STICKER_BORDER ||
        tone.fgStyle == IconTone.FG_DOT_MATRIX ||
        tone.fgStyle == IconTone.FG_MINIMAL_IOS18 ||
        tone.fgStyle == IconTone.FG_VOXEL_Y2K ||
        tone.fgStyle == IconTone.FG_EXTRUDE_3D ||
        tone.fgStyle == IconTone.FG_RISOGRAPH ||
        tone.fgStyle == IconTone.FG_HALFTONE_DITHER ||
        tone.fgStyle == IconTone.FG_GRADIENT_MAP ||
        tone.fgStyle == IconTone.FG_LIQUID_GLASS ||
        tone.fgStyle == IconTone.FG_NEON_GLASS
    if (!hasPickerBlock) return
    StudioSectionTitle(title)
    when {
        tone.fgStyle == IconTone.FG_MONO_CUSTOM || tone.fgStyle == IconTone.FG_OUTLINE_CUSTOM || tone.fgStyle == IconTone.FG_EXTRUDE_3D -> {
            BackdropColorPicker(
                selected = tone.fgCustomColor,
                wallpaperColors = state.wallpaperPaletteColors,
                compact = true,
            ) { color ->
                onUpdateTone(tone.copy(fgCustomColor = color))
            }
        }
        tone.fgStyle == IconTone.FG_LINE_NEON && tone.colorHarmony == IconTone.HARMONY_WALLPAPER -> {
            Spacer(Modifier.height(4.dp))
            DuotonePaletteStrip(
                selectedStart = tone.fgCustomColor,
                selectedEnd = tone.fgSecondaryColor,
                palettes = DUOTONE_PALETTES,
                onSelect = { pal ->
                    onUpdateTone(tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor))
                },
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeChip(label = "起色", selected = !editFgEnd, minHeight = UiHeight.ChipCompact, onClick = { editFgEnd = false })
                OrangeChip(label = "终色", selected = editFgEnd, minHeight = UiHeight.ChipCompact, onClick = { editFgEnd = true })
                OrangeChip(
                    label = "单色对齐",
                    selected = tone.fgSecondaryColor == tone.fgCustomColor,
                    minHeight = UiHeight.ChipCompact,
                    onClick = { onUpdateTone(tone.copy(fgSecondaryColor = tone.fgCustomColor)) },
                )
            }
            BackdropColorPicker(
                selected = if (editFgEnd) tone.fgSecondaryColor else tone.fgCustomColor,
                wallpaperColors = state.wallpaperPaletteColors,
                compact = true,
            ) { color ->
                onUpdateTone(if (editFgEnd) tone.copy(fgSecondaryColor = color) else tone.copy(fgCustomColor = color))
            }
        }
        else -> {
            val palettes = palettesForForegroundStyle(tone.fgStyle)
            val (firstLabel, secondLabel) = when (tone.fgStyle) {
                IconTone.FG_DUOTONE_REMAP -> "暗部色" to "亮部色"
                IconTone.FG_METAL_REMAP -> "金属色" to "底壳色"
                IconTone.FG_ACCENT_REMAP -> "点睛色" to "外壳色"
                IconTone.FG_STICKER_BORDER -> "边框起色" to "边框终色"
                IconTone.FG_DOT_MATRIX -> "灯珠色" to "面板色"
                IconTone.FG_MINIMAL_IOS18 -> "图形起色" to "图形终色"
                IconTone.FG_VOXEL_Y2K -> "透壳色" to "暗部色"
                IconTone.FG_RISOGRAPH -> "专色一" to "专色二"
                IconTone.FG_HALFTONE_DITHER -> "亮部墨色" to "暗部墨色"
                IconTone.FG_GRADIENT_MAP -> "高光锚色" to "暗部锚色"
                IconTone.FG_LIQUID_GLASS -> "玻璃主色" to "高光辅色"
                IconTone.FG_NEON_GLASS -> "渐变起点" to "渐变终点"
                else -> "起色" to "终色"
            }
            Spacer(Modifier.height(4.dp))
            DuotonePaletteStrip(
                selectedStart = tone.fgCustomColor,
                selectedEnd = tone.fgSecondaryColor,
                palettes = palettes,
                onSelect = { pal ->
                    val next = if (tone.fgStyle == IconTone.FG_STICKER_BORDER) {
                        tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    } else if (tone.fgStyle == IconTone.FG_DOT_MATRIX || tone.fgStyle == IconTone.FG_MINIMAL_IOS18 || tone.fgStyle == IconTone.FG_VOXEL_Y2K || tone.fgStyle == IconTone.FG_LIQUID_GLASS || tone.fgStyle == IconTone.FG_NEON_GLASS) {
                        tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                    } else {
                        tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor)
                    }
                    onUpdateTone(next)
                },
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (tone.fgStyle == IconTone.FG_DOT_MATRIX) {
                    val mono = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                    val nothingRed = tone.colorHarmony == IconTone.HARMONY_NOTHING_RED
                    OrangeChip(
                        label = "原彩灯珠",
                        selected = !mono && !nothingRed,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)) },
                    )
                    OrangeChip(
                        label = "单色灯珠",
                        selected = mono,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)) },
                    )
                    OrangeChip(
                        label = "Nothing红白",
                        selected = nothingRed,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            onUpdateTone(
                                tone.copy(
                                    fgCustomColor = 0xFFFF3B30.toInt(),
                                    fgSecondaryColor = 0xFF0D1016.toInt(),
                                    colorHarmony = IconTone.HARMONY_NOTHING_RED,
                                    colorHarmonyStrength = 100,
                                ),
                            )
                        },
                    )
                } else if (tone.fgStyle == IconTone.FG_MINIMAL_IOS18) {
                    val custom = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                    OrangeChip(
                        label = "原彩提取",
                        selected = !custom,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)) },
                    )
                    OrangeChip(
                        label = "自选着色",
                        selected = custom,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)) },
                    )
                } else if (tone.fgStyle == IconTone.FG_VOXEL_Y2K) {
                    val recolor = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                    OrangeChip(
                        label = "原彩透块",
                        selected = !recolor,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)) },
                    )
                    OrangeChip(
                        label = "彩壳重染",
                        selected = recolor,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)) },
                    )
                } else if (tone.fgStyle == IconTone.FG_NEON_GLASS) {
                    val m = tone.colorHarmony
                    OrangeChip(
                        label = "原色流光",
                        selected = m != IconTone.HARMONY_NEON_VAPOR && m != IconTone.HARMONY_WALLPAPER && m != IconTone.HARMONY_CYBER_COOL,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)) },
                    )
                    OrangeChip(
                        label = "随机混搭",
                        selected = m == IconTone.HARMONY_NEON_VAPOR,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_NEON_VAPOR, colorHarmonyStrength = 100)) },
                    )
                    OrangeChip(
                        label = "固定渐变",
                        selected = m == IconTone.HARMONY_WALLPAPER,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            val r = NEON_GLASS_PALETTES[0]
                            onUpdateTone(
                                tone.copy(
                                    colorHarmony = IconTone.HARMONY_WALLPAPER,
                                    colorHarmonyStrength = 100,
                                    fgCustomColor = if (m == IconTone.HARMONY_WALLPAPER) tone.fgCustomColor else r.startColor,
                                    fgSecondaryColor = if (m == IconTone.HARMONY_WALLPAPER) tone.fgSecondaryColor else r.endColor,
                                ),
                            )
                        },
                    )
                    OrangeChip(
                        label = "原色发光",
                        selected = m == IconTone.HARMONY_CYBER_COOL,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100)) },
                    )
                    if (m == IconTone.HARMONY_NEON_VAPOR) {
                        OrangeChip(
                            label = "换一组",
                            selected = false,
                            minHeight = UiHeight.ChipCompact,
                            onClick = { onUpdateTone(tone.copy(fgLightAngle = (tone.fgLightAngle + 37) % 360)) },
                        )
                    }
                } else if (tone.fgStyle == IconTone.FG_LIQUID_GLASS) {
                    val cr = ((tone.fgCustomColor ushr 16) and 0xFF) / 255f
                    val cg = ((tone.fgCustomColor ushr 8) and 0xFF) / 255f
                    val cb = (tone.fgCustomColor and 0xFF) / 255f
                    val cLum = 0.299f * cr + 0.587f * cg + 0.114f * cb
                    val cMax = maxOf(cr, cg, cb)
                    val cMin = minOf(cr, cg, cb)
                    val cSat = if (cMax > 0.001f) (cMax - cMin) / cMax else 0f
                    val isCustom = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                    val isClearLight = isCustom && cLum >= 0.78f && cSat <= 0.22f
                    val isClearDark = isCustom && cLum <= 0.24f && cSat <= 0.50f
                    val isTinted = isCustom && !isClearLight && !isClearDark
                    OrangeChip(
                        label = "原彩液态",
                        selected = !isCustom,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { onUpdateTone(tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)) },
                    )
                    OrangeChip(
                        label = "清透浅玻",
                        selected = isClearLight,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            onUpdateTone(
                                tone.copy(
                                    fgCustomColor = 0xFFF2F7FF.toInt(),
                                    fgSecondaryColor = 0xFFC8DCF4.toInt(),
                                    fgTint = 72,
                                    fgEmboss = 82,
                                    colorHarmony = IconTone.HARMONY_WALLPAPER,
                                    colorHarmonyStrength = 100,
                                ),
                            )
                        },
                    )
                    OrangeChip(
                        label = "暗夜清玻",
                        selected = isClearDark,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            onUpdateTone(
                                tone.copy(
                                    fgCustomColor = 0xFF141A24.toInt(),
                                    fgSecondaryColor = 0xFFE8F1FC.toInt(),
                                    fgTint = 68,
                                    fgEmboss = 82,
                                    colorHarmony = IconTone.HARMONY_WALLPAPER,
                                    colorHarmonyStrength = 100,
                                ),
                            )
                        },
                    )
                    OrangeChip(
                        label = "染色玻璃",
                        selected = isTinted,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            val nextStart = if (isTinted) tone.fgCustomColor else 0xFF38BDF8.toInt()
                            val nextEnd = if (isTinted) tone.fgSecondaryColor else 0xFF2563EB.toInt()
                            onUpdateTone(
                                tone.copy(
                                    fgCustomColor = nextStart,
                                    fgSecondaryColor = nextEnd,
                                    colorHarmony = IconTone.HARMONY_WALLPAPER,
                                    colorHarmonyStrength = 100,
                                ),
                            )
                        },
                    )
                }
                val showPairPicker = (tone.fgStyle != IconTone.FG_LIQUID_GLASS && tone.fgStyle != IconTone.FG_NEON_GLASS) ||
                    tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                if (showPairPicker) {
                    OrangeChip(label = firstLabel, selected = !editFgEnd, minHeight = UiHeight.ChipCompact, onClick = { editFgEnd = false })
                    OrangeChip(label = secondLabel, selected = editFgEnd, minHeight = UiHeight.ChipCompact, onClick = { editFgEnd = true })
                }
                if (tone.fgStyle == IconTone.FG_DUOTONE_REMAP) {
                    OrangeChip(
                        label = "反色互换",
                        selected = false,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            onUpdateTone(tone.copy(fgCustomColor = tone.fgSecondaryColor, fgSecondaryColor = tone.fgCustomColor))
                        },
                    )
                } else if (tone.fgStyle == IconTone.FG_STICKER_BORDER) {
                    val holo = tone.colorHarmony == IconTone.HARMONY_CYBER_COOL
                    OrangeChip(
                        label = "幻彩镭射",
                        selected = holo,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            onUpdateTone(
                                tone.copy(
                                    colorHarmony = if (holo) IconTone.HARMONY_NONE else IconTone.HARMONY_CYBER_COOL,
                                    colorHarmonyStrength = if (holo) 0 else 100,
                                ),
                            )
                        },
                    )
                }
            }
            if ((tone.fgStyle != IconTone.FG_LIQUID_GLASS && tone.fgStyle != IconTone.FG_NEON_GLASS) || tone.colorHarmony == IconTone.HARMONY_WALLPAPER) {
                BackdropColorPicker(
                    selected = if (editFgEnd) tone.fgSecondaryColor else tone.fgCustomColor,
                    wallpaperColors = state.wallpaperPaletteColors,
                    compact = true,
                ) { color ->
                    onUpdateTone(if (editFgEnd) tone.copy(fgSecondaryColor = color) else tone.copy(fgCustomColor = color))
                }
            }
        }
    }
}

/** Shared color-harmony selector, optional minimal palette strip, and collapsible pre-tone presets/sliders. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioColorHarmonyAndPreToneSection(
    state: ToastAppState,
    sampleKey: String,
    tone: IconTone,
    showMinimalPalette: Boolean = false,
    showPreToneSection: Boolean = true,
    fallbackUnsupportedToOriginal: Boolean = true,
    onUpdateTone: (IconTone) -> Unit,
) {
    var showPreTone by remember { mutableStateOf(false) }

    if (showMinimalPalette && tone.fgStyle == IconTone.FG_MINIMAL_IOS18) {
        StudioSectionTitle("暗黑图标配色")
        DuotonePaletteStrip(
            selectedStart = tone.fgCustomColor,
            selectedEnd = tone.fgSecondaryColor,
            palettes = MINIMAL_PALETTES,
            onSelect = { pal ->
                onUpdateTone(
                    tone.copy(
                        fgCustomColor = pal.startColor,
                        fgSecondaryColor = pal.endColor,
                        colorHarmony = IconTone.HARMONY_WALLPAPER,
                        colorHarmonyStrength = 100,
                    ),
                )
            },
        )
        Spacer(Modifier.height(6.dp))
    }

    StudioSectionTitle("氛围色系")
    ColorHarmonyVisualGrid(
        loader = state.iconLoader,
        sampleKey = sampleKey,
        tone = tone,
        wallpaperPrimary = state.wallpaperPaletteColors.firstOrNull(),
        onSelectHarmony = { mode ->
            val anchor = when {
                mode == IconTone.HARMONY_WALLPAPER -> state.wallpaperPaletteColors.firstOrNull() ?: tone.fgCustomColor
                mode == IconTone.HARMONY_SPLIT_TONE -> if (tone.colorHarmony == mode) tone.fgCustomColor else 0xFF1F4B5C.toInt()
                mode == IconTone.HARMONY_HUE_SHIFT -> if (tone.colorHarmony == mode) tone.fgCustomColor else colorFromHueShiftDegrees(28)
                else -> tone.fgCustomColor
            }
            val secondary = if (mode == IconTone.HARMONY_SPLIT_TONE && tone.colorHarmony != mode) 0xFFFFC98B.toInt() else tone.fgSecondaryColor
            val supportsHarmony = tone.fgStyle == IconTone.FG_ORIGINAL ||
                tone.fgStyle == IconTone.FG_AUTO ||
                tone.fgStyle == IconTone.FG_TINTED_GLASS ||
                tone.fgStyle == IconTone.FG_DEBOSSED ||
                tone.fgStyle == IconTone.FG_INK_OUTLINE ||
                tone.fgStyle == IconTone.FG_LINE_NEON ||
                tone.fgStyle == IconTone.FG_SDF_RELIGHT ||
                tone.fgStyle == IconTone.FG_EXTRUDE_3D ||
                tone.fgStyle == IconTone.FG_CEL_GOUACHE ||
                tone.fgStyle == IconTone.FG_LIQUID_GLASS ||
                tone.fgStyle == IconTone.FG_NEON_GLASS
            val nextFg = when {
                !fallbackUnsupportedToOriginal -> tone.fgStyle
                mode == IconTone.HARMONY_NONE -> tone.fgStyle
                mode == IconTone.HARMONY_NOTHING_RED && tone.fgStyle == IconTone.FG_DOT_MATRIX -> IconTone.FG_DOT_MATRIX
                supportsHarmony -> tone.fgStyle
                else -> IconTone.FG_ORIGINAL
            }
            onUpdateTone(
                tone.copy(
                    fgStyle = nextFg,
                    colorHarmony = mode,
                    fgCustomColor = anchor,
                    fgSecondaryColor = secondary,
                    colorHarmonyStrength = if (mode == IconTone.HARMONY_NONE) 0
                    else if (tone.colorHarmonyStrength < 20) 76 else tone.colorHarmonyStrength,
                ),
            )
        },
    )
    ColorHarmonyFineControls(
        state = state,
        tone = tone,
        onUpdateTone = onUpdateTone,
    )

    if (showPreToneSection) {
        StudioCollapsibleSectionHeader(
            title = "原图调色",
            summary = "亮度 / 色温 / 饱和 / 对比",
            expanded = showPreTone,
            onToggle = { showPreTone = !showPreTone },
        )
        if (showPreTone) {
            StudioPreTonePresetRow(tone = tone, onUpdateTone = onUpdateTone)
            Spacer(Modifier.height(6.dp))
            ToneColorSliders(tone = tone, includeScale = false, onChange = onUpdateTone)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioPreTonePresetRow(
    tone: IconTone,
    onUpdateTone: (IconTone) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TONE_PRESETS.forEachIndexed { idx, tonePreset ->
            val selected = if (idx == 0) {
                tone.isColorDefault && tone.preShadows == 0
            } else {
                tone.brightness == tonePreset.tone.brightness &&
                    tone.warmth == tonePreset.tone.warmth &&
                    tone.saturation == tonePreset.tone.saturation &&
                    tone.contrast == tonePreset.tone.contrast
            }
            OrangeChip(
                label = tonePreset.name,
                selected = selected,
                minHeight = UiHeight.ChipCompact,
                onClick = {
                    if (idx == 0) {
                        onUpdateTone(tone.copy(brightness = 0, warmth = 0, saturation = 100, contrast = 0, preShadows = 0))
                    } else {
                        onUpdateTone(
                            tone.copy(
                                brightness = tonePreset.tone.brightness,
                                warmth = tonePreset.tone.warmth,
                                saturation = tonePreset.tone.saturation,
                                contrast = tonePreset.tone.contrast,
                            ),
                        )
                    }
                },
            )
        }
    }
}

/** Compact collapsible header row used to tuck advanced sliders and secondary options inside the studio. */
@Composable
internal fun StudioCollapsibleSectionHeader(
    title: String,
    summary: String = "",
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val shape = G2RoundedCornerShape(UiRadius.Card)
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (expanded) colors.primary.copy(alpha = 0.08f) else colors.buttonGrayFill)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OrangeText(
            text = title,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (expanded) colors.primary else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (summary.isNotEmpty() && !expanded) {
            OrangeText(
                text = summary,
                fontSize = 11.sp,
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (expanded) {
            ToastChevronUpIcon(size = 15.dp, tint = colors.primary)
        } else {
            ToastChevronDownIcon(size = 15.dp, tint = colors.textSecondary)
        }
    }
    if (expanded) Spacer(Modifier.height(4.dp))
}
