package com.alice.toast

import kotlin.random.Random

internal data class TonePreset(val name: String, val tone: IconTone)

internal val TONE_PRESETS = listOf(
    TonePreset("默认", IconTone.DEFAULT),
    TonePreset("明亮", IconTone(8, -7, 108, 3)),
    TonePreset("冷白", IconTone(4, -18, 100, 2)),
    TonePreset("暖调", IconTone(3, 14, 95, 0)),
    TonePreset("黑白", IconTone(2, 0, 0, 8)),
)

internal enum class ToneLookCategory(val label: String) {
    ALL("全部"),
    SIGNATURE("专属"),
    FILTER("滤镜"),
    CRAFT("质感"),
    MONO("单色"),
    WIREFRAME("线框"),
}

internal fun activeToneCategories(): List<ToneLookCategory> = when (Product.STYLE) {
    "mac84", "blackgold", "braun", "sticker", "dotmatrix", "minimal", "clearvoxel",
    "ios6", "liuli", "spatial", "kcute" -> ToneLookCategory.entries
    else -> ToneLookCategory.entries.filter { it != ToneLookCategory.SIGNATURE }
}

internal data class ToneLookPreset(
    val id: String,
    val name: String,
    val category: ToneLookCategory,
    val tone: IconTone,
    val darkCardStage: Boolean = false,
    val overlay: Int = IconBackdrop.OVERLAY_NONE,
    val overlayStrength: Int = 0,
) {
    fun matches(curTone: IconTone, curBackdrop: IconBackdrop = IconBackdrop.NONE): Boolean {
        val ovMatch = if (overlay == IconBackdrop.OVERLAY_NONE) {
            !curBackdrop.hasOverlay()
        } else {
            curBackdrop.plateOverlay == overlay && curBackdrop.plateOverlayStrength == overlayStrength
        }
        if (!ovMatch) return false
        val expectedFg = if (tone.fgStyle == IconTone.FG_AUTO) IconTone.FG_ORIGINAL else tone.fgStyle
        val actualFg = if (curTone.fgStyle == IconTone.FG_AUTO) IconTone.FG_ORIGINAL else curTone.fgStyle
        if (actualFg != expectedFg) return false
        val colorMatch = when (expectedFg) {
            IconTone.FG_MONO_CUSTOM, IconTone.FG_OUTLINE_CUSTOM ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgTint == tone.fgTint
            IconTone.FG_DUOTONE, IconTone.FG_METAL_RELIEF,
            IconTone.FG_DUOTONE_REMAP, IconTone.FG_METAL_REMAP, IconTone.FG_ACCENT_REMAP,
            IconTone.FG_STICKER_BORDER, IconTone.FG_DOT_MATRIX ->
                curTone.fgCustomColor == tone.fgCustomColor &&
                    curTone.fgSecondaryColor == tone.fgSecondaryColor &&
                    curTone.fgTint == tone.fgTint
            IconTone.FG_OUTLINE_BRAND, IconTone.FG_OUTLINE_WHITE,
            IconTone.FG_INK_OUTLINE, IconTone.FG_DEBOSSED, IconTone.FG_PHOSPHOR, IconTone.FG_LINE_NEON ->
                curTone.fgTint == tone.fgTint &&
                    (expectedFg != IconTone.FG_LINE_NEON || tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_MINIMAL_IOS18 ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_LIQUID_GLASS ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_NEON_GLASS ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_VOXEL_Y2K ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER || curTone.fgCustomColor == tone.fgCustomColor)
            IconTone.FG_SDF_RELIGHT, IconTone.FG_CEL_GOUACHE ->
                curTone.fgTint == tone.fgTint
            IconTone.FG_EXTRUDE_3D ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgTint == tone.fgTint
            IconTone.FG_RISOGRAPH, IconTone.FG_HALFTONE_DITHER, IconTone.FG_GRADIENT_MAP ->
                curTone.fgCustomColor == tone.fgCustomColor &&
                    curTone.fgSecondaryColor == tone.fgSecondaryColor &&
                    curTone.fgTint == tone.fgTint
            else -> true
        }
        val harmonyExtraMatch = when (tone.colorHarmony) {
            IconTone.HARMONY_SPLIT_TONE ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor
            IconTone.HARMONY_HUE_SHIFT ->
                curTone.fgCustomColor == tone.fgCustomColor
            else -> true
        }
        val harmonyMatch = curTone.colorHarmony == tone.colorHarmony &&
            (tone.colorHarmony == IconTone.HARMONY_NONE || curTone.colorHarmonyStrength == tone.colorHarmonyStrength) &&
            harmonyExtraMatch
        return curTone.brightness == tone.brightness &&
            curTone.warmth == tone.warmth &&
            curTone.saturation == tone.saturation &&
            curTone.contrast == tone.contrast &&
            curTone.preShadows == tone.preShadows &&
            curTone.effectMix == tone.effectMix &&
            curTone.fgOpacity == tone.fgOpacity &&
            curTone.fgEmboss == tone.fgEmboss &&
            curTone.fgGlow == tone.fgGlow &&
            curTone.fgShadow == tone.fgShadow &&
            colorMatch && harmonyMatch
    }

    fun applyTo(curTone: IconTone): IconTone = tone.copy(
        scale = curTone.scale,
        official = curTone.official,
        local = curTone.local,
    )

    fun applyOverlayTo(curBackdrop: IconBackdrop): IconBackdrop =
        IconBackdrop.NONE.withOverlay(overlay, overlayStrength)
            .copy(official = curBackdrop.official, local = curBackdrop.local)
}

private fun universalTone(
    brightness: Int = 0,
    warmth: Int = 0,
    saturation: Int = 100,
    contrast: Int = 0,
    fgStyle: Int = IconTone.FG_ORIGINAL,
    fgOpacity: Int = IconTone.DEFAULT_FG_OPACITY,
    fgTint: Int = IconTone.DEFAULT_FG_TINT,
    fgCustomColor: Int = IconBackdrop.DEFAULT_CUSTOM_COLOR,
    fgSecondaryColor: Int = IconTone.DEFAULT_FG_SECONDARY_COLOR,
    fgEmboss: Int = 0,
    fgGlow: Int = 0,
    fgShadow: Int = IconTone.FG_SHADOW_AUTO,
    colorHarmony: Int = IconTone.HARMONY_NONE,
    colorHarmonyStrength: Int = 0,
    preShadows: Int = IconTone.DEFAULT_PRE_SHADOWS,
    effectMix: Int = IconTone.DEFAULT_EFFECT_MIX,
): IconTone = IconTone(
    brightness, warmth, saturation, contrast, IconTone.DEFAULT_SCALE, false, false,
    fgStyle, fgCustomColor, fgOpacity, fgTint, fgEmboss, fgGlow, fgShadow,
    IconTone.DEFAULT_FG_LIGHT_ANGLE, fgSecondaryColor, colorHarmony, colorHarmonyStrength,
    preShadows, effectMix, 0,
)

internal val UNIVERSAL_TONE_PRESETS = listOf(
    // 滤镜 (9)
    ToneLookPreset("tone_default", "无", ToneLookCategory.FILTER, IconTone.DEFAULT, darkCardStage = false),
    ToneLookPreset("tone_bright", "明亮通透", ToneLookCategory.FILTER, universalTone(brightness = 8, warmth = -6, saturation = 108, contrast = 4), darkCardStage = false),
    ToneLookPreset("tone_cool", "冷白清冽", ToneLookCategory.FILTER, universalTone(brightness = 4, warmth = -18, saturation = 98, contrast = 2), darkCardStage = false),
    ToneLookPreset("tone_film", "暖阳胶片", ToneLookCategory.FILTER, universalTone(warmth = 6, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 72), darkCardStage = false),
    ToneLookPreset("tone_morandi", "莫兰迪雾", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 76), darkCardStage = false),
    ToneLookPreset("tone_autumn", "暖秋焦糖", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_WARM_AUTUMN, colorHarmonyStrength = 72), darkCardStage = false),
    ToneLookPreset("tone_cyber", "赛博冷青", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 70), darkCardStage = true),
    ToneLookPreset("tone_fuji", "富士负片", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 76), darkCardStage = false),
    ToneLookPreset("tone_kodak", "柯达金卷", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_KODAK_GOLD, colorHarmonyStrength = 76), darkCardStage = false),
    ToneLookPreset("tone_matcha", "奶油抹茶", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 78), darkCardStage = false),
    ToneLookPreset("tone_noir_chrome", "黑银单色", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_NOIR_CHROME, colorHarmonyStrength = 82), darkCardStage = true),
    ToneLookPreset("tone_vapor", "蒸汽波霓虹", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_NEON_VAPOR, colorHarmonyStrength = 78), darkCardStage = true),
    ToneLookPreset("tone_nothing_red", "Nothing红白", ToneLookCategory.FILTER, universalTone(colorHarmony = IconTone.HARMONY_NOTHING_RED, colorHarmonyStrength = 86), darkCardStage = true),
    ToneLookPreset("tone_split_teal_amber", "影调青橙", ToneLookCategory.FILTER, universalTone(fgCustomColor = 0xFF1F4B5C.toInt(), fgSecondaryColor = 0xFFFFC98B.toInt(), colorHarmony = IconTone.HARMONY_SPLIT_TONE, colorHarmonyStrength = 82), darkCardStage = false),
    ToneLookPreset("tone_gloss_arc", "经典高光弧", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 20), darkCardStage = false, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 68),
    ToneLookPreset("tone_glass_rim", "细玻描边", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_ORIGINAL), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 76),
    ToneLookPreset("tone_water_droplet", "露珠穹顶", ToneLookCategory.CRAFT, universalTone(brightness = 2, contrast = 4, fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 16), darkCardStage = true, overlay = IconBackdrop.OVERLAY_WATER_DROPLET, overlayStrength = 92),
    ToneLookPreset("tone_crystal_bubble", "水滴晶玻", ToneLookCategory.CRAFT, universalTone(brightness = 2, contrast = 3, fgStyle = IconTone.FG_ORIGINAL), darkCardStage = false, overlay = IconBackdrop.OVERLAY_CRYSTAL_BUBBLE, overlayStrength = 92),
    ToneLookPreset("tone_prism_crystal", "棱镜色散", ToneLookCategory.CRAFT, universalTone(brightness = 2, saturation = 104, fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 12), darkCardStage = true, overlay = IconBackdrop.OVERLAY_PRISM_CRYSTAL, overlayStrength = 92),
    ToneLookPreset("tone_sun_window", "暖阳窗棂", ToneLookCategory.CRAFT, universalTone(brightness = 2, warmth = 6, fgStyle = IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 34), darkCardStage = false, overlay = IconBackdrop.OVERLAY_SUN_WINDOW, overlayStrength = 88),
    ToneLookPreset("tone_liquid_chrome", "液银流框", ToneLookCategory.CRAFT, universalTone(contrast = 6, fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 22), darkCardStage = true, overlay = IconBackdrop.OVERLAY_LIQUID_CHROME, overlayStrength = 94),
    ToneLookPreset("tone_opal_pearl", "贝母流光", ToneLookCategory.CRAFT, universalTone(brightness = 2, fgStyle = IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 22), darkCardStage = false, overlay = IconBackdrop.OVERLAY_OPAL_PEARL, overlayStrength = 90),
    ToneLookPreset("tone_amber_caustic", "琥珀流金", ToneLookCategory.CRAFT, universalTone(warmth = 8, contrast = 4, fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 18), darkCardStage = true, overlay = IconBackdrop.OVERLAY_AMBER_CAUSTIC, overlayStrength = 94),
    ToneLookPreset("tone_soft_warm", "护眼柔光", ToneLookCategory.FILTER, universalTone(brightness = -6, warmth = 12, saturation = 84, contrast = -6), darkCardStage = false),
    ToneLookPreset("tone_bw", "高反差黑白", ToneLookCategory.FILTER, universalTone(brightness = 2, saturation = 0, contrast = 12), darkCardStage = false),
    // 质感 (6)
    ToneLookPreset("tone_emboss", "立体浮雕", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 44, fgShadow = 30), darkCardStage = false),
    ToneLookPreset("tone_ink", "漫画描边", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_INK_OUTLINE, fgTint = 52), darkCardStage = false),
    ToneLookPreset("tone_deboss", "热升华柔印", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_DEBOSSED, fgTint = 56, fgShadow = 20), darkCardStage = false),
    ToneLookPreset("tone_neon", "霓虹辉光", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 28, fgGlow = 68), darkCardStage = true),
    ToneLookPreset("tone_ghost", "半透极简", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_ORIGINAL, fgOpacity = 74), darkCardStage = false),
    ToneLookPreset("tone_phosphor", "荧光扫描", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_PHOSPHOR, fgTint = 48, fgGlow = 38), darkCardStage = true),
    // 单色 (5)
    ToneLookPreset("tone_monet", "莫奈纯色", ToneLookCategory.MONO, universalTone(fgStyle = IconTone.FG_MONO_CUSTOM, fgCustomColor = 0xFF5B8DEF.toInt(), fgTint = 56, fgEmboss = 48, fgShadow = 26), darkCardStage = false),
    ToneLookPreset("tone_chrome", "液态铬银", ToneLookCategory.MONO, universalTone(fgStyle = IconTone.FG_DUOTONE, fgCustomColor = 0xFFF1F5F9.toInt(), fgSecondaryColor = 0xFF64748B.toInt(), fgTint = 52, fgEmboss = 48, fgShadow = 32), darkCardStage = true),
    ToneLookPreset("tone_gold", "香槟鎏金", ToneLookCategory.MONO, universalTone(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgTint = 58, fgShadow = 38), darkCardStage = true),
    ToneLookPreset("tone_white", "纯白浮雕", ToneLookCategory.MONO, universalTone(fgStyle = IconTone.FG_MONO_WHITE, fgEmboss = 48, fgShadow = 34), darkCardStage = true),
    ToneLookPreset("tone_charcoal", "深炭浮雕", ToneLookCategory.MONO, universalTone(fgStyle = IconTone.FG_MONO_CHARCOAL, fgEmboss = 32, fgShadow = 18), darkCardStage = false),
    // 线框 (3)
    ToneLookPreset("tone_wire_brand", "原彩霓线", ToneLookCategory.WIREFRAME, universalTone(fgStyle = IconTone.FG_OUTLINE_BRAND, fgTint = 48, fgGlow = 64), darkCardStage = true),
    ToneLookPreset("tone_wire_white", "纯白细线", ToneLookCategory.WIREFRAME, universalTone(fgStyle = IconTone.FG_OUTLINE_WHITE, fgTint = 44, fgGlow = 24), darkCardStage = true),
    ToneLookPreset("tone_wire_custom", "自选线框", ToneLookCategory.WIREFRAME, universalTone(fgStyle = IconTone.FG_OUTLINE_CUSTOM, fgCustomColor = 0xFF38BDF8.toInt(), fgTint = 48, fgGlow = 52), darkCardStage = true),
)

internal val GLASS_TINTS = listOf(
    "清透" to IconBackdrop.GLASS_TINT_CLEAR,
    "冰蓝" to IconBackdrop.GLASS_TINT_ICE,
    "极光" to IconBackdrop.GLASS_TINT_AURORA,
    "暖珀" to IconBackdrop.GLASS_TINT_ROSE_GOLD,
    "乳霜" to IconBackdrop.GLASS_TINT_FROST,
    "烟熏" to IconBackdrop.GLASS_TINT_SMOKE,
    "微染" to IconBackdrop.GLASS_TINT_BRAND,
    "自选色" to IconBackdrop.GLASS_TINT_CUSTOM,
)

internal val MONET_QUICK_COLORS = listOf(
    "雾蓝" to 0xFF5B8DEF.toInt(),
    "鼠尾草" to 0xFF6B9080.toInt(),
    "烟粉" to 0xFFD98A9C.toInt(),
    "香芋" to 0xFF8B7AD9.toInt(),
    "琥珀" to 0xFFE09F5A.toInt(),
    "鎏金" to 0xFFE9C46A.toInt(),
    "冰青" to 0xFF5BB5D5.toInt(),
    "暮灰" to 0xFF6E7B8B.toInt(),
)

internal val OUTLINE_TINTS = listOf(
    "霜白" to IconBackdrop.GLASS_TINT_CLEAR,
    "品牌色" to IconBackdrop.GLASS_TINT_BRAND,
    "自选色" to IconBackdrop.GLASS_TINT_CUSTOM,
)

internal val BRAND_MODES = listOf(
    "混搭" to IconBackdrop.BRAND_MODE_MIX,
    "纯白" to IconBackdrop.BRAND_MODE_WHITE,
    "柔彩" to IconBackdrop.BRAND_MODE_TINT,
    "全彩" to IconBackdrop.BRAND_MODE_ALL,
    "自选色" to IconBackdrop.BRAND_MODE_CUSTOM,
)

internal val BRAND_COLORS = listOf(
    "群青蓝" to IconBackdrop.DEFAULT_CUSTOM_COLOR,
    "冰晶青" to 0xFF38BDF8.toInt(),
    "薄荷绿" to 0xFF2DD4BF.toInt(),
    "翡翠绿" to 0xFF14B864.toInt(),
    "流金黄" to 0xFFFACC15.toInt(),
    "琥珀橙" to 0xFFF5821F.toInt(),
    "绯红" to 0xFFE83D4F.toInt(),
    "樱花粉" to 0xFFF472B6.toInt(),
    "香芋紫" to 0xFF7C5CE6.toInt(),
    "曜石黑" to 0xFF1C2029.toInt(),
    "暮光灰" to 0xFF687385.toInt(),
    "陶瓷白" to 0xFFF2F5FA.toInt(),
)

internal val FOREGROUND_MATERIALS = listOf(
    "自动" to IconTone.FG_AUTO,
    "原彩" to IconTone.FG_ORIGINAL,
    "iOS液态玻璃" to IconTone.FG_LIQUID_GLASS,
    "暗黑霓虹玻" to IconTone.FG_NEON_GLASS,
    "霓虹彩线" to IconTone.FG_LINE_NEON,
    "双色重映" to IconTone.FG_DUOTONE_REMAP,
    "金属换色" to IconTone.FG_METAL_REMAP,
    "点睛换色" to IconTone.FG_ACCENT_REMAP,
    "贴纸边框" to IconTone.FG_STICKER_BORDER,
    "点阵灯珠" to IconTone.FG_DOT_MATRIX,
    "iOS18暗黑" to IconTone.FG_MINIMAL_IOS18,
    "Y2K透壳" to IconTone.FG_VOXEL_Y2K,
    "霜白" to IconTone.FG_FROSTED_WHITE,
    "淡彩" to IconTone.FG_TINTED_GLASS,
    "纯白" to IconTone.FG_MONO_WHITE,
    "深炭" to IconTone.FG_MONO_CHARCOAL,
    "自选纯色" to IconTone.FG_MONO_CUSTOM,
    "双色渐变" to IconTone.FG_DUOTONE,
    "原彩线框" to IconTone.FG_OUTLINE_BRAND,
    "纯白线框" to IconTone.FG_OUTLINE_WHITE,
    "自选线框" to IconTone.FG_OUTLINE_CUSTOM,
    "漫画描边" to IconTone.FG_INK_OUTLINE,
    "金属浮雕" to IconTone.FG_METAL_RELIEF,
    "热升华凹印" to IconTone.FG_DEBOSSED,
    "荧光扫描" to IconTone.FG_PHOSPHOR,
    "3D重打光" to IconTone.FG_SDF_RELIGHT,
    "立体挤出" to IconTone.FG_EXTRUDE_3D,
    "水粉手绘" to IconTone.FG_CEL_GOUACHE,
    "孔版错印" to IconTone.FG_RISOGRAPH,
    "半调抖动" to IconTone.FG_HALFTONE_DITHER,
    "多色渐变" to IconTone.FG_GRADIENT_MAP,
)

internal fun signatureFgStyleForPack(): Int? = when (Product.STYLE) {
    "line" -> IconTone.FG_LINE_NEON
    "mac84" -> IconTone.FG_DUOTONE_REMAP
    "blackgold" -> IconTone.FG_METAL_REMAP
    "braun" -> IconTone.FG_ACCENT_REMAP
    "sticker" -> IconTone.FG_STICKER_BORDER
    "dotmatrix" -> IconTone.FG_DOT_MATRIX
    "minimal" -> IconTone.FG_MINIMAL_IOS18
    "clearvoxel" -> IconTone.FG_VOXEL_Y2K
    else -> null
}

internal fun foregroundMaterialsForPack(hasPlate: Boolean): List<Pair<String, Int>> {
    val sig = signatureFgStyleForPack()
    val signatureCodes = setOf(
        IconTone.FG_LINE_NEON,
        IconTone.FG_DUOTONE_REMAP,
        IconTone.FG_METAL_REMAP,
        IconTone.FG_ACCENT_REMAP,
        IconTone.FG_STICKER_BORDER,
        IconTone.FG_DOT_MATRIX,
        IconTone.FG_MINIMAL_IOS18,
        IconTone.FG_VOXEL_Y2K,
    )
    return FOREGROUND_MATERIALS.filter { (_, code) ->
        (hasPlate || code != IconTone.FG_AUTO) && (code !in signatureCodes || code == sig)
    }
}

internal val MAC84_PALETTES = listOf(
    DuotonePalette("经典米白", 0xFF1A1A1A.toInt(), 0xFFF4EFE6.toInt()),
    DuotonePalette("反白暗夜", 0xFFE8EEF5.toInt(), 0xFF141820.toInt()),
    DuotonePalette("绿磷终端", 0xFF4ADE80.toInt(), 0xFF0B1A10.toInt()),
    DuotonePalette("琥珀CRT", 0xFFFFB020.toInt(), 0xFF18120B.toInt()),
    DuotonePalette("掌机青灰", 0xFF0F380F.toInt(), 0xFF9BBC0F.toInt()),
    DuotonePalette("工程蓝图", 0xFFE0F2FE.toInt(), 0xFF0F2E5C.toInt()),
    DuotonePalette("樱花墨印", 0xFF4A1942.toInt(), 0xFFFDE8F1.toInt()),
    DuotonePalette("冰蓝电子", 0xFF102A43.toInt(), 0xFFD9F2FF.toInt()),
)

internal val BLACKGOLD_PALETTES = listOf(
    DuotonePalette("黑曜鎏金", 0xFFE6C173.toInt(), 0xFF14161B.toInt()),
    DuotonePalette("冷钛黑曜", 0xFFD8E2EE.toInt(), 0xFF11151C.toInt()),
    DuotonePalette("玫瑰黑金", 0xFFEBB5A4.toInt(), 0xFF171214.toInt()),
    DuotonePalette("翡翠古铜", 0xFFD9B675.toInt(), 0xFF0F2A22.toInt()),
    DuotonePalette("午夜钴银", 0xFFDCE7F5.toInt(), 0xFF14233F.toInt()),
    DuotonePalette("朱漆鎏金", 0xFFF2CF78.toInt(), 0xFF5E1418.toInt()),
    DuotonePalette("白玉玫金", 0xFFC68674.toInt(), 0xFFF3EFE8.toInt()),
    DuotonePalette("青花蓝瓷", 0xFF1E40AF.toInt(), 0xFFF1F5F9.toInt()),
    DuotonePalette("暖米黄铜", 0xFFB07D32.toInt(), 0xFFEDE6D8.toInt()),
)

internal val BRAUN_PALETTES = listOf(
    DuotonePalette("经典信号橙", 0xFFE85B20.toInt(), 0xFFEAE7E0.toInt()),
    DuotonePalette("暗夜潜行橙", 0xFFF97316.toInt(), 0xFF1E2229.toInt()),
    DuotonePalette("青苔工业绿", 0xFF22C55E.toInt(), 0xFF262B28.toInt()),
    DuotonePalette("徕卡赤红", 0xFFDC2626.toInt(), 0xFF25272C.toInt()),
    DuotonePalette("工业银橙", 0xFFF97316.toInt(), 0xFFD8DCE2.toInt()),
    DuotonePalette("博朗黑金", 0xFFEAB308.toInt(), 0xFF1C1F26.toInt()),
    DuotonePalette("海盐薄荷蓝", 0xFF0EA5E9.toInt(), 0xFFE4EFF5.toInt()),
    DuotonePalette("柠檬工装黄", 0xFFEAB308.toInt(), 0xFFE9E7DF.toInt()),
    DuotonePalette("电光钴蓝", 0xFF2563EB.toInt(), 0xFFE5E7EB.toInt()),
    DuotonePalette("樱莓紫红", 0xFFDB2777.toInt(), 0xFFEDE8EB.toInt()),
)

internal val MAC84_TONE_PRESETS = listOf(
    ToneLookPreset("mac_cream", "经典米白", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF1A1A1A.toInt(), fgSecondaryColor = 0xFFF4EFE6.toInt(), fgTint = 0, fgEmboss = 28), darkCardStage = false),
    ToneLookPreset("mac_dark", "反白暗夜", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFE8EEF5.toInt(), fgSecondaryColor = 0xFF141820.toInt(), fgTint = 0, fgEmboss = 38), darkCardStage = true),
    ToneLookPreset("mac_green_crt", "绿磷CRT", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF4ADE80.toInt(), fgSecondaryColor = 0xFF0B1A10.toInt(), fgTint = 56, fgEmboss = 52, fgGlow = 42), darkCardStage = true),
    ToneLookPreset("mac_amber_crt", "琥珀终端", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFFFB020.toInt(), fgSecondaryColor = 0xFF18120B.toInt(), fgTint = 56, fgEmboss = 50, fgGlow = 38), darkCardStage = true),
    ToneLookPreset("mac_gameboy", "掌机青灰", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF0F380F.toInt(), fgSecondaryColor = 0xFF9BBC0F.toInt(), fgTint = 32, fgEmboss = 55), darkCardStage = false),
    ToneLookPreset("mac_blueprint", "工程蓝图", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFE0F2FE.toInt(), fgSecondaryColor = 0xFF0F2E5C.toInt(), fgTint = 0, fgEmboss = 46), darkCardStage = true),
    ToneLookPreset("mac_sakura", "樱花墨印", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF4A1942.toInt(), fgSecondaryColor = 0xFFFDE8F1.toInt(), fgTint = 0, fgEmboss = 24), darkCardStage = false),
    ToneLookPreset("mac_ink", "水墨宣纸", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF1F2937.toInt(), fgSecondaryColor = 0xFFF3ECDC.toInt(), fgTint = 0, fgEmboss = 18), darkCardStage = false),
    ToneLookPreset("mac_ice", "冰蓝电子", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF102A43.toInt(), fgSecondaryColor = 0xFFD9F2FF.toInt(), fgTint = 24, fgEmboss = 38), darkCardStage = false),
    ToneLookPreset("mac_cyber", "霓虹赛博", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFF472B6.toInt(), fgSecondaryColor = 0xFF13112B.toInt(), fgTint = 48, fgEmboss = 48, fgGlow = 48), darkCardStage = true),
    ToneLookPreset("mac_red_alert", "炭红警报", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFF87171.toInt(), fgSecondaryColor = 0xFF1A1114.toInt(), fgTint = 44, fgEmboss = 48, fgGlow = 32), darkCardStage = true),
    ToneLookPreset("mac_sepia", "柔雾暖棕", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF4B3621.toInt(), fgSecondaryColor = 0xFFEFE6D5.toInt(), fgTint = 0, fgEmboss = 16), darkCardStage = false),
)

