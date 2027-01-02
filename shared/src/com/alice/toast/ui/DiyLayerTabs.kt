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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText

private val COMPACT_CARD_WIDTH = 68.dp
private val COMPACT_PREVIEW_HEIGHT = 42.dp
private val COMPACT_ICON_SIZE = 32.dp

private val CURATED_OVERLAY_OPTIONS = listOf(
    "无" to IconBackdrop.OVERLAY_NONE,
    "液态玻罩" to IconBackdrop.OVERLAY_LIQUID_GLASS,
    "水滴晶玻" to IconBackdrop.OVERLAY_CRYSTAL_BUBBLE,
    "经典高光弧" to IconBackdrop.OVERLAY_GLOSS_ARC,
    "细玻描边" to IconBackdrop.OVERLAY_GLASS_RIM,
    "露珠穹顶" to IconBackdrop.OVERLAY_WATER_DROPLET,
    "微距雨滴" to IconBackdrop.OVERLAY_RAINDROPS,
    "棱镜色散" to IconBackdrop.OVERLAY_PRISM_CRYSTAL,
    "贝母流光" to IconBackdrop.OVERLAY_OPAL_PEARL,
    "琥珀流金" to IconBackdrop.OVERLAY_AMBER_CAUSTIC,
    "液银流框" to IconBackdrop.OVERLAY_LIQUID_CHROME,
    "暖阳窗棂" to IconBackdrop.OVERLAY_SUN_WINDOW,
    "滴胶金箔" to IconBackdrop.OVERLAY_GOLD_FLAKES,
    "冬日冰霜" to IconBackdrop.OVERLAY_FROST_RIM,
    "幻彩镭射" to IconBackdrop.OVERLAY_HOLO_FOIL,
    "凸面滴胶" to IconBackdrop.OVERLAY_RESIN_DOME,
    "水彩纸纹" to IconBackdrop.OVERLAY_PAPER_GRAIN,
    "复古噪点" to IconBackdrop.OVERLAY_VINTAGE_FILM,
)

private data class VisualColorMood(
    val id: String,
    val label: String,
    val darkStage: Boolean,
    val applyTo: (IconTone) -> IconTone,
    val matches: (IconTone) -> Boolean,
)

private val VISUAL_COLOR_MOODS = listOf(
    VisualColorMood(
        id = "orig",
        label = "原色",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_NONE,
                colorHarmonyStrength = 0,
            )
        },
        matches = {
            it.colorHarmony == IconTone.HARMONY_NONE &&
                it.brightness == 0 && it.warmth == 0 && it.saturation == 100 && it.contrast == 0
        },
    ),
    VisualColorMood(
        id = "bright",
        label = "明亮",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 8,
                warmth = -6,
                saturation = 108,
                contrast = 4,
                colorHarmony = IconTone.HARMONY_NONE,
                colorHarmonyStrength = 0,
            )
        },
        matches = {
            it.colorHarmony == IconTone.HARMONY_NONE &&
                it.brightness == 8 && it.warmth == -6 && it.saturation == 108 && it.contrast == 4
        },
    ),
    VisualColorMood(
        id = "cool",
        label = "冷白",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 4,
                warmth = -18,
                saturation = 98,
                contrast = 2,
                colorHarmony = IconTone.HARMONY_NONE,
                colorHarmonyStrength = 0,
            )
        },
        matches = {
            it.colorHarmony == IconTone.HARMONY_NONE &&
                it.brightness == 4 && it.warmth == -18 && it.saturation == 98 && it.contrast == 2
        },
    ),
    VisualColorMood(
        id = "film",
        label = "暖阳胶片",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 6,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_FILM,
                colorHarmonyStrength = 72,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_FILM },
    ),
    VisualColorMood(
        id = "fuji",
        label = "富士负片",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_FUJI_CC,
                colorHarmonyStrength = 76,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_FUJI_CC },
    ),
    VisualColorMood(
        id = "kodak",
        label = "柯达金卷",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_KODAK_GOLD,
                colorHarmonyStrength = 76,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_KODAK_GOLD },
    ),
    VisualColorMood(
        id = "morandi",
        label = "莫兰迪雾",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_MORANDI,
                colorHarmonyStrength = 76,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_MORANDI },
    ),
    VisualColorMood(
        id = "matcha",
        label = "奶油抹茶",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_MATCHA_MILK,
                colorHarmonyStrength = 78,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_MATCHA_MILK },
    ),
    VisualColorMood(
        id = "autumn",
        label = "暖秋焦糖",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_WARM_AUTUMN,
                colorHarmonyStrength = 72,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_WARM_AUTUMN },
    ),
    VisualColorMood(
        id = "cyber",
        label = "赛博冷青",
        darkStage = true,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                colorHarmony = IconTone.HARMONY_CYBER_COOL,
                colorHarmonyStrength = 70,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_CYBER_COOL },
    ),
    VisualColorMood(
        id = "split_teal",
        label = "影调青橙",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 0,
                warmth = 0,
                saturation = 100,
                contrast = 0,
                fgCustomColor = 0xFF1F4B5C.toInt(),
                fgSecondaryColor = 0xFFFFC98B.toInt(),
                colorHarmony = IconTone.HARMONY_SPLIT_TONE,
                colorHarmonyStrength = 82,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_SPLIT_TONE },
    ),
    VisualColorMood(
        id = "bw",
        label = "黑白",
        darkStage = false,
        applyTo = {
            it.copy(
                brightness = 2,
                warmth = 0,
                saturation = 0,
                contrast = 12,
                colorHarmony = IconTone.HARMONY_NONE,
                colorHarmonyStrength = 0,
            )
        },
        matches = { it.colorHarmony == IconTone.HARMONY_NONE && it.saturation == 0 },
    ),
)

