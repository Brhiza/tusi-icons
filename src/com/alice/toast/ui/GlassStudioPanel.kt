package com.alice.toast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeText
import kotlin.math.roundToInt

internal enum class GlassBaseFamily(val label: String) {
    NONE("无底板"),
    LIQUID("液态玻璃"),
    IMAGE_PLATE("实拍材质"),
    KEYCAP("立体键帽"),
    BEZEL("精工表圈"),
    COIN("滚边银币"),
    ACRYLIC("导光灯牌"),
    PRISM("棱镜冰砖"),
    POP("波普漫卡"),
    FRAME("胶片画框"),
    STAMP("齿孔邮票"),
    CARTRIDGE("复古卡带"),
    CRT("荧光机匣"),
    SCULPT("陶瓷软雕"),
    OUTLINE("细框"),
    DARK("暗夜黑曜"),
    SOLID("陶瓷纯彩"),
}

internal fun currentBaseFamily(backdrop: IconBackdrop): GlassBaseFamily = when {
    !backdrop.hasPlate() -> GlassBaseFamily.NONE
    backdrop.isGlass() -> GlassBaseFamily.LIQUID
    backdrop.isImagePlate() -> GlassBaseFamily.IMAGE_PLATE
    backdrop.style == IconBackdrop.STYLE_KEYCAP -> GlassBaseFamily.KEYCAP
    backdrop.style == IconBackdrop.STYLE_BEZEL -> GlassBaseFamily.BEZEL
    backdrop.style == IconBackdrop.STYLE_COIN -> GlassBaseFamily.COIN
    backdrop.style == IconBackdrop.STYLE_ACRYLIC -> GlassBaseFamily.ACRYLIC
    backdrop.style == IconBackdrop.STYLE_PRISM -> GlassBaseFamily.PRISM
    backdrop.style == IconBackdrop.STYLE_POP -> GlassBaseFamily.POP
    backdrop.style == IconBackdrop.STYLE_FRAME -> GlassBaseFamily.FRAME
    backdrop.style == IconBackdrop.STYLE_STAMP -> GlassBaseFamily.STAMP
    backdrop.style == IconBackdrop.STYLE_CARTRIDGE -> GlassBaseFamily.CARTRIDGE
    backdrop.style == IconBackdrop.STYLE_CRT -> GlassBaseFamily.CRT
    backdrop.style == IconBackdrop.STYLE_SCULPT -> GlassBaseFamily.SCULPT
    backdrop.isOutline() -> GlassBaseFamily.OUTLINE
    backdrop.style == IconBackdrop.STYLE_DARK -> GlassBaseFamily.DARK
    else -> GlassBaseFamily.SOLID
}