internal val BLACKGOLD_TONE_PRESETS = listOf(
    ToneLookPreset("bg_titanium", "冷钛黑曜", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFD8E2EE.toInt(), fgSecondaryColor = 0xFF11151C.toInt(), fgTint = 56, fgEmboss = 36), darkCardStage = true),
    ToneLookPreset("bg_rose", "曜黑玫瑰金", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFEBB5A4.toInt(), fgSecondaryColor = 0xFF171214.toInt(), fgTint = 56, fgEmboss = 36), darkCardStage = true),
    ToneLookPreset("bg_emerald", "翡翠古铜", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFD9B675.toInt(), fgSecondaryColor = 0xFF0F2A22.toInt(), fgTint = 54, fgEmboss = 36), darkCardStage = true),
    ToneLookPreset("bg_cobalt", "午夜钴银", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFDCE7F5.toInt(), fgSecondaryColor = 0xFF14233F.toInt(), fgTint = 58, fgEmboss = 36), darkCardStage = true),
    ToneLookPreset("bg_cinnabar", "朱漆鎏金", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFF2CF78.toInt(), fgSecondaryColor = 0xFF5E1418.toInt(), fgTint = 60, fgEmboss = 36), darkCardStage = true),
    ToneLookPreset("bg_plum", "紫檀香槟", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFF0CA7E.toInt(), fgSecondaryColor = 0xFF2A141F.toInt(), fgTint = 56, fgEmboss = 32), darkCardStage = true),
    ToneLookPreset("bg_ice", "曜石冰蓝", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFF93C5FD.toInt(), fgSecondaryColor = 0xFF0F172A.toInt(), fgTint = 60, fgEmboss = 34, fgGlow = 20), darkCardStage = true),
    ToneLookPreset("bg_copper", "暗铜赤金", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFE69B66.toInt(), fgSecondaryColor = 0xFF181311.toInt(), fgTint = 54, fgEmboss = 36), darkCardStage = true),
    ToneLookPreset("bg_ivory_rose", "白玉玫金", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFC68674.toInt(), fgSecondaryColor = 0xFFF3EFE8.toInt(), fgTint = 56, fgEmboss = 18), darkCardStage = false),
    ToneLookPreset("bg_porcelain", "青花蓝瓷", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFF1E40AF.toInt(), fgSecondaryColor = 0xFFF1F5F9.toInt(), fgTint = 54, fgEmboss = 18), darkCardStage = false),
    ToneLookPreset("bg_cream_brass", "暖米黄铜", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFB07D32.toInt(), fgSecondaryColor = 0xFFEDE6D8.toInt(), fgTint = 54, fgEmboss = 18), darkCardStage = false),
    ToneLookPreset("bg_platinum", "极简铂灰", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = 0xFFCBD5E1.toInt(), fgSecondaryColor = 0xFF1E242E.toInt(), fgTint = 48, fgEmboss = 34), darkCardStage = true),
)

internal val BRAUN_TONE_PRESETS = listOf(
    ToneLookPreset("br_stealth", "暗夜潜行橙", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFFF97316.toInt(), fgSecondaryColor = 0xFF1E2229.toInt(), fgTint = 68, fgEmboss = 42), darkCardStage = true),
    ToneLookPreset("br_moss", "青苔工业绿", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFF22C55E.toInt(), fgSecondaryColor = 0xFF262B28.toInt(), fgTint = 64, fgEmboss = 40), darkCardStage = true),
    ToneLookPreset("br_leica", "徕卡赤红", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFFDC2626.toInt(), fgSecondaryColor = 0xFF25272C.toInt(), fgTint = 68, fgEmboss = 44), darkCardStage = true),
    ToneLookPreset("br_silver_orange", "工业银橙", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFFF97316.toInt(), fgSecondaryColor = 0xFFD8DCE2.toInt(), fgTint = 66, fgEmboss = 48), darkCardStage = false),
    ToneLookPreset("br_black_gold", "博朗黑金", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFFEAB308.toInt(), fgSecondaryColor = 0xFF1C1F26.toInt(), fgTint = 66, fgEmboss = 44), darkCardStage = true),
    ToneLookPreset("br_sky_dot", "经典冰蓝点", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFF0EA5E9.toInt(), fgSecondaryColor = 0xFFEAE7E0.toInt(), fgTint = 62, fgEmboss = 34), darkCardStage = false),
    ToneLookPreset("br_salt", "海盐薄荷壳", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFF0EA5E9.toInt(), fgSecondaryColor = 0xFFE4EFF5.toInt(), fgTint = 60, fgEmboss = 32), darkCardStage = false),
    ToneLookPreset("br_lemon", "柠檬工装黄", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFFEAB308.toInt(), fgSecondaryColor = 0xFFE9E7DF.toInt(), fgTint = 66, fgEmboss = 36), darkCardStage = false),
    ToneLookPreset("br_cobalt", "电光钴蓝点", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFF2563EB.toInt(), fgSecondaryColor = 0xFFE5E7EB.toInt(), fgTint = 64, fgEmboss = 36), darkCardStage = false),
    ToneLookPreset("br_berry", "樱莓紫红点", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFFDB2777.toInt(), fgSecondaryColor = 0xFFEDE8EB.toInt(), fgTint = 62, fgEmboss = 34), darkCardStage = false),
    ToneLookPreset("br_sand_mint", "砂岩翡翠点", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFF10B981.toInt(), fgSecondaryColor = 0xFFE8E1D5.toInt(), fgTint = 60, fgEmboss = 34), darkCardStage = false),
    ToneLookPreset("br_tactical", "军绿战术橙", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = 0xFFF97316.toInt(), fgSecondaryColor = 0xFF2A332A.toInt(), fgTint = 66, fgEmboss = 42), darkCardStage = true),
)

internal val STICKER_PALETTES = listOf(
    DuotonePalette("暗夜黑边", 0xFF141820.toInt(), 0xFF141820.toInt()),
    DuotonePalette("鎏金箔边", 0xFFFCE6A2.toInt(), 0xFFB67E26.toInt()),
    DuotonePalette("玫瑰金边", 0xFFFAD6CB.toInt(), 0xFFB46A5D.toInt()),
    DuotonePalette("霓虹青边", 0xFF22D3EE.toInt(), 0xFF3B82F6.toInt()),
    DuotonePalette("赛博粉边", 0xFFF472B6.toInt(), 0xFFA855F7.toInt()),
    DuotonePalette("复古牛皮", 0xFFDFC8A2.toInt(), 0xFFC9AC7E.toInt()),
    DuotonePalette("奶油暖边", 0xFFFAF3E3.toInt(), 0xFFFAF3E3.toInt()),
    DuotonePalette("薄荷糖边", 0xFFA7F3D0.toInt(), 0xFF6EE7B7.toInt()),
)

internal val STICKER_TONE_PRESETS = listOf(
    ToneLookPreset("stk_holo", "幻彩镭射", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF7DD3FC.toInt(), fgSecondaryColor = 0xFFFF7CE5.toInt(), fgTint = 100, fgEmboss = 72, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("stk_obsidian", "暗夜黑边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF141820.toInt(), fgSecondaryColor = 0xFF141820.toInt(), fgTint = 100, fgEmboss = 24), darkCardStage = true),
    ToneLookPreset("stk_gold", "鎏金箔边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFCE6A2.toInt(), fgSecondaryColor = 0xFFB67E26.toInt(), fgTint = 100, fgEmboss = 64), darkCardStage = true),
    ToneLookPreset("stk_rose_gold", "玫瑰金边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFAD6CB.toInt(), fgSecondaryColor = 0xFFB46A5D.toInt(), fgTint = 100, fgEmboss = 58), darkCardStage = false),
    ToneLookPreset("stk_cyan", "霓虹青边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF22D3EE.toInt(), fgSecondaryColor = 0xFF3B82F6.toInt(), fgTint = 100, fgEmboss = 44, fgGlow = 54), darkCardStage = true),
    ToneLookPreset("stk_pink", "赛博粉边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFF472B6.toInt(), fgSecondaryColor = 0xFFA855F7.toInt(), fgTint = 100, fgEmboss = 44, fgGlow = 52), darkCardStage = true),
    ToneLookPreset("stk_kraft", "复古牛皮", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFDFC8A2.toInt(), fgSecondaryColor = 0xFFC9AC7E.toInt(), fgTint = 100, fgEmboss = 12), darkCardStage = false),
    ToneLookPreset("stk_cream", "奶油暖边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFAF3E3.toInt(), fgSecondaryColor = 0xFFFAF3E3.toInt(), fgTint = 100, fgEmboss = 14), darkCardStage = false),
    ToneLookPreset("stk_jelly", "冰透果冻", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFD8EEFF.toInt(), fgSecondaryColor = 0xFFE9D5FF.toInt(), fgTint = 46, fgEmboss = 48), darkCardStage = true),
    ToneLookPreset("stk_dark_gold", "暗金描边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFD9B05B.toInt(), fgSecondaryColor = 0xFF1E232E.toInt(), fgTint = 100, fgEmboss = 46), darkCardStage = true),
    ToneLookPreset("stk_mint", "薄荷糖边", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFA7F3D0.toInt(), fgSecondaryColor = 0xFF6EE7B7.toInt(), fgTint = 100, fgEmboss = 20), darkCardStage = false),
    ToneLookPreset("stk_diecut_off", "无边透明", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFFFFFF.toInt(), fgSecondaryColor = 0xFFFFFFFF.toInt(), fgTint = 0, fgEmboss = 18), darkCardStage = false),
)

internal val DOTMATRIX_PALETTES = listOf(
    DuotonePalette("Nothing白灯", 0xFFF8FAFC.toInt(), 0xFF0D1016.toInt()),
    DuotonePalette("经典琥珀灯", 0xFFFFB020.toInt(), 0xFF140F0A.toInt()),
    DuotonePalette("绿磷雷达", 0xFF22C55E.toInt(), 0xFF09140D.toInt()),
    DuotonePalette("赤红警报", 0xFFF43F5E.toInt(), 0xFF160C10.toInt()),
    DuotonePalette("赛博冰蓝", 0xFF38BDF8.toInt(), 0xFF0B1324.toInt()),
    DuotonePalette("紫电矩阵", 0xFFC084FC.toInt(), 0xFF130D1F.toInt()),
    DuotonePalette("掌机灰壳", 0xFF1E3A2F.toInt(), 0xFFD6DDD2.toInt()),
    DuotonePalette("极简炭灰", 0xFFCBD5E1.toInt(), 0xFF1C2028.toInt()),
)

internal val DOTMATRIX_TONE_PRESETS = listOf(
    ToneLookPreset("dm_neon_rgb", "霓虹彩灯", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B0E14.toInt(), fgTint = 78, fgEmboss = 52, fgGlow = 46), darkCardStage = true),
    ToneLookPreset("dm_nothing_red", "Nothing红白双灯", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFFF3B30.toInt(), fgSecondaryColor = 0xFF0D1016.toInt(), fgTint = 80, fgEmboss = 60, fgGlow = 34, colorHarmony = IconTone.HARMONY_NOTHING_RED, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("dm_nothing", "Nothing白灯", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFF8FAFC.toInt(), fgSecondaryColor = 0xFF0D1016.toInt(), fgTint = 72, fgEmboss = 58, fgGlow = 28, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("dm_amber", "经典琥珀灯", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFFFB020.toInt(), fgSecondaryColor = 0xFF140F0A.toInt(), fgTint = 76, fgEmboss = 54, fgGlow = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("dm_green", "绿磷雷达", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF22C55E.toInt(), fgSecondaryColor = 0xFF09140D.toInt(), fgTint = 76, fgEmboss = 54, fgGlow = 46, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("dm_red", "赤红警报", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFF43F5E.toInt(), fgSecondaryColor = 0xFF160C10.toInt(), fgTint = 78, fgEmboss = 54, fgGlow = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("dm_ice", "赛博冰蓝", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B1324.toInt(), fgTint = 76, fgEmboss = 52, fgGlow = 48, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("dm_violet", "紫电矩阵", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFC084FC.toInt(), fgSecondaryColor = 0xFF130D1F.toInt(), fgTint = 76, fgEmboss = 52, fgGlow = 46, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("dm_retro_rgb", "复古彩屏", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF22262E.toInt(), fgTint = 64, fgEmboss = 38, fgGlow = 18), darkCardStage = true),
    ToneLookPreset("dm_navy_rgb", "午夜深蓝板", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF60A5FA.toInt(), fgSecondaryColor = 0xFF0F1D36.toInt(), fgTint = 74, fgEmboss = 46, fgGlow = 34), darkCardStage = true),
    ToneLookPreset("dm_cream_rgb", "暖白瓷板", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF334155.toInt(), fgSecondaryColor = 0xFFEDEAE2.toInt(), fgTint = 60, fgEmboss = 44, fgGlow = 0), darkCardStage = false),
    ToneLookPreset("dm_gameboy", "掌机灰壳", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF1E3A2F.toInt(), fgSecondaryColor = 0xFFD6DDD2.toInt(), fgTint = 58, fgEmboss = 56, fgGlow = 0, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = false),
    ToneLookPreset("dm_slate", "极简炭灰", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFCBD5E1.toInt(), fgSecondaryColor = 0xFF1C2028.toInt(), fgTint = 62, fgEmboss = 48, fgGlow = 14, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
)

internal val MINIMAL_PALETTES = listOf(
    DuotonePalette("冰蓝霓光", 0xFF38BDF8.toInt(), 0xFF38BDF8.toInt()),
    DuotonePalette("钛银微光", 0xFFE2E8F0.toInt(), 0xFF94A3B8.toInt()),
    DuotonePalette("香槟暗金", 0xFFF4D88C.toInt(), 0xFFC59646.toInt()),
    DuotonePalette("玫瑰暗粉", 0xFFFDA4AF.toInt(), 0xFFE879F9.toInt()),
    DuotonePalette("极光青紫", 0xFF22D3EE.toInt(), 0xFFA855F7.toInt()),
    DuotonePalette("翡翠微光", 0xFF34D399.toInt(), 0xFF10B981.toInt()),
    DuotonePalette("琥珀暖光", 0xFFFBBF24.toInt(), 0xFFF97316.toInt()),
    DuotonePalette("赤红脉冲", 0xFFFF3B30.toInt(), 0xFFFB7185.toInt()),
)

internal val VOXEL_Y2K_PALETTES = listOf(
    DuotonePalette("原子紫壳", 0xFFA855F7.toInt(), 0xFF7E22CE.toInt()),
    DuotonePalette("果冻冰蓝", 0xFF38BDF8.toInt(), 0xFF0284C7.toInt()),
    DuotonePalette("荧光青柠", 0xFF4ADE80.toInt(), 0xFF16A34A.toInt()),
    DuotonePalette("蜜桃冰晶", 0xFFFB7185.toInt(), 0xFFEC4899.toInt()),
    DuotonePalette("烟熏水晶", 0xFF94A3B8.toInt(), 0xFF475569.toInt()),
    DuotonePalette("琥珀透壳", 0xFFFBBF24.toInt(), 0xFFD97706.toInt()),
    DuotonePalette("薄荷玻璃", 0xFF2DD4BF.toInt(), 0xFF0D9488.toInt()),
    DuotonePalette("樱花透明", 0xFFF9A8D4.toInt(), 0xFFF472B6.toInt()),
)

internal val MINIMAL_TONE_PRESETS = listOf(
    ToneLookPreset("min_ios18_brand", "iOS18原彩", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgTint = 50, fgEmboss = 42), darkCardStage = true),
    ToneLookPreset("min_ios18_deep", "深邃暗曜", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgTint = 22, fgEmboss = 64), darkCardStage = true),
    ToneLookPreset("min_ios18_ice", "冰蓝霓光", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF38BDF8.toInt(), fgTint = 44, fgEmboss = 50, fgGlow = 26, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_ios18_titan", "钛银冷光", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFFE2E8F0.toInt(), fgSecondaryColor = 0xFF94A3B8.toInt(), fgTint = 48, fgEmboss = 54, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_ios18_gold", "香槟暗金", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFFC59646.toInt(), fgTint = 38, fgEmboss = 58, fgGlow = 18, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_ios18_aurora", "极光青紫", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFF22D3EE.toInt(), fgSecondaryColor = 0xFFA855F7.toInt(), fgTint = 42, fgEmboss = 52, fgGlow = 30, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_ios18_emerald", "翡翠暗屏", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFF34D399.toInt(), fgSecondaryColor = 0xFF10B981.toInt(), fgTint = 40, fgEmboss = 48, fgGlow = 24, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_ios18_rose", "玫瑰暗屏", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFFFDA4AF.toInt(), fgSecondaryColor = 0xFFE879F9.toInt(), fgTint = 44, fgEmboss = 50, fgGlow = 24, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_ios18_amber", "琥珀暖夜", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFFFBBF24.toInt(), fgSecondaryColor = 0xFFF97316.toInt(), fgTint = 40, fgEmboss = 46, fgGlow = 22, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_ios18_red", "赤红脉冲", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = 0xFFFF3B30.toInt(), fgSecondaryColor = 0xFFFB7185.toInt(), fgTint = 36, fgEmboss = 54, fgGlow = 26, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("min_fuji", "富士负片", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 80), darkCardStage = false),
    ToneLookPreset("min_matcha", "奶油抹茶", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 82), darkCardStage = false),
    ToneLookPreset("min_noir", "黑银极简", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_NOIR_CHROME, colorHarmonyStrength = 88), darkCardStage = true),
    ToneLookPreset("min_nothing", "Nothing红白", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_NOTHING_RED, colorHarmonyStrength = 90), darkCardStage = true),
)

internal val SPLIT_TONE_PALETTES = listOf(
    DuotonePalette("胶片青橙", 0xFF1F4B5C.toInt(), 0xFFFFC98B.toInt()),
    DuotonePalette("奶油焦糖", 0xFF6B4226.toInt(), 0xFFFFF0D4.toInt()),
    DuotonePalette("樱花海盐", 0xFF476C8A.toInt(), 0xFFFFC8DD.toInt()),
    DuotonePalette("黑金暗夜", 0xFF16181F.toInt(), 0xFFF4D88C.toInt()),
    DuotonePalette("青花蓝白", 0xFF1E3A8A.toInt(), 0xFFEFF6FF.toInt()),
    DuotonePalette("森林暖阳", 0xFF234D3C.toInt(), 0xFFFDE68A.toInt()),
    DuotonePalette("赛博紫青", 0xFF5B21B6.toInt(), 0xFF22D3EE.toInt()),
    DuotonePalette("莫兰迪雾", 0xFF525B6B.toInt(), 0xFFE6DDD6.toInt()),
)

internal fun hueShiftDegreesFromColor(argb: Int): Int {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    val d = kotlin.math.round(hsv[0]).toInt() % 360
    return if (d > 180) d - 360 else d
}

internal fun colorFromHueShiftDegrees(deg: Int): Int {
    val h = ((deg % 360) + 360) % 360
    return android.graphics.Color.HSVToColor(floatArrayOf(h.toFloat(), 0.72f, 0.90f))
}

internal val IOS6_TONE_PRESETS = listOf(
    ToneLookPreset("ios6_dew_dome", "露珠釉面", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, contrast = 6, fgEmboss = 18), darkCardStage = true, overlay = IconBackdrop.OVERLAY_WATER_DROPLET, overlayStrength = 90),
    ToneLookPreset("ios6_amber_caustic", "琥珀釉光", ToneLookCategory.SIGNATURE, universalTone(warmth = 8, contrast = 6, fgEmboss = 18), darkCardStage = true, overlay = IconBackdrop.OVERLAY_AMBER_CAUSTIC, overlayStrength = 92),
    ToneLookPreset("ios6_gloss", "经典镜面", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, contrast = 6, fgEmboss = 18), darkCardStage = false, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 78),
    ToneLookPreset("ios6_gloss_rim", "水晶高光", ToneLookCategory.SIGNATURE, universalTone(brightness = 6, saturation = 108, fgEmboss = 24), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 72),
    ToneLookPreset("ios6_warm_gloss", "暖釉复古", ToneLookCategory.SIGNATURE, universalTone(warmth = 10, contrast = 8, colorHarmony = IconTone.HARMONY_KODAK_GOLD, colorHarmonyStrength = 58), darkCardStage = false, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 64),
    ToneLookPreset("ios6_dome", "厚滴胶面", ToneLookCategory.SIGNATURE, universalTone(contrast = 6, fgEmboss = 32), darkCardStage = false, overlay = IconBackdrop.OVERLAY_RESIN_DOME, overlayStrength = 66),
    ToneLookPreset("ios6_vignette", "经典暗角", ToneLookCategory.SIGNATURE, universalTone(contrast = 10, saturation = 104), darkCardStage = true, overlay = IconBackdrop.OVERLAY_VIGNETTE_GLOW, overlayStrength = 70),
    ToneLookPreset("ios6_fuji", "富士负片", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 74), darkCardStage = false, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 48),
    ToneLookPreset("ios6_split_teal", "复古青橙", ToneLookCategory.SIGNATURE, universalTone(fgCustomColor = 0xFF1F4B5C.toInt(), fgSecondaryColor = 0xFFFFC98B.toInt(), colorHarmony = IconTone.HARMONY_SPLIT_TONE, colorHarmonyStrength = 72), darkCardStage = false, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 56),
    ToneLookPreset("ios6_rain", "雨滴镜面", ToneLookCategory.SIGNATURE, universalTone(brightness = -2, contrast = 8), darkCardStage = true, overlay = IconBackdrop.OVERLAY_RAINDROPS, overlayStrength = 68),
    ToneLookPreset("ios6_noir", "经典银盐", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_NOIR_CHROME, colorHarmonyStrength = 86), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 62),
    ToneLookPreset("ios6_orig", "原味拟物", ToneLookCategory.SIGNATURE, IconTone.DEFAULT, darkCardStage = false),
)

internal val LIULI_TONE_PRESETS = listOf(
    ToneLookPreset("ll_dew_dome", "露珠琉璃", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, saturation = 104, fgEmboss = 18), darkCardStage = true, overlay = IconBackdrop.OVERLAY_WATER_DROPLET, overlayStrength = 92),
    ToneLookPreset("ll_prism", "棱镜琉璃", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, saturation = 108, fgEmboss = 16), darkCardStage = true, overlay = IconBackdrop.OVERLAY_PRISM_CRYSTAL, overlayStrength = 92),
    ToneLookPreset("ll_rim", "琉璃细边", ToneLookCategory.SIGNATURE, universalTone(brightness = 6, fgEmboss = 24), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 82),
    ToneLookPreset("ll_holo", "幻彩琉璃", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, saturation = 112), darkCardStage = true, overlay = IconBackdrop.OVERLAY_HOLO_FOIL, overlayStrength = 58),
    ToneLookPreset("ll_resin", "通透滴胶", ToneLookCategory.SIGNATURE, universalTone(brightness = 8, contrast = 4, fgEmboss = 30), darkCardStage = true, overlay = IconBackdrop.OVERLAY_RESIN_DOME, overlayStrength = 72),
    ToneLookPreset("ll_frost", "冰霜琉璃", ToneLookCategory.SIGNATURE, universalTone(warmth = -12, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 52), darkCardStage = true, overlay = IconBackdrop.OVERLAY_FROST_RIM, overlayStrength = 68),
    ToneLookPreset("ll_gold", "金箔琉璃", ToneLookCategory.SIGNATURE, universalTone(warmth = 8, colorHarmony = IconTone.HARMONY_KODAK_GOLD, colorHarmonyStrength = 54), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GOLD_FLAKES, overlayStrength = 68),
    ToneLookPreset("ll_split_sea", "海盐樱釉", ToneLookCategory.SIGNATURE, universalTone(fgCustomColor = 0xFF476C8A.toInt(), fgSecondaryColor = 0xFFFFC8DD.toInt(), colorHarmony = IconTone.HARMONY_SPLIT_TONE, colorHarmonyStrength = 78), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 60),
    ToneLookPreset("ll_vapor", "霓彩流光", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_NEON_VAPOR, colorHarmonyStrength = 74, fgGlow = 26), darkCardStage = true),
    ToneLookPreset("ll_rain", "雨露琉璃", ToneLookCategory.SIGNATURE, universalTone(brightness = 2, saturation = 108), darkCardStage = true, overlay = IconBackdrop.OVERLAY_RAINDROPS, overlayStrength = 72),
    ToneLookPreset("ll_chrome", "液态银釉", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_DUOTONE, fgCustomColor = 0xFFF1F5F9.toInt(), fgSecondaryColor = 0xFF64748B.toInt(), fgTint = 52, fgEmboss = 48, fgShadow = 28), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 64),
    ToneLookPreset("ll_orig", "原味琉璃", ToneLookCategory.SIGNATURE, IconTone.DEFAULT, darkCardStage = true),
)

internal val SPATIAL_TONE_PRESETS = listOf(
    ToneLookPreset("sp_dew_dome", "空间露珠", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, fgEmboss = 22, fgShadow = 24), darkCardStage = true, overlay = IconBackdrop.OVERLAY_WATER_DROPLET, overlayStrength = 92),
    ToneLookPreset("sp_liquid_chrome", "液银空间", ToneLookCategory.SIGNATURE, universalTone(contrast = 6, fgEmboss = 24, fgShadow = 26), darkCardStage = true, overlay = IconBackdrop.OVERLAY_LIQUID_CHROME, overlayStrength = 92),
    ToneLookPreset("sp_glass_rim", "空间玻边", ToneLookCategory.SIGNATURE, universalTone(brightness = 6, fgEmboss = 30, fgShadow = 28), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 86),
    ToneLookPreset("sp_gloss", "悬浮镜光", ToneLookCategory.SIGNATURE, universalTone(brightness = 8, contrast = 6, fgEmboss = 24), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 60),
    ToneLookPreset("sp_vignette", "景深暗角", ToneLookCategory.SIGNATURE, universalTone(contrast = 8, fgEmboss = 28, fgShadow = 36), darkCardStage = true, overlay = IconBackdrop.OVERLAY_VIGNETTE_GLOW, overlayStrength = 74),
    ToneLookPreset("sp_cyber", "冷光透视", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 64, fgGlow = 22), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 64),
    ToneLookPreset("sp_frost", "雾面凝霜", ToneLookCategory.SIGNATURE, universalTone(brightness = 6, saturation = 90), darkCardStage = true, overlay = IconBackdrop.OVERLAY_FROST_RIM, overlayStrength = 62),
    ToneLookPreset("sp_split_cyber", "双色空间", ToneLookCategory.SIGNATURE, universalTone(fgCustomColor = 0xFF5B21B6.toInt(), fgSecondaryColor = 0xFF22D3EE.toInt(), colorHarmony = IconTone.HARMONY_SPLIT_TONE, colorHarmonyStrength = 76), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 62),
    ToneLookPreset("sp_silver", "钛银浮雕", ToneLookCategory.SIGNATURE, universalTone(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFEFF4FA.toInt(), fgSecondaryColor = 0xFF64748B.toInt(), fgTint = 56, fgShadow = 34), darkCardStage = true),
    ToneLookPreset("sp_noir", "极简黑银", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_NOIR_CHROME, colorHarmonyStrength = 82), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 68),
    ToneLookPreset("sp_ghost", "半透悬浮", ToneLookCategory.SIGNATURE, universalTone(fgOpacity = 80, fgEmboss = 24), darkCardStage = true, overlay = IconBackdrop.OVERLAY_GLASS_RIM, overlayStrength = 70),
    ToneLookPreset("sp_orig", "原味空间", ToneLookCategory.SIGNATURE, IconTone.DEFAULT, darkCardStage = true),
)