private val SIGNATURE_FG_SOLID_STYLES = setOf("blackgold", "braun", "minimal", "mac84")

private val CUSTOM_COLOR_FG_STYLES = setOf(
    IconTone.FG_MONO_CUSTOM,
    IconTone.FG_DUOTONE,
    IconTone.FG_METAL_RELIEF,
    IconTone.FG_DUOTONE_REMAP,
    IconTone.FG_METAL_REMAP,
    IconTone.FG_ACCENT_REMAP,
    IconTone.FG_STICKER_BORDER,
    IconTone.FG_DOT_MATRIX,
    IconTone.FG_MINIMAL_IOS18,
    IconTone.FG_VOXEL_Y2K,
)

private fun curatedForegroundOptions(styleId: String, hasPlate: Boolean): List<Pair<String, Int>> {
    val norm = styleId.lowercase()
    val raw = when (norm) {
        "line" -> listOf(
            "霓虹彩线" to IconTone.FG_LINE_NEON,
            "原彩" to IconTone.FG_ORIGINAL,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
            "自选纯色" to IconTone.FG_MONO_CUSTOM,
        )
        "sticker" -> listOf(
            "原彩" to IconTone.FG_ORIGINAL,
            "贴纸边框" to IconTone.FG_STICKER_BORDER,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
        )
        "dotmatrix" -> listOf(
            "点阵灯珠" to IconTone.FG_DOT_MATRIX,
            "原彩" to IconTone.FG_ORIGINAL,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
        )
        "blackgold" -> listOf(
            "原彩" to IconTone.FG_ORIGINAL,
            "金属换色" to IconTone.FG_METAL_REMAP,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
        )
        "braun" -> listOf(
            "原彩" to IconTone.FG_ORIGINAL,
            "点睛换色" to IconTone.FG_ACCENT_REMAP,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
        )
        "minimal" -> listOf(
            "原彩" to IconTone.FG_ORIGINAL,
            "iOS18暗黑" to IconTone.FG_MINIMAL_IOS18,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
        )
        "mac84" -> listOf(
            "原彩" to IconTone.FG_ORIGINAL,
            "双色重映" to IconTone.FG_DUOTONE_REMAP,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
        )
        else -> listOf(
            "自动" to IconTone.FG_AUTO,
            "原彩" to IconTone.FG_ORIGINAL,
            "霜白" to IconTone.FG_FROSTED_WHITE,
            "淡彩" to IconTone.FG_TINTED_GLASS,
            "纯白" to IconTone.FG_MONO_WHITE,
            "深炭" to IconTone.FG_MONO_CHARCOAL,
            "自选纯色" to IconTone.FG_MONO_CUSTOM,
            "iOS液态玻璃" to IconTone.FG_LIQUID_GLASS,
            "暗黑霓虹玻" to IconTone.FG_NEON_GLASS,
            "金属浮雕" to IconTone.FG_METAL_RELIEF,
            "双色渐变" to IconTone.FG_DUOTONE,
            "热升华凹印" to IconTone.FG_DEBOSSED,
        )
    }
    return if (hasPlate) raw else raw.filter { it.second != IconTone.FG_AUTO }
}

private fun needsDarkStageForFg(backdrop: IconBackdrop, tone: IconTone): Boolean {
    if (backdrop.hasPlate()) return IconBackdrop.needsDarkPreview(backdrop, tone)
    return when (tone.fgStyle) {
        IconTone.FG_MONO_WHITE,
        IconTone.FG_FROSTED_WHITE,
        IconTone.FG_OUTLINE_WHITE,
        IconTone.FG_LINE_NEON,
        IconTone.FG_DOT_MATRIX,
        IconTone.FG_LIQUID_GLASS,
        IconTone.FG_NEON_GLASS,
        IconTone.FG_MINIMAL_IOS18 -> true
        else -> false
    }
}