internal fun switchBaseFamily(
    family: GlassBaseFamily,
    curBackdrop: IconBackdrop,
    curTone: IconTone,
): Pair<IconBackdrop, IconTone> {
    val keepShape = curBackdrop.hasPlate()
    val corner = if (keepShape) curBackdrop.corner else 25
    val squircle = if (keepShape) curBackdrop.squircle else true
    val base = when (family) {
        GlassBaseFamily.NONE -> IconBackdrop.NONE
        GlassBaseFamily.LIQUID -> IconBackdrop.HYPER_GLASS.copy(corner = corner, squircle = squircle)
        GlassBaseFamily.IMAGE_PLATE -> IconBackdrop.PLATE_WOOL_FELT
        GlassBaseFamily.KEYCAP -> IconBackdrop.KEYCAP_DARK
        GlassBaseFamily.BEZEL -> IconBackdrop.BEZEL_GOLD
        GlassBaseFamily.COIN -> IconBackdrop.COIN_MEDALLION
        GlassBaseFamily.ACRYLIC -> IconBackdrop.ACRYLIC_NEON
        GlassBaseFamily.PRISM -> IconBackdrop.ICE_PRISM
        GlassBaseFamily.POP -> IconBackdrop.POP_COMIC
        GlassBaseFamily.FRAME -> IconBackdrop.POLAROID_FRAME
        GlassBaseFamily.STAMP -> IconBackdrop.POSTAGE_STAMP
        GlassBaseFamily.CARTRIDGE -> IconBackdrop.RETRO_CARTRIDGE
        GlassBaseFamily.CRT -> IconBackdrop.CRT_DISPLAY
        GlassBaseFamily.SCULPT -> IconBackdrop.SOFT_SCULPT
        GlassBaseFamily.OUTLINE -> IconBackdrop.NEON_FRAME.copy(corner = corner, squircle = squircle)
        GlassBaseFamily.DARK -> IconBackdrop.OBSIDIAN_SQUIRCLE.copy(corner = corner, squircle = squircle)
        GlassBaseFamily.SOLID -> IconBackdrop.CERAMIC_SQUIRCLE.copy(corner = corner, squircle = squircle)
    }.copy(
        official = curBackdrop.official,
        local = curBackdrop.local,
        plateOverlay = curBackdrop.plateOverlay,
        plateOverlayStrength = curBackdrop.plateOverlayStrength,
    )

    val nextTone = when (family) {
        GlassBaseFamily.NONE -> curTone.copy(
            fgStyle = if (curTone.fgStyle == IconTone.FG_AUTO) IconTone.FG_ORIGINAL else curTone.fgStyle,
            fgGlow = 0,
            fgShadow = IconTone.FG_SHADOW_AUTO,
        )
        GlassBaseFamily.LIQUID -> curTone.copy(fgStyle = IconTone.FG_FROSTED_WHITE, fgGlow = 0, fgShadow = IconTone.FG_SHADOW_AUTO)
        GlassBaseFamily.IMAGE_PLATE -> curTone.copy(fgStyle = IconTone.FG_DEBOSSED, fgTint = 56, fgGlow = 0, fgShadow = 28, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 56)
        GlassBaseFamily.KEYCAP -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 48)
        GlassBaseFamily.BEZEL -> curTone.copy(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgTint = 56, fgGlow = 0, fgShadow = 68)
        GlassBaseFamily.COIN -> curTone.copy(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFEFF4FA.toInt(), fgSecondaryColor = 0xFF7D889B.toInt(), fgTint = 58, fgGlow = 0, fgShadow = 68)
        GlassBaseFamily.ACRYLIC -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 32, fgShadow = 46)
        GlassBaseFamily.PRISM -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 48)
        GlassBaseFamily.POP -> curTone.copy(fgStyle = IconTone.FG_INK_OUTLINE, fgTint = 56, fgGlow = 0, fgShadow = 0)
        GlassBaseFamily.FRAME -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 28, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 72)
        GlassBaseFamily.STAMP -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 28, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 64)
        GlassBaseFamily.CARTRIDGE -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 44)
        GlassBaseFamily.CRT -> curTone.copy(fgStyle = IconTone.FG_PHOSPHOR, fgTint = 48, fgGlow = 42, fgShadow = 0)
        GlassBaseFamily.SCULPT -> curTone.copy(fgStyle = IconTone.FG_DEBOSSED, fgTint = 56, fgGlow = 0, fgShadow = 32)
        GlassBaseFamily.OUTLINE -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = curTone.fgGlow.coerceAtLeast(24), fgShadow = 28)
        GlassBaseFamily.DARK -> curTone.copy(fgStyle = if (curTone.fgStyle == IconTone.FG_MONO_CHARCOAL) IconTone.FG_FROSTED_WHITE else IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 48)
        GlassBaseFamily.SOLID -> curTone.copy(fgStyle = if (curTone.fgStyle == IconTone.FG_MONO_WHITE || curTone.fgStyle == IconTone.FG_FROSTED_WHITE) IconTone.FG_ORIGINAL else curTone.fgStyle, fgGlow = 0, fgShadow = 18)
    }
    return base to nextTone
}

internal fun defaultBackdropForProduct(): IconBackdrop = when (Product.STYLE) {
    "glass" -> IconBackdrop.HYPER_GLASS
    "line" -> IconBackdrop.OBSIDIAN_SQUIRCLE
    else -> IconBackdrop.NONE
}

internal fun defaultToneForBackdropProduct(scale: Int = IconTone.DEFAULT_SCALE): IconTone =
    IconTone.DEFAULT.copy(
        scale = scale,
        fgStyle = if ("glass" == Product.STYLE) IconTone.FG_FROSTED_WHITE else IconTone.FG_ORIGINAL,
    )