internal val KCUTE_TONE_PRESETS = listOf(
    ToneLookPreset("kc_opal_pearl", "贝母奶珠", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 24), darkCardStage = false, overlay = IconBackdrop.OVERLAY_OPAL_PEARL, overlayStrength = 90),
    ToneLookPreset("kc_sun_window", "暖阳窗光", ToneLookCategory.SIGNATURE, universalTone(brightness = 2, warmth = 6, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 34), darkCardStage = false, overlay = IconBackdrop.OVERLAY_SUN_WINDOW, overlayStrength = 88),
    ToneLookPreset("kc_matcha", "奶油抹茶", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 82), darkCardStage = false),
    ToneLookPreset("kc_sakura", "樱花海盐", ToneLookCategory.SIGNATURE, universalTone(fgCustomColor = 0xFF476C8A.toInt(), fgSecondaryColor = 0xFFFFC8DD.toInt(), colorHarmony = IconTone.HARMONY_SPLIT_TONE, colorHarmonyStrength = 74), darkCardStage = false),
    ToneLookPreset("kc_dome", "果冻糖衣", ToneLookCategory.SIGNATURE, universalTone(brightness = 6, saturation = 108, fgEmboss = 22), darkCardStage = false, overlay = IconBackdrop.OVERLAY_RESIN_DOME, overlayStrength = 68),
    ToneLookPreset("kc_morandi", "软萌雾粉", ToneLookCategory.SIGNATURE, universalTone(warmth = 6, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 72), darkCardStage = false),
    ToneLookPreset("kc_caramel", "焦糖奶昔", ToneLookCategory.SIGNATURE, universalTone(fgCustomColor = 0xFF6B4226.toInt(), fgSecondaryColor = 0xFFFFF0D4.toInt(), colorHarmony = IconTone.HARMONY_SPLIT_TONE, colorHarmonyStrength = 70), darkCardStage = false),
    ToneLookPreset("kc_holo", "糖纸镭射", ToneLookCategory.SIGNATURE, universalTone(brightness = 4, saturation = 106), darkCardStage = false, overlay = IconBackdrop.OVERLAY_HOLO_FOIL, overlayStrength = 44),
    ToneLookPreset("kc_paper", "手账纸感", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 66), darkCardStage = false, overlay = IconBackdrop.OVERLAY_PAPER_GRAIN, overlayStrength = 66),
    ToneLookPreset("kc_warm", "蜜桃暖阳", ToneLookCategory.SIGNATURE, universalTone(colorHarmony = IconTone.HARMONY_KODAK_GOLD, colorHarmonyStrength = 64), darkCardStage = false, overlay = IconBackdrop.OVERLAY_GLOSS_ARC, overlayStrength = 46),
    ToneLookPreset("kc_hue_candy", "糖果转色", ToneLookCategory.SIGNATURE, universalTone(fgCustomColor = colorFromHueShiftDegrees(26), colorHarmony = IconTone.HARMONY_HUE_SHIFT, colorHarmonyStrength = 68), darkCardStage = false),
    ToneLookPreset("kc_orig", "原味软萌", ToneLookCategory.SIGNATURE, IconTone.DEFAULT, darkCardStage = false),
)

internal val RISO_INK_PALETTES = listOf(
    DuotonePalette("珊瑚×青绿", 0xFFFF4D6D.toInt(), 0xFF008B9A.toInt()),
    DuotonePalette("荧光橙×钴蓝", 0xFFFF6B35.toInt(), 0xFF1D4ED8.toInt()),
    DuotonePalette("明黄×玫红", 0xFFF59E0B.toInt(), 0xFFDB2777.toInt()),
    DuotonePalette("森林绿×朱砂", 0xFF059669.toInt(), 0xFFDC2626.toInt()),
    DuotonePalette("靛青×琥珀", 0xFF3730A3.toInt(), 0xFFD97706.toInt()),
    DuotonePalette("紫罗兰×薄荷", 0xFF7C3AED.toInt(), 0xFF0D9488.toInt()),
)

internal val GRADIENT_MAP_PALETTES = listOf(
    DuotonePalette("敦煌岩彩", 0xFFF59E0B.toInt(), 0xFF2B4C7E.toInt()),
    DuotonePalette("赛博紫金", 0xFFFDE047.toInt(), 0xFF6D28D9.toInt()),
    DuotonePalette("黑银徕卡", 0xFFE2E8F0.toInt(), 0xFF18181B.toInt()),
    DuotonePalette("极光翡翠", 0xFF6EE7B7.toInt(), 0xFF0F3D5E.toInt()),
    DuotonePalette("日落桃红", 0xFFFDA4AF.toInt(), 0xFF7C2D12.toInt()),
    DuotonePalette("雾蓝瓷釉", 0xFFBFDBFE.toInt(), 0xFF1E3A5F.toInt()),
    DuotonePalette("青铜复古", 0xFFD9B675.toInt(), 0xFF2C261F.toInt()),
    DuotonePalette("樱花暮紫", 0xFFFBCFE8.toInt(), 0xFF4C1D4B.toInt()),
)

internal val LIQUID_GLASS_PALETTES = listOf(
    DuotonePalette("清透浅玻", 0xFFF2F7FF.toInt(), 0xFFC8DCF4.toInt()),
    DuotonePalette("暗夜清玻", 0xFF141A24.toInt(), 0xFFE8F1FC.toInt()),
    DuotonePalette("冰川蓝玻", 0xFF38BDF8.toInt(), 0xFF2563EB.toInt()),
    DuotonePalette("极光薄荷", 0xFF2DD4BF.toInt(), 0xFF0EA5E9.toInt()),
    DuotonePalette("樱花晶粉", 0xFFF472B6.toInt(), 0xFFA855F7.toInt()),
    DuotonePalette("暮光紫晶", 0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt()),
    DuotonePalette("暖珀流金", 0xFFF59E0B.toInt(), 0xFFEA580C.toInt()),
    DuotonePalette("翡翠琉璃", 0xFF34D399.toInt(), 0xFF059669.toInt()),
)

internal val NEON_GLASS_PALETTES = listOf(
    DuotonePalette("流光彩虹", 0xFFFFCA34.toInt(), 0xFF44F5A6.toInt()),
    DuotonePalette("极光紫蓝", 0xFF38EEFF.toInt(), 0xFFF258FF.toInt()),
    DuotonePalette("日落霓虹", 0xFFFFDC4A.toInt(), 0xFF9452FF.toInt()),
    DuotonePalette("冰川海蓝", 0xFFA8F8FF.toInt(), 0xFF4E66FF.toInt()),
    DuotonePalette("赛博洋红", 0xFFFF44A8.toInt(), 0xFF407AFF.toInt()),
    DuotonePalette("翡翠青柠", 0xFFA2FF52.toInt(), 0xFF2CC4FF.toInt()),
    DuotonePalette("炽金琥珀", 0xFFFFEC62.toInt(), 0xFFFF4868.toInt()),
    DuotonePalette("幻彩糖果", 0xFFFF92CE.toInt(), 0xFF5CE0FF.toInt()),
)

internal val DESIGNER_TONE_PRESETS = listOf(
    ToneLookPreset("ds_ios_liquid_orig", "iOS原彩液玻", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_LIQUID_GLASS, fgTint = 62, fgEmboss = 76, fgShadow = 28), darkCardStage = true),
    ToneLookPreset("ds_ios_liquid_clear", "iOS清透浅玻", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_LIQUID_GLASS, fgCustomColor = 0xFFF2F7FF.toInt(), fgSecondaryColor = 0xFFC8DCF4.toInt(), fgTint = 56, fgEmboss = 82, fgShadow = 24, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("ds_ios_liquid_dark", "iOS暗夜清玻", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_LIQUID_GLASS, fgCustomColor = 0xFF141A24.toInt(), fgSecondaryColor = 0xFFE8F1FC.toInt(), fgTint = 68, fgEmboss = 82, fgShadow = 28, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("ds_ios_liquid_tinted", "iOS冰蓝液玻", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_LIQUID_GLASS, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF2563EB.toInt(), fgTint = 66, fgEmboss = 78, fgShadow = 26, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("ds_neon_brand_flow", "原色霓虹流光", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_NEON_GLASS, fgTint = 76, fgEmboss = 78, fgGlow = 76, fgShadow = 26), darkCardStage = true),
    ToneLookPreset("ds_neon_random", "随机霓虹混搭", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_NEON_GLASS, fgTint = 76, fgEmboss = 78, fgGlow = 76, fgShadow = 26, colorHarmony = IconTone.HARMONY_NEON_VAPOR, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("ds_neon_rainbow", "流光彩虹霓虹", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_NEON_GLASS, fgCustomColor = 0xFFFFCA34.toInt(), fgSecondaryColor = 0xFF44F5A6.toInt(), fgTint = 78, fgEmboss = 78, fgGlow = 78, fgShadow = 26, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    ToneLookPreset("ds_sdf_resin", "液态滴胶", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_SDF_RELIGHT, fgTint = 84, fgEmboss = 64, fgShadow = 28), darkCardStage = false),
    ToneLookPreset("ds_sdf_ceramic", "哑光陶瓷", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_SDF_RELIGHT, fgTint = 26, fgEmboss = 56, fgShadow = 24), darkCardStage = false),
    ToneLookPreset("ds_extrude", "3D立牌", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_EXTRUDE_3D, fgCustomColor = 0xFF1F2937.toInt(), fgTint = 28, fgEmboss = 62, fgShadow = 22), darkCardStage = false),
    ToneLookPreset("ds_gouache", "水粉绘本", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_CEL_GOUACHE, fgTint = 60, fgEmboss = 52), darkCardStage = false),
    ToneLookPreset("ds_riso", "孔版错印", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_RISOGRAPH, fgCustomColor = 0xFFFF4D6D.toInt(), fgSecondaryColor = 0xFF008B9A.toInt(), fgTint = 48, fgEmboss = 54), darkCardStage = false),
    ToneLookPreset("ds_halftone", "美漫半调", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_HALFTONE_DITHER, fgTint = 16, fgEmboss = 46), darkCardStage = false),
    ToneLookPreset("ds_bayer", "复古抖动", ToneLookCategory.CRAFT, universalTone(fgStyle = IconTone.FG_HALFTONE_DITHER, fgCustomColor = 0xFFECFDF5.toInt(), fgSecondaryColor = 0xFF0F2F24.toInt(), fgTint = 68, fgEmboss = 36), darkCardStage = false),
    ToneLookPreset("ds_dunhuang", "敦煌岩彩", ToneLookCategory.MONO, universalTone(fgStyle = IconTone.FG_GRADIENT_MAP, fgCustomColor = 0xFFF59E0B.toInt(), fgSecondaryColor = 0xFF2B4C7E.toInt(), fgTint = 52, fgEmboss = 24), darkCardStage = false),
    ToneLookPreset("ds_cyber_gold", "赛博紫金", ToneLookCategory.MONO, universalTone(fgStyle = IconTone.FG_GRADIENT_MAP, fgCustomColor = 0xFFFDE047.toInt(), fgSecondaryColor = 0xFF6D28D9.toInt(), fgTint = 48, fgEmboss = 28), darkCardStage = true),
)

internal fun activeUniversalTonePresets(): List<ToneLookPreset> = when (Product.STYLE) {
    "mac84" -> MAC84_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "blackgold" -> BLACKGOLD_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "braun" -> BRAUN_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "sticker" -> STICKER_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "dotmatrix" -> DOTMATRIX_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "minimal" -> MINIMAL_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "ios6" -> IOS6_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "liuli" -> LIULI_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "spatial" -> SPATIAL_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    "kcute" -> KCUTE_TONE_PRESETS + DESIGNER_TONE_PRESETS + UNIVERSAL_TONE_PRESETS
    else -> UNIVERSAL_TONE_PRESETS + DESIGNER_TONE_PRESETS
}

internal val PLATE_TEXTURES = listOf(
    "无纹" to IconBackdrop.TEXTURE_NONE,
    "AG磨砂" to IconBackdrop.TEXTURE_FROST_GRAIN,
    "金属拉丝" to IconBackdrop.TEXTURE_BRUSHED_METAL,
    "碳纤微格" to IconBackdrop.TEXTURE_MICRO_GRID,
    "PBT颗粒" to IconBackdrop.TEXTURE_PBT_GRAIN,
    "棉纸纤维" to IconBackdrop.TEXTURE_PAPER_FIBER,
    "半调网点" to IconBackdrop.TEXTURE_HALFTONE,
    "扫描线" to IconBackdrop.TEXTURE_SCANLINES,
    "太阳纹" to IconBackdrop.TEXTURE_SUNBURST,
)

internal val COLOR_HARMONIES = listOf(
    "关闭" to IconTone.HARMONY_NONE,
    "日系胶片" to IconTone.HARMONY_FILM,
    "富士负片" to IconTone.HARMONY_FUJI_CC,
    "柯达金卷" to IconTone.HARMONY_KODAK_GOLD,
    "莫兰迪" to IconTone.HARMONY_MORANDI,
    "奶油抹茶" to IconTone.HARMONY_MATCHA_MILK,
    "暖秋焦糖" to IconTone.HARMONY_WARM_AUTUMN,
    "赛博冷青" to IconTone.HARMONY_CYBER_COOL,
    "蒸汽波" to IconTone.HARMONY_NEON_VAPOR,
    "黑银单色" to IconTone.HARMONY_NOIR_CHROME,
    "Nothing红白" to IconTone.HARMONY_NOTHING_RED,
    "影调分离" to IconTone.HARMONY_SPLIT_TONE,
    "色相偏移" to IconTone.HARMONY_HUE_SHIFT,
    "随壁纸" to IconTone.HARMONY_WALLPAPER,
)

internal data class DuotonePalette(val name: String, val startColor: Int, val endColor: Int)

internal val DUOTONE_PALETTES = listOf(
    DuotonePalette("液态铬银", 0xFFF1F5F9.toInt(), 0xFF64748B.toInt()),
    DuotonePalette("香槟鎏金", 0xFFFEF3C7.toInt(), 0xFFD97706.toInt()),
    DuotonePalette("赛博青紫", 0xFF22D3EE.toInt(), 0xFFA855F7.toInt()),
    DuotonePalette("日落蜜桃", 0xFFFDA4AF.toInt(), 0xFFF59E0B.toInt()),
    DuotonePalette("翡翠极光", 0xFF34D399.toInt(), 0xFF38BDF8.toInt()),
    DuotonePalette("深海冰蓝", 0xFF93C5FD.toInt(), 0xFF1D4ED8.toInt()),
)

internal val METAL_RELIEF_PALETTES = listOf(
    DuotonePalette("香槟鎏金", 0xFFF4D88C.toInt(), 0xFF8C6122.toInt()),
    DuotonePalette("精工银", 0xFFEFF4FA.toInt(), 0xFF7D889B.toInt()),
    DuotonePalette("玫瑰金", 0xFFFAD9CE.toInt(), 0xFF9E5E52.toInt()),
    DuotonePalette("冷钛银", 0xFFDCE4EE.toInt(), 0xFF5A6373.toInt()),
)

internal fun stylizedVariantOptions(style: Int): List<Pair<String, Int>> = when (style) {
    IconBackdrop.STYLE_KEYCAP -> listOf("暗黑 PBT" to 0, "奶白瓷" to 1, "冰透亚克力" to 2, "撞色顶面" to 3)
    IconBackdrop.STYLE_BEZEL -> listOf("香槟鎏金" to 0, "冷钛银" to 1, "玫瑰金" to 2, "精钢原彩" to 3)
    IconBackdrop.STYLE_POP -> listOf("智能撞色" to 0, "复古报刊" to 1, "自选底色" to 2)
    IconBackdrop.STYLE_FRAME -> listOf("暖白卡纸" to 0, "宽边画廊" to 1, "暗夜相框" to 2)
    IconBackdrop.STYLE_ACRYLIC -> listOf("底部灯条" to 0, "四周霓虹" to 1, "自选导光" to 2)
    IconBackdrop.STYLE_CARTRIDGE -> listOf("掌机灰" to 0, "暗炭黑" to 1, "彩壳版" to 2)
    IconBackdrop.STYLE_SCULPT -> listOf("暖白瓷" to 0, "暗曜瓷" to 1, "自选彩瓷" to 2)
    IconBackdrop.STYLE_COIN -> listOf("滚边银徽" to 0, "鎏金徽章" to 1, "暗黑徽章" to 2)
    IconBackdrop.STYLE_CRT -> listOf("暗磷屏" to 0, "经典绿磷" to 1, "暖琥珀屏" to 2)
    IconBackdrop.STYLE_STAMP -> listOf("暖棉纸" to 0, "素白纸" to 1, "暗夜藏品" to 2)
    IconBackdrop.STYLE_PRISM -> listOf("冰蓝水晶" to 0, "玫瑰水晶" to 1, "翡翠水晶" to 2)
    else -> emptyList()
}

internal val IMAGE_PLATE_BUILTIN_OPTIONS = listOf(
    "羊毛毡" to 0,
    "冰种白玉" to 1,
    "干花滴胶" to 2,
    "手作软陶" to 3,
    "缝线真皮" to 4,
    "锻造碳纤" to 5,
    "复古黑胶" to 6,
    "黑胡桃木" to 7,
    "朱漆鎏金" to 8,
    "红锦刺绣" to 9,
    "红玛瑙玉" to 10,
    "洒金红宣" to 11,
    "螺钿黑漆" to 12,
    "青花瓷釉" to 13,
    "帝王翡翠" to 14,
    "金星青金" to 15,
    "丹宁牛仔" to 16,
    "冰晶霜砖" to 17,
    "锤纹古铜" to 18,
    "粉晶玉石" to 19,
    "火漆蜡封" to 20,
    "八角玉牌" to 21,
    "云朵软胶" to 22,
    "复古票根" to 23,
    "透明拆机" to 24,
    "光学镜头" to 25,
    "阳极铝牌" to 26,
    "积木方砖" to 27,
    "黄油曲奇" to 28,
    "意式水磨" to 29,
    "和风竹编" to 30,
    "猫耳果冻" to 31,
    "工程蓝图" to 32,
    "霓虹暗砖" to 33,
    "复古黑板" to 34,
    "示波器屏" to 35,
    "手账方格" to 36,
    "软木公告" to 37,
    "牛皮手账" to 38,
    "铝箱凹凸" to 39,
    "3.5寸软盘" to 40,
    "1984机壳" to 41,
    "打孔连纸" to 42,
    "经典窗口" to 43,
    "Win95灰按钮" to 44,
    "Win95蓝条窗" to 45,
    "透明光盘盒" to 46,
    "LED点阵面板" to 47,
    "木质刺绣绷" to 48,
    "撕边水彩纸" to 49,
    "和纸折卡" to 50,
    "Y2K透塑盒" to 51,
    "Win95青绿桌" to 52,
)

internal val PLATE_OVERLAY_OPTIONS = listOf(
    "无" to IconBackdrop.OVERLAY_NONE,
    "液态玻罩" to IconBackdrop.OVERLAY_LIQUID_GLASS,
    "水滴晶玻" to IconBackdrop.OVERLAY_CRYSTAL_BUBBLE,
    "微距雨滴" to IconBackdrop.OVERLAY_RAINDROPS,
    "滴胶金箔" to IconBackdrop.OVERLAY_GOLD_FLAKES,
    "冬日冰霜" to IconBackdrop.OVERLAY_FROST_RIM,
    "复古噪点" to IconBackdrop.OVERLAY_VINTAGE_FILM,
    "凸面滴胶" to IconBackdrop.OVERLAY_RESIN_DOME,
    "非遗金框" to IconBackdrop.OVERLAY_GOLD_FRAME,
    "邮戳暗印" to IconBackdrop.OVERLAY_POSTMARK,
    "幻彩镭射" to IconBackdrop.OVERLAY_HOLO_FOIL,
    "复古扫描线" to IconBackdrop.OVERLAY_CRT_SCANLINES,
    "水彩纸纹" to IconBackdrop.OVERLAY_PAPER_GRAIN,
    "经典高光弧" to IconBackdrop.OVERLAY_GLOSS_ARC,
    "细玻描边" to IconBackdrop.OVERLAY_GLASS_RIM,
    "柔焦暗角" to IconBackdrop.OVERLAY_VIGNETTE_GLOW,
    "露珠穹顶" to IconBackdrop.OVERLAY_WATER_DROPLET,
    "棱镜色散" to IconBackdrop.OVERLAY_PRISM_CRYSTAL,
    "暖阳窗棂" to IconBackdrop.OVERLAY_SUN_WINDOW,
    "液银流框" to IconBackdrop.OVERLAY_LIQUID_CHROME,
    "贝母流光" to IconBackdrop.OVERLAY_OPAL_PEARL,
    "琥珀流金" to IconBackdrop.OVERLAY_AMBER_CAUSTIC,
)

internal val IMAGE_PLATE_TINT_MODES = listOf(
    "原图色彩" to IconBackdrop.GLASS_TINT_CLEAR,
    "随品牌色" to IconBackdrop.GLASS_TINT_BRAND,
    "自选色调" to IconBackdrop.GLASS_TINT_CUSTOM,
)