@Composable
internal fun DiyBackdropTab(
    backdrop: IconBackdrop,
    tone: IconTone,
    renderer: DiySampleRenderer,
    customPlates: List<BackdropImageStore.CustomPlateInfo>,
    startPad: Dp,
    endPad: Dp,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    onPickCustomPlate: () -> Unit,
    onDeleteCustomPlate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    var plateCatIdx by remember { mutableIntStateOf(0) }
    var showFineTune by remember { mutableStateOf(false) }

    val currentStyleLabel = remember(backdrop.style) {
        PLATE_STYLE_OPTIONS.firstOrNull { it.second == backdrop.style }?.first
    }
    val defPreset = remember(backdrop.style) {
        IconBackdrop.defaultPresetFor(backdrop.style)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(start = startPad, end = endPad, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OrangeText(
                text = "底板类型",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
            )
            if (backdrop.hasPlate() && !currentStyleLabel.isNullOrBlank()) {
                OrangeTag(text = currentStyleLabel, tone = OrangeTagTone.Primary)
            }
            Spacer(Modifier.weight(1f))
            if (backdrop.hasPlate()) {
                OrangeChip(
                    label = "移除底板",
                    minHeight = 25.dp,
                    cornerRadius = 8.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    onClick = {
                        onEmit(
                            IconBackdrop.NONE.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength),
                            tone,
                        )
                    },
                )
            }
        }

        DiyUniformGrid(
            items = PLATE_STYLE_OPTIONS,
            minCellWidth = 72.dp,
            minColumns = 4,
            hGap = 6.dp,
            vGap = 6.dp,
        ) { (label, plateStyle) ->
            val previewBd = remember(plateStyle) {
                if (plateStyle == IconBackdrop.STYLE_NONE) IconBackdrop.NONE
                else IconBackdrop.defaultPresetFor(plateStyle)
            }
            val darkStage = remember(previewBd) {
                IconBackdrop.needsDarkPreview(previewBd, IconTone.DEFAULT)
            }
            DiyRenderedSampleCard(
                label = label,
                selected = backdrop.style == plateStyle,
                darkStage = darkStage,
                renderer = renderer,
                backdrop = previewBd,
                tone = IconTone.DEFAULT,
                onClick = {
                    val nextBd = if (plateStyle == IconBackdrop.STYLE_NONE) {
                        IconBackdrop.NONE.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
                    } else {
                        IconBackdrop.defaultPresetFor(plateStyle)
                            .withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
                    }
                    onEmit(nextBd, tone)
                },
            )
        }

        if (!backdrop.hasPlate()) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                OrangeText(
                    text = "当前无底板，点上方任意底板可预览搭配",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                )
            }
            return@Column
        }

        val variantOpts = remember(backdrop.style) { stylizedVariantOptions(backdrop.style) }
        val hasStyleSpecific = variantOpts.isNotEmpty() || backdrop.isGlass() ||
            backdrop.style == IconBackdrop.STYLE_BRAND || backdrop.isOutline() ||
            backdrop.isImagePlate()

        if (hasStyleSpecific) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (variantOpts.isNotEmpty()) {
                        OrangeText(
                            text = "样式变体",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(variantOpts, key = { it.second }) { (label, v) ->
                                val (previewBd, previewTone) = remember(backdrop, v, tone) {
                                    applyStylizedVariantDefaults(backdrop, v, tone)
                                }
                                DiyRenderedSampleCard(
                                    label = label,
                                    selected = backdrop.plateVariant == v,
                                    darkStage = IconBackdrop.needsDarkPreview(previewBd, previewTone),
                                    renderer = renderer,
                                    backdrop = previewBd,
                                    tone = previewTone,
                                    modifier = Modifier.width(COMPACT_CARD_WIDTH),
                                    previewHeight = COMPACT_PREVIEW_HEIGHT,
                                    iconSize = COMPACT_ICON_SIZE,
                                    onClick = { onEmit(previewBd, previewTone) },
                                )
                            }
                        }
                    }

                    if (backdrop.isGlass()) {
                        OrangeText(
                            text = "玻璃色调",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(GLASS_TINTS, key = { it.second }) { (label, mode) ->
                                val previewBd = remember(backdrop, mode) { backdrop.copy(glassTint = mode) }
                                DiyRenderedSampleCard(
                                    label = label,
                                    selected = backdrop.glassTint == mode,
                                    darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                                    renderer = renderer,
                                    backdrop = previewBd,
                                    tone = tone,
                                    modifier = Modifier.width(COMPACT_CARD_WIDTH),
                                    previewHeight = COMPACT_PREVIEW_HEIGHT,
                                    iconSize = COMPACT_ICON_SIZE,
                                    onClick = { onEmit(previewBd, tone) },
                                )
                            }
                        }
                        if (backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) {
                            DiyColorSwatchRow(
                                selected = backdrop.customColor,
                                onSelect = { c -> onEmit(backdrop.copy(customColor = c), tone) },
                            )
                        }
                    }

                    if (backdrop.style == IconBackdrop.STYLE_BRAND) {
                        OrangeText(
                            text = "底色模式",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(BRAND_MODES, key = { it.second }) { (label, mode) ->
                                val previewBd = remember(backdrop, mode) { backdrop.copy(brandMode = mode) }
                                DiyRenderedSampleCard(
                                    label = label,
                                    selected = backdrop.brandMode == mode,
                                    darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                                    renderer = renderer,
                                    backdrop = previewBd,
                                    tone = tone,
                                    modifier = Modifier.width(COMPACT_CARD_WIDTH),
                                    previewHeight = COMPACT_PREVIEW_HEIGHT,
                                    iconSize = COMPACT_ICON_SIZE,
                                    onClick = { onEmit(previewBd, tone) },
                                )
                            }
                        }
                        if (backdrop.brandMode == IconBackdrop.BRAND_MODE_CUSTOM) {
                            DiyColorSwatchRow(
                                selected = backdrop.customColor,
                                colorsList = BRAND_COLORS.map { it.second },
                                onSelect = { c -> onEmit(backdrop.copy(customColor = c), tone) },
                            )
                        }
                    }

                    if (backdrop.isOutline()) {
                        OrangeText(
                            text = "线框色调",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(OUTLINE_TINTS, key = { it.second }) { (label, mode) ->
                                val previewBd = remember(backdrop, mode) { backdrop.copy(glassTint = mode) }
                                DiyRenderedSampleCard(
                                    label = label,
                                    selected = backdrop.glassTint == mode,
                                    darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                                    renderer = renderer,
                                    backdrop = previewBd,
                                    tone = tone,
                                    modifier = Modifier.width(COMPACT_CARD_WIDTH),
                                    previewHeight = COMPACT_PREVIEW_HEIGHT,
                                    iconSize = COMPACT_ICON_SIZE,
                                    onClick = { onEmit(previewBd, tone) },
                                )
                            }
                        }
                        if (backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) {
                            DiyColorSwatchRow(
                                selected = backdrop.customColor,
                                onSelect = { c -> onEmit(backdrop.copy(customColor = c), tone) },
                            )
                        }
                    }

                    if (backdrop.isImagePlate()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OrangeText(
                                text = "实拍材质（${BackdropImageStore.BUILTIN_COUNT} 款）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                            )
                            OrangeChip(
                                label = "+ 上传照片",
                                minHeight = 25.dp,
                                cornerRadius = 8.dp,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                onClick = onPickCustomPlate,
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(PLATE_CATEGORIES.size) { idx ->
                                OrangeChip(
                                    label = PLATE_CATEGORIES[idx].first,
                                    selected = plateCatIdx == idx,
                                    minHeight = 24.dp,
                                    onClick = { plateCatIdx = idx },
                                )
                            }
                        }

                        if (customPlates.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(customPlates, key = { it.key }) { cp ->
                                    val previewBd = remember(backdrop, cp.key) {
                                        backdrop.withPlateImageKey(cp.key)
                                    }
                                    DiyRenderedSampleCard(
                                        label = cp.label,
                                        selected = backdrop.plateImageKey == cp.key,
                                        darkStage = cp.isDark,
                                        renderer = renderer,
                                        backdrop = previewBd,
                                        tone = tone,
                                        modifier = Modifier.width(COMPACT_CARD_WIDTH),
                                        previewHeight = COMPACT_PREVIEW_HEIGHT,
                                        iconSize = COMPACT_ICON_SIZE,
                                        onDelete = { onDeleteCustomPlate(cp.key) },
                                        onClick = { onEmit(previewBd, tone) },
                                    )
                                }
                            }
                        }

                        val plateIndices = PLATE_CATEGORIES.getOrNull(plateCatIdx)?.second ?: PLATE_CAT_ALL.second
                        DiyUniformGrid(
                            items = plateIndices,
                            minCellWidth = 64.dp,
                            minColumns = 4,
                            hGap = 6.dp,
                            vGap = 6.dp,
                        ) { variantIdx ->
                            val label = IMAGE_PLATE_BUILTIN_OPTIONS.firstOrNull { it.second == variantIdx }?.first
                                ?: BackdropImageStore.builtinLabel(variantIdx)
                            val isSel = backdrop.plateImageKey.isEmpty() && backdrop.plateVariant == variantIdx
                            DiyBuiltinPlateThumb(
                                variant = variantIdx,
                                label = label,
                                selected = isSel,
                                onClick = {
                                    val (nb, nt) = applyImagePlateVariantDefaults(
                                        backdrop.copy(plateImageKey = ""),
                                        variantIdx,
                                        tone,
                                    )
                                    onEmit(
                                        nb.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength),
                                        nt,
                                    )
                                },
                            )
                        }

                        OrangePreferenceDivider()
                        OrangeText(
                            text = "底板染色",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        val activeImageTint = backdrop.glassTint.let {
                            if (it == IconBackdrop.GLASS_TINT_BRAND || it == IconBackdrop.GLASS_TINT_CUSTOM) it
                            else IconBackdrop.GLASS_TINT_CLEAR
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IMAGE_PLATE_TINT_MODES.forEach { (label, tintMode) ->
                                val nextOpacity = if (tintMode == IconBackdrop.GLASS_TINT_CLEAR) 0
                                else backdrop.fillOpacity.coerceAtLeast(78)
                                val previewBd = remember(backdrop, tintMode, nextOpacity) {
                                    backdrop.copy(glassTint = tintMode, fillOpacity = nextOpacity)
                                }
                                DiyRenderedSampleCard(
                                    label = label,
                                    selected = activeImageTint == tintMode,
                                    darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                                    renderer = renderer,
                                    backdrop = previewBd,
                                    tone = tone,
                                    modifier = Modifier.weight(1f),
                                    previewHeight = COMPACT_PREVIEW_HEIGHT,
                                    iconSize = COMPACT_ICON_SIZE,
                                    onClick = { onEmit(previewBd, tone) },
                                )
                            }
                        }
                        if (activeImageTint == IconBackdrop.GLASS_TINT_CUSTOM) {
                            DiyColorSwatchRow(
                                selected = backdrop.customColor,
                                onSelect = { c -> onEmit(backdrop.copy(customColor = c), tone) },
                            )
                        }

                        OrangeText(
                            text = "轮廓裁切",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        val imageClipped = backdrop.clipShape || backdrop.squircle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("原图轮廓" to false, "形状裁切" to true).forEach { (label, cut) ->
                                val nextCorner = if (cut && (backdrop.corner == 0 || backdrop.corner >= 48)) 25
                                else backdrop.corner
                                val previewBd = remember(backdrop, cut, nextCorner) {
                                    if (cut) backdrop.copy(clipShape = true, corner = nextCorner)
                                    else backdrop.copy(clipShape = false, squircle = false)
                                }
                                DiyRenderedSampleCard(
                                    label = label,
                                    selected = imageClipped == cut,
                                    darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                                    renderer = renderer,
                                    backdrop = previewBd,
                                    tone = tone,
                                    modifier = Modifier.weight(1f),
                                    previewHeight = COMPACT_PREVIEW_HEIGHT,
                                    iconSize = COMPACT_ICON_SIZE,
                                    onClick = { onEmit(previewBd, tone) },
                                )
                            }
                        }
                    }
                }
            }
        }

        val imageClipped = backdrop.clipShape || backdrop.squircle
        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OrangeText(
                    text = "形状与大小",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CORNER_PRESETS.forEach { cp ->
                        val previewBd = remember(backdrop, cp.corner, cp.squircle) {
                            if (backdrop.isImagePlate()) {
                                backdrop.copy(corner = cp.corner, squircle = cp.squircle, clipShape = true)
                            } else {
                                backdrop.copy(corner = cp.corner, squircle = cp.squircle)
                            }
                        }
                        DiyRenderedSampleCard(
                            label = cp.label,
                            selected = (!backdrop.isImagePlate() || imageClipped) &&
                                backdrop.corner == cp.corner && backdrop.squircle == cp.squircle,
                            darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                            renderer = renderer,
                            backdrop = previewBd,
                            tone = tone,
                            modifier = Modifier.weight(1f),
                            previewHeight = COMPACT_PREVIEW_HEIGHT,
                            iconSize = COMPACT_ICON_SIZE,
                            onClick = { onEmit(previewBd, tone) },
                        )
                    }
                }
                DiyResettableSlider(
                    label = "底板圆角",
                    valueText = "${backdrop.corner}",
                    value = backdrop.corner,
                    defaultValue = defPreset.corner,
                    range = 0..50,
                    onChange = {
                        val nextBd = if (backdrop.isImagePlate()) {
                            backdrop.copy(corner = it, clipShape = true)
                        } else {
                            backdrop.copy(corner = it)
                        }
                        onEmit(nextBd, tone)
                    },
                )

                DiyResettableSlider(
                    label = "图标占比",
                    valueText = "${backdrop.iconScale}%",
                    value = backdrop.iconScale,
                    defaultValue = defPreset.iconScale,
                    range = 48..92,
                    onChange = { onEmit(backdrop.copy(iconScale = it), tone) },
                )
            }
        }

        DiyCollapsibleCard(
            title = "质感与光影精调",
            summary = if (backdrop.isImagePlate()) "染色 / 光泽 / 落影 / 内缩" else "纹理 / 边框 / 阴影 / 明暗",
            expanded = showFineTune,
            onToggle = { showFineTune = !showFineTune },
        ) {
            if (backdrop.isImagePlate()) {
                val tinted = backdrop.glassTint == IconBackdrop.GLASS_TINT_BRAND ||
                    backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM
                if (tinted) {
                    DiyResettableSlider(
                        label = "染色浓度",
                        valueText = "${backdrop.fillOpacity}%",
                        value = backdrop.fillOpacity,
                        defaultValue = 78,
                        range = 0..100,
                        onChange = { onEmit(backdrop.copy(fillOpacity = it), tone) },
                    )
                }
                DiyResettableSlider(
                    label = "封层光泽",
                    valueText = "${backdrop.specularSweep}",
                    value = backdrop.specularSweep,
                    defaultValue = defPreset.specularSweep,
                    range = 0..100,
                    onChange = { onEmit(backdrop.copy(specularSweep = it), tone) },
                )
                DiyResettableSlider(
                    label = "底部落影",
                    valueText = "${backdrop.shadow}",
                    value = backdrop.shadow,
                    defaultValue = defPreset.shadow,
                    range = 0..100,
                    onChange = { onEmit(backdrop.copy(shadow = it), tone) },
                )
                DiyResettableSlider(
                    label = "四周内缩",
                    valueText = "${backdrop.outerInset}",
                    value = backdrop.outerInset,
                    defaultValue = defPreset.outerInset,
                    range = 0..14,
                    onChange = { onEmit(backdrop.copy(outerInset = it), tone) },
                )
            } else {
                OrangeText(
                    text = "底板纹理",
                    fontSize = 11.5.sp,
                    color = colors.textSecondary,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(PLATE_TEXTURES, key = { it.second }) { (label, tex) ->
                        val s = if (tex == IconBackdrop.TEXTURE_NONE) 0
                        else if (backdrop.plateTextureStrength == 0) 45
                        else backdrop.plateTextureStrength
                        val previewBd = remember(backdrop, tex, s) {
                            backdrop.copy(plateTexture = tex, plateTextureStrength = s)
                        }
                        DiyRenderedSampleCard(
                            label = label,
                            selected = backdrop.plateTexture == tex,
                            darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                            renderer = renderer,
                            backdrop = previewBd,
                            tone = tone,
                            modifier = Modifier.width(COMPACT_CARD_WIDTH),
                            previewHeight = COMPACT_PREVIEW_HEIGHT,
                            iconSize = COMPACT_ICON_SIZE,
                            onClick = { onEmit(previewBd, tone) },
                        )
                    }
                }
                if (backdrop.plateTexture != IconBackdrop.TEXTURE_NONE) {
                    DiyResettableSlider(
                        label = "纹理强度",
                        valueText = "${backdrop.plateTextureStrength}",
                        value = backdrop.plateTextureStrength,
                        defaultValue = 45,
                        range = 0..100,
                        onChange = { onEmit(backdrop.copy(plateTextureStrength = it), tone) },
                    )
                }
                DiyResettableSlider(
                    label = "边框亮度",
                    valueText = "${backdrop.rim}",
                    value = backdrop.rim,
                    defaultValue = defPreset.rim,
                    range = 0..100,
                    onChange = { onEmit(backdrop.copy(rim = it), tone) },
                )
                DiyResettableSlider(
                    label = "底板阴影",
                    valueText = "${backdrop.shadow}",
                    value = backdrop.shadow,
                    defaultValue = defPreset.shadow,
                    range = 0..100,
                    onChange = { onEmit(backdrop.copy(shadow = it), tone) },
                )
                DiyResettableSlider(
                    label = "底板明暗",
                    valueText = "${backdrop.plateLightness}",
                    value = backdrop.plateLightness,
                    defaultValue = defPreset.plateLightness,
                    range = 0..100,
                    onChange = { onEmit(backdrop.copy(plateLightness = it), tone) },
                )
                DiyResettableSlider(
                    label = "四周内缩",
                    valueText = "${backdrop.outerInset}",
                    value = backdrop.outerInset,
                    defaultValue = defPreset.outerInset,
                    range = 0..14,
                    onChange = { onEmit(backdrop.copy(outerInset = it), tone) },
                )
            }
        }
    }
}