private fun canResetBackdropStudio(backdrop: IconBackdrop, tone: IconTone): Boolean {
    val defaultBd = defaultBackdropForProduct()
    val defaultFg = if ("glass" == Product.STYLE) IconTone.FG_FROSTED_WHITE else IconTone.FG_ORIGINAL
    val fgChanged = tone.fgStyle != IconTone.FG_AUTO && tone.fgStyle != defaultFg
    return !defaultBd.matchesPreset(backdrop) ||
        fgChanged ||
        tone.brightness != 0 || tone.warmth != 0 || tone.saturation != 100 || tone.contrast != 0 ||
        tone.preShadows != 0 || tone.effectMix != IconTone.DEFAULT_EFFECT_MIX ||
        tone.fgLightAngle != IconTone.DEFAULT_FG_LIGHT_ANGLE ||
        tone.fgOpacity != IconTone.DEFAULT_FG_OPACITY || tone.fgEmboss != 0 || tone.fgGlow != 0 ||
        tone.fgShadow != IconTone.FG_SHADOW_AUTO ||
        tone.colorHarmony != IconTone.HARMONY_NONE || tone.colorHarmonyStrength != 0 ||
        backdrop.plateTexture != IconBackdrop.TEXTURE_NONE || backdrop.dualColorPlate ||
        backdrop.plateVariant != IconBackdrop.DEFAULT_PLATE_VARIANT ||
        backdrop.plateDepth != IconBackdrop.DEFAULT_PLATE_DEPTH ||
        backdrop.plateImageKey.isNotEmpty() ||
        backdrop.plateOverlay != IconBackdrop.OVERLAY_NONE ||
        backdrop.official || tone.official ||
        backdrop.local || tone.local
}

internal fun canResetAppearanceStudio(
    backdrop: IconBackdrop,
    tone: IconTone,
    hasBackdropStudio: Boolean,
): Boolean = tone.scale != IconTone.DEFAULT_SCALE || if (hasBackdropStudio) {
    canResetBackdropStudio(backdrop, tone)
} else {
    tone.hasColorOrFx() || tone.official || tone.local || backdrop.hasOverlay()
}