internal fun applyImagePlateVariantDefaults(
    curBackdrop: IconBackdrop,
    variant: Int,
    curTone: IconTone,
): Pair<IconBackdrop, IconTone> {
    val preset = when (variant) {
        0 -> IconBackdrop.PLATE_WOOL_FELT
        1 -> IconBackdrop.PLATE_JADE_WHITE
        2 -> IconBackdrop.PLATE_RESIN_FLOWER
        3 -> IconBackdrop.PLATE_STONEWARE
        4 -> IconBackdrop.PLATE_LEATHER_GOLD
        5 -> IconBackdrop.PLATE_CARBON_TITANIUM
        6 -> IconBackdrop.PLATE_VINYL_RECORD
        7 -> IconBackdrop.PLATE_WALNUT_BRASS
        8 -> IconBackdrop.PLATE_CINNABAR_GOLD
        9 -> IconBackdrop.PLATE_BROCADE_GOLD
        10 -> IconBackdrop.PLATE_AGATE_GOLD
        11 -> IconBackdrop.PLATE_XUAN_GOLD
        12 -> IconBackdrop.PLATE_MOTHER_OF_PEARL_SILVER
        13 -> IconBackdrop.PLATE_PORCELAIN_BLUE
        14 -> IconBackdrop.PLATE_EMERALD_GOLD
        15 -> IconBackdrop.PLATE_LAPIS_GOLD
        16 -> IconBackdrop.PLATE_DENIM_WHITE
        17 -> IconBackdrop.PLATE_FROSTED_ICE
        18 -> IconBackdrop.PLATE_HAMMERED_COPPER
        19 -> IconBackdrop.PLATE_ROSE_QUARTZ_GOLD
        20 -> IconBackdrop.PLATE_WAX_SEAL_GOLD
        21 -> IconBackdrop.PLATE_OCTAGON_JADE
        22 -> IconBackdrop.PLATE_CLOUD_SILICONE
        23 -> IconBackdrop.PLATE_VINTAGE_TICKET
        24 -> IconBackdrop.PLATE_PCB_CYBER
        25 -> IconBackdrop.PLATE_CAMERA_LENS
        26 -> IconBackdrop.PLATE_ANODIZED_ALU
        27 -> IconBackdrop.PLATE_BRICK_TINTED
        28 -> IconBackdrop.PLATE_BISCUIT_COCOA
        29 -> IconBackdrop.PLATE_TERRAZZO
        30 -> IconBackdrop.PLATE_BAMBOO_WEAVE
        31 -> IconBackdrop.PLATE_CAT_EAR_PINK
        32 -> IconBackdrop.PLATE_BLUEPRINT_GRID
        33 -> IconBackdrop.PLATE_NEON_BRICK
        34 -> IconBackdrop.PLATE_CHALK_SLATE
        35 -> IconBackdrop.PLATE_OSCILLOSCOPE_CRT
        36 -> IconBackdrop.PLATE_GRID_NOTEBOOK
        37 -> IconBackdrop.PLATE_CORK_BOARD
        38 -> IconBackdrop.PLATE_KRAFT_JOURNAL
        39 -> IconBackdrop.PLATE_SUITCASE_RIBBED
        40 -> IconBackdrop.PLATE_FLOPPY_DISK
        41 -> IconBackdrop.PLATE_MAC_BEZEL
        42 -> IconBackdrop.PLATE_TRACTOR_PAPER
        43 -> IconBackdrop.PLATE_CLASSIC_WINDOW
        44 -> IconBackdrop.PLATE_WIN95_BUTTON
        45 -> IconBackdrop.PLATE_WIN95_WINDOW
        46 -> IconBackdrop.PLATE_CD_JEWEL_CASE
        47 -> IconBackdrop.PLATE_LED_DOT_PANEL
        48 -> IconBackdrop.PLATE_EMBROIDERY_HOOP
        49 -> IconBackdrop.PLATE_WATERCOLOR_PAPER
        50 -> IconBackdrop.PLATE_WASHI_FRAME
        51 -> IconBackdrop.PLATE_Y2K_ICE_BOX
        52 -> IconBackdrop.PLATE_WIN95_TEAL
        else -> IconBackdrop.PLATE_WOOL_FELT
    }.copy(official = curBackdrop.official, local = curBackdrop.local, plateImageKey = "")
    val nextTone = when (Product.STYLE) {
        "clearvoxel" -> {
            if (curTone.fgStyle == IconTone.FG_VOXEL_Y2K) {
                curTone.copy(fgShadow = if (BackdropImageStore.builtinSpec(variant).defaultDark) 44 else 32)
            } else {
                glassTone(IconTone.FG_ORIGINAL, fgShadow = if (BackdropImageStore.builtinSpec(variant).defaultDark) 46 else 30)
            }
        }
        "win95", "sketch", "plush", "origami" -> {
            glassTone(IconTone.FG_ORIGINAL, fgShadow = if (BackdropImageStore.builtinSpec(variant).defaultDark) 34 else 24)
        }
        "dotmatrix" -> {
            if (curTone.fgStyle == IconTone.FG_DOT_MATRIX) {
                curTone.copy(fgShadow = if (BackdropImageStore.builtinSpec(variant).defaultDark) 28 else 20)
            } else {
                glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B0E14.toInt(), fgTint = 78, fgEmboss = 52, fgGlow = 42, fgShadow = 24)
            }
        }
        "mac84" -> {
            // Never apply solid mono/metal/debossed fills to opaque 1-bit pixel mac84 artwork.
            when (variant) {
                32 -> glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 18, fgCustomColor = 0xFFF2F8FF.toInt(), fgSecondaryColor = 0xFF133464.toInt(), fgEmboss = 30)
                35 -> glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 48, fgCustomColor = 0xFF39FF88.toInt(), fgSecondaryColor = 0xFF0A1A12.toInt(), fgEmboss = 36, fgGlow = 36)
                40 -> glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 0, fgCustomColor = 0xFF1C2330.toInt(), fgSecondaryColor = 0xFFF4F0E6.toInt(), fgEmboss = 24)
                41 -> glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 0, fgCustomColor = 0xFF1A1A1A.toInt(), fgSecondaryColor = 0xFFE8E5DC.toInt(), fgEmboss = 28)
                42 -> glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 14, fgCustomColor = 0xFF1D2C24.toInt(), fgSecondaryColor = 0xFFEFF4EC.toInt(), fgEmboss = 24)
                43 -> glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 0, fgCustomColor = 0xFF141414.toInt(), fgSecondaryColor = 0xFFF4F2EC.toInt(), fgEmboss = 26)
                else -> if (BackdropImageStore.builtinSpec(variant).defaultDark) {
                    glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 0, fgCustomColor = 0xFFE8EEF5.toInt(), fgSecondaryColor = 0xFF141820.toInt(), fgEmboss = 36)
                } else {
                    glassTone(IconTone.FG_DUOTONE_REMAP, fgTint = 0, fgCustomColor = 0xFF1A1A1A.toInt(), fgSecondaryColor = 0xFFF4EFE6.toInt(), fgEmboss = 24)
                }
            }
        }
        "sticker" -> {
            if (curTone.fgStyle == IconTone.FG_STICKER_BORDER) {
                curTone.copy(fgShadow = if (BackdropImageStore.builtinSpec(variant).defaultDark) 40 else 34)
            } else {
                glassTone(IconTone.FG_ORIGINAL, fgShadow = if (BackdropImageStore.builtinSpec(variant).defaultDark) 42 else 34)
            }
        }
        "line" -> {
            if (BackdropImageStore.builtinSpec(variant).defaultDark) {
                when (variant) {
                    32 -> glassTone(IconTone.FG_LINE_NEON, fgTint = 48, fgCustomColor = 0xFFDDF4FF.toInt(), fgSecondaryColor = 0xFF38BDF8.toInt(), fgEmboss = 46, fgGlow = 44, fgShadow = 22, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                    33 -> glassTone(IconTone.FG_LINE_NEON, fgTint = 60, fgEmboss = 76, fgGlow = 84, fgShadow = 26)
                    34 -> glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgGlow = 12, fgShadow = 22)
                    35 -> glassTone(IconTone.FG_LINE_NEON, fgTint = 46, fgCustomColor = 0xFF34F5A8.toInt(), fgSecondaryColor = 0xFF10B981.toInt(), fgEmboss = 64, fgGlow = 76, fgShadow = 16, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                    else -> glassTone(IconTone.FG_LINE_NEON, fgTint = 54, fgEmboss = 58, fgGlow = 68, fgShadow = 24)
                }
            } else {
                glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgEmboss = 0, fgGlow = 0, fgShadow = 16)
            }
        }
        else -> when (variant) {
        0 -> glassTone(IconTone.FG_DEBOSSED, fgTint = 56, fgShadow = 28, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 56)
        1 -> glassTone(IconTone.FG_TINTED_GLASS, fgOpacity = 92, fgShadow = 22, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 28)
        2 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 28, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 45)
        3 -> glassTone(IconTone.FG_DEBOSSED, fgTint = 58, fgShadow = 26, colorHarmony = IconTone.HARMONY_WARM_AUTUMN, colorHarmonyStrength = 58)
        4 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgShadow = 68)
        5 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFE4ECF5.toInt(), fgSecondaryColor = 0xFF525D70.toInt(), fgGlow = 22, fgShadow = 64)
        6 -> glassTone(IconTone.FG_ORIGINAL, fgEmboss = 26, fgGlow = 30, fgShadow = 58)
        7 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFEBC982.toInt(), fgSecondaryColor = 0xFF7A501E.toInt(), fgShadow = 64)
        8 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFF7DF9A.toInt(), fgSecondaryColor = 0xFF94631D.toInt(), fgShadow = 66)
        9 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 54, fgCustomColor = 0xFFF5D88B.toInt(), fgSecondaryColor = 0xFF8E5B1A.toInt(), fgShadow = 58)
        10 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFBE8A6.toInt(), fgSecondaryColor = 0xFF9A661C.toInt(), fgShadow = 54)
        11 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFCE9A8.toInt(), fgSecondaryColor = 0xFF9A681D.toInt(), fgShadow = 48)
        12 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFE2EAF5.toInt(), fgSecondaryColor = 0xFF6E7B91.toInt(), fgShadow = 64)
        13 -> glassTone(IconTone.FG_MONO_CUSTOM, fgTint = 74, fgCustomColor = 0xFF1E40AF.toInt(), fgEmboss = 26, fgShadow = 32)
        14 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFF7DF9A.toInt(), fgSecondaryColor = 0xFF8E5F1B.toInt(), fgShadow = 56)
        15 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFAE49C.toInt(), fgSecondaryColor = 0xFF96651A.toInt(), fgShadow = 60)
        16 -> glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 30, fgShadow = 52)
        17 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 48, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 34)
        18 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFCE6B2.toInt(), fgSecondaryColor = 0xFF8B5720.toInt(), fgShadow = 64)
        19 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 62, fgCustomColor = 0xFFB86F6E.toInt(), fgSecondaryColor = 0xFF4D1E22.toInt(), fgShadow = 60)
        20 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFF5DA8D.toInt(), fgSecondaryColor = 0xFF8D5C19.toInt(), fgShadow = 64)
        21 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 62, fgCustomColor = 0xFFD4AB54.toInt(), fgSecondaryColor = 0xFF6B4412.toInt(), fgShadow = 52)
        22 -> glassTone(IconTone.FG_DEBOSSED, fgTint = 48, fgShadow = 38, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 44)
        23 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 38, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 48)
        24 -> glassTone(IconTone.FG_ORIGINAL, fgEmboss = 36, fgGlow = 58, fgShadow = 58)
        25 -> glassTone(IconTone.FG_ORIGINAL, fgEmboss = 32, fgGlow = 28, fgShadow = 60)
        26 -> glassTone(IconTone.FG_DEBOSSED, fgTint = 34, fgShadow = 44, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 24)
        27 -> glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 98, fgEmboss = 38, fgShadow = 60)
        28 -> glassTone(IconTone.FG_METAL_RELIEF, fgTint = 62, fgCustomColor = 0xFF8C5030.toInt(), fgSecondaryColor = 0xFF240E05.toInt(), fgShadow = 46)
        29 -> glassTone(IconTone.FG_DEBOSSED, fgTint = 38, fgShadow = 42, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 36)
        30 -> glassTone(IconTone.FG_MONO_CUSTOM, fgTint = 74, fgCustomColor = 0xFF2A231E.toInt(), fgEmboss = 22, fgShadow = 32)
        31 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 44, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 30)
        32 -> glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 26, fgGlow = 24, fgShadow = 44)
        33 -> glassTone(IconTone.FG_ORIGINAL, fgEmboss = 36, fgGlow = 60, fgShadow = 56)
        34 -> glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 20, fgShadow = 40)
        35 -> glassTone(IconTone.FG_PHOSPHOR, fgTint = 48, fgGlow = 44, fgShadow = 0)
        36 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 34, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 28)
        37 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 40)
        38 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 38, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 42)
        39 -> glassTone(IconTone.FG_DEBOSSED, fgTint = 34, fgShadow = 44, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 24)
        40 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 34)
        41 -> glassTone(IconTone.FG_MONO_CHARCOAL, fgEmboss = 22, fgShadow = 32)
        42 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 30, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 36)
        43 -> glassTone(IconTone.FG_MONO_CHARCOAL, fgEmboss = 20, fgShadow = 26)
        44 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 24)
        45 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 24)
        46 -> glassTone(IconTone.FG_ORIGINAL, fgEmboss = 24, fgShadow = 42)
        47 -> glassTone(IconTone.FG_ORIGINAL, fgGlow = 34, fgShadow = 36)
        48 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 28, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 28)
        49 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 22, colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 40)
        50 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 26, colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 32)
        51 -> glassTone(IconTone.FG_ORIGINAL, fgEmboss = 26, fgShadow = 44)
        52 -> glassTone(IconTone.FG_ORIGINAL, fgShadow = 32)
        else -> curTone
    }
    }.copy(
        brightness = curTone.brightness,
        warmth = curTone.warmth,
        saturation = curTone.saturation,
        contrast = curTone.contrast,
        scale = curTone.scale,
        official = curTone.official,
        local = curTone.local,
    )
    return preset to nextTone
}

internal fun applyStylizedVariantDefaults(
    curBackdrop: IconBackdrop,
    variant: Int,
    curTone: IconTone,
): Pair<IconBackdrop, IconTone> {
    val nextBd = curBackdrop.copy(plateVariant = variant)
    val nextTone = when (curBackdrop.style) {
        IconBackdrop.STYLE_KEYCAP -> when (variant) {
            1 -> curTone.copy(fgStyle = IconTone.FG_DEBOSSED, fgTint = 62, fgGlow = 0, fgShadow = 26)
            2 -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 36)
            3 -> curTone.copy(fgStyle = IconTone.FG_MONO_WHITE, fgGlow = 0, fgShadow = 32)
            else -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 48)
        }
        IconBackdrop.STYLE_BEZEL -> when (variant) {
            1 -> curTone.copy(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFDCE4EE.toInt(), fgSecondaryColor = 0xFF5A6373.toInt(), fgTint = 56, fgGlow = 0, fgShadow = 68)
            2 -> curTone.copy(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFFAD9CE.toInt(), fgSecondaryColor = 0xFF9E5E52.toInt(), fgTint = 56, fgGlow = 0, fgShadow = 68)
            3 -> curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = 64)
            else -> curTone.copy(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgTint = 56, fgGlow = 0, fgShadow = 68)
        }
        IconBackdrop.STYLE_POP -> when (variant) {
            1 -> curTone.copy(fgStyle = IconTone.FG_MONO_CHARCOAL, fgEmboss = 0, fgGlow = 0, fgShadow = 0)
            else -> curTone.copy(fgStyle = IconTone.FG_INK_OUTLINE, fgTint = 56, fgGlow = 0, fgShadow = 0)
        }
        IconBackdrop.STYLE_COIN -> when (variant) {
            1 -> curTone.copy(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgTint = 58, fgGlow = 0, fgShadow = 68)
            else -> curTone.copy(fgStyle = IconTone.FG_METAL_RELIEF, fgCustomColor = 0xFFEFF4FA.toInt(), fgSecondaryColor = 0xFF7D889B.toInt(), fgTint = 58, fgGlow = 0, fgShadow = 68)
        }
        IconBackdrop.STYLE_CRT -> curTone.copy(fgStyle = IconTone.FG_PHOSPHOR, fgTint = 48, fgGlow = 42, fgShadow = 0)
        IconBackdrop.STYLE_SCULPT -> curTone.copy(
            fgStyle = if (variant == 1) IconTone.FG_ORIGINAL else IconTone.FG_DEBOSSED,
            fgTint = 56, fgGlow = 0, fgShadow = 32,
        )
        else -> curTone
    }
    return nextBd to nextTone
}

internal data class BackdropShape(val label: String, val corner: Int, val squircle: Boolean = false)

internal val CORNER_PRESETS = listOf(
    BackdropShape("直角", 0),
    BackdropShape("小圆角", 14),
    BackdropShape("超椭圆", 25, squircle = true),
    BackdropShape("正圆", 50),
)

internal val SIZE_QUICK_PRESETS = listOf(70, 80, 90, 95, 100)

internal enum class GlassLookCategory(val label: String) {
    ALL("全部"),
    SHAPED("异形"),
    FESTIVE("喜庆"),
    JEWEL("玉瓷"),
    MATERIAL("材质"),
    HARDWARE("器物"),
    CRAFT("艺韵"),
    GLASS("通透"),
    DARK("暗夜"),
    SOLID("纯彩"),
    WIREFRAME("线框"),
    FRAMELESS("无底"),
}

internal data class GlassLookPreset(
    val id: String,
    val name: String,
    val category: GlassLookCategory,
    val backdrop: IconBackdrop,
    val tone: IconTone,
    val darkCardStage: Boolean = true,
) {
    fun matches(curBackdrop: IconBackdrop, curTone: IconTone): Boolean {
        if (!backdrop.matchesPreset(curBackdrop)) return false
        val expectedFg = tone.fgStyle
        val actualFg = if (curBackdrop.isGlass() && expectedFg == IconTone.FG_FROSTED_WHITE &&
            curTone.fgStyle == IconTone.FG_AUTO
        ) {
            IconTone.FG_FROSTED_WHITE
        } else {
            curTone.fgStyle
        }
        val colorMatch = when (expectedFg) {
            IconTone.FG_MONO_CUSTOM, IconTone.FG_OUTLINE_CUSTOM ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgTint == tone.fgTint
            IconTone.FG_DUOTONE, IconTone.FG_METAL_RELIEF,
            IconTone.FG_DUOTONE_REMAP, IconTone.FG_METAL_REMAP, IconTone.FG_ACCENT_REMAP,
            IconTone.FG_STICKER_BORDER, IconTone.FG_DOT_MATRIX ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor && curTone.fgTint == tone.fgTint
            IconTone.FG_OUTLINE_BRAND, IconTone.FG_OUTLINE_WHITE,
            IconTone.FG_INK_OUTLINE, IconTone.FG_DEBOSSED, IconTone.FG_PHOSPHOR, IconTone.FG_LINE_NEON ->
                curTone.fgTint == tone.fgTint &&
                    (expectedFg != IconTone.FG_LINE_NEON || tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_MINIMAL_IOS18 ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_LIQUID_GLASS ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_NEON_GLASS ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER ||
                        (curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor))
            IconTone.FG_VOXEL_Y2K ->
                curTone.fgTint == tone.fgTint &&
                    (tone.colorHarmony != IconTone.HARMONY_WALLPAPER || curTone.fgCustomColor == tone.fgCustomColor)
            IconTone.FG_SDF_RELIGHT, IconTone.FG_CEL_GOUACHE ->
                curTone.fgTint == tone.fgTint
            IconTone.FG_EXTRUDE_3D ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgTint == tone.fgTint
            IconTone.FG_RISOGRAPH, IconTone.FG_HALFTONE_DITHER, IconTone.FG_GRADIENT_MAP ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor && curTone.fgTint == tone.fgTint
            else -> true
        }
        val harmonyExtraMatch = when (tone.colorHarmony) {
            IconTone.HARMONY_SPLIT_TONE ->
                curTone.fgCustomColor == tone.fgCustomColor && curTone.fgSecondaryColor == tone.fgSecondaryColor
            IconTone.HARMONY_HUE_SHIFT ->
                curTone.fgCustomColor == tone.fgCustomColor
            else -> true
        }
        val harmonyMatch = curTone.colorHarmony == tone.colorHarmony &&
            (tone.colorHarmony == IconTone.HARMONY_NONE || curTone.colorHarmonyStrength == tone.colorHarmonyStrength) &&
            harmonyExtraMatch
        return actualFg == expectedFg &&
            curTone.preShadows == tone.preShadows &&
            curTone.effectMix == tone.effectMix &&
            curTone.fgOpacity == tone.fgOpacity &&
            curTone.fgEmboss == tone.fgEmboss &&
            curTone.fgGlow == tone.fgGlow &&
            curTone.fgShadow == tone.fgShadow &&
            colorMatch && harmonyMatch
    }

    fun applyTo(curBackdrop: IconBackdrop, curTone: IconTone): Pair<IconBackdrop, IconTone> {
        val nextBd = backdrop.copy(official = curBackdrop.official, local = curBackdrop.local)
        val nextTone = tone.copy(
            brightness = curTone.brightness,
            warmth = curTone.warmth,
            saturation = curTone.saturation,
            contrast = curTone.contrast,
            scale = curTone.scale,
            official = curTone.official,
            local = curTone.local,
        )
        return nextBd to nextTone
    }
}

private fun glassTone(
    fgStyle: Int,
    fgOpacity: Int = 100,
    fgTint: Int = IconTone.DEFAULT_FG_TINT,
    fgCustomColor: Int = IconBackdrop.DEFAULT_CUSTOM_COLOR,
    fgSecondaryColor: Int = IconTone.DEFAULT_FG_SECONDARY_COLOR,
    fgEmboss: Int = 0,
    fgGlow: Int = 0,
    fgShadow: Int = IconTone.FG_SHADOW_AUTO,
    colorHarmony: Int = IconTone.HARMONY_NONE,
    colorHarmonyStrength: Int = 0,
): IconTone = IconTone.DEFAULT.copy(
    fgStyle = fgStyle,
    fgOpacity = fgOpacity,
    fgTint = fgTint,
    fgCustomColor = fgCustomColor,
    fgSecondaryColor = fgSecondaryColor,
    fgEmboss = fgEmboss,
    fgGlow = fgGlow,
    fgShadow = fgShadow,
    colorHarmony = colorHarmony,
    colorHarmonyStrength = colorHarmonyStrength,
)