@Composable
internal fun DiyFineTuneTab(
    styleId: String,
    hasBackdrop: Boolean,
    backdrop: IconBackdrop,
    tone: IconTone,
    renderer: DiySampleRenderer,
    startPad: Dp,
    endPad: Dp,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    extraColorBottomContent: (@Composable ColumnScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val norm = styleId.lowercase()
    val showForegroundCard = hasBackdrop || norm in SIGNATURE_FG_SOLID_STYLES
    val fgOptions = remember(norm, backdrop.hasPlate()) {
        curatedForegroundOptions(norm, backdrop.hasPlate())
    }
    val activePalettes = remember(tone.fgStyle) { palettesForFg(tone.fgStyle) }
    val isOriginalFg = tone.fgStyle == IconTone.FG_ORIGINAL || tone.fgStyle == IconTone.FG_AUTO
    val contrastWarn = remember(hasBackdrop, backdrop, tone) {
        if (hasBackdrop) detectGlassContrastWarning(backdrop, tone) else null
    }
    val colorModified = tone.scale != 100 ||
        tone.brightness != 0 ||
        tone.saturation != 100 ||
        tone.warmth != 0 ||
        tone.contrast != 0

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(start = startPad, end = endPad, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (contrastWarn != null) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(
                        text = contrastWarn.message,
                        fontSize = 12.sp,
                        color = colors.primary,
                        modifier = Modifier.weight(1f),
                    )
                    OrangeChip(
                        label = contrastWarn.actionLabel,
                        selected = true,
                        minHeight = 26.dp,
                        onClick = { onEmit(backdrop, contrastWarn.fixTone(tone)) },
                    )
                }
            }
        }

        if (!hasBackdrop) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText(
                            text = "图标圆角",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        if (backdrop.hasCornerClip()) {
                            OrangeText(
                                text = "还原",
                                fontSize = 11.5.sp,
                                color = colors.primary,
                                modifier = Modifier
                                    .clip(G2RoundedCornerShape(6.dp))
                                    .clickable {
                                        onEmit(
                                            backdrop.withCornerClip(IconBackdrop.DEFAULT_CORNER, false, enabled = false),
                                            tone,
                                        )
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CORNER_PRESETS.forEach { cp ->
                            val previewBd = remember(backdrop, cp.corner, cp.squircle) {
                                backdrop.withCornerClip(cp.corner, cp.squircle, enabled = true)
                            }
                            DiyRenderedSampleCard(
                                label = cp.label,
                                selected = backdrop.hasCornerClip() &&
                                    backdrop.corner == cp.corner &&
                                    backdrop.squircle == cp.squircle,
                                darkStage = IconBackdrop.needsDarkPreview(previewBd, tone),
                                renderer = renderer,
                                backdrop = previewBd,
                                tone = tone,
                                modifier = Modifier.weight(1f),
                                previewHeight = COMPACT_PREVIEW_HEIGHT,
                                iconSize = COMPACT_ICON_SIZE,
                                onClick = { onEmit(previewBd, tone) },
                            )
                        }
                    }
                    DiyResettableSlider(
                        label = "圆角大小",
                        valueText = if (backdrop.hasCornerClip()) "${backdrop.corner}" else "原样",
                        value = backdrop.corner,
                        defaultValue = IconBackdrop.DEFAULT_CORNER,
                        range = 0..50,
                        onChange = {
                            onEmit(backdrop.withCornerClip(it, backdrop.squircle, enabled = true), tone)
                        },
                    )
                }
            }
        }

        if (showForegroundCard) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText(
                            text = "前景风格",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        if (!isOriginalFg) {
                            OrangeText(
                                text = "还原原彩",
                                fontSize = 11.5.sp,
                                color = colors.primary,
                                modifier = Modifier
                                    .clip(G2RoundedCornerShape(6.dp))
                                    .clickable {
                                        onEmit(
                                            backdrop,
                                            tone.copy(
                                                fgStyle = if (backdrop.hasPlate()) IconTone.FG_AUTO else IconTone.FG_ORIGINAL,
                                                fgEmboss = 0,
                                                fgGlow = 0,
                                            ),
                                        )
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(fgOptions, key = { it.second }) { (label, fgStyle) ->
                            val previewTone = remember(tone, fgStyle) {
                                tone.copy(
                                    fgStyle = fgStyle,
                                    fgEmboss = if (fgStyle == IconTone.FG_ORIGINAL || fgStyle == IconTone.FG_AUTO) 0
                                    else maxOf(tone.fgEmboss, 32),
                                )
                            }
                            DiyRenderedSampleCard(
                                label = label,
                                selected = tone.fgStyle == fgStyle,
                                darkStage = needsDarkStageForFg(backdrop, previewTone),
                                renderer = renderer,
                                backdrop = backdrop,
                                tone = previewTone,
                                modifier = Modifier.width(COMPACT_CARD_WIDTH),
                                previewHeight = COMPACT_PREVIEW_HEIGHT,
                                iconSize = COMPACT_ICON_SIZE,
                                onClick = { onEmit(backdrop, tone.copy(fgStyle = fgStyle)) },
                            )
                        }
                    }

                    if (activePalettes.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(activePalettes, key = { it.name }) { pal ->
                                val isSel = tone.fgCustomColor == pal.startColor &&
                                    tone.fgSecondaryColor == pal.endColor
                                val shape = G2RoundedCornerShape(9.dp)
                                Row(
                                    modifier = Modifier
                                        .clip(shape)
                                        .background(if (isSel) colors.primary.copy(alpha = 0.12f) else colors.pageBackground)
                                        .border(
                                            if (isSel) 1.dp else 0.5.dp,
                                            if (isSel) colors.primary else colors.divider,
                                            shape,
                                        )
                                        .clickable {
                                            val nextHarmony = if (
                                                tone.fgStyle == IconTone.FG_LIQUID_GLASS ||
                                                tone.fgStyle == IconTone.FG_NEON_GLASS ||
                                                tone.fgStyle == IconTone.FG_MINIMAL_IOS18 ||
                                                tone.fgStyle == IconTone.FG_VOXEL_Y2K
                                            ) IconTone.HARMONY_WALLPAPER else tone.colorHarmony
                                            val nextHarmonyStr = if (nextHarmony == IconTone.HARMONY_WALLPAPER) 100
                                            else tone.colorHarmonyStrength
                                            onEmit(
                                                backdrop,
                                                tone.copy(
                                                    fgCustomColor = pal.startColor,
                                                    fgSecondaryColor = pal.endColor,
                                                    colorHarmony = nextHarmony,
                                                    colorHarmonyStrength = nextHarmonyStr,
                                                ),
                                            )
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(pal.startColor)))
                                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(pal.endColor)))
                                    OrangeText(
                                        text = pal.name,
                                        fontSize = 10.5.sp,
                                        color = if (isSel) colors.primary else colors.textPrimary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    if (tone.fgStyle in CUSTOM_COLOR_FG_STYLES) {
                        DiyColorSwatchRow(
                            selected = tone.fgCustomColor,
                            onSelect = { c -> onEmit(backdrop, tone.copy(fgCustomColor = c)) },
                        )
                    }

                    if (!isOriginalFg) {
                        DiyResettableSlider(
                            label = "立体浮雕",
                            valueText = "${tone.fgEmboss}",
                            value = tone.fgEmboss,
                            defaultValue = 0,
                            range = 0..100,
                            onChange = { onEmit(backdrop, tone.copy(fgEmboss = it)) },
                        )
                        DiyResettableSlider(
                            label = "前景辉光",
                            valueText = "${tone.fgGlow}",
                            value = tone.fgGlow,
                            defaultValue = 0,
                            range = 0..100,
                            onChange = { onEmit(backdrop, tone.copy(fgGlow = it)) },
                        )
                    }
                }
            }
        }

        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OrangeText(
                        text = "表面光泽",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    if (backdrop.hasOverlay()) {
                        OrangeText(
                            text = "移除",
                            fontSize = 11.5.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(6.dp))
                                .clickable { onEmit(backdrop.withOverlay(IconBackdrop.OVERLAY_NONE, 0), tone) }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CURATED_OVERLAY_OPTIONS, key = { it.second }) { (label, overlayId) ->
                        val previewStrength = if (overlayId == IconBackdrop.OVERLAY_NONE) 0
                        else IconBackdrop.DEFAULT_OVERLAY_STRENGTH
                        val clickStrength = if (overlayId == IconBackdrop.OVERLAY_NONE) 0
                        else if (backdrop.plateOverlayStrength == 0) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
                        else backdrop.plateOverlayStrength
                        val previewBd = remember(backdrop, overlayId, previewStrength) {
                            backdrop.withOverlay(overlayId, previewStrength)
                        }
                        val darkStage = overlayId != IconBackdrop.OVERLAY_NONE &&
                            overlayId != IconBackdrop.OVERLAY_CRYSTAL_BUBBLE &&
                            overlayId != IconBackdrop.OVERLAY_OPAL_PEARL &&
                            overlayId != IconBackdrop.OVERLAY_PAPER_GRAIN &&
                            overlayId != IconBackdrop.OVERLAY_SUN_WINDOW
                        DiyRenderedSampleCard(
                            label = label,
                            selected = backdrop.plateOverlay == overlayId,
                            darkStage = darkStage || (backdrop.hasPlate() && IconBackdrop.needsDarkPreview(previewBd, tone)),
                            renderer = renderer,
                            backdrop = previewBd,
                            tone = tone,
                            modifier = Modifier.width(COMPACT_CARD_WIDTH),
                            previewHeight = COMPACT_PREVIEW_HEIGHT,
                            iconSize = COMPACT_ICON_SIZE,
                            onClick = { onEmit(backdrop.withOverlay(overlayId, clickStrength), tone) },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = backdrop.hasOverlay(),
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    DiyResettableSlider(
                        label = "叠层强度",
                        valueText = "${backdrop.plateOverlayStrength}%",
                        value = backdrop.plateOverlayStrength,
                        defaultValue = IconBackdrop.DEFAULT_OVERLAY_STRENGTH,
                        range = 0..100,
                        onChange = { onEmit(backdrop.withOverlay(backdrop.plateOverlay, it), tone) },
                    )
                }
            }
        }

        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OrangeText(
                    text = "整体色感",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(VISUAL_COLOR_MOODS, key = { it.id }) { mood ->
                        val previewTone = remember(tone, mood.id) { mood.applyTo(tone) }
                        val darkStage = mood.darkStage ||
                            (backdrop.hasPlate() && IconBackdrop.needsDarkPreview(backdrop, previewTone))
                        DiyRenderedSampleCard(
                            label = mood.label,
                            selected = mood.matches(tone),
                            darkStage = darkStage,
                            renderer = renderer,
                            backdrop = backdrop,
                            tone = previewTone,
                            modifier = Modifier.width(COMPACT_CARD_WIDTH),
                            previewHeight = COMPACT_PREVIEW_HEIGHT,
                            iconSize = COMPACT_ICON_SIZE,
                            onClick = { onEmit(backdrop, mood.applyTo(tone)) },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = tone.colorHarmony != IconTone.HARMONY_NONE,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    DiyResettableSlider(
                        label = "滤镜强度",
                        valueText = "${tone.colorHarmonyStrength}%",
                        value = tone.colorHarmonyStrength,
                        defaultValue = 75,
                        range = 0..100,
                        onChange = { onEmit(backdrop, tone.copy(colorHarmonyStrength = it)) },
                    )
                }
            }
        }

        OrangeCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OrangeText(
                        text = "大小与精细调节",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    if (colorModified) {
                        OrangeText(
                            text = "恢复默认",
                            fontSize = 11.5.sp,
                            color = colors.primary,
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(6.dp))
                                .clickable {
                                    onEmit(
                                        backdrop,
                                        tone.copy(
                                            scale = 100,
                                            brightness = 0,
                                            saturation = 100,
                                            warmth = 0,
                                            contrast = 0,
                                        ),
                                    )
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }

                DiyResettableSlider(
                    label = "图标大小",
                    valueText = "${tone.scale}%",
                    value = tone.scale,
                    defaultValue = 100,
                    range = 75..115,
                    onChange = { onEmit(backdrop, tone.copy(scale = it)) },
                )
                DiyResettableSlider(
                    label = "亮度",
                    valueText = if (tone.brightness > 0) "+${tone.brightness}" else "${tone.brightness}",
                    value = tone.brightness,
                    defaultValue = 0,
                    range = -30..30,
                    onChange = { onEmit(backdrop, tone.copy(brightness = it)) },
                )
                DiyResettableSlider(
                    label = "饱和度",
                    valueText = "${tone.saturation}%",
                    value = tone.saturation,
                    defaultValue = 100,
                    range = 0..150,
                    onChange = { onEmit(backdrop, tone.copy(saturation = it)) },
                )
                DiyResettableSlider(
                    label = "冷暖",
                    valueText = if (tone.warmth > 0) "+${tone.warmth}" else "${tone.warmth}",
                    value = tone.warmth,
                    defaultValue = 0,
                    range = -25..25,
                    onChange = { onEmit(backdrop, tone.copy(warmth = it)) },
                )
                DiyResettableSlider(
                    label = "对比度",
                    valueText = if (tone.contrast > 0) "+${tone.contrast}" else "${tone.contrast}",
                    value = tone.contrast,
                    defaultValue = 0,
                    range = -25..25,
                    onChange = { onEmit(backdrop, tone.copy(contrast = it)) },
                )
            }
        }

        if (extraColorBottomContent != null) {
            extraColorBottomContent.invoke(this)
        }
    }
}
