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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeSwitch
import com.orange.ui.OrangeText

private val COLOR_SCALE_QUICK_PRESETS = listOf(75, 85, 95, 100, 110)

@OptIn(ExperimentalLayoutApi::class)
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
    locked: Boolean = false,
    onToggleLock: (() -> Unit)? = null,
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
            .padding(start = startPad, end = endPad, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DiyLayerHeader(
            title = "底板类型",
            statusTag = currentStyleLabel.takeIf { backdrop.hasPlate() },
            clearLabel = if (backdrop.hasPlate()) "移除底板" else null,
            onClear = {
                onEmit(IconBackdrop.NONE.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength), tone)
            },
            locked = locked,
            onToggleLock = onToggleLock,
        )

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
                    text = "当前为透明无底模式，点击上方任意底板可添加并精调",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                )
            }
            return@Column
        }

        val variantOpts = remember(backdrop.style) { stylizedVariantOptions(backdrop.style) }
        val hasStyleSpecific = variantOpts.isNotEmpty() || backdrop.isGlass() ||
            backdrop.style == IconBackdrop.STYLE_BRAND || backdrop.isImagePlate()
        if (hasStyleSpecific) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (variantOpts.isNotEmpty()) {
                        OrangeText(
                            text = "样式变体",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            variantOpts.forEach { (label, v) ->
                                OrangeChip(
                                    label = label,
                                    selected = backdrop.plateVariant == v,
                                    minHeight = 25.dp,
                                    onClick = {
                                        val (nb, nt) = applyStylizedVariantDefaults(backdrop, v, tone)
                                        onEmit(nb, nt)
                                    },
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
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            GLASS_TINTS.forEach { (label, mode) ->
                                OrangeChip(
                                    label = label,
                                    selected = backdrop.glassTint == mode,
                                    minHeight = 25.dp,
                                    onClick = { onEmit(backdrop.copy(glassTint = mode), tone) },
                                )
                            }
                        }
                    }

                    if (backdrop.style == IconBackdrop.STYLE_BRAND) {
                        OrangeText(
                            text = "底色模式",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            BRAND_MODES.forEach { (label, mode) ->
                                OrangeChip(
                                    label = label,
                                    selected = backdrop.brandMode == mode,
                                    minHeight = 25.dp,
                                    onClick = { onEmit(backdrop.copy(brandMode = mode), tone) },
                                )
                            }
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
                                label = "+ 上传",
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
                                    val isSel = backdrop.plateImageKey == cp.key
                                    val shape = G2RoundedCornerShape(10.dp)
                                    Row(
                                        modifier = Modifier
                                            .clip(shape)
                                            .background(if (isSel) colors.primary.copy(alpha = 0.12f) else colors.pageBackground)
                                            .border(
                                                if (isSel) 1.dp else 0.5.dp,
                                                if (isSel) colors.primary else colors.divider,
                                                shape,
                                            )
                                            .clickable { onEmit(backdrop.copy(plateImageKey = cp.key), tone) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        OrangeText(cp.label, fontSize = 10.5.sp, maxLines = 1)
                                        OrangeText(
                                            text = "×",
                                            fontSize = 12.sp,
                                            color = colors.textTertiary,
                                            modifier = Modifier.clickable { onDeleteCustomPlate(cp.key) },
                                        )
                                    }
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
                                    onEmit(nb, nt)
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
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            IMAGE_PLATE_TINT_MODES.forEach { (label, tintMode) ->
                                OrangeChip(
                                    label = label,
                                    selected = activeImageTint == tintMode,
                                    minHeight = 25.dp,
                                    onClick = {
                                        val nextOpacity = if (tintMode == IconBackdrop.GLASS_TINT_CLEAR) 0
                                        else backdrop.fillOpacity.coerceAtLeast(78)
                                        onEmit(backdrop.copy(glassTint = tintMode, fillOpacity = nextOpacity), tone)
                                    },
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
                        OrangeSegmentedTabRow(
                            tabs = listOf("原图轮廓", "形状裁切"),
                            selectedIndex = if (backdrop.squircle) 1 else 0,
                            onTabSelected = { idx ->
                                val nextSquircle = idx == 1
                                val nextCorner = if (nextSquircle && (backdrop.corner == 0 || backdrop.corner >= 48)) {
                                    25
                                } else {
                                    backdrop.corner
                                }
                                onEmit(backdrop.copy(squircle = nextSquircle, corner = nextCorner), tone)
                            },
                            accentSelected = false,
                            height = 29.dp,
                            cornerRadius = 8.dp,
                        )
                    }
                }
            }
        }

        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!backdrop.isImagePlate() || backdrop.squircle) {
                    OrangeText(
                        text = "形状预设",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(CORNER_PRESETS, key = { it.label }) { cp ->
                            OrangeChip(
                                label = cp.label,
                                selected = backdrop.corner == cp.corner && backdrop.squircle == cp.squircle,
                                minHeight = 25.dp,
                                onClick = {
                                    onEmit(backdrop.copy(corner = cp.corner, squircle = cp.squircle), tone)
                                },
                            )
                        }
                    }
                    DiyResettableSlider(
                        label = "底板圆角",
                        valueText = "${backdrop.corner}",
                        value = backdrop.corner,
                        defaultValue = defPreset.corner,
                        range = 0..50,
                        onChange = { onEmit(backdrop.copy(corner = it), tone) },
                    )
                }

                if (!backdrop.isImagePlate()) {
                    OrangeText(
                        text = "底板配色",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    DiyColorSwatchRow(
                        selected = backdrop.customColor,
                        onSelect = { c ->
                            val nb = when {
                                backdrop.isGlass() -> backdrop.copy(
                                    glassTint = IconBackdrop.GLASS_TINT_CUSTOM,
                                    customColor = c,
                                )
                                backdrop.style == IconBackdrop.STYLE_BRAND -> backdrop.copy(
                                    brandMode = IconBackdrop.BRAND_MODE_CUSTOM,
                                    customColor = c,
                                )
                                else -> backdrop.copy(customColor = c)
                            }
                            onEmit(nb, tone)
                        },
                    )
                }

                DiyResettableSlider(
                    label = "前景缩放",
                    valueText = "${backdrop.iconScale}%",
                    value = backdrop.iconScale,
                    defaultValue = defPreset.iconScale,
                    range = 42..86,
                    onChange = { onEmit(backdrop.copy(iconScale = it), tone) },
                )
            }
        }

        DiyCollapsibleCard(
            title = "质感与光影精调",
            summary = if (backdrop.isImagePlate()) "染色 / 光泽 / 落影 / 内缩" else "纹理 / 内缩 / 边框 / 明暗",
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
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(PLATE_TEXTURES, key = { it.second }) { (label, tex) ->
                        OrangeChip(
                            label = label,
                            selected = backdrop.plateTexture == tex,
                            minHeight = 24.dp,
                            onClick = {
                                val s = if (tex == IconBackdrop.TEXTURE_NONE) 0
                                else if (backdrop.plateTextureStrength == 0) 45
                                else backdrop.plateTextureStrength
                                onEmit(backdrop.copy(plateTexture = tex, plateTextureStrength = s), tone)
                            },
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
                    label = "四周内缩",
                    valueText = "${backdrop.outerInset}",
                    value = backdrop.outerInset,
                    defaultValue = defPreset.outerInset,
                    range = 0..14,
                    onChange = { onEmit(backdrop.copy(outerInset = it), tone) },
                )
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
                    label = "明暗渐变",
                    valueText = "${backdrop.plateGradient}",
                    value = backdrop.plateGradient,
                    defaultValue = defPreset.plateGradient,
                    range = 0..100,
                    onChange = { onEmit(backdrop.copy(plateGradient = it), tone) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiyForegroundTab(
    styleId: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    renderer: DiySampleRenderer,
    startPad: Dp,
    endPad: Dp,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    onToggleLock: (() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors
    var showLightFine by remember { mutableStateOf(false) }

    val fgMaterials = remember(styleId, backdrop.hasPlate()) {
        foregroundMaterialsForPack(backdrop.hasPlate())
    }
    val activePalettes = remember(tone.fgStyle) { palettesForFg(tone.fgStyle) }
    val isOriginalFg = tone.fgStyle == IconTone.FG_ORIGINAL || tone.fgStyle == IconTone.FG_AUTO
    val activeFgName = remember(fgMaterials, tone.fgStyle) {
        fgMaterials.firstOrNull { it.second == tone.fgStyle }?.first
    }
    val customized = !isOriginalFg ||
        tone.fgEmboss != 0 ||
        tone.fgGlow != 0 ||
        tone.fgOpacity != IconTone.DEFAULT_FG_OPACITY ||
        tone.fgShadow != IconTone.FG_SHADOW_AUTO ||
        tone.effectMix != IconTone.DEFAULT_EFFECT_MIX

    val tintLabel = when (tone.fgStyle) {
        IconTone.FG_LIQUID_GLASS -> "通透折射"
        IconTone.FG_NEON_GLASS -> "霓虹浓郁"
        else -> "材质着色"
    }
    val embossLabel = when (tone.fgStyle) {
        IconTone.FG_LIQUID_GLASS -> "棱边高光"
        IconTone.FG_NEON_GLASS -> "顶棱高光"
        else -> "立体浮雕"
    }
    val glowLabel = when (tone.fgStyle) {
        IconTone.FG_LIQUID_GLASS -> "焦散微光"
        IconTone.FG_NEON_GLASS -> "霓虹光晕"
        else -> "霓虹辉光"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(start = startPad, end = endPad, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DiyLayerHeader(
            title = "前景材质",
            statusTag = activeFgName.takeIf { !isOriginalFg },
            clearLabel = if (customized) "还原本体" else null,
            onClear = {
                val def = IconTone.DEFAULT
                onEmit(
                    backdrop,
                    tone.copy(
                        fgStyle = def.fgStyle,
                        fgCustomColor = def.fgCustomColor,
                        fgSecondaryColor = def.fgSecondaryColor,
                        fgTint = def.fgTint,
                        fgEmboss = def.fgEmboss,
                        fgGlow = def.fgGlow,
                        fgShadow = def.fgShadow,
                        fgOpacity = def.fgOpacity,
                        effectMix = def.effectMix,
                    ),
                )
            },
            locked = locked,
            onToggleLock = onToggleLock,
        )

        DiyUniformGrid(
            items = fgMaterials,
            minCellWidth = 72.dp,
            minColumns = 4,
            hGap = 6.dp,
            vGap = 6.dp,
        ) { (label, fgStyle) ->
            val previewTone = remember(fgStyle) {
                IconTone.DEFAULT.copy(
                    fgStyle = fgStyle,
                    fgEmboss = if (fgStyle == IconTone.FG_ORIGINAL) 0 else 36,
                )
            }
            val darkStage = fgStyle == IconTone.FG_MONO_WHITE ||
                fgStyle == IconTone.FG_OUTLINE_WHITE ||
                fgStyle == IconTone.FG_LINE_NEON ||
                fgStyle == IconTone.FG_DOT_MATRIX ||
                fgStyle == IconTone.FG_LIQUID_GLASS ||
                fgStyle == IconTone.FG_NEON_GLASS
            DiyRenderedSampleCard(
                label = label,
                selected = tone.fgStyle == fgStyle,
                darkStage = darkStage,
                renderer = renderer,
                backdrop = backdrop,
                tone = previewTone,
                onClick = { onEmit(backdrop, tone.copy(fgStyle = fgStyle)) },
            )
        }

        if (tone.fgStyle == IconTone.FG_NEON_GLASS) {
            val modeIdx = when (tone.colorHarmony) {
                IconTone.HARMONY_NEON_VAPOR -> 1
                IconTone.HARMONY_WALLPAPER -> 2
                IconTone.HARMONY_CYBER_COOL -> 3
                else -> 0
            }
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText(
                            text = "霓虹配色模式",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        if (modeIdx == 1) {
                            OrangeChip(
                                label = "换一组",
                                selected = true,
                                minHeight = 25.dp,
                                onClick = {
                                    onEmit(backdrop, tone.copy(fgLightAngle = (tone.fgLightAngle + 37) % 360))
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
                                    val r = NEON_GLASS_PALETTES[0]
                                    val keep = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                                    tone.copy(
                                        colorHarmony = IconTone.HARMONY_WALLPAPER,
                                        colorHarmonyStrength = 100,
                                        fgCustomColor = if (keep) tone.fgCustomColor else r.startColor,
                                        fgSecondaryColor = if (keep) tone.fgSecondaryColor else r.endColor,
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
                    if (modeIdx == 2) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            NEON_GLASS_PALETTES.forEach { pal ->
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
                                            onEmit(
                                                backdrop,
                                                tone.copy(
                                                    colorHarmony = IconTone.HARMONY_WALLPAPER,
                                                    colorHarmonyStrength = 100,
                                                    fgCustomColor = pal.startColor,
                                                    fgSecondaryColor = pal.endColor,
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
                }
            }
        } else if (!isOriginalFg) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    OrangeText(
                        text = "配色方案",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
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
                                            onEmit(
                                                backdrop,
                                                tone.copy(
                                                    fgCustomColor = pal.startColor,
                                                    fgSecondaryColor = pal.endColor,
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
                    DiyColorSwatchRow(
                        selected = tone.fgCustomColor,
                        onSelect = { c -> onEmit(backdrop, tone.copy(fgCustomColor = c)) },
                    )
                }
            }
        }

        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isOriginalFg) {
                    DiyResettableSlider(
                        label = tintLabel,
                        valueText = "${tone.fgTint}",
                        value = tone.fgTint,
                        defaultValue = 0,
                        range = 0..100,
                        onChange = { onEmit(backdrop, tone.copy(fgTint = it)) },
                    )
                    DiyResettableSlider(
                        label = embossLabel,
                        valueText = "${tone.fgEmboss}",
                        value = tone.fgEmboss,
                        defaultValue = 0,
                        range = 0..100,
                        onChange = { onEmit(backdrop, tone.copy(fgEmboss = it)) },
                    )
                    DiyResettableSlider(
                        label = "效果混合",
                        valueText = "${tone.effectMix}%",
                        value = tone.effectMix,
                        defaultValue = IconTone.DEFAULT_EFFECT_MIX,
                        range = 0..100,
                        onChange = { onEmit(backdrop, tone.copy(effectMix = it)) },
                    )
                } else {
                    DiyResettableSlider(
                        label = embossLabel,
                        valueText = "${tone.fgEmboss}",
                        value = tone.fgEmboss,
                        defaultValue = 0,
                        range = 0..100,
                        onChange = { onEmit(backdrop, tone.copy(fgEmboss = it)) },
                    )
                    val curShadow = maxOf(0, tone.fgShadow)
                    DiyResettableSlider(
                        label = "前景阴影",
                        valueText = "$curShadow",
                        value = curShadow,
                        defaultValue = 0,
                        range = 0..100,
                        onChange = { onEmit(backdrop, tone.copy(fgShadow = it)) },
                    )
                }
            }
        }

        DiyCollapsibleCard(
            title = "光影与透明精调",
            summary = if (isOriginalFg) "$glowLabel / 不透明度" else "$glowLabel / 阴影 / 不透明度",
            expanded = showLightFine,
            onToggle = { showLightFine = !showLightFine },
        ) {
            DiyResettableSlider(
                label = glowLabel,
                valueText = "${tone.fgGlow}",
                value = tone.fgGlow,
                defaultValue = 0,
                range = 0..100,
                onChange = { onEmit(backdrop, tone.copy(fgGlow = it)) },
            )
            if (!isOriginalFg) {
                val curShadow = maxOf(0, tone.fgShadow)
                DiyResettableSlider(
                    label = "前景阴影",
                    valueText = "$curShadow",
                    value = curShadow,
                    defaultValue = 0,
                    range = 0..100,
                    onChange = { onEmit(backdrop, tone.copy(fgShadow = it)) },
                )
            }
            DiyResettableSlider(
                label = "不透明度",
                valueText = "${tone.fgOpacity}%",
                value = tone.fgOpacity,
                defaultValue = IconTone.DEFAULT_FG_OPACITY,
                range = 25..100,
                onChange = { onEmit(backdrop, tone.copy(fgOpacity = it)) },
            )
        }
    }
}

@Composable
internal fun DiyOverlayTab(
    backdrop: IconBackdrop,
    tone: IconTone,
    renderer: DiySampleRenderer,
    startPad: Dp,
    endPad: Dp,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    onToggleLock: (() -> Unit)? = null,
) {
    val activeOverlayName = remember(backdrop.plateOverlay) {
        PLATE_OVERLAY_OPTIONS.firstOrNull { it.second == backdrop.plateOverlay }?.first
    }
    val hasOverlay = backdrop.plateOverlay != IconBackdrop.OVERLAY_NONE

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(start = startPad, end = endPad, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DiyLayerHeader(
            title = "上层质感",
            statusTag = activeOverlayName.takeIf { hasOverlay },
            clearLabel = if (hasOverlay) "移除上层" else null,
            onClear = { onEmit(backdrop.withOverlay(IconBackdrop.OVERLAY_NONE, 0), tone) },
            locked = locked,
            onToggleLock = onToggleLock,
        )

        DiyUniformGrid(
            items = PLATE_OVERLAY_OPTIONS,
            minCellWidth = 74.dp,
            minColumns = 4,
            hGap = 6.dp,
            vGap = 6.dp,
        ) { (label, overlayId) ->
            val previewStrength = if (overlayId == IconBackdrop.OVERLAY_NONE) 0
            else IconBackdrop.DEFAULT_OVERLAY_STRENGTH
            val clickStrength = if (overlayId == IconBackdrop.OVERLAY_NONE) 0
            else if (backdrop.plateOverlayStrength == 0) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
            else backdrop.plateOverlayStrength
            val darkStage = overlayId != IconBackdrop.OVERLAY_NONE &&
                overlayId != IconBackdrop.OVERLAY_OPAL_PEARL &&
                overlayId != IconBackdrop.OVERLAY_PAPER_GRAIN
            DiyRenderedSampleCard(
                label = label,
                selected = backdrop.plateOverlay == overlayId,
                darkStage = darkStage,
                renderer = renderer,
                backdrop = backdrop.withOverlay(overlayId, previewStrength),
                tone = IconTone.DEFAULT,
                onClick = { onEmit(backdrop.withOverlay(overlayId, clickStrength), tone) },
            )
        }

        AnimatedVisibility(
            visible = hasOverlay,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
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
}

@Composable
internal fun DiyColorTab(
    backdrop: IconBackdrop,
    tone: IconTone,
    startPad: Dp,
    endPad: Dp,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    onToggleLock: (() -> Unit)? = null,
    unadaptedMask: Boolean? = null,
    onUnadaptedMaskChange: ((Boolean) -> Unit)? = null,
    extraBottomContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors
    val hasBasicToneAdjust = tone.brightness != 0 ||
        tone.warmth != 0 ||
        tone.saturation != 100 ||
        tone.contrast != 0 ||
        tone.preShadows != 0
    val hasColorOrScaleChange = hasBasicToneAdjust ||
        tone.colorHarmony != IconTone.HARMONY_NONE ||
        tone.scale != IconTone.DEFAULT_SCALE

    var showBasicTone by remember { mutableStateOf(hasBasicToneAdjust) }

    val statusTag = remember(tone.colorHarmony, tone.scale, hasBasicToneAdjust) {
        when {
            tone.colorHarmony != IconTone.HARMONY_NONE ->
                COLOR_HARMONIES.firstOrNull { it.second == tone.colorHarmony }?.first
            hasBasicToneAdjust -> "已微调"
            tone.scale != IconTone.DEFAULT_SCALE -> "${tone.scale}%"
            else -> null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(start = startPad, end = endPad, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DiyLayerHeader(
            title = "色彩与尺寸",
            statusTag = statusTag,
            clearLabel = if (hasColorOrScaleChange) "还原调色" else null,
            onClear = {
                onEmit(
                    backdrop,
                    tone.copy(
                        brightness = 0,
                        warmth = 0,
                        saturation = 100,
                        contrast = 0,
                        preShadows = 0,
                        colorHarmony = IconTone.HARMONY_NONE,
                        colorHarmonyStrength = 0,
                        scale = IconTone.DEFAULT_SCALE,
                    ),
                )
            },
            locked = locked,
            onToggleLock = onToggleLock,
        )

        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OrangeText(
                    text = "快捷色感",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(TONE_PRESETS, key = { it.name }) { tp ->
                        val isSel = tone.brightness == tp.tone.brightness &&
                            tone.warmth == tp.tone.warmth &&
                            tone.saturation == tp.tone.saturation &&
                            tone.contrast == tp.tone.contrast
                        OrangeChip(
                            label = tp.name,
                            selected = isSel,
                            minHeight = 25.dp,
                            onClick = {
                                onEmit(
                                    backdrop,
                                    tone.copy(
                                        brightness = tp.tone.brightness,
                                        warmth = tp.tone.warmth,
                                        saturation = tp.tone.saturation,
                                        contrast = tp.tone.contrast,
                                    ),
                                )
                            },
                        )
                    }
                }

                OrangeText(
                    text = "色彩和谐",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                DiyUniformGrid(
                    items = COLOR_HARMONIES,
                    minCellWidth = 96.dp,
                    minColumns = 3,
                    hGap = 5.dp,
                    vGap = 5.dp,
                ) { (label, hId) ->
                    val isSel = tone.colorHarmony == hId
                    val dots = HARMONY_DOTS[hId].orEmpty()
                    val shape = G2RoundedCornerShape(9.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(if (isSel) colors.primary.copy(alpha = 0.12f) else colors.pageBackground)
                            .border(
                                if (isSel) 1.dp else 0.5.dp,
                                if (isSel) colors.primary else colors.divider,
                                shape,
                            )
                            .clickable {
                                val str = if (hId == IconTone.HARMONY_NONE) 0
                                else if (tone.colorHarmonyStrength == 0) 75
                                else tone.colorHarmonyStrength
                                onEmit(backdrop, tone.copy(colorHarmony = hId, colorHarmonyStrength = str))
                            }
                            .padding(horizontal = 7.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        dots.forEach { argb ->
                            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(argb)))
                        }
                        OrangeText(
                            text = label,
                            fontSize = 10.5.sp,
                            color = if (isSel) colors.primary else colors.textPrimary,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = tone.colorHarmony != IconTone.HARMONY_NONE,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    DiyResettableSlider(
                        label = "和谐强度",
                        valueText = "${tone.colorHarmonyStrength}%",
                        value = tone.colorHarmonyStrength,
                        defaultValue = 75,
                        range = 0..100,
                        onChange = { onEmit(backdrop, tone.copy(colorHarmonyStrength = it)) },
                    )
                }
            }
        }

        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OrangeText(
                    text = "图标大小",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(COLOR_SCALE_QUICK_PRESETS, key = { it }) { preset ->
                        OrangeChip(
                            label = "$preset%",
                            selected = tone.scale == preset,
                            minHeight = 25.dp,
                            onClick = { onEmit(backdrop, tone.copy(scale = preset)) },
                        )
                    }
                }
                DiyResettableSlider(
                    label = "精确比例",
                    valueText = "${tone.scale}%",
                    value = tone.scale,
                    defaultValue = IconTone.DEFAULT_SCALE,
                    range = IconTone.MIN_SCALE..IconTone.USER_MAX_SCALE,
                    onChange = { onEmit(backdrop, tone.copy(scale = it)) },
                )
                if (unadaptedMask != null && onUnadaptedMaskChange != null) {
                    OrangePreferenceDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onUnadaptedMaskChange(!unadaptedMask) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            OrangeText(
                                text = "未适配自动套遮罩",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                            )
                            OrangeText(
                                text = "未收录应用套用统一风格底板",
                                fontSize = 10.5.sp,
                                color = colors.textTertiary,
                            )
                        }
                        OrangeSwitch(
                            checked = unadaptedMask,
                            onCheckedChange = onUnadaptedMaskChange,
                        )
                    }
                }
            }
        }

        DiyCollapsibleCard(
            title = "基础色彩微调",
            summary = if (hasBasicToneAdjust) "已调整" else "亮度 / 色温 / 饱和度 / 对比度",
            expanded = showBasicTone,
            onToggle = { showBasicTone = !showBasicTone },
        ) {
            DiyResettableSlider(
                label = "亮度",
                valueText = "${tone.brightness}",
                value = tone.brightness,
                defaultValue = 0,
                range = -40..40,
                onChange = { onEmit(backdrop, tone.copy(brightness = it)) },
            )
            DiyResettableSlider(
                label = "色温",
                valueText = "${tone.warmth}",
                value = tone.warmth,
                defaultValue = 0,
                range = -30..30,
                onChange = { onEmit(backdrop, tone.copy(warmth = it)) },
            )
            DiyResettableSlider(
                label = "饱和度",
                valueText = "${tone.saturation}%",
                value = tone.saturation,
                defaultValue = 100,
                range = 0..160,
                onChange = { onEmit(backdrop, tone.copy(saturation = it)) },
            )
            DiyResettableSlider(
                label = "对比度",
                valueText = "${tone.contrast}",
                value = tone.contrast,
                defaultValue = 0,
                range = -30..30,
                onChange = { onEmit(backdrop, tone.copy(contrast = it)) },
            )
            DiyResettableSlider(
                label = "暗部提亮",
                valueText = "${tone.preShadows}",
                value = tone.preShadows,
                defaultValue = 0,
                range = -50..50,
                onChange = { onEmit(backdrop, tone.copy(preShadows = it)) },
            )
        }

        if (extraBottomContent != null) {
            extraBottomContent()
        }
    }
}