internal val GLASS_LOOK_PRESETS = listOf(
    // 异形 (6 - 非方形轮廓高定底板)
    GlassLookPreset("plate_wax_seal_gold", "火漆金印", GlassLookCategory.SHAPED, IconBackdrop.PLATE_WAX_SEAL_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFF5DA8D.toInt(), fgSecondaryColor = 0xFF8D5C19.toInt(), fgShadow = 64), darkCardStage = true),
    GlassLookPreset("plate_wax_seal_ivory", "火漆压纹", GlassLookCategory.SHAPED, IconBackdrop.PLATE_WAX_SEAL_IVORY, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 32, fgShadow = 60), darkCardStage = true),
    GlassLookPreset("plate_octagon_jade", "八角玉雕", GlassLookCategory.SHAPED, IconBackdrop.PLATE_OCTAGON_JADE, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 62, fgCustomColor = 0xFFD4AB54.toInt(), fgSecondaryColor = 0xFF6B4412.toInt(), fgShadow = 52), darkCardStage = false),
    GlassLookPreset("plate_cloud_silicone", "云朵软胶", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CLOUD_SILICONE, glassTone(IconTone.FG_DEBOSSED, fgTint = 48, fgShadow = 38, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 44), darkCardStage = false),
    GlassLookPreset("plate_cloud_tinted", "云朵随色", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CLOUD_TINTED, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 30, fgShadow = 38), darkCardStage = true),
    GlassLookPreset("plate_vintage_ticket", "复古票根", GlassLookCategory.SHAPED, IconBackdrop.PLATE_VINTAGE_TICKET, glassTone(IconTone.FG_ORIGINAL, fgShadow = 38, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 48), darkCardStage = false),
    GlassLookPreset("plate_camera_lens", "莱卡镜头", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CAMERA_LENS, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 32, fgGlow = 28, fgShadow = 60), darkCardStage = true),
    GlassLookPreset("plate_camera_silver", "镜头银标", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CAMERA_SILVER, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFE2EAF5.toInt(), fgSecondaryColor = 0xFF6E7B91.toInt(), fgShadow = 62), darkCardStage = true),
    GlassLookPreset("plate_biscuit_cocoa", "黄油曲奇", GlassLookCategory.SHAPED, IconBackdrop.PLATE_BISCUIT_COCOA, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 62, fgCustomColor = 0xFF8C5030.toInt(), fgSecondaryColor = 0xFF240E05.toInt(), fgShadow = 46), darkCardStage = false),
    GlassLookPreset("plate_biscuit_icing", "糖霜曲奇", GlassLookCategory.SHAPED, IconBackdrop.PLATE_BISCUIT_ICING, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 98, fgEmboss = 44, fgShadow = 68), darkCardStage = false),
    GlassLookPreset("plate_cat_ear_pink", "猫耳甜粉", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CAT_EAR_PINK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 44, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 30), darkCardStage = false),
    GlassLookPreset("plate_cat_ear_tinted", "猫耳随色", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CAT_EAR_TINTED, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 98, fgEmboss = 36, fgShadow = 58), darkCardStage = true),
    // 喜庆 (6 - 中国红高定特调)
    GlassLookPreset("plate_cinnabar_gold", "朱漆鎏金", GlassLookCategory.FESTIVE, IconBackdrop.PLATE_CINNABAR_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFF7DF9A.toInt(), fgSecondaryColor = 0xFF94631D.toInt(), fgShadow = 66), darkCardStage = true),
    GlassLookPreset("plate_cinnabar_ivory", "朱漆玉白", GlassLookCategory.FESTIVE, IconBackdrop.PLATE_CINNABAR_IVORY, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 36, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("plate_brocade_gold", "红锦绣金", GlassLookCategory.FESTIVE, IconBackdrop.PLATE_BROCADE_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 54, fgCustomColor = 0xFFF5D88B.toInt(), fgSecondaryColor = 0xFF8E5B1A.toInt(), fgShadow = 58), darkCardStage = true),
    GlassLookPreset("plate_agate_gold", "红玛瑙金", GlassLookCategory.FESTIVE, IconBackdrop.PLATE_AGATE_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFBE8A6.toInt(), fgSecondaryColor = 0xFF9A661C.toInt(), fgShadow = 54), darkCardStage = true),
    GlassLookPreset("plate_xuan_gold", "洒金金印", GlassLookCategory.FESTIVE, IconBackdrop.PLATE_XUAN_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFCE9A8.toInt(), fgSecondaryColor = 0xFF9A681D.toInt(), fgShadow = 48), darkCardStage = true),
    GlassLookPreset("plate_xuan_papercut", "红宣剪纸", GlassLookCategory.FESTIVE, IconBackdrop.PLATE_XUAN_PAPERCUT, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 98, fgEmboss = 18, fgShadow = 36), darkCardStage = true),
    // 玉瓷 (10 - 螺钿、青花、玉石与珠宝特调)
    GlassLookPreset("plate_mop_silver", "螺钿银光", GlassLookCategory.JEWEL, IconBackdrop.PLATE_MOTHER_OF_PEARL_SILVER, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFE2EAF5.toInt(), fgSecondaryColor = 0xFF6E7B91.toInt(), fgShadow = 64), darkCardStage = true),
    GlassLookPreset("plate_mop_neon", "螺钿霓虹", GlassLookCategory.JEWEL, IconBackdrop.PLATE_MOTHER_OF_PEARL_NEON, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 38, fgGlow = 68, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("plate_porcelain_blue", "青花瓷韵", GlassLookCategory.JEWEL, IconBackdrop.PLATE_PORCELAIN_BLUE, glassTone(IconTone.FG_MONO_CUSTOM, fgTint = 74, fgCustomColor = 0xFF1E40AF.toInt(), fgEmboss = 26, fgShadow = 32), darkCardStage = false),
    GlassLookPreset("plate_porcelain_color", "青花原彩", GlassLookCategory.JEWEL, IconBackdrop.PLATE_PORCELAIN_COLOR, glassTone(IconTone.FG_ORIGINAL, fgShadow = 44, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 38), darkCardStage = false),
    GlassLookPreset("plate_jade_white", "冰种白玉", GlassLookCategory.JEWEL, IconBackdrop.PLATE_JADE_WHITE, glassTone(IconTone.FG_TINTED_GLASS, fgOpacity = 92, fgShadow = 22, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 28), darkCardStage = false),
    GlassLookPreset("plate_jade_gold", "白玉鎏金", GlassLookCategory.JEWEL, IconBackdrop.PLATE_JADE_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFE0BC6B.toInt(), fgSecondaryColor = 0xFF7A4F16.toInt(), fgShadow = 54), darkCardStage = false),
    GlassLookPreset("plate_emerald_gold", "帝王翡翠", GlassLookCategory.JEWEL, IconBackdrop.PLATE_EMERALD_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFF7DF9A.toInt(), fgSecondaryColor = 0xFF8E5F1B.toInt(), fgShadow = 56), darkCardStage = true),
    GlassLookPreset("plate_lapis_gold", "青金星辉", GlassLookCategory.JEWEL, IconBackdrop.PLATE_LAPIS_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFAE49C.toInt(), fgSecondaryColor = 0xFF96651A.toInt(), fgShadow = 60), darkCardStage = true),
    GlassLookPreset("plate_lapis_frost", "霜边青金", GlassLookCategory.JEWEL, IconBackdrop.PLATE_LAPIS_FROST, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFAE49C.toInt(), fgSecondaryColor = 0xFF96651A.toInt(), fgShadow = 60), darkCardStage = true),
    GlassLookPreset("plate_mop_gold_flakes", "金箔黑漆", GlassLookCategory.JEWEL, IconBackdrop.PLATE_MOP_GOLD_FLAKES, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFE2EAF5.toInt(), fgSecondaryColor = 0xFF6E7B91.toInt(), fgShadow = 62), darkCardStage = true),
    GlassLookPreset("plate_rose_quartz_gold", "粉晶玫金", GlassLookCategory.JEWEL, IconBackdrop.PLATE_ROSE_QUARTZ_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 62, fgCustomColor = 0xFFB86F6E.toInt(), fgSecondaryColor = 0xFF4D1E22.toInt(), fgShadow = 60), darkCardStage = false),
    GlassLookPreset("plate_rose_quartz_color", "粉晶甜彩", GlassLookCategory.JEWEL, IconBackdrop.PLATE_ROSE_QUARTZ_COLOR, glassTone(IconTone.FG_ORIGINAL, fgShadow = 46, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 34), darkCardStage = false),
    // 材质 (14 - AI 实拍触感底板)
    GlassLookPreset("plate_wool_felt", "羊毛毡贴布", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WOOL_FELT, glassTone(IconTone.FG_DEBOSSED, fgTint = 56, fgShadow = 28, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 56), darkCardStage = false),
    GlassLookPreset("plate_wool_tinted", "毛绒随色", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WOOL_TINTED, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 28, fgShadow = 34), darkCardStage = true),
    GlassLookPreset("plate_resin_flower", "干花滴胶", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_RESIN_FLOWER, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 45), darkCardStage = false),
    GlassLookPreset("plate_stoneware", "釉下软陶", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_STONEWARE, glassTone(IconTone.FG_DEBOSSED, fgTint = 58, fgShadow = 26, colorHarmony = IconTone.HARMONY_WARM_AUTUMN, colorHarmonyStrength = 58), darkCardStage = false),
    GlassLookPreset("plate_leather_gold", "真皮烫金", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_LEATHER_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgShadow = 68), darkCardStage = true),
    GlassLookPreset("plate_leather_emboss", "真皮压印", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_LEATHER_EMBOSS, glassTone(IconTone.FG_DEBOSSED, fgTint = 62, fgShadow = 62, colorHarmony = IconTone.HARMONY_WARM_AUTUMN, colorHarmonyStrength = 52), darkCardStage = true),
    GlassLookPreset("plate_carbon_titanium", "锻碳冷钛", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CARBON_TITANIUM, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFE4ECF5.toInt(), fgSecondaryColor = 0xFF525D70.toInt(), fgGlow = 22, fgShadow = 64), darkCardStage = true),
    GlassLookPreset("plate_carbon_neon", "锻碳霓虹", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CARBON_NEON, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 38, fgGlow = 62, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("plate_carbon_raindrops", "雨滴锻碳", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CARBON_RAINDROPS, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 34, fgGlow = 48, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("plate_carbon_holo", "幻彩黑曜", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CARBON_HOLO, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFF4F8FD.toInt(), fgSecondaryColor = 0xFF606D82.toInt(), fgShadow = 64), darkCardStage = true),
    GlassLookPreset("plate_vinyl_record", "复古黑胶", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_VINYL_RECORD, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 26, fgGlow = 30, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("plate_walnut_brass", "胡桃镶铜", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WALNUT_BRASS, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFEBC982.toInt(), fgSecondaryColor = 0xFF7A501E.toInt(), fgShadow = 64), darkCardStage = true),
    GlassLookPreset("plate_denim_white", "丹宁白绣", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_DENIM_WHITE, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 30, fgShadow = 52), darkCardStage = true),
    GlassLookPreset("plate_denim_color", "丹宁原彩", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_DENIM_COLOR, glassTone(IconTone.FG_DEBOSSED, fgTint = 48, fgShadow = 50, colorHarmony = IconTone.HARMONY_WARM_AUTUMN, colorHarmonyStrength = 40), darkCardStage = true),
    GlassLookPreset("plate_frosted_ice", "冰晶霜雕", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_FROSTED_ICE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 48, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 34), darkCardStage = false),
    GlassLookPreset("plate_hammered_copper", "锤纹古铜", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_HAMMERED_COPPER, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFCE6B2.toInt(), fgSecondaryColor = 0xFF8B5720.toInt(), fgShadow = 64), darkCardStage = true),
    GlassLookPreset("plate_terrazzo", "意式水磨", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_TERRAZZO, glassTone(IconTone.FG_DEBOSSED, fgTint = 38, fgShadow = 42, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 36), darkCardStage = false),
    GlassLookPreset("plate_bamboo_weave", "和风竹编", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_BAMBOO_WEAVE, glassTone(IconTone.FG_MONO_CUSTOM, fgTint = 74, fgCustomColor = 0xFF2A231E.toInt(), fgEmboss = 22, fgShadow = 32), darkCardStage = false),
    // 器物 (11)
    GlassLookPreset("keycap_dark", "暗黑黑键", GlassLookCategory.HARDWARE, IconBackdrop.KEYCAP_DARK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 48), darkCardStage = true),
    GlassLookPreset("keycap_cream", "复古奶键", GlassLookCategory.HARDWARE, IconBackdrop.KEYCAP_CREAM, glassTone(IconTone.FG_DEBOSSED, fgTint = 62, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("keycap_ice", "冰透键帽", GlassLookCategory.HARDWARE, IconBackdrop.KEYCAP_ICE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 36), darkCardStage = false),
    GlassLookPreset("keycap_twotone", "撞色键帽", GlassLookCategory.HARDWARE, IconBackdrop.KEYCAP_TWOTONE, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("bezel_gold", "精工黑金", GlassLookCategory.HARDWARE, IconBackdrop.BEZEL_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgShadow = 68), darkCardStage = true),
    GlassLookPreset("bezel_titanium", "冷钛表圈", GlassLookCategory.HARDWARE, IconBackdrop.BEZEL_TITANIUM, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFDCE4EE.toInt(), fgSecondaryColor = 0xFF5A6373.toInt(), fgShadow = 68), darkCardStage = true),
    GlassLookPreset("bezel_rose_gold", "玫瑰金瓷", GlassLookCategory.HARDWARE, IconBackdrop.BEZEL_ROSE_GOLD, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFAD9CE.toInt(), fgSecondaryColor = 0xFF9E5E52.toInt(), fgShadow = 68), darkCardStage = true),
    GlassLookPreset("bezel_steel", "精钢原彩", GlassLookCategory.HARDWARE, IconBackdrop.BEZEL_STEEL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 64), darkCardStage = true),
    GlassLookPreset("coin_medallion", "滚边银徽", GlassLookCategory.HARDWARE, IconBackdrop.COIN_MEDALLION, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFEFF4FA.toInt(), fgSecondaryColor = 0xFF7D889B.toInt(), fgShadow = 68), darkCardStage = true),
    GlassLookPreset("retro_cartridge", "复古卡带", GlassLookCategory.HARDWARE, IconBackdrop.RETRO_CARTRIDGE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 44), darkCardStage = false),
    GlassLookPreset("crt_display", "荧光机匣", GlassLookCategory.HARDWARE, IconBackdrop.CRT_DISPLAY, glassTone(IconTone.FG_PHOSPHOR, fgTint = 48, fgGlow = 42, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("plate_pcb_cyber", "拆机赛博", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_PCB_CYBER, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 36, fgGlow = 58, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("plate_pcb_titanium", "拆机冷钛", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_PCB_TITANIUM, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFF4F8FD.toInt(), fgSecondaryColor = 0xFF606D82.toInt(), fgGlow = 18, fgShadow = 64), darkCardStage = true),
    GlassLookPreset("plate_anodized_alu", "精工铝牌", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_ANODIZED_ALU, glassTone(IconTone.FG_DEBOSSED, fgTint = 34, fgShadow = 44, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 24), darkCardStage = false),
    GlassLookPreset("plate_brick_tinted", "积木随色", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_BRICK_TINTED, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 98, fgEmboss = 38, fgShadow = 60), darkCardStage = true),
    // 艺韵 (5)
    GlassLookPreset("pop_comic", "波普漫卡", GlassLookCategory.CRAFT, IconBackdrop.POP_COMIC, glassTone(IconTone.FG_INK_OUTLINE, fgTint = 56, fgShadow = 0), darkCardStage = false),
    GlassLookPreset("pop_newspaper", "复古报刊", GlassLookCategory.CRAFT, IconBackdrop.POP_NEWSPAPER, glassTone(IconTone.FG_MONO_CHARCOAL, fgShadow = 0), darkCardStage = false),
    GlassLookPreset("polaroid_frame", "胶片画框", GlassLookCategory.CRAFT, IconBackdrop.POLAROID_FRAME, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 72), darkCardStage = false),
    GlassLookPreset("postage_stamp", "齿孔邮票", GlassLookCategory.CRAFT, IconBackdrop.POSTAGE_STAMP, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 64), darkCardStage = false),
    GlassLookPreset("soft_sculpt", "陶瓷软雕", GlassLookCategory.CRAFT, IconBackdrop.SOFT_SCULPT, glassTone(IconTone.FG_DEBOSSED, fgTint = 56, fgShadow = 32), darkCardStage = false),
    // 通透 (15)
    GlassLookPreset("glass_crystal_bubble", "水滴晶玻", GlassLookCategory.GLASS, IconBackdrop.CRYSTAL_BUBBLE_GLASS, glassTone(IconTone.FG_ORIGINAL, fgShadow = 14), darkCardStage = false),
    GlassLookPreset("glass_crystal_bubble_clear", "冰透水枕", GlassLookCategory.GLASS, IconBackdrop.CRYSTAL_BUBBLE_CLEAR, glassTone(IconTone.FG_ORIGINAL, fgShadow = 18), darkCardStage = true),
    GlassLookPreset("glass_dew_dome", "露珠穹顶", GlassLookCategory.GLASS, IconBackdrop.DEW_DROP_GLASS, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 14, fgShadow = 34), darkCardStage = true),
    GlassLookPreset("glass_dew_clear", "晨霜露珠", GlassLookCategory.GLASS, IconBackdrop.DEW_DROP_GLASS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 30, fgShadow = 36), darkCardStage = true),
    GlassLookPreset("glass_prism_crystal", "棱镜色散", GlassLookCategory.GLASS, IconBackdrop.PRISM_CRYSTAL_GLASS, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 12, fgShadow = 30), darkCardStage = true),
    GlassLookPreset("glass_prism_frost", "冰棱霜雕", GlassLookCategory.GLASS, IconBackdrop.PRISM_CRYSTAL_GLASS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 36, fgShadow = 36), darkCardStage = true),
    GlassLookPreset("glass_sun_window", "暖阳窗棂", GlassLookCategory.GLASS, IconBackdrop.SUN_WINDOW_PLATE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 22, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 36), darkCardStage = false),
    GlassLookPreset("glass_opal_pearl", "贝母流光", GlassLookCategory.GLASS, IconBackdrop.OPAL_PEARL_GLASS, glassTone(IconTone.FG_ORIGINAL, fgShadow = 20, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 24), darkCardStage = false),
    GlassLookPreset("glass_amber_caustic", "琥珀流金", GlassLookCategory.GLASS, IconBackdrop.AMBER_CAUSTIC_GLASS, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 14, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("glass_amber_gold", "蜜珀鎏金", GlassLookCategory.GLASS, IconBackdrop.AMBER_CAUSTIC_GLASS, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 56, fgCustomColor = 0xFFFFE59E.toInt(), fgSecondaryColor = 0xFF9A6218.toInt(), fgEmboss = 36, fgShadow = 42), darkCardStage = true),
    GlassLookPreset("acrylic_neon", "导光灯牌", GlassLookCategory.GLASS, IconBackdrop.ACRYLIC_NEON, glassTone(IconTone.FG_ORIGINAL, fgGlow = 32, fgShadow = 46), darkCardStage = true),
    GlassLookPreset("acrylic_full_rim", "霓虹灯框", GlassLookCategory.GLASS, IconBackdrop.ACRYLIC_FULL_RIM, glassTone(IconTone.FG_ORIGINAL, fgGlow = 36, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("ice_prism", "棱镜冰砖", GlassLookCategory.GLASS, IconBackdrop.ICE_PRISM, glassTone(IconTone.FG_ORIGINAL, fgShadow = 48), darkCardStage = true),
    GlassLookPreset("liquid_ice", "液态冰晶", GlassLookCategory.GLASS, IconBackdrop.HYPER_GLASS, glassTone(IconTone.FG_FROSTED_WHITE), darkCardStage = true),
    GlassLookPreset("crystal_caustics", "水晶焦散", GlassLookCategory.GLASS, IconBackdrop.CRYSTAL_CAUSTICS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 58, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("aurora_glass", "极光琉璃", GlassLookCategory.GLASS, IconBackdrop.AURORA_GLASS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 28, fgShadow = 34), darkCardStage = true),
    GlassLookPreset("dual_peach_cyan", "桃青流光", GlassLookCategory.GLASS, IconBackdrop.DUAL_PEACH_CYAN_GLASS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 26, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("ag_frost_glass", "AG 雾面玻", GlassLookCategory.GLASS, IconBackdrop.AG_FROST_GLASS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 28, fgShadow = 46), darkCardStage = true),
    GlassLookPreset("tinted_brand", "霓彩琉璃", GlassLookCategory.GLASS, IconBackdrop.TINTED_BRAND_GLASS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 24, fgShadow = 34), darkCardStage = true),
    GlassLookPreset("amber_glass", "暖珀流金", GlassLookCategory.GLASS, IconBackdrop.AMBER_GLASS, glassTone(IconTone.FG_FROSTED_WHITE, fgEmboss = 26, fgShadow = 36), darkCardStage = true),
    GlassLookPreset("clear_original", "清透原彩", GlassLookCategory.GLASS, IconBackdrop.CLEAR_GLASS, glassTone(IconTone.FG_ORIGINAL), darkCardStage = true),
    GlassLookPreset("frost_glass", "乳霜磨砂", GlassLookCategory.GLASS, IconBackdrop.FROST_GLASS, glassTone(IconTone.FG_ORIGINAL, fgShadow = 22), darkCardStage = false),
    GlassLookPreset("film_frost", "日系胶片", GlassLookCategory.GLASS, IconBackdrop.FILM_FROST_GLASS, glassTone(IconTone.FG_ORIGINAL, fgShadow = 22, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 78), darkCardStage = false),
    // 暗夜 (11)
    GlassLookPreset("glass_liquid_chrome", "液银流框", GlassLookCategory.DARK, IconBackdrop.LIQUID_CHROME_PLATE, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 20, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("glass_liquid_silver", "液银浮雕", GlassLookCategory.DARK, IconBackdrop.LIQUID_CHROME_PLATE, glassTone(IconTone.FG_METAL_RELIEF, fgTint = 58, fgCustomColor = 0xFFF8FAFC.toInt(), fgSecondaryColor = 0xFF4E5B70.toInt(), fgEmboss = 46, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("smoke_glass", "烟熏暗玻", GlassLookCategory.DARK, IconBackdrop.SMOKE_GLASS, glassTone(IconTone.FG_FROSTED_WHITE), darkCardStage = true),
    GlassLookPreset("obsidian_glow", "黑曜流光", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 58), darkCardStage = true),
    GlassLookPreset("obsidian_gold", "黑曜鎏金", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_GOLD, glassTone(IconTone.FG_MONO_CUSTOM, fgTint = 68, fgCustomColor = 0xFFE9C46A.toInt(), fgEmboss = 42, fgGlow = 24, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("brushed_titanium", "拉丝钛金", GlassLookCategory.DARK, IconBackdrop.BRUSHED_TITANIUM, glassTone(IconTone.FG_DUOTONE, fgTint = 52, fgCustomColor = 0xFFF1F5F9.toInt(), fgSecondaryColor = 0xFF64748B.toInt(), fgEmboss = 48, fgShadow = 42), darkCardStage = true),
    GlassLookPreset("liquid_chrome", "液态铬银", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_MONO, glassTone(IconTone.FG_DUOTONE, fgTint = 48, fgCustomColor = 0xFFFFFFFF.toInt(), fgSecondaryColor = 0xFF94A3B8.toInt(), fgEmboss = 56, fgGlow = 18, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("carbon_neon", "碳纤霓虹", GlassLookCategory.DARK, IconBackdrop.CARBON_DARK, glassTone(IconTone.FG_ORIGINAL, fgGlow = 56, fgShadow = 34), darkCardStage = true),
    GlassLookPreset("neon_frame", "霓虹细框", GlassLookCategory.DARK, IconBackdrop.NEON_FRAME, glassTone(IconTone.FG_ORIGINAL, fgGlow = 32, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("minimal_frame", "极简霜框", GlassLookCategory.DARK, IconBackdrop.MINIMAL_FRAME, glassTone(IconTone.FG_FROSTED_WHITE, fgShadow = 26), darkCardStage = true),
    GlassLookPreset("obsidian_white", "暗夜纯白", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_MONO, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgShadow = 45), darkCardStage = true),
    // 纯彩 (7)
    GlassLookPreset("ceramic_white", "纯白陶瓷", GlassLookCategory.SOLID, IconBackdrop.CERAMIC_SQUIRCLE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 18), darkCardStage = false),
    GlassLookPreset("morandi_ceramic", "莫兰迪瓷", GlassLookCategory.SOLID, IconBackdrop.MORANDI_CERAMIC, glassTone(IconTone.FG_ORIGINAL, fgShadow = 20, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 76), darkCardStage = false),
    GlassLookPreset("pastel_soft", "柔彩淡雅", GlassLookCategory.SOLID, IconBackdrop.PASTEL_SQUIRCLE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 16), darkCardStage = false),
    GlassLookPreset("vivid_brand", "全彩渐变", GlassLookCategory.SOLID, IconBackdrop.VIVID_BRAND, glassTone(IconTone.FG_AUTO, fgEmboss = 24, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("light_mix", "浅色混搭", GlassLookCategory.SOLID, IconBackdrop.LIGHT_ADAPTIVE, glassTone(IconTone.FG_AUTO, fgEmboss = 18, fgShadow = 22), darkCardStage = false),
    GlassLookPreset("monet_plate", "莫奈雾蓝", GlassLookCategory.SOLID, IconBackdrop.MONET_PLATE, glassTone(IconTone.FG_MONO_WHITE, fgEmboss = 26, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("sage_plate", "莫奈鼠尾草", GlassLookCategory.SOLID, IconBackdrop.SAGE_PLATE, glassTone(IconTone.FG_MONO_WHITE, fgEmboss = 26, fgShadow = 24), darkCardStage = false),
    // 线框 (3)
    GlassLookPreset("wire_cyber", "赛博线框", GlassLookCategory.WIREFRAME, IconBackdrop.WIRE_CYBER_FRAME, glassTone(IconTone.FG_OUTLINE_BRAND, fgTint = 48, fgGlow = 64, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("wire_glass_white", "冰晶白线", GlassLookCategory.WIREFRAME, IconBackdrop.WIRE_GLASS_SHELL, glassTone(IconTone.FG_OUTLINE_WHITE, fgTint = 44, fgGlow = 26, fgShadow = 22), darkCardStage = true),
    GlassLookPreset("bare_neon_wire", "无底霓线", GlassLookCategory.WIREFRAME, IconBackdrop.NONE, glassTone(IconTone.FG_OUTLINE_BRAND, fgTint = 52, fgGlow = 76, fgShadow = 0), darkCardStage = true),
    // 无底 (6)
    GlassLookPreset("bare_original", "无底原彩", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("bare_frosted", "无底霜白", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_FROSTED_WHITE, fgOpacity = 100, fgEmboss = 36, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("bare_white", "无底纯白", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 100, fgEmboss = 48, fgShadow = 35), darkCardStage = true),
    GlassLookPreset("bare_charcoal", "无底深炭", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_MONO_CHARCOAL, fgOpacity = 100, fgEmboss = 30, fgShadow = 18), darkCardStage = false),
    GlassLookPreset("bare_neon", "无底霓虹", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL, fgOpacity = 100, fgEmboss = 28, fgGlow = 72, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("bare_monet", "无底莫奈", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_MONO_CUSTOM, fgTint = 56, fgCustomColor = 0xFF5B8DEF.toInt(), fgOpacity = 100, fgEmboss = 50, fgGlow = 0, fgShadow = 28), darkCardStage = false),
    // 第 4 批跨包复用 (12)
    GlassLookPreset("plate_blueprint_grid", "工程蓝图", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_BLUEPRINT_GRID, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 26, fgGlow = 24, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("plate_neon_brick", "霓虹暗砖", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_NEON_BRICK, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 36, fgGlow = 60, fgShadow = 56), darkCardStage = true),
    GlassLookPreset("plate_chalk_slate", "复古黑板", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CHALK_SLATE, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgEmboss = 20, fgShadow = 40), darkCardStage = true),
    GlassLookPreset("plate_oscilloscope_crt", "示波器屏", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_OSCILLOSCOPE_CRT, glassTone(IconTone.FG_PHOSPHOR, fgTint = 48, fgGlow = 44, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("plate_grid_notebook", "手账方格", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_GRID_NOTEBOOK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 34, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 28), darkCardStage = false),
    GlassLookPreset("plate_cork_board", "软木公告", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CORK_BOARD, glassTone(IconTone.FG_ORIGINAL, fgShadow = 40), darkCardStage = false),
    GlassLookPreset("plate_kraft_journal", "牛皮手账", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_KRAFT_JOURNAL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 38, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 42), darkCardStage = false),
    GlassLookPreset("plate_suitcase_ribbed", "铝箱凹凸", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_SUITCASE_RIBBED, glassTone(IconTone.FG_DEBOSSED, fgTint = 34, fgShadow = 44, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 24), darkCardStage = false),
    GlassLookPreset("plate_floppy_disk", "3.5寸软盘", GlassLookCategory.SHAPED, IconBackdrop.PLATE_FLOPPY_DISK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 34), darkCardStage = false),
    GlassLookPreset("plate_mac_bezel", "1984机壳", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_MAC_BEZEL, glassTone(IconTone.FG_MONO_CHARCOAL, fgEmboss = 22, fgShadow = 32), darkCardStage = false),
    GlassLookPreset("plate_tractor_paper", "打孔连纸", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_TRACTOR_PAPER, glassTone(IconTone.FG_ORIGINAL, fgShadow = 30, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 36), darkCardStage = false),
    GlassLookPreset("plate_classic_window", "经典窗口", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CLASSIC_WINDOW, glassTone(IconTone.FG_MONO_CHARCOAL, fgEmboss = 20, fgShadow = 26), darkCardStage = false),
    // 第 5 批跨包复用 (9)
    GlassLookPreset("plate_win95_button", "Win95灰按钮", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_WIN95_BUTTON, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("plate_win95_window", "Win95蓝条窗", GlassLookCategory.SHAPED, IconBackdrop.PLATE_WIN95_WINDOW, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("plate_cd_jewel_case", "透明光盘盒", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_CD_JEWEL_CASE, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 24, fgShadow = 42), darkCardStage = true),
    GlassLookPreset("plate_led_dot_panel", "LED点阵面板", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_LED_DOT_PANEL, glassTone(IconTone.FG_ORIGINAL, fgGlow = 34, fgShadow = 36), darkCardStage = true),
    GlassLookPreset("plate_embroidery_hoop", "木质刺绣绷", GlassLookCategory.SHAPED, IconBackdrop.PLATE_EMBROIDERY_HOOP, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 28), darkCardStage = false),
    GlassLookPreset("plate_watercolor_paper", "撕边水彩纸", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WATERCOLOR_PAPER, glassTone(IconTone.FG_ORIGINAL, fgShadow = 22, colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 40), darkCardStage = false),
    GlassLookPreset("plate_washi_frame", "和纸折卡", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WASHI_FRAME, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26, colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 32), darkCardStage = false),
    GlassLookPreset("plate_y2k_ice_box", "Y2K透塑盒", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_Y2K_ICE_BOX, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 26, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("plate_win95_teal", "Win95青绿桌", GlassLookCategory.SOLID, IconBackdrop.PLATE_WIN95_TEAL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 32), darkCardStage = true),
)

internal val LINE_LOOK_PRESETS = listOf(
    // 无底 (7)
    GlassLookPreset("line_neon_bare", "霓虹原彩", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 50, fgEmboss = 55, fgGlow = 68, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("line_thin_bare", "极细彩线", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 26, fgEmboss = 20, fgGlow = 46, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("line_tube_bare", "加粗灯管", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 78, fgEmboss = 82, fgGlow = 82, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("line_cyber_flow", "赛博流光", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 54, fgEmboss = 60, fgGlow = 74, fgShadow = 0, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 82), darkCardStage = true),
    GlassLookPreset("line_autumn_tube", "暖秋灯管", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 58, fgEmboss = 66, fgGlow = 68, fgShadow = 0, colorHarmony = IconTone.HARMONY_WARM_AUTUMN, colorHarmonyStrength = 78), darkCardStage = true),
    GlassLookPreset("line_white_bare", "无底纯白", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_MONO_WHITE, fgGlow = 18, fgShadow = 18), darkCardStage = true),
    GlassLookPreset("line_cyan_bare", "赛博青线", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 52, fgCustomColor = 0xFF22D3EE.toInt(), fgSecondaryColor = 0xFF22D3EE.toInt(), fgEmboss = 56, fgGlow = 68, fgShadow = 0, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("line_pink_cyan", "粉青灯管", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgCustomColor = 0xFF22D3EE.toInt(), fgSecondaryColor = 0xFFF472B6.toInt(), fgEmboss = 60, fgGlow = 74, fgShadow = 0, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("line_sunset_neon", "日落霓虹", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LINE_NEON, fgTint = 58, fgCustomColor = 0xFFFACC15.toInt(), fgSecondaryColor = 0xFFF43F5E.toInt(), fgEmboss = 62, fgGlow = 76, fgShadow = 0, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    // 暗夜 (9)
    GlassLookPreset("line_obsidian_neon", "黑曜霓虹", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE, glassTone(IconTone.FG_LINE_NEON, fgTint = 52, fgEmboss = 60, fgGlow = 72, fgShadow = 24), darkCardStage = true),
    GlassLookPreset("line_obsidian_tube", "暗夜灯管", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE, glassTone(IconTone.FG_LINE_NEON, fgTint = 72, fgEmboss = 84, fgGlow = 80, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("line_aurora_tube", "极光灯管", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE, glassTone(IconTone.FG_LINE_NEON, fgTint = 58, fgEmboss = 68, fgGlow = 76, fgShadow = 24, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 85), darkCardStage = true),
    GlassLookPreset("line_night_aurora", "暗夜极光", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE, glassTone(IconTone.FG_LINE_NEON, fgTint = 58, fgCustomColor = 0xFF34D399.toInt(), fgSecondaryColor = 0xFF6366F1.toInt(), fgEmboss = 62, fgGlow = 72, fgShadow = 24, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("line_violet_bolt", "紫电灯管", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgCustomColor = 0xFFA855F7.toInt(), fgSecondaryColor = 0xFF38BDF8.toInt(), fgEmboss = 64, fgGlow = 74, fgShadow = 24, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("line_obsidian_white", "黑曜白线", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("line_obsidian_gold", "黑曜鎏金", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_GOLD, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgCustomColor = 0xFFE9C46A.toInt(), fgSecondaryColor = 0xFFE9C46A.toInt(), fgEmboss = 52, fgGlow = 42, fgShadow = 32, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("line_carbon_neon", "碳纤霓虹", GlassLookCategory.DARK, IconBackdrop.CARBON_DARK, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgEmboss = 50, fgGlow = 66, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("line_neon_frame", "霓虹细框", GlassLookCategory.DARK, IconBackdrop.NEON_FRAME, glassTone(IconTone.FG_LINE_NEON, fgTint = 50, fgEmboss = 58, fgGlow = 64, fgShadow = 22), darkCardStage = true),
    // 通透 (5)
    GlassLookPreset("line_smoke_neon", "烟熏彩线", GlassLookCategory.GLASS, IconBackdrop.SMOKE_GLASS, glassTone(IconTone.FG_LINE_NEON, fgTint = 54, fgEmboss = 52, fgGlow = 62, fgShadow = 26), darkCardStage = true),
    GlassLookPreset("line_hyper_white", "冰蓝液玻", GlassLookCategory.GLASS, IconBackdrop.HYPER_GLASS, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 40), darkCardStage = true),
    GlassLookPreset("line_tinted_brand", "微染品牌玻", GlassLookCategory.GLASS, IconBackdrop.TINTED_BRAND_GLASS, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 42), darkCardStage = true),
    GlassLookPreset("line_aurora", "极光琉璃", GlassLookCategory.GLASS, IconBackdrop.AURORA_GLASS, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 38), darkCardStage = true),
    GlassLookPreset("line_frost_charcoal", "乳霜深炭", GlassLookCategory.GLASS, IconBackdrop.FROST_GLASS, glassTone(IconTone.FG_MONO_CHARCOAL, fgShadow = 16), darkCardStage = false),
    // 纯彩 (5)
    GlassLookPreset("line_vivid_white", "全彩白线", GlassLookCategory.SOLID, IconBackdrop.VIVID_BRAND, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 18), darkCardStage = false),
    GlassLookPreset("line_ceramic_color", "陶瓷彩线", GlassLookCategory.SOLID, IconBackdrop.CERAMIC_SQUIRCLE, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgEmboss = 0, fgGlow = 0, fgShadow = 16), darkCardStage = false),
    GlassLookPreset("line_morandi_soft", "莫兰迪柔线", GlassLookCategory.SOLID, IconBackdrop.CERAMIC_SQUIRCLE, glassTone(IconTone.FG_LINE_NEON, fgTint = 54, fgEmboss = 0, fgGlow = 0, fgShadow = 14, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 72), darkCardStage = false),
    GlassLookPreset("line_monet_blue", "莫奈雾蓝", GlassLookCategory.SOLID, IconBackdrop.MONET_PLATE, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("line_sage", "鼠尾草瓷", GlassLookCategory.SOLID, IconBackdrop.SAGE_PLATE, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 24), darkCardStage = false),
    // 器物 (4)
    GlassLookPreset("line_keycap_neon", "暗黑键帽", GlassLookCategory.HARDWARE, IconBackdrop.KEYCAP_DARK, glassTone(IconTone.FG_LINE_NEON, fgTint = 54, fgEmboss = 48, fgGlow = 54, fgShadow = 30), darkCardStage = true),
    GlassLookPreset("line_crt_neon", "荧光机匣", GlassLookCategory.HARDWARE, IconBackdrop.CRT_DISPLAY, glassTone(IconTone.FG_LINE_NEON, fgTint = 52, fgEmboss = 58, fgGlow = 64, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("line_pcb_neon", "拆机霓虹", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_PCB_CYBER, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgEmboss = 62, fgGlow = 72, fgShadow = 34), darkCardStage = true),
    GlassLookPreset("line_bezel_gold", "精工黑金", GlassLookCategory.HARDWARE, IconBackdrop.BEZEL_GOLD, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFFF4D88C.toInt(), fgEmboss = 50, fgGlow = 36, fgShadow = 36, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    // 材质 (2)
    GlassLookPreset("line_carbon_plate", "锻碳冷钛", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CARBON_TITANIUM, glassTone(IconTone.FG_LINE_NEON, fgTint = 50, fgEmboss = 42, fgGlow = 52, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("line_walnut_white", "胡桃白线", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WALNUT_BRASS, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 42), darkCardStage = true),
    // 异形 (2)
    GlassLookPreset("line_cloud_white", "云朵白线", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CLOUD_TINTED, glassTone(IconTone.FG_MONO_WHITE, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("line_wax_gold", "火漆金印", GlassLookCategory.SHAPED, IconBackdrop.PLATE_WAX_SEAL_GOLD, glassTone(IconTone.FG_LINE_NEON, fgTint = 56, fgCustomColor = 0xFFF5DA8D.toInt(), fgSecondaryColor = 0xFFF5DA8D.toInt(), fgEmboss = 48, fgGlow = 26, fgShadow = 40, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    // 专属背板第 4 批 (4)
    GlassLookPreset("line_blueprint", "工程蓝图", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_BLUEPRINT_GRID, glassTone(IconTone.FG_LINE_NEON, fgTint = 48, fgCustomColor = 0xFFDDF4FF.toInt(), fgSecondaryColor = 0xFF38BDF8.toInt(), fgEmboss = 46, fgGlow = 44, fgShadow = 22, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("line_neon_brick", "霓虹暗砖", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_NEON_BRICK, glassTone(IconTone.FG_LINE_NEON, fgTint = 60, fgEmboss = 76, fgGlow = 84, fgShadow = 26), darkCardStage = true),
    GlassLookPreset("line_chalk_slate", "复古黑板", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CHALK_SLATE, glassTone(IconTone.FG_MONO_WHITE, fgOpacity = 96, fgGlow = 12, fgShadow = 22), darkCardStage = true),
    GlassLookPreset("line_oscilloscope", "示波器屏", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_OSCILLOSCOPE_CRT, glassTone(IconTone.FG_LINE_NEON, fgTint = 46, fgCustomColor = 0xFF34F5A8.toInt(), fgSecondaryColor = 0xFF10B981.toInt(), fgEmboss = 64, fgGlow = 76, fgShadow = 16, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
)

internal val STICKER_LOOK_PRESETS = listOf(
    // 无底 (12)
    GlassLookPreset("stk_orig_bare", "原版白边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("stk_holo_bare", "幻彩镭射", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF7DD3FC.toInt(), fgSecondaryColor = 0xFFFF7CE5.toInt(), fgTint = 100, fgEmboss = 72, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("stk_obsidian_bare", "暗夜黑边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF141820.toInt(), fgSecondaryColor = 0xFF141820.toInt(), fgTint = 100, fgEmboss = 24), darkCardStage = true),
    GlassLookPreset("stk_gold_bare", "鎏金烫边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFCE6A2.toInt(), fgSecondaryColor = 0xFFB67E26.toInt(), fgTint = 100, fgEmboss = 64), darkCardStage = true),
    GlassLookPreset("stk_rose_bare", "玫瑰金边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFAD6CB.toInt(), fgSecondaryColor = 0xFFB46A5D.toInt(), fgTint = 100, fgEmboss = 58), darkCardStage = false),
    GlassLookPreset("stk_cyan_bare", "赛博电光边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF22D3EE.toInt(), fgSecondaryColor = 0xFF3B82F6.toInt(), fgTint = 100, fgEmboss = 44, fgGlow = 54), darkCardStage = true),
    GlassLookPreset("stk_pink_bare", "樱花糖果边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFF472B6.toInt(), fgSecondaryColor = 0xFFA855F7.toInt(), fgTint = 100, fgEmboss = 44, fgGlow = 52), darkCardStage = true),
    GlassLookPreset("stk_jelly_bare", "冰晶半透边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFD8EEFF.toInt(), fgSecondaryColor = 0xFFE9D5FF.toInt(), fgTint = 46, fgEmboss = 48), darkCardStage = true),
    GlassLookPreset("stk_kraft_bare", "复古牛皮边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFDFC8A2.toInt(), fgSecondaryColor = 0xFFC9AC7E.toInt(), fgTint = 100, fgEmboss = 12), darkCardStage = false),
    GlassLookPreset("stk_cream_bare", "奶油复古贴", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFAF3E3.toInt(), fgSecondaryColor = 0xFFFAF3E3.toInt(), fgTint = 100, fgEmboss = 14), darkCardStage = false),
    GlassLookPreset("stk_mint_bare", "薄荷糖边", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFA7F3D0.toInt(), fgSecondaryColor = 0xFF6EE7B7.toInt(), fgTint = 100, fgEmboss = 20), darkCardStage = false),
    GlassLookPreset("stk_peel_bare", "去白边裸贴", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFFFFFFFF.toInt(), fgSecondaryColor = 0xFFFFFFFF.toInt(), fgTint = 0, fgEmboss = 18), darkCardStage = false),
    // 材质 / 器物 / 异形 (10)
    GlassLookPreset("sticker_grid_notebook", "手账方格", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_GRID_NOTEBOOK.copy(iconScale = 68), glassTone(IconTone.FG_ORIGINAL, fgShadow = 32), darkCardStage = false),
    GlassLookPreset("sticker_cork_board", "软木公告", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CORK_BOARD.copy(iconScale = 66), glassTone(IconTone.FG_ORIGINAL, fgShadow = 40), darkCardStage = false),
    GlassLookPreset("sticker_kraft_journal", "牛皮手账", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_KRAFT_JOURNAL.copy(iconScale = 66), glassTone(IconTone.FG_ORIGINAL, fgShadow = 36), darkCardStage = false),
    GlassLookPreset("sticker_suitcase_travel", "铝箱旅行贴", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_SUITCASE_RIBBED.copy(iconScale = 66), glassTone(IconTone.FG_ORIGINAL, fgShadow = 42), darkCardStage = false),
    GlassLookPreset("sticker_suitcase_holo", "镭射铝箱贴", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_SUITCASE_RIBBED.copy(iconScale = 66), glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF7DD3FC.toInt(), fgSecondaryColor = 0xFFFF7CE5.toInt(), fgTint = 100, fgEmboss = 78, fgShadow = 42, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100), darkCardStage = false),
    GlassLookPreset("sticker_chalk_board", "黑板贴纸", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CHALK_SLATE.copy(iconScale = 66), glassTone(IconTone.FG_ORIGINAL, fgShadow = 38), darkCardStage = true),
    GlassLookPreset("sticker_wool_felt", "羊毛毡贴", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WOOL_FELT.copy(iconScale = 68), glassTone(IconTone.FG_ORIGINAL, fgShadow = 34), darkCardStage = false),
    GlassLookPreset("sticker_polaroid", "拍立得贴纸", GlassLookCategory.CRAFT, IconBackdrop.POLAROID_FRAME.copy(iconScale = 66), glassTone(IconTone.FG_ORIGINAL, fgShadow = 28), darkCardStage = false),
    GlassLookPreset("sticker_vintage_ticket", "票根贴纸", GlassLookCategory.SHAPED, IconBackdrop.PLATE_VINTAGE_TICKET.copy(iconScale = 58), glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("sticker_obsidian_holo", "黑曜镭射贴", GlassLookCategory.DARK, IconBackdrop.OBSIDIAN_SQUIRCLE.copy(iconScale = 70), glassTone(IconTone.FG_STICKER_BORDER, fgCustomColor = 0xFF7DD3FC.toInt(), fgSecondaryColor = 0xFFFF7CE5.toInt(), fgTint = 100, fgEmboss = 84, fgGlow = 32, fgShadow = 38, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100), darkCardStage = true),
)

internal val MAC84_LOOK_PRESETS = listOf(
    // 无底 (12)
    GlassLookPreset("mac_orig_bare", "原版像素", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("mac_cream_bare", "经典米白", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF1A1A1A.toInt(), fgSecondaryColor = 0xFFF4EFE6.toInt(), fgTint = 0, fgEmboss = 28), darkCardStage = false),
    GlassLookPreset("mac_dark_bare", "反白暗夜", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFE8EEF5.toInt(), fgSecondaryColor = 0xFF141820.toInt(), fgTint = 0, fgEmboss = 38), darkCardStage = true),
    GlassLookPreset("mac_green_bare", "绿磷终端", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF4ADE80.toInt(), fgSecondaryColor = 0xFF0B1A10.toInt(), fgTint = 56, fgEmboss = 52, fgGlow = 42), darkCardStage = true),
    GlassLookPreset("mac_amber_bare", "琥珀终端", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFFFB020.toInt(), fgSecondaryColor = 0xFF18120B.toInt(), fgTint = 56, fgEmboss = 50, fgGlow = 38), darkCardStage = true),
    GlassLookPreset("mac_gameboy_bare", "掌机绿屏", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF0F380F.toInt(), fgSecondaryColor = 0xFF9BBC0F.toInt(), fgTint = 32, fgEmboss = 55), darkCardStage = false),
    GlassLookPreset("mac_bp_bare", "蓝图制图", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFE0F2FE.toInt(), fgSecondaryColor = 0xFF0F2E5C.toInt(), fgTint = 0, fgEmboss = 46), darkCardStage = true),
    GlassLookPreset("mac_sakura_bare", "樱花像素", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF4A1942.toInt(), fgSecondaryColor = 0xFFFDE8F1.toInt(), fgTint = 0, fgEmboss = 24), darkCardStage = false),
    GlassLookPreset("mac_ink_bare", "墨水宣纸", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF1F2937.toInt(), fgSecondaryColor = 0xFFF3ECDC.toInt(), fgTint = 0, fgEmboss = 18), darkCardStage = false),
    GlassLookPreset("mac_ice_bare", "冰蓝电子", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF102A43.toInt(), fgSecondaryColor = 0xFFD9F2FF.toInt(), fgTint = 24, fgEmboss = 38), darkCardStage = false),
    GlassLookPreset("mac_cyber_bare", "赛博紫屏", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFF472B6.toInt(), fgSecondaryColor = 0xFF13112B.toInt(), fgTint = 48, fgEmboss = 48, fgGlow = 48), darkCardStage = true),
    GlassLookPreset("mac_sepia_bare", "牛皮纸印", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF4B3621.toInt(), fgSecondaryColor = 0xFFEFE6D5.toInt(), fgTint = 0, fgEmboss = 16), darkCardStage = false),
    // 专属硬件 / 材质 / 异形 (8)
    GlassLookPreset("mac84_floppy_disk", "3.5寸软盘", GlassLookCategory.SHAPED, IconBackdrop.PLATE_FLOPPY_DISK, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF1C2330.toInt(), fgSecondaryColor = 0xFFF4F0E6.toInt(), fgTint = 0, fgEmboss = 24), darkCardStage = false),
    GlassLookPreset("mac84_mac_bezel", "1984机壳", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_MAC_BEZEL, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF1A1A1A.toInt(), fgSecondaryColor = 0xFFE8E5DC.toInt(), fgTint = 0, fgEmboss = 28), darkCardStage = false),
    GlassLookPreset("mac84_tractor_paper", "打孔连纸", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_TRACTOR_PAPER, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF1D2C24.toInt(), fgSecondaryColor = 0xFFEFF4EC.toInt(), fgTint = 14, fgEmboss = 24), darkCardStage = false),
    GlassLookPreset("mac84_classic_window", "经典窗口", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CLASSIC_WINDOW, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF141414.toInt(), fgSecondaryColor = 0xFFF4F2EC.toInt(), fgTint = 0, fgEmboss = 26), darkCardStage = false),
    GlassLookPreset("mac84_oscilloscope", "绿磷示波器", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_OSCILLOSCOPE_CRT, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFF39FF88.toInt(), fgSecondaryColor = 0xFF0A1A12.toInt(), fgTint = 48, fgEmboss = 36, fgGlow = 36), darkCardStage = true),
    GlassLookPreset("mac84_blueprint", "蓝图像素", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_BLUEPRINT_GRID, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFF2F8FF.toInt(), fgSecondaryColor = 0xFF133464.toInt(), fgTint = 18, fgEmboss = 30), darkCardStage = true),
    GlassLookPreset("mac84_crt_amber", "琥珀机匣", GlassLookCategory.HARDWARE, IconBackdrop.CRT_DISPLAY.copy(plateVariant = 2), glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFFFB536.toInt(), fgSecondaryColor = 0xFF1E1306.toInt(), fgTint = 52, fgEmboss = 32, fgGlow = 32), darkCardStage = true),
    GlassLookPreset("mac84_keycap_dark", "暗夜键帽", GlassLookCategory.HARDWARE, IconBackdrop.KEYCAP_DARK, glassTone(IconTone.FG_DUOTONE_REMAP, fgCustomColor = 0xFFE8EEF5.toInt(), fgSecondaryColor = 0xFF171A21.toInt(), fgTint = 0, fgEmboss = 36), darkCardStage = true),
)

internal val CLEARVOXEL_LOOK_PRESETS = listOf(
    // 无底 · Y2K 透明壳体变体 (9)
    GlassLookPreset("cv_orig_bare", "原版透块", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("cv_atomic_purple", "原子紫壳", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFFA855F7.toInt(), fgSecondaryColor = 0xFF7E22CE.toInt(), fgTint = 68, fgEmboss = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_ice_blue", "果冻冰蓝", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0284C7.toInt(), fgTint = 72, fgEmboss = 46, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_neon_lime", "荧光青柠", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFF4ADE80.toInt(), fgSecondaryColor = 0xFF16A34A.toInt(), fgTint = 66, fgEmboss = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_peach_ice", "蜜桃冰晶", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFFFB7185.toInt(), fgSecondaryColor = 0xFFEC4899.toInt(), fgTint = 70, fgEmboss = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_smoke_crystal", "烟熏水晶", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFF94A3B8.toInt(), fgSecondaryColor = 0xFF475569.toInt(), fgTint = 74, fgEmboss = 52, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_amber_shell", "琥珀透壳", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFFFBBF24.toInt(), fgSecondaryColor = 0xFFD97706.toInt(), fgTint = 68, fgEmboss = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_mint_glass", "薄荷玻璃", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFF2DD4BF.toInt(), fgSecondaryColor = 0xFF0D9488.toInt(), fgTint = 72, fgEmboss = 46, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_sakura_clear", "樱花透明", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFFF9A8D4.toInt(), fgSecondaryColor = 0xFFF472B6.toInt(), fgTint = 72, fgEmboss = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = false),
    // 专属背板搭配 (9)
    GlassLookPreset("cv_y2k_box", "Y2K透塑盒", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_Y2K_ICE_BOX, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 26, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("cv_y2k_box_purple", "透塑紫壳", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_Y2K_ICE_BOX, glassTone(IconTone.FG_VOXEL_Y2K, fgCustomColor = 0xFFA855F7.toInt(), fgSecondaryColor = 0xFF7E22CE.toInt(), fgTint = 68, fgEmboss = 46, fgShadow = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("cv_pcb_cyber", "拆机电路", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_PCB_CYBER, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 28, fgGlow = 32, fgShadow = 48), darkCardStage = true),
    GlassLookPreset("cv_anodized", "精工铝牌", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_ANODIZED_ALU, glassTone(IconTone.FG_ORIGINAL, fgShadow = 30), darkCardStage = false),
    GlassLookPreset("cv_led_panel", "LED点阵面板", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_LED_DOT_PANEL, glassTone(IconTone.FG_ORIGINAL, fgGlow = 28, fgShadow = 38), darkCardStage = true),
    GlassLookPreset("cv_blueprint", "工程蓝图", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_BLUEPRINT_GRID, glassTone(IconTone.FG_ORIGINAL, fgShadow = 36), darkCardStage = true),
    GlassLookPreset("cv_oscilloscope", "示波器屏", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_OSCILLOSCOPE_CRT, glassTone(IconTone.FG_ORIGINAL, fgGlow = 28, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("cv_carbon", "锻造碳纤", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CARBON_TITANIUM, glassTone(IconTone.FG_ORIGINAL, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("cv_cd_case", "透明光盘盒", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_CD_JEWEL_CASE, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 24, fgShadow = 42), darkCardStage = true),
)

internal val WIN95_LOOK_PRESETS = listOf(
    GlassLookPreset("w95_button", "Win95灰按钮", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_WIN95_BUTTON, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("w95_window", "Win95蓝条窗", GlassLookCategory.SHAPED, IconBackdrop.PLATE_WIN95_WINDOW, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("w95_teal", "Win95青绿桌", GlassLookCategory.SOLID, IconBackdrop.PLATE_WIN95_TEAL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("w95_cd_case", "透明光盘盒", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_CD_JEWEL_CASE, glassTone(IconTone.FG_ORIGINAL, fgEmboss = 20, fgShadow = 36), darkCardStage = true),
    GlassLookPreset("w95_floppy", "3.5寸软盘", GlassLookCategory.SHAPED, IconBackdrop.PLATE_FLOPPY_DISK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28), darkCardStage = false),
    GlassLookPreset("w95_classic_win", "经典窗口", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CLASSIC_WINDOW, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("w95_mac_bezel", "1984机壳", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_MAC_BEZEL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("w95_tractor", "打孔连纸", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_TRACTOR_PAPER, glassTone(IconTone.FG_ORIGINAL, fgShadow = 22), darkCardStage = false),
    GlassLookPreset("w95_crt", "荧光机匣", GlassLookCategory.HARDWARE, IconBackdrop.CRT_DISPLAY, glassTone(IconTone.FG_ORIGINAL, fgGlow = 24, fgShadow = 0), darkCardStage = true),
    GlassLookPreset("w95_keycap", "暗黑黑键", GlassLookCategory.HARDWARE, IconBackdrop.KEYCAP_DARK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("w95_btn_scan", "灰钮扫描线", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_WIN95_BUTTON.withOverlay(IconBackdrop.OVERLAY_CRT_SCANLINES, 52), glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("w95_teal_scan", "青桌扫描线", GlassLookCategory.SOLID, IconBackdrop.PLATE_WIN95_TEAL.withOverlay(IconBackdrop.OVERLAY_CRT_SCANLINES, 56), glassTone(IconTone.FG_ORIGINAL, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("w95_orig_bare", "原版像素", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("w95_bare_scan", "无底扫描线", GlassLookCategory.FRAMELESS, IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_CRT_SCANLINES, 58), glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("w95_bare_gloss", "经典高光弧", GlassLookCategory.FRAMELESS, IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_GLOSS_ARC, 60), glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("w95_noir", "复古黑银", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_NOIR_CHROME, colorHarmonyStrength = 76), darkCardStage = true),
)

internal val SKETCH_LOOK_PRESETS = listOf(
    GlassLookPreset("sk_watercolor", "撕边水彩纸", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WATERCOLOR_PAPER, glassTone(IconTone.FG_ORIGINAL, fgShadow = 22, colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 36), darkCardStage = false),
    GlassLookPreset("sk_grid", "手账方格", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_GRID_NOTEBOOK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("sk_kraft", "牛皮手账", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_KRAFT_JOURNAL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 38), darkCardStage = false),
    GlassLookPreset("sk_ticket", "复古票根", GlassLookCategory.SHAPED, IconBackdrop.PLATE_VINTAGE_TICKET, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 42), darkCardStage = false),
    GlassLookPreset("sk_washi", "和纸折卡", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WASHI_FRAME, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24, colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 32), darkCardStage = false),
    GlassLookPreset("sk_wool", "羊毛毡底", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WOOL_FELT, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("sk_cork", "软木公告", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CORK_BOARD, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28), darkCardStage = false),
    GlassLookPreset("sk_terrazzo", "意式水磨", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_TERRAZZO, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("sk_polaroid", "胶片画框", GlassLookCategory.CRAFT, IconBackdrop.POLAROID_FRAME, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 60), darkCardStage = false),
    GlassLookPreset("sk_stamp", "齿孔邮票", GlassLookCategory.CRAFT, IconBackdrop.POSTAGE_STAMP, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24, colorHarmony = IconTone.HARMONY_KODAK_GOLD, colorHarmonyStrength = 56), darkCardStage = false),
    GlassLookPreset("sk_orig_bare", "原版手绘", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("sk_grain_bare", "水彩纸纹", GlassLookCategory.FRAMELESS, IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_PAPER_GRAIN, 72), glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("sk_fuji_bare", "富士手账", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_FUJI_CC, colorHarmonyStrength = 70), darkCardStage = false),
    GlassLookPreset("sk_matcha_bare", "奶油抹茶", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 74), darkCardStage = false),
)

internal val PLUSH_LOOK_PRESETS = listOf(
    GlassLookPreset("pl_hoop", "木质刺绣绷", GlassLookCategory.SHAPED, IconBackdrop.PLATE_EMBROIDERY_HOOP, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 26), darkCardStage = false),
    GlassLookPreset("pl_denim", "丹宁牛仔", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_DENIM_COLOR, glassTone(IconTone.FG_ORIGINAL, fgShadow = 32), darkCardStage = true),
    GlassLookPreset("pl_wool", "羊毛毡底", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WOOL_FELT, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28), darkCardStage = false),
    GlassLookPreset("pl_cork", "软木公告", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_CORK_BOARD, glassTone(IconTone.FG_ORIGINAL, fgShadow = 28), darkCardStage = false),
    GlassLookPreset("pl_bamboo", "和风竹编", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_BAMBOO_WEAVE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("pl_grid", "手账方格", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_GRID_NOTEBOOK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("pl_kraft", "牛皮手账", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_KRAFT_JOURNAL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("pl_washi", "和纸折卡", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WASHI_FRAME, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("pl_cloud", "云朵软胶", GlassLookCategory.SHAPED, IconBackdrop.PLATE_CLOUD_SILICONE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("pl_orig_bare", "原版毛绒", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("pl_matcha_bare", "奶油抹茶", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 72), darkCardStage = false),
    GlassLookPreset("pl_morandi_bare", "莫兰迪柔雾", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_MORANDI, colorHarmonyStrength = 74), darkCardStage = false),
)

internal val ORIGAMI_LOOK_PRESETS = listOf(
    GlassLookPreset("or_washi", "和纸折卡", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WASHI_FRAME, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26, colorHarmony = IconTone.HARMONY_MATCHA_MILK, colorHarmonyStrength = 28), darkCardStage = false),
    GlassLookPreset("or_xuan", "洒金红宣", GlassLookCategory.FESTIVE, IconBackdrop.PLATE_XUAN_GOLD, glassTone(IconTone.FG_ORIGINAL, fgShadow = 30), darkCardStage = true),
    GlassLookPreset("or_grid", "手账方格", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_GRID_NOTEBOOK, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("or_kraft", "牛皮手账", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_KRAFT_JOURNAL, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("or_watercolor", "撕边水彩纸", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WATERCOLOR_PAPER, glassTone(IconTone.FG_ORIGINAL, fgShadow = 22), darkCardStage = false),
    GlassLookPreset("or_terrazzo", "意式水磨", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_TERRAZZO, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24), darkCardStage = false),
    GlassLookPreset("or_bamboo", "和风竹编", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_BAMBOO_WEAVE, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("or_wool", "羊毛毡底", GlassLookCategory.MATERIAL, IconBackdrop.PLATE_WOOL_FELT, glassTone(IconTone.FG_ORIGINAL, fgShadow = 26), darkCardStage = false),
    GlassLookPreset("or_stamp", "齿孔邮票", GlassLookCategory.CRAFT, IconBackdrop.POSTAGE_STAMP, glassTone(IconTone.FG_ORIGINAL, fgShadow = 24, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 56), darkCardStage = false),
    GlassLookPreset("or_orig_bare", "原版折纸", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("or_grain_bare", "水彩纸纹", GlassLookCategory.FRAMELESS, IconBackdrop.NONE.withOverlay(IconBackdrop.OVERLAY_PAPER_GRAIN, 68), glassTone(IconTone.FG_ORIGINAL), darkCardStage = false),
    GlassLookPreset("or_film_bare", "日系胶片", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_ORIGINAL, colorHarmony = IconTone.HARMONY_FILM, colorHarmonyStrength = 72), darkCardStage = false),
)

internal val DOTMATRIX_LOOK_PRESETS = listOf(
    // 无底 · 点阵灯珠 (11)
    GlassLookPreset("dm_lp_neon", "霓虹彩灯", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B0E14.toInt(), fgTint = 78, fgEmboss = 52, fgGlow = 46), darkCardStage = true),
    GlassLookPreset("dm_lp_nothing_red", "Nothing红白双灯", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFFF3B30.toInt(), fgSecondaryColor = 0xFF0D1016.toInt(), fgTint = 80, fgEmboss = 60, fgGlow = 34, colorHarmony = IconTone.HARMONY_NOTHING_RED, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_lp_nothing", "Nothing白灯", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFF8FAFC.toInt(), fgSecondaryColor = 0xFF0D1016.toInt(), fgTint = 72, fgEmboss = 58, fgGlow = 28, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_lp_amber", "经典琥珀灯", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFFFB020.toInt(), fgSecondaryColor = 0xFF140F0A.toInt(), fgTint = 76, fgEmboss = 54, fgGlow = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_lp_green", "绿磷雷达", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF22C55E.toInt(), fgSecondaryColor = 0xFF09140D.toInt(), fgTint = 76, fgEmboss = 54, fgGlow = 46, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_lp_red", "赤红警报", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFF43F5E.toInt(), fgSecondaryColor = 0xFF160C10.toInt(), fgTint = 78, fgEmboss = 54, fgGlow = 44, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_lp_ice", "赛博冰蓝", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B1324.toInt(), fgTint = 76, fgEmboss = 52, fgGlow = 48, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_lp_violet", "紫电矩阵", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFC084FC.toInt(), fgSecondaryColor = 0xFF130D1F.toInt(), fgTint = 76, fgEmboss = 52, fgGlow = 46, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_lp_retro_rgb", "复古彩屏", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF22262E.toInt(), fgTint = 64, fgEmboss = 38, fgGlow = 18), darkCardStage = true),
    GlassLookPreset("dm_lp_gameboy", "掌机灰壳", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF1E3A2F.toInt(), fgSecondaryColor = 0xFFD6DDD2.toInt(), fgTint = 58, fgEmboss = 56, fgGlow = 0, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = false),
    GlassLookPreset("dm_lp_slate", "极简炭灰", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFCBD5E1.toInt(), fgSecondaryColor = 0xFF1C2028.toInt(), fgTint = 62, fgEmboss = 48, fgGlow = 14, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    // 专属硬件背板 (7)
    GlassLookPreset("dm_panel_rgb", "LED点阵面板", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_LED_DOT_PANEL, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B0E14.toInt(), fgTint = 78, fgEmboss = 52, fgGlow = 42, fgShadow = 24), darkCardStage = true),
    GlassLookPreset("dm_panel_nothing_red", "点阵红白双灯", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_LED_DOT_PANEL, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFFF3B30.toInt(), fgSecondaryColor = 0xFF0D1016.toInt(), fgTint = 80, fgEmboss = 60, fgGlow = 36, fgShadow = 24, colorHarmony = IconTone.HARMONY_NOTHING_RED, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_panel_amber", "点阵琥珀灯", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_LED_DOT_PANEL, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFFFFB020.toInt(), fgSecondaryColor = 0xFF140F0A.toInt(), fgTint = 78, fgEmboss = 54, fgGlow = 44, fgShadow = 24, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_oscilloscope", "示波器绿磷", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_OSCILLOSCOPE_CRT, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF22C55E.toInt(), fgSecondaryColor = 0xFF09140D.toInt(), fgTint = 76, fgEmboss = 52, fgGlow = 46, fgShadow = 20, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("dm_mac_bezel", "1984灰壳", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_MAC_BEZEL, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF1E3A2F.toInt(), fgSecondaryColor = 0xFFD6DDD2.toInt(), fgTint = 58, fgEmboss = 56, fgGlow = 0, fgShadow = 20, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = false),
    GlassLookPreset("dm_y2k_box", "Y2K透塑盒", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_Y2K_ICE_BOX, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B1324.toInt(), fgTint = 76, fgEmboss = 50, fgGlow = 38, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("dm_pcb", "拆机赛博", GlassLookCategory.HARDWARE, IconBackdrop.PLATE_PCB_CYBER, glassTone(IconTone.FG_DOT_MATRIX, fgCustomColor = 0xFF22D3EE.toInt(), fgSecondaryColor = 0xFF0B0E14.toInt(), fgTint = 78, fgEmboss = 54, fgGlow = 46, fgShadow = 28), darkCardStage = true),
)

internal val DESIGNER_BACKDROP_PRESETS = listOf(
    GlassLookPreset("bd_ios_liquid_brand", "iOS品牌琉璃", GlassLookCategory.GLASS, IconBackdrop.IOS_LIQUID_BRAND_PLATE, glassTone(IconTone.FG_LIQUID_GLASS, fgCustomColor = 0xFFF2F7FF.toInt(), fgSecondaryColor = 0xFFC8DCF4.toInt(), fgTint = 74, fgEmboss = 84, fgGlow = 20, fgShadow = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_ios_liquid_orig", "iOS原彩液玻", GlassLookCategory.GLASS, IconBackdrop.IOS_LIQUID_DEFAULT_PLATE, glassTone(IconTone.FG_LIQUID_GLASS, fgTint = 54, fgEmboss = 78, fgGlow = 22, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("bd_ios_liquid_dark_color", "iOS暗黑原彩", GlassLookCategory.DARK, IconBackdrop.IOS_LIQUID_DARK_PLATE, glassTone(IconTone.FG_LIQUID_GLASS, fgTint = 48, fgEmboss = 80, fgGlow = 20, fgShadow = 44), darkCardStage = true),
    GlassLookPreset("bd_ios_liquid_clear", "iOS清透浅玻", GlassLookCategory.GLASS, IconBackdrop.IOS_LIQUID_CLEAR_PLATE, glassTone(IconTone.FG_LIQUID_GLASS, fgCustomColor = 0xFFF2F7FF.toInt(), fgSecondaryColor = 0xFFC8DCF4.toInt(), fgTint = 56, fgEmboss = 86, fgGlow = 28, fgShadow = 24, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_ios_liquid_dark", "iOS暗夜清玻", GlassLookCategory.DARK, IconBackdrop.IOS_LIQUID_DARK_PLATE, glassTone(IconTone.FG_LIQUID_GLASS, fgCustomColor = 0xFF141A24.toInt(), fgSecondaryColor = 0xFFE8F1FC.toInt(), fgTint = 76, fgEmboss = 88, fgGlow = 24, fgShadow = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_ios_liquid_tinted", "iOS暗蓝液玻", GlassLookCategory.DARK, IconBackdrop.IOS_LIQUID_TINTED_PLATE, glassTone(IconTone.FG_LIQUID_GLASS, fgCustomColor = 0xFF64D2FF.toInt(), fgSecondaryColor = 0xFF38BDF8.toInt(), fgTint = 72, fgEmboss = 86, fgGlow = 26, fgShadow = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_ios_liquid_bare", "无底液态玻", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_LIQUID_GLASS, fgTint = 64, fgEmboss = 76, fgGlow = 20, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("bd_neon_brand_flow", "暗玻原色流光", GlassLookCategory.DARK, IconBackdrop.IOS_NEON_DARK_PLATE, glassTone(IconTone.FG_NEON_GLASS, fgTint = 76, fgEmboss = 78, fgGlow = 76, fgShadow = 28), darkCardStage = true),
    GlassLookPreset("bd_neon_random_mix", "暗玻随机混搭", GlassLookCategory.DARK, IconBackdrop.IOS_NEON_DARK_PLATE, glassTone(IconTone.FG_NEON_GLASS, fgTint = 76, fgEmboss = 78, fgGlow = 76, fgShadow = 28, colorHarmony = IconTone.HARMONY_NEON_VAPOR, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_neon_rainbow", "暗玻流光彩虹", GlassLookCategory.DARK, IconBackdrop.IOS_NEON_DARK_PLATE, glassTone(IconTone.FG_NEON_GLASS, fgCustomColor = 0xFFFFCA34.toInt(), fgSecondaryColor = 0xFF44F5A6.toInt(), fgTint = 78, fgEmboss = 78, fgGlow = 78, fgShadow = 28, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_neon_aurora", "暗玻极光紫蓝", GlassLookCategory.DARK, IconBackdrop.IOS_NEON_DARK_PLATE, glassTone(IconTone.FG_NEON_GLASS, fgCustomColor = 0xFF38EEFF.toInt(), fgSecondaryColor = 0xFFF258FF.toInt(), fgTint = 76, fgEmboss = 78, fgGlow = 76, fgShadow = 28, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_neon_sunset", "暗玻日落霓虹", GlassLookCategory.DARK, IconBackdrop.IOS_NEON_DARK_PLATE, glassTone(IconTone.FG_NEON_GLASS, fgCustomColor = 0xFFFFDC4A.toInt(), fgSecondaryColor = 0xFF9452FF.toInt(), fgTint = 76, fgEmboss = 78, fgGlow = 76, fgShadow = 28, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_neon_brand_glow", "暗玻原色发光", GlassLookCategory.DARK, IconBackdrop.IOS_NEON_DARK_PLATE, glassTone(IconTone.FG_NEON_GLASS, fgTint = 74, fgEmboss = 72, fgGlow = 74, fgShadow = 28, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100), darkCardStage = true),
    GlassLookPreset("bd_sdf_resin", "液态滴胶", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_SDF_RELIGHT, fgTint = 84, fgEmboss = 64, fgShadow = 28), darkCardStage = false),
    GlassLookPreset("bd_extrude", "3D立牌", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_EXTRUDE_3D, fgCustomColor = 0xFF1F2937.toInt(), fgTint = 28, fgEmboss = 62, fgShadow = 22), darkCardStage = false),
    GlassLookPreset("bd_gouache", "水粉绘本", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_CEL_GOUACHE, fgTint = 60, fgEmboss = 52), darkCardStage = false),
    GlassLookPreset("bd_riso", "孔版错印", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_RISOGRAPH, fgCustomColor = 0xFFFF4D6D.toInt(), fgSecondaryColor = 0xFF008B9A.toInt(), fgTint = 48, fgEmboss = 54), darkCardStage = false),
    GlassLookPreset("bd_halftone", "美漫半调", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_HALFTONE_DITHER, fgTint = 16, fgEmboss = 46), darkCardStage = false),
    GlassLookPreset("bd_dunhuang", "敦煌岩彩", GlassLookCategory.FRAMELESS, IconBackdrop.NONE, glassTone(IconTone.FG_GRADIENT_MAP, fgCustomColor = 0xFFF59E0B.toInt(), fgSecondaryColor = 0xFF2B4C7E.toInt(), fgTint = 52, fgEmboss = 24), darkCardStage = false),
    GlassLookPreset("bd_riso_paper", "水彩错版", GlassLookCategory.CRAFT, IconBackdrop.PLATE_WATERCOLOR_PAPER, glassTone(IconTone.FG_RISOGRAPH, fgCustomColor = 0xFFFF4D6D.toInt(), fgSecondaryColor = 0xFF008B9A.toInt(), fgTint = 42, fgEmboss = 52, fgShadow = 16), darkCardStage = false),
    GlassLookPreset("bd_resin_ceramic", "陶瓷滴胶", GlassLookCategory.CRAFT, IconBackdrop.CERAMIC_SQUIRCLE, glassTone(IconTone.FG_SDF_RELIGHT, fgTint = 86, fgEmboss = 64, fgShadow = 30), darkCardStage = false),
)

internal fun activeBackdropPresets(): List<GlassLookPreset> = when (Product.STYLE) {
    "line" -> LINE_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "sticker" -> STICKER_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "mac84" -> MAC84_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "clearvoxel" -> CLEARVOXEL_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "win95" -> WIN95_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "sketch" -> SKETCH_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "plush" -> PLUSH_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "origami" -> ORIGAMI_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    "dotmatrix" -> DOTMATRIX_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
    else -> GLASS_LOOK_PRESETS + DESIGNER_BACKDROP_PRESETS
}

internal data class RemixResult(
    val backdrop: IconBackdrop,
    val tone: IconTone,
    val summary: String,
)

private val SAFE_REMIX_HARMONIES = listOf(
    IconTone.HARMONY_NONE,
    IconTone.HARMONY_FILM,
    IconTone.HARMONY_FUJI_CC,
    IconTone.HARMONY_KODAK_GOLD,
    IconTone.HARMONY_MORANDI,
    IconTone.HARMONY_MATCHA_MILK,
    IconTone.HARMONY_WARM_AUTUMN,
    IconTone.HARMONY_CYBER_COOL,
    IconTone.HARMONY_NEON_VAPOR,
    IconTone.HARMONY_NOIR_CHROME,
    IconTone.HARMONY_NOTHING_RED,
    IconTone.HARMONY_SPLIT_TONE,
    IconTone.HARMONY_HUE_SHIFT,
)

private fun rollHarmonyIntoTone(base: IconTone, avoidHarmony: Int = -1): IconTone {
    val candidates = SAFE_REMIX_HARMONIES.filter { it != avoidHarmony }.ifEmpty { SAFE_REMIX_HARMONIES }
    val h = candidates[Random.nextInt(candidates.size)]
    return when (h) {
        IconTone.HARMONY_NONE -> base.copy(colorHarmony = h, colorHarmonyStrength = 0)
        IconTone.HARMONY_SPLIT_TONE -> {
            val pal = SPLIT_TONE_PALETTES[Random.nextInt(SPLIT_TONE_PALETTES.size)]
            base.copy(
                fgCustomColor = pal.startColor,
                fgSecondaryColor = pal.endColor,
                colorHarmony = h,
                colorHarmonyStrength = 60 + Random.nextInt(30),
            )
        }
        IconTone.HARMONY_HUE_SHIFT -> {
            val deg = listOf(-45, -28, -16, 18, 32, 54, 110, 165)[Random.nextInt(8)]
            base.copy(
                fgCustomColor = colorFromHueShiftDegrees(deg),
                colorHarmony = h,
                colorHarmonyStrength = 64 + Random.nextInt(32),
            )
        }
        else -> base.copy(colorHarmony = h, colorHarmonyStrength = 52 + Random.nextInt(36))
    }
}

private fun rollOverlayId(avoidOverlay: Int = -1, packStyle: String = Product.STYLE): Int {
    val pool = when (packStyle) {
        "line" -> listOf(IconBackdrop.OVERLAY_NONE, IconBackdrop.OVERLAY_CRT_SCANLINES, IconBackdrop.OVERLAY_HOLO_FOIL, IconBackdrop.OVERLAY_VIGNETTE_GLOW, IconBackdrop.OVERLAY_GLASS_RIM, IconBackdrop.OVERLAY_PRISM_CRYSTAL, IconBackdrop.OVERLAY_LIQUID_CHROME)
        "mac84", "win95" -> listOf(IconBackdrop.OVERLAY_NONE, IconBackdrop.OVERLAY_CRT_SCANLINES, IconBackdrop.OVERLAY_VINTAGE_FILM, IconBackdrop.OVERLAY_GLOSS_ARC, IconBackdrop.OVERLAY_VIGNETTE_GLOW)
        "sketch", "origami", "plush" -> listOf(IconBackdrop.OVERLAY_NONE, IconBackdrop.OVERLAY_PAPER_GRAIN, IconBackdrop.OVERLAY_VINTAGE_FILM, IconBackdrop.OVERLAY_POSTMARK, IconBackdrop.OVERLAY_GOLD_FRAME, IconBackdrop.OVERLAY_SUN_WINDOW)
        "dotmatrix" -> listOf(IconBackdrop.OVERLAY_NONE, IconBackdrop.OVERLAY_CRT_SCANLINES, IconBackdrop.OVERLAY_GLASS_RIM, IconBackdrop.OVERLAY_VIGNETTE_GLOW, IconBackdrop.OVERLAY_GLOSS_ARC, IconBackdrop.OVERLAY_LIQUID_CHROME)
        "ios6" -> listOf(IconBackdrop.OVERLAY_LIQUID_GLASS, IconBackdrop.OVERLAY_CRYSTAL_BUBBLE, IconBackdrop.OVERLAY_GLOSS_ARC, IconBackdrop.OVERLAY_GLASS_RIM, IconBackdrop.OVERLAY_RESIN_DOME, IconBackdrop.OVERLAY_VIGNETTE_GLOW, IconBackdrop.OVERLAY_RAINDROPS, IconBackdrop.OVERLAY_WATER_DROPLET, IconBackdrop.OVERLAY_AMBER_CAUSTIC)
        "liuli", "spatial" -> listOf(IconBackdrop.OVERLAY_LIQUID_GLASS, IconBackdrop.OVERLAY_CRYSTAL_BUBBLE, IconBackdrop.OVERLAY_GLASS_RIM, IconBackdrop.OVERLAY_RESIN_DOME, IconBackdrop.OVERLAY_HOLO_FOIL, IconBackdrop.OVERLAY_FROST_RIM, IconBackdrop.OVERLAY_GLOSS_ARC, IconBackdrop.OVERLAY_WATER_DROPLET, IconBackdrop.OVERLAY_PRISM_CRYSTAL, IconBackdrop.OVERLAY_OPAL_PEARL, IconBackdrop.OVERLAY_AMBER_CAUSTIC, IconBackdrop.OVERLAY_LIQUID_CHROME)
        "kcute" -> listOf(IconBackdrop.OVERLAY_NONE, IconBackdrop.OVERLAY_RESIN_DOME, IconBackdrop.OVERLAY_PAPER_GRAIN, IconBackdrop.OVERLAY_HOLO_FOIL, IconBackdrop.OVERLAY_GLOSS_ARC, IconBackdrop.OVERLAY_OPAL_PEARL)
        else -> listOf(
            IconBackdrop.OVERLAY_NONE,
            IconBackdrop.OVERLAY_LIQUID_GLASS,
            IconBackdrop.OVERLAY_CRYSTAL_BUBBLE,
            IconBackdrop.OVERLAY_RAINDROPS,
            IconBackdrop.OVERLAY_GOLD_FLAKES,
            IconBackdrop.OVERLAY_FROST_RIM,
            IconBackdrop.OVERLAY_VINTAGE_FILM,
            IconBackdrop.OVERLAY_RESIN_DOME,
            IconBackdrop.OVERLAY_GOLD_FRAME,
            IconBackdrop.OVERLAY_POSTMARK,
            IconBackdrop.OVERLAY_HOLO_FOIL,
            IconBackdrop.OVERLAY_CRT_SCANLINES,
            IconBackdrop.OVERLAY_PAPER_GRAIN,
            IconBackdrop.OVERLAY_GLOSS_ARC,
            IconBackdrop.OVERLAY_GLASS_RIM,
            IconBackdrop.OVERLAY_VIGNETTE_GLOW,
            IconBackdrop.OVERLAY_WATER_DROPLET,
            IconBackdrop.OVERLAY_PRISM_CRYSTAL,
            IconBackdrop.OVERLAY_SUN_WINDOW,
            IconBackdrop.OVERLAY_LIQUID_CHROME,
            IconBackdrop.OVERLAY_OPAL_PEARL,
            IconBackdrop.OVERLAY_AMBER_CAUSTIC,
        )
    }
    val nonCurrent = pool.filter { it != avoidOverlay }.ifEmpty { pool }
    return nonCurrent[Random.nextInt(nonCurrent.size)]
}

/**
 * Genuine 3-layer independent mashup generator for backdrop-enabled packs.
 * Rolls Layer 1 (backplate), Layer 2 (body craft/harmony), and Layer 3 (overlay) independently
 * while respecting any user-locked layers and enforcing contrast safety.
 */
internal fun remixThreeLayerBackdrop(
    curBackdrop: IconBackdrop,
    curTone: IconTone,
    lockBackdrop: Boolean,
    lockBody: Boolean,
    lockOverlay: Boolean,
): RemixResult {
    val packPlates: List<IconBackdrop> = when (Product.STYLE) {
        "line" -> listOf(
            IconBackdrop.NONE, IconBackdrop.OBSIDIAN_SQUIRCLE, IconBackdrop.CARBON_DARK,
            IconBackdrop.SMOKE_GLASS, IconBackdrop.NEON_FRAME, IconBackdrop.KEYCAP_DARK,
            IconBackdrop.PLATE_PCB_CYBER, IconBackdrop.PLATE_BLUEPRINT_GRID,
            IconBackdrop.PLATE_NEON_BRICK, IconBackdrop.PLATE_CHALK_SLATE, IconBackdrop.PLATE_OSCILLOSCOPE_CRT,
        )
        "sticker" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_GRID_NOTEBOOK.copy(iconScale = 68),
            IconBackdrop.PLATE_CORK_BOARD.copy(iconScale = 66), IconBackdrop.PLATE_KRAFT_JOURNAL.copy(iconScale = 66),
            IconBackdrop.PLATE_SUITCASE_RIBBED.copy(iconScale = 66), IconBackdrop.PLATE_CHALK_SLATE.copy(iconScale = 66),
            IconBackdrop.PLATE_VINTAGE_TICKET.copy(iconScale = 58), IconBackdrop.PLATE_WOOL_FELT.copy(iconScale = 68),
            IconBackdrop.OBSIDIAN_SQUIRCLE.copy(iconScale = 70),
        )
        "mac84" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_FLOPPY_DISK, IconBackdrop.PLATE_MAC_BEZEL,
            IconBackdrop.PLATE_TRACTOR_PAPER, IconBackdrop.PLATE_CLASSIC_WINDOW,
            IconBackdrop.PLATE_OSCILLOSCOPE_CRT, IconBackdrop.PLATE_BLUEPRINT_GRID,
            IconBackdrop.CRT_DISPLAY, IconBackdrop.KEYCAP_DARK,
        )
        "clearvoxel" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_Y2K_ICE_BOX, IconBackdrop.PLATE_PCB_CYBER,
            IconBackdrop.PLATE_ANODIZED_ALU, IconBackdrop.PLATE_LED_DOT_PANEL,
            IconBackdrop.PLATE_BLUEPRINT_GRID, IconBackdrop.PLATE_OSCILLOSCOPE_CRT,
            IconBackdrop.PLATE_CARBON_TITANIUM, IconBackdrop.PLATE_CD_JEWEL_CASE,
        )
        "win95" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_WIN95_BUTTON, IconBackdrop.PLATE_WIN95_WINDOW,
            IconBackdrop.PLATE_WIN95_TEAL, IconBackdrop.PLATE_CD_JEWEL_CASE, IconBackdrop.PLATE_FLOPPY_DISK,
            IconBackdrop.PLATE_CLASSIC_WINDOW, IconBackdrop.PLATE_MAC_BEZEL, IconBackdrop.PLATE_TRACTOR_PAPER,
            IconBackdrop.CRT_DISPLAY, IconBackdrop.KEYCAP_DARK,
        )
        "sketch" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_WATERCOLOR_PAPER, IconBackdrop.PLATE_GRID_NOTEBOOK,
            IconBackdrop.PLATE_KRAFT_JOURNAL, IconBackdrop.PLATE_VINTAGE_TICKET, IconBackdrop.PLATE_WASHI_FRAME,
            IconBackdrop.PLATE_WOOL_FELT, IconBackdrop.PLATE_CORK_BOARD, IconBackdrop.POLAROID_FRAME, IconBackdrop.POSTAGE_STAMP,
        )
        "plush" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_EMBROIDERY_HOOP, IconBackdrop.PLATE_DENIM_COLOR,
            IconBackdrop.PLATE_WOOL_FELT, IconBackdrop.PLATE_CORK_BOARD, IconBackdrop.PLATE_BAMBOO_WEAVE,
            IconBackdrop.PLATE_GRID_NOTEBOOK, IconBackdrop.PLATE_KRAFT_JOURNAL, IconBackdrop.PLATE_WASHI_FRAME,
            IconBackdrop.PLATE_CLOUD_SILICONE,
        )
        "origami" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_WASHI_FRAME, IconBackdrop.PLATE_XUAN_GOLD,
            IconBackdrop.PLATE_GRID_NOTEBOOK, IconBackdrop.PLATE_KRAFT_JOURNAL, IconBackdrop.PLATE_WATERCOLOR_PAPER,
            IconBackdrop.PLATE_TERRAZZO, IconBackdrop.PLATE_BAMBOO_WEAVE, IconBackdrop.POSTAGE_STAMP,
        )
        "dotmatrix" -> listOf(
            IconBackdrop.NONE, IconBackdrop.PLATE_LED_DOT_PANEL, IconBackdrop.PLATE_OSCILLOSCOPE_CRT,
            IconBackdrop.PLATE_MAC_BEZEL, IconBackdrop.PLATE_Y2K_ICE_BOX, IconBackdrop.PLATE_PCB_CYBER,
            IconBackdrop.OBSIDIAN_SQUIRCLE,
        )
        else -> listOf(
            IconBackdrop.NONE, IconBackdrop.HYPER_GLASS, IconBackdrop.SMOKE_GLASS,
            IconBackdrop.AURORA_GLASS, IconBackdrop.OBSIDIAN_SQUIRCLE, IconBackdrop.CERAMIC_SQUIRCLE,
            IconBackdrop.KEYCAP_DARK, IconBackdrop.KEYCAP_CREAM, IconBackdrop.BEZEL_GOLD,
            IconBackdrop.ICE_PRISM, IconBackdrop.POLAROID_FRAME, IconBackdrop.POSTAGE_STAMP,
            IconBackdrop.PLATE_WOOL_FELT, IconBackdrop.PLATE_JADE_WHITE, IconBackdrop.PLATE_CINNABAR_GOLD,
            IconBackdrop.PLATE_PORCELAIN_BLUE, IconBackdrop.PLATE_WAX_SEAL_GOLD, IconBackdrop.PLATE_PCB_CYBER,
            IconBackdrop.PLATE_WIN95_BUTTON, IconBackdrop.PLATE_LED_DOT_PANEL, IconBackdrop.PLATE_Y2K_ICE_BOX,
            IconBackdrop.PLATE_WATERCOLOR_PAPER, IconBackdrop.PLATE_CD_JEWEL_CASE,
        )
    }

    val nextPlateBase = if (lockBackdrop) {
        curBackdrop
    } else {
        val candidates = packPlates.filterNot { it.matchesPreset(curBackdrop) }.ifEmpty { packPlates }
        candidates[Random.nextInt(candidates.size)].copy(official = curBackdrop.official, local = curBackdrop.local)
    }

    val nextOverlayId = if (lockOverlay) curBackdrop.plateOverlay else rollOverlayId(curBackdrop.plateOverlay)
    val nextOverlayStrength = if (lockOverlay) curBackdrop.plateOverlayStrength
    else if (nextOverlayId == IconBackdrop.OVERLAY_NONE) 0 else 44 + Random.nextInt(38)

    val nextBd = nextPlateBase.withOverlay(nextOverlayId, nextOverlayStrength)
        .copy(official = curBackdrop.official, local = curBackdrop.local)

    var nextTone = if (lockBody) {
        curTone
    } else {
        when (Product.STYLE) {
            "line" -> {
                if (Random.nextBoolean()) {
                    val pal = DUOTONE_PALETTES[Random.nextInt(DUOTONE_PALETTES.size)]
                    curTone.copy(
                        fgStyle = IconTone.FG_LINE_NEON, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor,
                        fgTint = 36 + Random.nextInt(40), fgEmboss = 38 + Random.nextInt(44), fgGlow = 48 + Random.nextInt(34),
                        fgShadow = if (nextBd.hasPlate()) 24 else 0,
                        colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100,
                    )
                } else {
                    rollHarmonyIntoTone(
                        curTone.copy(
                            fgStyle = IconTone.FG_LINE_NEON, fgTint = 38 + Random.nextInt(38),
                            fgEmboss = 36 + Random.nextInt(42), fgGlow = 48 + Random.nextInt(34),
                            fgShadow = if (nextBd.hasPlate()) 24 else 0,
                        ),
                        curTone.colorHarmony,
                    )
                }
            }
            "sticker" -> {
                val holo = Random.nextInt(3) == 0
                val pal = STICKER_PALETTES[Random.nextInt(STICKER_PALETTES.size)]
                if (holo || Random.nextBoolean()) {
                    curTone.copy(
                        fgStyle = IconTone.FG_STICKER_BORDER,
                        fgCustomColor = if (holo) 0xFF7DD3FC.toInt() else pal.startColor,
                        fgSecondaryColor = if (holo) 0xFFFF7CE5.toInt() else pal.endColor,
                        fgTint = if (holo) 100 else 58 + Random.nextInt(42),
                        fgEmboss = if (holo) 72 + Random.nextInt(16) else 20 + Random.nextInt(44),
                        fgGlow = if (holo && IconBackdrop.needsDarkPreview(nextBd, curTone)) 26 else 0,
                        fgShadow = if (nextBd.hasPlate()) 34 else 0,
                        colorHarmony = if (holo) IconTone.HARMONY_CYBER_COOL else IconTone.HARMONY_NONE,
                        colorHarmonyStrength = if (holo) 100 else 0,
                    )
                } else {
                    rollHarmonyIntoTone(
                        curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = if (nextBd.hasPlate()) 32 else 0),
                        curTone.colorHarmony,
                    )
                }
            }
            "mac84" -> {
                val pal = MAC84_PALETTES[Random.nextInt(MAC84_PALETTES.size)]
                val flip = Random.nextInt(4) == 0
                val ink = if (flip) pal.endColor else pal.startColor
                val bg = if (flip) pal.startColor else pal.endColor
                val darkBg = IconBackdrop.relativeLuminance(bg) < 0.30
                curTone.copy(
                    fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = ink, fgSecondaryColor = bg,
                    fgTint = if (darkBg) 18 + Random.nextInt(40) else 0,
                    fgEmboss = 18 + Random.nextInt(32), fgGlow = if (darkBg && Random.nextBoolean()) 26 else 0,
                    fgShadow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0,
                )
            }
            "clearvoxel" -> {
                if (Random.nextBoolean()) {
                    val pal = VOXEL_Y2K_PALETTES[Random.nextInt(VOXEL_Y2K_PALETTES.size)]
                    curTone.copy(
                        fgStyle = IconTone.FG_VOXEL_Y2K, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor,
                        fgTint = 56 + Random.nextInt(26), fgEmboss = 36 + Random.nextInt(24),
                        fgShadow = if (nextBd.hasPlate()) 40 else 0,
                        colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100,
                    )
                } else {
                    rollHarmonyIntoTone(
                        curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgEmboss = 18 + Random.nextInt(22), fgGlow = 0, fgShadow = if (nextBd.hasPlate()) 38 else 0),
                        curTone.colorHarmony,
                    )
                }
            }
            "win95", "sketch", "plush", "origami" -> {
                rollHarmonyIntoTone(
                    curTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgEmboss = Random.nextInt(24), fgGlow = 0, fgShadow = if (nextBd.hasPlate()) 24 else 0),
                    curTone.colorHarmony,
                )
            }
            "dotmatrix" -> {
                val pal = DOTMATRIX_PALETTES[Random.nextInt(DOTMATRIX_PALETTES.size)]
                val modeRoll = Random.nextInt(3)
                val h = when (modeRoll) { 0 -> IconTone.HARMONY_NOTHING_RED; 1 -> IconTone.HARMONY_WALLPAPER; else -> IconTone.HARMONY_NONE }
                curTone.copy(
                    fgStyle = IconTone.FG_DOT_MATRIX,
                    fgCustomColor = if (h == IconTone.HARMONY_NOTHING_RED) 0xFFFF3B30.toInt() else pal.startColor,
                    fgSecondaryColor = if (h == IconTone.HARMONY_NOTHING_RED) 0xFF0D1016.toInt() else pal.endColor,
                    fgTint = 62 + Random.nextInt(24), fgEmboss = 40 + Random.nextInt(24),
                    fgGlow = if (h == IconTone.HARMONY_NOTHING_RED || IconBackdrop.relativeLuminance(pal.endColor) < 0.42) 24 + Random.nextInt(26) else 0,
                    fgShadow = if (nextBd.hasPlate()) 24 else 0,
                    colorHarmony = h, colorHarmonyStrength = if (h == IconTone.HARMONY_NONE) 0 else 100,
                )
            }
            else -> {
                val crafts = listOf(
                    IconTone.FG_ORIGINAL, IconTone.FG_FROSTED_WHITE, IconTone.FG_TINTED_GLASS,
                    IconTone.FG_MONO_WHITE, IconTone.FG_MONO_CHARCOAL, IconTone.FG_DUOTONE,
                    IconTone.FG_METAL_RELIEF, IconTone.FG_DEBOSSED, IconTone.FG_INK_OUTLINE,
                    IconTone.FG_OUTLINE_BRAND, IconTone.FG_SDF_RELIGHT, IconTone.FG_EXTRUDE_3D,
                    IconTone.FG_CEL_GOUACHE, IconTone.FG_RISOGRAPH, IconTone.FG_HALFTONE_DITHER,
                    IconTone.FG_GRADIENT_MAP, IconTone.FG_LIQUID_GLASS,
                ).filter { it != curTone.fgStyle }
                val fg = crafts[Random.nextInt(crafts.size)]
                when (fg) {
                    IconTone.FG_DUOTONE -> {
                        val pal = DUOTONE_PALETTES[Random.nextInt(DUOTONE_PALETTES.size)]
                        curTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 56, fgEmboss = 42, fgGlow = 0, fgShadow = 36, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    }
                    IconTone.FG_METAL_RELIEF -> {
                        val pal = METAL_RELIEF_PALETTES[Random.nextInt(METAL_RELIEF_PALETTES.size)]
                        curTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 56, fgEmboss = 36, fgGlow = 0, fgShadow = 56, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    }
                    IconTone.FG_SDF_RELIGHT ->
                        rollHarmonyIntoTone(curTone.copy(fgStyle = fg, fgTint = 72 + Random.nextInt(22), fgEmboss = 48 + Random.nextInt(26), fgGlow = 0, fgShadow = if (nextBd.hasPlate()) 30 else 18, effectMix = 100), curTone.colorHarmony)
                    IconTone.FG_LIQUID_GLASS -> {
                        val pal = LIQUID_GLASS_PALETTES[Random.nextInt(LIQUID_GLASS_PALETTES.size)]
                        val useOrig = Random.nextInt(3) == 0
                        curTone.copy(
                            fgStyle = fg,
                            fgCustomColor = pal.startColor,
                            fgSecondaryColor = pal.endColor,
                            fgTint = 58 + Random.nextInt(20),
                            fgEmboss = 70 + Random.nextInt(18),
                            fgGlow = 0,
                            fgShadow = if (nextBd.hasPlate()) 34 else 26,
                            colorHarmony = if (useOrig) IconTone.HARMONY_NONE else IconTone.HARMONY_WALLPAPER,
                            colorHarmonyStrength = if (useOrig) 0 else 100,
                            effectMix = 100,
                        )
                    }
                    IconTone.FG_EXTRUDE_3D ->
                        rollHarmonyIntoTone(curTone.copy(fgStyle = fg, fgCustomColor = 0xFF1F2937.toInt(), fgTint = 24, fgEmboss = 46 + Random.nextInt(32), fgGlow = 0, fgShadow = if (nextBd.hasPlate()) 28 else 16, effectMix = 100), curTone.colorHarmony)
                    IconTone.FG_CEL_GOUACHE ->
                        rollHarmonyIntoTone(curTone.copy(fgStyle = fg, fgTint = 48 + Random.nextInt(28), fgEmboss = 40 + Random.nextInt(28), fgGlow = 0, fgShadow = if (nextBd.hasPlate()) 22 else 0, effectMix = 100), curTone.colorHarmony)
                    IconTone.FG_RISOGRAPH -> {
                        val pal = RISO_INK_PALETTES[Random.nextInt(RISO_INK_PALETTES.size)]
                        curTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 36 + Random.nextInt(28), fgEmboss = 40 + Random.nextInt(30), fgGlow = 0, fgShadow = 20, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0, effectMix = 100)
                    }
                    IconTone.FG_HALFTONE_DITHER ->
                        curTone.copy(fgStyle = fg, fgTint = if (Random.nextBoolean()) 16 else 68, fgEmboss = 34 + Random.nextInt(24), fgGlow = 0, fgShadow = 18, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0, effectMix = 100)
                    IconTone.FG_GRADIENT_MAP -> {
                        val pal = GRADIENT_MAP_PALETTES[Random.nextInt(GRADIENT_MAP_PALETTES.size)]
                        curTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 48, fgEmboss = 24, fgGlow = 0, fgShadow = 26, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0, effectMix = 100)
                    }
                    IconTone.FG_DEBOSSED, IconTone.FG_INK_OUTLINE, IconTone.FG_TINTED_GLASS, IconTone.FG_ORIGINAL ->
                        rollHarmonyIntoTone(curTone.copy(fgStyle = fg, fgTint = 52, fgEmboss = if (fg == IconTone.FG_ORIGINAL) 24 else 0, fgGlow = 0, fgShadow = if (nextBd.hasPlate()) 32 else 0), curTone.colorHarmony)
                    else ->
                        curTone.copy(fgStyle = fg, fgOpacity = 96, fgTint = 52, fgEmboss = 30, fgGlow = if (fg == IconTone.FG_OUTLINE_BRAND) 56 else 0, fgShadow = 34, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                }
            }
        }
    }

    if (!lockBody) {
        val warn = detectGlassContrastWarning(nextBd, nextTone)
        if (warn != null) nextTone = warn.fixTone(nextTone)
    }
    val bdLabel = if (nextBd.hasPlate()) nextBd.styleName() else "无底"
    val bodyLabel = nextTone.foregroundTag().ifEmpty { "原彩" }
    val ovLabel = if (nextBd.hasOverlay()) nextBd.overlayName() else "无叠加"
    return RemixResult(nextBd, nextTone, "混搭：$bdLabel × $bodyLabel × $ovLabel")
}

/**
 * Genuine 3-layer independent mashup generator for universal & signature packs.
 * Rolls Layer 1 (color harmony), Layer 2 (body craft), and Layer 3 (overlay) independently
 * while respecting locked layers.
 */
internal fun remixThreeLayerTone(
    curBackdrop: IconBackdrop,
    curTone: IconTone,
    lockColor: Boolean,
    lockBody: Boolean,
    lockOverlay: Boolean,
): RemixResult {
    var nextTone = curTone
    if (!lockBody) {
        nextTone = when (Product.STYLE) {
            "mac84" -> {
                val pal = MAC84_PALETTES[Random.nextInt(MAC84_PALETTES.size)]
                val flip = Random.nextInt(4) == 0
                val start = if (flip) pal.endColor else pal.startColor
                val end = if (flip) pal.startColor else pal.endColor
                val darkCard = IconBackdrop.relativeLuminance(end) < 0.30
                nextTone.copy(
                    fgStyle = IconTone.FG_DUOTONE_REMAP, fgCustomColor = start, fgSecondaryColor = end,
                    fgTint = if (darkCard) 28 + Random.nextInt(32) else 0,
                    fgEmboss = 22 + Random.nextInt(38), fgGlow = if (darkCard && Random.nextBoolean()) 28 else 0,
                    colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0,
                )
            }
            "blackgold" -> {
                val pal = BLACKGOLD_PALETTES[Random.nextInt(BLACKGOLD_PALETTES.size)]
                nextTone.copy(
                    fgStyle = IconTone.FG_METAL_REMAP, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor,
                    fgTint = 48 + Random.nextInt(24), fgEmboss = 22 + Random.nextInt(24),
                    fgGlow = if (Random.nextInt(3) == 0) 20 else 0, fgLightAngle = listOf(0, 45, 270, 315)[Random.nextInt(4)],
                    colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0,
                )
            }
            "braun" -> {
                val pal = BRAUN_PALETTES[Random.nextInt(BRAUN_PALETTES.size)]
                nextTone.copy(
                    fgStyle = IconTone.FG_ACCENT_REMAP, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor,
                    fgTint = 52 + Random.nextInt(28), fgEmboss = 28 + Random.nextInt(26), fgGlow = 0,
                    colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0,
                )
            }
            "minimal" -> {
                if (Random.nextInt(3) == 0) {
                    nextTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgEmboss = Random.nextInt(22), fgGlow = 0)
                } else {
                    val pal = MINIMAL_PALETTES[Random.nextInt(MINIMAL_PALETTES.size)]
                    nextTone.copy(
                        fgStyle = IconTone.FG_MINIMAL_IOS18, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor,
                        fgTint = 34 + Random.nextInt(24), fgEmboss = 42 + Random.nextInt(22),
                        fgGlow = if (Random.nextBoolean()) 22 else 0,
                        colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100,
                    )
                }
            }
            else -> {
                val crafts = listOf(
                    IconTone.FG_ORIGINAL, IconTone.FG_INK_OUTLINE, IconTone.FG_DEBOSSED,
                    IconTone.FG_DUOTONE, IconTone.FG_METAL_RELIEF, IconTone.FG_PHOSPHOR,
                    IconTone.FG_OUTLINE_BRAND, IconTone.FG_MONO_WHITE, IconTone.FG_MONO_CHARCOAL,
                    IconTone.FG_SDF_RELIGHT, IconTone.FG_EXTRUDE_3D, IconTone.FG_CEL_GOUACHE,
                    IconTone.FG_RISOGRAPH, IconTone.FG_HALFTONE_DITHER, IconTone.FG_GRADIENT_MAP,
                    IconTone.FG_LIQUID_GLASS,
                ).filter { it != curTone.fgStyle }
                val fg = crafts[Random.nextInt(crafts.size)]
                when (fg) {
                    IconTone.FG_DUOTONE -> {
                        val pal = DUOTONE_PALETTES[Random.nextInt(DUOTONE_PALETTES.size)]
                        nextTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 54, fgEmboss = 38, fgGlow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    }
                    IconTone.FG_METAL_RELIEF -> {
                        val pal = METAL_RELIEF_PALETTES[Random.nextInt(METAL_RELIEF_PALETTES.size)]
                        nextTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 56, fgEmboss = 32, fgGlow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    }
                    IconTone.FG_PHOSPHOR -> nextTone.copy(fgStyle = fg, fgTint = 48, fgGlow = 42, fgEmboss = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    IconTone.FG_OUTLINE_BRAND -> nextTone.copy(fgStyle = fg, fgTint = 48, fgGlow = 56, fgEmboss = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    IconTone.FG_MONO_WHITE, IconTone.FG_MONO_CHARCOAL -> nextTone.copy(fgStyle = fg, fgEmboss = 32, fgGlow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    IconTone.FG_SDF_RELIGHT -> nextTone.copy(fgStyle = fg, fgTint = 78, fgEmboss = 60, fgGlow = 0, fgShadow = 24, effectMix = 100)
                    IconTone.FG_LIQUID_GLASS -> {
                        val pal = LIQUID_GLASS_PALETTES[Random.nextInt(LIQUID_GLASS_PALETTES.size)]
                        val useOrig = Random.nextInt(3) == 0
                        nextTone.copy(
                            fgStyle = fg,
                            fgCustomColor = pal.startColor,
                            fgSecondaryColor = pal.endColor,
                            fgTint = 60 + Random.nextInt(18),
                            fgEmboss = 72 + Random.nextInt(16),
                            fgGlow = 0,
                            fgShadow = 26,
                            colorHarmony = if (useOrig) IconTone.HARMONY_NONE else IconTone.HARMONY_WALLPAPER,
                            colorHarmonyStrength = if (useOrig) 0 else 100,
                            effectMix = 100,
                        )
                    }
                    IconTone.FG_EXTRUDE_3D -> nextTone.copy(fgStyle = fg, fgCustomColor = 0xFF1F2937.toInt(), fgTint = 26, fgEmboss = 58, fgGlow = 0, fgShadow = 20, effectMix = 100)
                    IconTone.FG_CEL_GOUACHE -> nextTone.copy(fgStyle = fg, fgTint = 58, fgEmboss = 50, fgGlow = 0, fgShadow = 0, effectMix = 100)
                    IconTone.FG_RISOGRAPH -> {
                        val pal = RISO_INK_PALETTES[Random.nextInt(RISO_INK_PALETTES.size)]
                        nextTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 46, fgEmboss = 54, fgGlow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0, effectMix = 100)
                    }
                    IconTone.FG_HALFTONE_DITHER -> nextTone.copy(fgStyle = fg, fgTint = if (Random.nextBoolean()) 16 else 68, fgEmboss = 42, fgGlow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0, effectMix = 100)
                    IconTone.FG_GRADIENT_MAP -> {
                        val pal = GRADIENT_MAP_PALETTES[Random.nextInt(GRADIENT_MAP_PALETTES.size)]
                        nextTone.copy(fgStyle = fg, fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, fgTint = 50, fgEmboss = 24, fgGlow = 0, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0, effectMix = 100)
                    }
                    else -> nextTone.copy(fgStyle = fg, fgTint = 52, fgEmboss = if (fg == IconTone.FG_ORIGINAL) Random.nextInt(32) else 0, fgGlow = 0)
                }
            }
        }
    }

    if (!lockColor) {
        val supportsHarmony = nextTone.fgStyle == IconTone.FG_ORIGINAL ||
            nextTone.fgStyle == IconTone.FG_AUTO ||
            nextTone.fgStyle == IconTone.FG_TINTED_GLASS ||
            nextTone.fgStyle == IconTone.FG_DEBOSSED ||
            nextTone.fgStyle == IconTone.FG_INK_OUTLINE
        if (supportsHarmony) {
            nextTone = rollHarmonyIntoTone(nextTone, curTone.colorHarmony)
        }
    }

    val nextOvId = if (lockOverlay) curBackdrop.plateOverlay else rollOverlayId(curBackdrop.plateOverlay)
    val nextOvStrength = if (lockOverlay) curBackdrop.plateOverlayStrength
    else if (nextOvId == IconBackdrop.OVERLAY_NONE) 0 else 44 + Random.nextInt(38)
    val nextBd = IconBackdrop.NONE.withOverlay(nextOvId, nextOvStrength)
        .copy(official = nextTone.official, local = nextTone.local)

    val colorLabel = if (nextTone.colorHarmony != IconTone.HARMONY_NONE && nextTone.colorHarmonyStrength > 0) nextTone.harmonyShortName() else "原色"
    val bodyLabel = if (nextTone.fgStyle == IconTone.FG_AUTO || nextTone.fgStyle == IconTone.FG_ORIGINAL) "原彩" else nextTone.fgStyleName()
    val ovLabel = if (nextBd.hasOverlay()) nextBd.overlayName() else "无叠加"
    return RemixResult(nextBd, nextTone, "混搭：$colorLabel × $bodyLabel × $ovLabel")
}

internal fun shortGlassStyleLabel(backdrop: IconBackdrop, tone: IconTone): String {
    activeBackdropPresets().firstOrNull { it.matches(backdrop, tone) }?.let { return it.name }
    if (!backdrop.hasPlate()) {
        val fgTag = tone.foregroundTag()
        return if (fgTag.isNotEmpty()) "无底·$fgTag" else "无底原彩"
    }
    val bd = backdrop.styleName()
    val fg = tone.foregroundTag()
    return if (fg.isNotEmpty() && (bd.length + fg.length <= 6)) "$bd·$fg" else bd
}

internal data class GlassContrastFix(
    val message: String,
    val actionLabel: String,
    val fixTone: (IconTone) -> IconTone,
)

internal fun detectGlassContrastWarning(backdrop: IconBackdrop, tone: IconTone): GlassContrastFix? {
    if (!backdrop.hasPlate()) return null
    val fgStyle = tone.resolvedFgStyle(backdrop)
    val customPlateLum = if (backdrop.dualColorPlate) {
        0.5 * (IconBackdrop.relativeLuminance(backdrop.customColor) + IconBackdrop.relativeLuminance(backdrop.secondaryColor))
    } else {
        IconBackdrop.relativeLuminance(backdrop.customColor)
    }
    val plateIsLight = when {
        backdrop.isLightImagePlate() -> backdrop.glassTint != IconBackdrop.GLASS_TINT_BRAND
        backdrop.isLightStylizedPlate() -> true
        backdrop.style == IconBackdrop.STYLE_POP && backdrop.plateVariant == 1 -> true
        backdrop.isGlass() && backdrop.glassTint == IconBackdrop.GLASS_TINT_FROST &&
            (backdrop.fillOpacity >= 40 || backdrop.plateOverlay == IconBackdrop.OVERLAY_CRYSTAL_BUBBLE) -> true
        backdrop.style == IconBackdrop.STYLE_BRAND &&
            (backdrop.brandMode == IconBackdrop.BRAND_MODE_WHITE || backdrop.brandMode == IconBackdrop.BRAND_MODE_TINT) -> true
        backdrop.style == IconBackdrop.STYLE_BRAND &&
            backdrop.brandMode == IconBackdrop.BRAND_MODE_CUSTOM &&
            customPlateLum > 0.62 -> true
        else -> false
    }
    val plateIsDark = when {
        backdrop.isDarkImagePlate() -> true
        backdrop.isDarkStylizedPlate() -> true
        backdrop.style == IconBackdrop.STYLE_DARK -> true
        backdrop.isGlass() && backdrop.glassTint == IconBackdrop.GLASS_TINT_SMOKE && backdrop.fillOpacity >= 38 -> true
        backdrop.isGlass() && backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM &&
            backdrop.fillOpacity >= 38 && customPlateLum < 0.14 -> true
        backdrop.style == IconBackdrop.STYLE_BRAND &&
            backdrop.brandMode == IconBackdrop.BRAND_MODE_CUSTOM &&
            customPlateLum < 0.14 -> true
        backdrop.isOutline() && backdrop.fillOpacity >= 40 -> true
        else -> false
    }
    val fgIsLight = fgStyle == IconTone.FG_MONO_WHITE || fgStyle == IconTone.FG_FROSTED_WHITE ||
        fgStyle == IconTone.FG_OUTLINE_WHITE ||
        (fgStyle == IconTone.FG_MONO_CUSTOM && IconBackdrop.relativeLuminance(tone.fgCustomColor) > 0.72) ||
        (fgStyle == IconTone.FG_OUTLINE_CUSTOM && IconBackdrop.relativeLuminance(tone.fgCustomColor) > 0.72) ||
        (fgStyle == IconTone.FG_LINE_NEON && tone.colorHarmony == IconTone.HARMONY_WALLPAPER &&
            IconBackdrop.relativeLuminance(tone.fgCustomColor) > 0.72) ||
        (fgStyle == IconTone.FG_DUOTONE &&
            0.5 * (IconBackdrop.relativeLuminance(tone.fgCustomColor) + IconBackdrop.relativeLuminance(tone.fgSecondaryColor)) > 0.74)
    val fgIsDark = fgStyle == IconTone.FG_MONO_CHARCOAL ||
        (fgStyle == IconTone.FG_MONO_CUSTOM && IconBackdrop.relativeLuminance(tone.fgCustomColor) < 0.10) ||
        (fgStyle == IconTone.FG_OUTLINE_CUSTOM && IconBackdrop.relativeLuminance(tone.fgCustomColor) < 0.10) ||
        (fgStyle == IconTone.FG_DUOTONE &&
            0.5 * (IconBackdrop.relativeLuminance(tone.fgCustomColor) + IconBackdrop.relativeLuminance(tone.fgSecondaryColor)) < 0.10)
    return when {
        plateIsLight && fgIsLight -> GlassContrastFix(
            message = "浅色底板配浅色前景易隐身",
            actionLabel = "切深炭",
            fixTone = { it.copy(fgStyle = IconTone.FG_MONO_CHARCOAL, fgOpacity = 100) },
        )
        plateIsDark && fgIsDark -> GlassContrastFix(
            message = "深色底板配深色前景易隐身",
            actionLabel = "切霜白",
            fixTone = { it.copy(fgStyle = IconTone.FG_FROSTED_WHITE, fgOpacity = 100) },
        )
        else -> null
    }
}

internal fun shortToneLabel(tone: IconTone, backdrop: IconBackdrop = IconBackdrop.NONE): String {
    val presetName = activeUniversalTonePresets().firstOrNull { it.id != "tone_default" && it.matches(tone, backdrop) }?.name
    val fgTag = tone.foregroundTag()
    val base = when {
        presetName != null -> presetName
        fgTag.isNotEmpty() -> fgTag
        tone.hasColorOrFx() -> "已调色"
        backdrop.hasOverlay() -> backdrop.overlayName()
        else -> ""
    }
    val clipTag = if (backdrop.hasCornerClip()) backdrop.cornerLabel() else ""
    return when {
        base.isNotEmpty() && clipTag.isNotEmpty() -> "$base · $clipTag"
        clipTag.isNotEmpty() -> clipTag
        base.isNotEmpty() -> base
        else -> "默认"
    }
}

internal fun shortAppearanceSummary(
    backdrop: IconBackdrop,
    tone: IconTone,
    hasBackdropStudio: Boolean,
): String = if (hasBackdropStudio) {
    if (!backdrop.isEnabled && !tone.hasColorOrFx()) "默认"
    else shortGlassStyleLabel(backdrop, tone)
} else {
    shortToneLabel(tone, backdrop)
}

internal fun IconTone.copy(
    brightness: Int = this.brightness,
    warmth: Int = this.warmth,
    saturation: Int = this.saturation,
    contrast: Int = this.contrast,
    scale: Int = this.scale,
    official: Boolean = this.official,
    local: Boolean = this.local,
    fgStyle: Int = this.fgStyle,
    fgCustomColor: Int = this.fgCustomColor,
    fgOpacity: Int = this.fgOpacity,
    fgTint: Int = this.fgTint,
    fgEmboss: Int = this.fgEmboss,
    fgGlow: Int = this.fgGlow,
    fgShadow: Int = this.fgShadow,
    fgLightAngle: Int = this.fgLightAngle,
    fgSecondaryColor: Int = this.fgSecondaryColor,
    colorHarmony: Int = this.colorHarmony,
    colorHarmonyStrength: Int = this.colorHarmonyStrength,
    preShadows: Int = this.preShadows,
    effectMix: Int = this.effectMix,
): IconTone = IconTone(
    brightness, warmth, saturation, contrast, scale, official, local,
    fgStyle, fgCustomColor, fgOpacity, fgTint, fgEmboss, fgGlow, fgShadow, fgLightAngle,
    fgSecondaryColor, colorHarmony, colorHarmonyStrength, preShadows, effectMix, 0,
)

internal fun IconBackdrop.copy(
    style: Int = this.style,
    corner: Int = this.corner,
    iconScale: Int = this.iconScale,
    outerInset: Int = this.outerInset,
    official: Boolean = this.official,
    local: Boolean = this.local,
    rim: Int = this.rim,
    squircle: Boolean = this.squircle,
    glassTint: Int = this.glassTint,
    fillOpacity: Int = this.fillOpacity,
    chromatic: Int = this.chromatic,
    brandMode: Int = this.brandMode,
    customColor: Int = this.customColor,
    plateLightness: Int = this.plateLightness,
    plateGradient: Int = this.plateGradient,
    innerGlow: Int = this.innerGlow,
    shadow: Int = this.shadow,
    lightAngle: Int = this.lightAngle,
    rimWidth: Int = this.rimWidth,
    ambientGlow: Int = this.ambientGlow,
    caustics: Int = this.caustics,
    specularSweep: Int = this.specularSweep,
    plateTexture: Int = this.plateTexture,
    plateTextureStrength: Int = this.plateTextureStrength,
    secondaryColor: Int = this.secondaryColor,
    dualColorPlate: Boolean = this.dualColorPlate,
    tintOverride: Int = this.tintOverride,
    plateVariant: Int = this.plateVariant,
    plateDepth: Int = this.plateDepth,
    plateImageKey: String = this.plateImageKey,
    plateOverlay: Int = this.plateOverlay,
    plateOverlayStrength: Int = this.plateOverlayStrength,
    clipShape: Boolean = this.clipShape,
): IconBackdrop = IconBackdrop(
    style, corner, iconScale, outerInset, official, local, rim, squircle,
    glassTint, fillOpacity, chromatic, brandMode, customColor, plateLightness, plateGradient, innerGlow, shadow,
    lightAngle, rimWidth, ambientGlow, caustics, specularSweep,
    plateTexture, plateTextureStrength, secondaryColor, dualColorPlate, tintOverride,
    plateVariant, plateDepth, plateImageKey, plateOverlay, plateOverlayStrength, clipShape,
)