@Composable
internal fun StudioLayerTabHeader(
    title: String,
    locked: Boolean,
    onToggleLock: () -> Unit,
    showLock: Boolean = true,
    clearLabel: String? = null,
    onClear: (() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OrangeText(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (clearLabel != null && onClear != null && !locked) {
            OrangeChip(
                label = clearLabel,
                minHeight = UiHeight.ChipCompact,
                onClick = onClear,
            )
        }
        if (showLock) {
            OrangeChip(
                label = if (locked) "已锁定" else "锁定本层",
                selected = locked,
                minHeight = UiHeight.ChipCompact,
                onClick = onToggleLock,
            )
        }
    }
}

/** Layer 1 (`底板`): visual base-family thumbnails, categorized real-plate gallery, and streamlined plate options. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlassBackdropLayerTab(
    state: ToastAppState,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    locked: Boolean,
    onToggleLock: () -> Unit,
    showLock: Boolean = true,
    onClearBackdrop: () -> Unit,
    onUpdateBackdrop: (IconBackdrop) -> Unit,
    onApplyPair: (IconBackdrop, IconTone) -> Unit,
    onPickBackdropImage: () -> Unit = {},
) {
    val family = currentBaseFamily(backdrop)
    val defPreset = IconBackdrop.defaultPresetFor(backdrop.style)
    var showPlateFine by remember { mutableStateOf(false) }
    var showAdvancedOptics by remember { mutableStateOf(false) }

    StudioLayerTabHeader(
        title = "底板基底",
        locked = locked,
        onToggleLock = onToggleLock,
        showLock = showLock,
        clearLabel = if (backdrop.hasPlate()) "无底" else null,
        onClear = onClearBackdrop,
    )
    ProceduralBackdropVisualGrid(
        loader = state.iconLoader,
        sampleKey = sampleKey,
        backdrop = backdrop,
        tone = tone,
        tuning = state.glassIconTuning,
        brandColors = state.brandColors,
        onSelectFamily = { target ->
            val (nb, nt) = switchBaseFamily(target, backdrop, tone)
            onApplyPair(nb, nt)
        },
    )

    val variantOptions = remember(backdrop.style) { stylizedVariantOptions(backdrop.style) }
    if (backdrop.isImagePlate()) {
        StudioSectionTitle("实拍材质图库（${BackdropImageStore.BUILTIN_COUNT} 款）")
        BuiltinPlateVisualGrid(
            state = state,
            backdrop = backdrop,
            onSelectBuiltin = { variant ->
                val (nb, nt) = applyImagePlateVariantDefaults(backdrop, variant, tone)
                onApplyPair(nb, nt)
            },
            onSelectCustom = { item ->
                onApplyPair(
                    backdrop.copy(
                        plateImageKey = item.key,
                        squircle = !item.hasNativeAlpha,
                        glassTint = IconBackdrop.GLASS_TINT_CLEAR,
                        fillOpacity = 0,
                    ),
                    tone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = if (item.isDark) 54 else 28),
                )
            },
            onPickBackdropImage = onPickBackdropImage,
        )

        StudioSectionTitle("底板染色")
        BackdropChoiceRow(
            IMAGE_PLATE_TINT_MODES,
            backdrop.glassTint.let {
                if (it == IconBackdrop.GLASS_TINT_BRAND || it == IconBackdrop.GLASS_TINT_CUSTOM) it else IconBackdrop.GLASS_TINT_CLEAR
            },
        ) { tint ->
            onUpdateBackdrop(
                backdrop.copy(
                    glassTint = tint,
                    fillOpacity = if (tint == IconBackdrop.GLASS_TINT_CLEAR) 0
                    else if (backdrop.fillOpacity < 20) 78 else backdrop.fillOpacity,
                ),
            )
        }
        if (backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) {
            BackdropColorPicker(
                selected = backdrop.customColor,
                wallpaperColors = state.wallpaperPaletteColors,
                compact = true,
            ) { color -> onUpdateBackdrop(backdrop.copy(customColor = color)) }
        }

        StudioSectionTitle("轮廓裁切")
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OrangeChip(
                label = "原图轮廓",
                selected = !backdrop.squircle,
                minHeight = UiHeight.Chip,
                onClick = { onUpdateBackdrop(backdrop.copy(squircle = false)) },
            )
            OrangeChip(
                label = "形状裁切",
                selected = backdrop.squircle,
                minHeight = UiHeight.Chip,
                onClick = {
                    val c = if (backdrop.corner == 0 || backdrop.corner >= 48) 25 else backdrop.corner
                    onUpdateBackdrop(backdrop.copy(squircle = true, corner = c))
                },
            )
        }
        if (backdrop.squircle) {
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CORNER_PRESETS.forEach { shape ->
                    val selected = if (shape.corner >= 48) backdrop.corner >= 48 else backdrop.corner == shape.corner
                    OrangeChip(
                        label = shape.label,
                        selected = selected,
                        minHeight = UiHeight.Chip,
                        onClick = { onUpdateBackdrop(backdrop.copy(corner = shape.corner, squircle = true)) },
                    )
                }
            }
        }

        StudioCollapsibleSectionHeader(
            title = "底板精调",
            summary = "圆角 / 光泽 / 落影",
            expanded = showPlateFine,
            onToggle = { showPlateFine = !showPlateFine },
        )
        if (showPlateFine) {
            if (backdrop.squircle) {
                BackdropSlider("圆角", backdrop.corner, defPreset.corner, IconBackdrop.MIN_CORNER..IconBackdrop.MAX_CORNER) {
                    onUpdateBackdrop(backdrop.copy(corner = it))
                }
            }
            if (backdrop.glassTint == IconBackdrop.GLASS_TINT_BRAND || backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) {
                BackdropSlider("染色浓度", backdrop.fillOpacity, 78) {
                    onUpdateBackdrop(backdrop.copy(fillOpacity = it))
                }
            }
            if (backdrop.plateImageKey.isEmpty() && backdrop.plateVariant == 6) {
                BackdropSlider("标心点缀", backdrop.plateDepth, 58) {
                    onUpdateBackdrop(backdrop.copy(plateDepth = it))
                }
            }
            BackdropSlider("封层光泽", backdrop.specularSweep, defPreset.specularSweep) {
                onUpdateBackdrop(backdrop.copy(specularSweep = it))
            }
            BackdropSlider("底部落影", backdrop.shadow, defPreset.shadow) {
                onUpdateBackdrop(backdrop.copy(shadow = it))
            }
        }
        return
    }

    if (!backdrop.hasPlate()) return

    if (backdrop.isStylized() && variantOptions.isNotEmpty()) {
        StudioSectionTitle("材质变体")
        BackdropChoiceRow(variantOptions, backdrop.plateVariant) { variant ->
            val (nb, nt) = applyStylizedVariantDefaults(backdrop, variant, tone)
            onApplyPair(nb, nt)
        }
    }

    var editPlateEnd by remember { mutableStateOf(false) }
    val stylizedCustomColor = (backdrop.style == IconBackdrop.STYLE_POP && backdrop.plateVariant == 2) ||
        (backdrop.style == IconBackdrop.STYLE_ACRYLIC && backdrop.plateVariant == 2) ||
        (backdrop.style == IconBackdrop.STYLE_SCULPT && backdrop.plateVariant == 2)
    val plateCustomVisible = stylizedCustomColor ||
        (backdrop.isGlass() || backdrop.isOutline()) && backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM ||
        (backdrop.style == IconBackdrop.STYLE_BRAND && backdrop.brandMode == IconBackdrop.BRAND_MODE_CUSTOM)

    if (!backdrop.isStylized()) {
        StudioSectionTitle("着色")
        when {
            backdrop.isGlass() -> BackdropChoiceRow(GLASS_TINTS, backdrop.glassTint) { tint ->
                onUpdateBackdrop(backdrop.copy(glassTint = tint))
            }
            backdrop.isOutline() -> BackdropChoiceRow(OUTLINE_TINTS, backdrop.glassTint) { tint ->
                onUpdateBackdrop(backdrop.copy(glassTint = tint))
            }
            backdrop.style == IconBackdrop.STYLE_BRAND -> BackdropChoiceRow(BRAND_MODES, backdrop.brandMode) { mode ->
                onUpdateBackdrop(backdrop.copy(brandMode = mode))
            }
        }
        if (plateCustomVisible) {
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeChip(
                    label = if (backdrop.dualColorPlate) "双色渐变 · 开" else "双色渐变",
                    selected = backdrop.dualColorPlate,
                    minHeight = UiHeight.ChipCompact,
                    onClick = {
                        onUpdateBackdrop(
                            backdrop.copy(
                                dualColorPlate = !backdrop.dualColorPlate,
                                secondaryColor = if (!backdrop.dualColorPlate && backdrop.secondaryColor == backdrop.customColor) 0xFFF472B6.toInt() else backdrop.secondaryColor,
                            ),
                        )
                    },
                )
                if (backdrop.dualColorPlate) {
                    OrangeChip(label = "起色", selected = !editPlateEnd, minHeight = UiHeight.ChipCompact, onClick = { editPlateEnd = false })
                    OrangeChip(label = "终色", selected = editPlateEnd, minHeight = UiHeight.ChipCompact, onClick = { editPlateEnd = true })
                }
            }
            if (backdrop.dualColorPlate) {
                Spacer(Modifier.height(4.dp))
                DuotonePaletteStrip(
                    selectedStart = backdrop.customColor,
                    selectedEnd = backdrop.secondaryColor,
                    onSelect = { pal -> onUpdateBackdrop(backdrop.copy(customColor = pal.startColor, secondaryColor = pal.endColor)) },
                )
            }
            BackdropColorPicker(
                selected = if (backdrop.dualColorPlate && editPlateEnd) backdrop.secondaryColor else backdrop.customColor,
                wallpaperColors = state.wallpaperPaletteColors,
                compact = true,
            ) { color ->
                onUpdateBackdrop(
                    if (backdrop.dualColorPlate && editPlateEnd) backdrop.copy(secondaryColor = color)
                    else backdrop.copy(customColor = color),
                )
            }
        }
    } else if (stylizedCustomColor) {
        StudioSectionTitle("着色")
        BackdropColorPicker(
            selected = backdrop.customColor,
            wallpaperColors = state.wallpaperPaletteColors,
            compact = true,
        ) { color -> onUpdateBackdrop(backdrop.copy(customColor = color)) }
    }

    val fixedSilhouette = backdrop.style == IconBackdrop.STYLE_COIN || backdrop.style == IconBackdrop.STYLE_STAMP
    if (!fixedSilhouette) {
        StudioSectionTitle("形状")
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CORNER_PRESETS.forEach { shape ->
                val selected = if (shape.corner >= 48) backdrop.corner >= 48
                else backdrop.corner == shape.corner && backdrop.squircle == shape.squircle
                OrangeChip(
                    label = shape.label,
                    selected = selected,
                    minHeight = UiHeight.ChipCompact,
                    onClick = { onUpdateBackdrop(backdrop.copy(corner = shape.corner, squircle = shape.squircle)) },
                )
            }
        }
        BackdropSlider("圆角", backdrop.corner, defPreset.corner, IconBackdrop.MIN_CORNER..IconBackdrop.MAX_CORNER) {
            onUpdateBackdrop(backdrop.copy(corner = it))
        }
    }

    if (backdrop.isStylized()) {
        BackdropSlider(if (family == GlassBaseFamily.KEYCAP) "键帽深浅" else "结构深度", backdrop.plateDepth, defPreset.plateDepth) {
            onUpdateBackdrop(backdrop.copy(plateDepth = it))
        }
    } else if (backdrop.isGlass()) {
        BackdropSlider("染色浓度", backdrop.fillOpacity, defPreset.fillOpacity, IconBackdrop.MIN_FILL..IconBackdrop.MAX_FILL) {
            onUpdateBackdrop(backdrop.copy(fillOpacity = it))
        }
    } else if (backdrop.style == IconBackdrop.STYLE_DARK ||
        (backdrop.style == IconBackdrop.STYLE_BRAND && backdrop.brandMode == IconBackdrop.BRAND_MODE_WHITE)
    ) {
        BackdropSlider("底色明度", backdrop.plateLightness, defPreset.plateLightness) {
            onUpdateBackdrop(backdrop.copy(plateLightness = it))
        }
    }
    BackdropSlider("高光棱边", backdrop.rim, defPreset.rim) {
        onUpdateBackdrop(backdrop.copy(rim = it))
    }

    val advancedSummary = buildString {
        if (backdrop.plateTexture != IconBackdrop.TEXTURE_NONE) {
            append(PLATE_TEXTURES.firstOrNull { it.second == backdrop.plateTexture }?.first ?: "已加纹理")
        } else {
            append("纹理 / 光向 / 落影")
        }
    }
    StudioCollapsibleSectionHeader(
        title = "高级光学与纹理",
        summary = advancedSummary,
        expanded = showAdvancedOptics,
        onToggle = { showAdvancedOptics = !showAdvancedOptics },
    )
    if (showAdvancedOptics) {
        StudioSectionTitle("材质纹理")
        BackdropChoiceRow(PLATE_TEXTURES, backdrop.plateTexture) { tex ->
            onUpdateBackdrop(
                backdrop.copy(
                    plateTexture = tex,
                    plateTextureStrength = if (tex == IconBackdrop.TEXTURE_NONE) 0
                    else if (backdrop.plateTextureStrength < 20) 62 else backdrop.plateTextureStrength,
                ),
            )
        }
        if (backdrop.plateTexture != IconBackdrop.TEXTURE_NONE) {
            BackdropSlider("纹理强度", backdrop.plateTextureStrength, 62) {
                onUpdateBackdrop(backdrop.copy(plateTextureStrength = it))
            }
        }
        ToneSliderRow(
            "光向角度",
            formatAngleLabel(backdrop.lightAngle),
            backdrop.lightAngle.toFloat(),
            0f..360f,
            defPreset.lightAngle.toFloat(),
        ) { angle -> onUpdateBackdrop(backdrop.copy(lightAngle = (angle.roundToInt() % 360 + 360) % 360)) }
        if (!fixedSilhouette && backdrop.corner in 1..47) {
            BackdropCheckbox("超椭圆圆角", backdrop.squircle) { onUpdateBackdrop(backdrop.copy(squircle = it)) }
        }
        if (backdrop.isGlass()) {
            BackdropSlider("折射光斑", backdrop.caustics, defPreset.caustics) { onUpdateBackdrop(backdrop.copy(caustics = it)) }
            BackdropSlider("镜面扫光", backdrop.specularSweep, defPreset.specularSweep) { onUpdateBackdrop(backdrop.copy(specularSweep = it)) }
            BackdropSlider("渐变反差", backdrop.plateGradient, defPreset.plateGradient) { onUpdateBackdrop(backdrop.copy(plateGradient = it)) }
            BackdropSlider("彩虹棱边", backdrop.chromatic, defPreset.chromatic) { onUpdateBackdrop(backdrop.copy(chromatic = it)) }
        } else if (backdrop.isOutline()) {
            BackdropSlider("内衬暗度", backdrop.fillOpacity, defPreset.fillOpacity) { onUpdateBackdrop(backdrop.copy(fillOpacity = it)) }
            BackdropSlider("霓虹微光", backdrop.ambientGlow, defPreset.ambientGlow) { onUpdateBackdrop(backdrop.copy(ambientGlow = it)) }
        } else {
            BackdropSlider("渐变反差", backdrop.plateGradient, defPreset.plateGradient) { onUpdateBackdrop(backdrop.copy(plateGradient = it)) }
            if (backdrop.style == IconBackdrop.STYLE_DARK || backdrop.isStylized()) {
                BackdropSlider("背光/辉光", backdrop.ambientGlow, defPreset.ambientGlow) { onUpdateBackdrop(backdrop.copy(ambientGlow = it)) }
            }
        }
        BackdropSlider("棱边粗细", backdrop.rimWidth, defPreset.rimWidth, IconBackdrop.MIN_RIM_WIDTH..IconBackdrop.MAX_RIM_WIDTH) {
            onUpdateBackdrop(backdrop.copy(rimWidth = it))
        }
        if (!backdrop.isOutline()) {
            BackdropSlider("内侧柔光", backdrop.innerGlow, defPreset.innerGlow) { onUpdateBackdrop(backdrop.copy(innerGlow = it)) }
            BackdropSlider("底部落影", backdrop.shadow, defPreset.shadow) { onUpdateBackdrop(backdrop.copy(shadow = it)) }
        }
    }
}

/** Layer 2 (`本体`): unified foreground crafts, palette micro-tuning, optional harmony section, and collapsible FX/pre-tone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlassBodyLayerTab(
    state: ToastAppState,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    locked: Boolean,
    onToggleLock: () -> Unit,
    showLock: Boolean = true,
    showHarmonySection: Boolean = true,
    onUpdateTone: (IconTone) -> Unit,
) {
    val colors = OrangeTheme.colors
    val hasPlate = showHarmonySection && backdrop.hasPlate()
    var showBodyFine by remember { mutableStateOf(false) }

    StudioLayerTabHeader(
        title = "本体工艺",
        locked = locked,
        onToggleLock = onToggleLock,
        showLock = showLock,
    )
    val warning = if (showHarmonySection) detectGlassContrastWarning(backdrop, tone) else null
    if (warning != null) {
        OrangeCard(
            containerColor = colors.primary.copy(alpha = 0.10f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToastInfoIcon(size = 16.dp, tint = colors.primary)
                OrangeText(
                    warning.message,
                    fontSize = 12.sp,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                OrangeChip(
                    label = warning.actionLabel,
                    selected = true,
                    minHeight = UiHeight.ChipCompact,
                    onClick = { onUpdateTone(warning.fixTone(tone)) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }

    ForegroundCraftVisualGrid(
        loader = state.iconLoader,
        sampleKey = sampleKey,
        backdrop = backdrop,
        tone = tone,
        tuning = state.glassIconTuning,
        brandColors = state.brandColors,
        hasPlate = hasPlate,
        onSelectFgStyle = { fg ->
            val next = when (fg) {
                IconTone.FG_LINE_NEON -> tone.copy(fgStyle = fg, fgTint = 50, fgEmboss = if (tone.fgEmboss == 0) 55 else tone.fgEmboss, fgGlow = if (tone.fgGlow == 0) 68 else tone.fgGlow)
                IconTone.FG_DUOTONE_REMAP -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFF1A1A1A.toInt(), fgSecondaryColor = 0xFFF4EFE6.toInt(), fgTint = 0)
                IconTone.FG_METAL_REMAP -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFFE6C173.toInt(), fgSecondaryColor = 0xFF14161B.toInt(), fgTint = 56)
                IconTone.FG_ACCENT_REMAP -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFFE85B20.toInt(), fgSecondaryColor = 0xFFEAE7E0.toInt(), fgTint = 66)
                IconTone.FG_STICKER_BORDER -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFF7DD3FC.toInt(), fgSecondaryColor = 0xFFFF7CE5.toInt(), fgTint = 100, fgEmboss = 72, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100)
                IconTone.FG_DOT_MATRIX -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B0E14.toInt(), fgTint = 78, fgEmboss = 52, fgGlow = 46, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                IconTone.FG_MINIMAL_IOS18 -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgTint = 50, fgEmboss = 42, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                IconTone.FG_VOXEL_Y2K -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFFA855F7.toInt(), fgSecondaryColor = 0xFF7E22CE.toInt(), fgTint = 68, fgEmboss = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                IconTone.FG_LIQUID_GLASS -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgTint = 64, fgEmboss = 76, fgGlow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                else -> tone.copy(fgStyle = fg)
            }
            onUpdateTone(next)
        },
    )

    ForegroundMaterialSection(
        state = state,
        tone = tone,
        title = "配色微调",
        onUpdateTone = onUpdateTone,
    )

    if (showHarmonySection) {
        val supportsHarmony = tone.fgStyle == IconTone.FG_ORIGINAL ||
            tone.fgStyle == IconTone.FG_AUTO ||
            tone.fgStyle == IconTone.FG_TINTED_GLASS ||
            tone.fgStyle == IconTone.FG_DEBOSSED ||
            tone.fgStyle == IconTone.FG_INK_OUTLINE ||
            tone.fgStyle == IconTone.FG_LINE_NEON ||
            tone.fgStyle == IconTone.FG_SDF_RELIGHT ||
            tone.fgStyle == IconTone.FG_EXTRUDE_3D ||
            tone.fgStyle == IconTone.FG_CEL_GOUACHE ||
            (tone.fgStyle == IconTone.FG_LIQUID_GLASS && tone.colorHarmony != IconTone.HARMONY_WALLPAPER)
        if (supportsHarmony) {
            StudioColorHarmonyAndPreToneSection(
                state = state,
                sampleKey = sampleKey,
                tone = tone,
                showMinimalPalette = false,
                showPreToneSection = false,
                fallbackUnsupportedToOriginal = false,
                onUpdateTone = onUpdateTone,
            )
        }
    }

    StudioCollapsibleSectionHeader(
        title = "质感与微调",
        summary = if (showHarmonySection) "浮雕 / 辉光 / 原图调色" else "浮雕 / 辉光 / 光向",
        expanded = showBodyFine,
        onToggle = { showBodyFine = !showBodyFine },
    )
    if (showBodyFine) {
        StudioSectionTitle("前景质感参数")
        ForegroundFxSliders(
            tone = tone,
            backdrop = backdrop,
            hasPlate = hasPlate,
            showOpacity = true,
            tintLabel = if (tone.isOutlineStyle()) "线条粗细" else "材质融合",
            onChange = onUpdateTone,
        )
        val resolvedShadow = tone.resolvedFgShadow(backdrop)
        val needsCraftAngle = tone.fgStyle == IconTone.FG_SDF_RELIGHT ||
            tone.fgStyle == IconTone.FG_EXTRUDE_3D ||
            tone.fgStyle == IconTone.FG_RISOGRAPH ||
            tone.fgStyle == IconTone.FG_GRADIENT_MAP ||
            tone.fgStyle == IconTone.FG_LIQUID_GLASS
        if (needsCraftAngle || (!hasPlate && (resolvedShadow > 0 || tone.fgEmboss > 0))) {
            ToneSliderRow(
                if (tone.fgStyle == IconTone.FG_RISOGRAPH) "错版角度" else "光向角度",
                formatAngleLabel(tone.fgLightAngle),
                tone.fgLightAngle.toFloat(),
                0f..360f,
                IconTone.DEFAULT_FG_LIGHT_ANGLE.toFloat(),
            ) { angle -> onUpdateTone(tone.copy(fgLightAngle = (angle.roundToInt() % 360 + 360) % 360)) }
        }

        if (showHarmonySection) {
            StudioSectionTitle("原图调色")
            StudioPreTonePresetRow(tone = tone, onUpdateTone = onUpdateTone)
            Spacer(Modifier.height(4.dp))
            ToneColorSliders(tone = tone, includeScale = false, onChange = onUpdateTone)
        }
    }
}

/** Layer 3 (`上层`): unified overlay picker working identically with or without a backplate. */
@Composable
internal fun StudioOverlayLayerTab(
    state: ToastAppState,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    locked: Boolean,
    onToggleLock: () -> Unit,
    showLock: Boolean = true,
    onClearOverlay: () -> Unit,
    onUpdateBackdrop: (IconBackdrop) -> Unit,
) {
    val effectiveBd = if (Product.BACKDROP) backdrop
    else IconBackdrop.NONE.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
        .copy(official = tone.official, local = tone.local)

    StudioLayerTabHeader(
        title = if (Product.BACKDROP && effectiveBd.hasPlate()) "上层封层" else "上层叠效",
        locked = locked,
        onToggleLock = onToggleLock,
        showLock = showLock,
        clearLabel = if (effectiveBd.hasOverlay()) "清除" else null,
        onClear = onClearOverlay,
    )
    OverlayLayerVisualGrid(
        loader = state.iconLoader,
        sampleKey = sampleKey,
        backdrop = effectiveBd,
        tone = tone,
        tuning = state.glassIconTuning,
        brandColors = state.brandColors,
        onSelectOverlay = { ov ->
            val strength = if (ov == IconBackdrop.OVERLAY_NONE) 0
            else if (effectiveBd.plateOverlayStrength < 15) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
            else effectiveBd.plateOverlayStrength
            onUpdateBackdrop(
                if (Product.BACKDROP) effectiveBd.withOverlay(ov, strength)
                else IconBackdrop.NONE.withOverlay(ov, strength).copy(official = tone.official, local = tone.local),
            )
        },
    )
    if (effectiveBd.plateOverlay != IconBackdrop.OVERLAY_NONE) {
        Spacer(Modifier.height(6.dp))
        BackdropSlider("叠加浓度", effectiveBd.plateOverlayStrength, IconBackdrop.DEFAULT_OVERLAY_STRENGTH) {
            onUpdateBackdrop(
                if (Product.BACKDROP) effectiveBd.withOverlay(effectiveBd.plateOverlay, it)
                else IconBackdrop.NONE.withOverlay(effectiveBd.plateOverlay, it).copy(official = tone.official, local = tone.local),
            )
        }
    }
}
