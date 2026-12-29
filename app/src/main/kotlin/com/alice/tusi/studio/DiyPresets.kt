package com.alice.tusi.studio

import kotlin.random.Random

enum class DiyPresetCategory(val label: String) {
    ALL("全部"),
    FILTER("滤镜"),
    PLATE("底板"),
    CRAFT("质感"),
    MONO("单色"),
}

data class DiyLookPreset(
    val id: String,
    val name: String,
    val category: DiyPresetCategory,
    val tone: StudioToneConfig,
    val backdrop: StudioBackdropConfig,
    val preferDarkStage: Boolean = false,
)

val DIY_SWATCH_COLORS: List<Int> = listOf(
    0xFF3B6DF6.toInt(),
    0xFF0EA5E9.toInt(),
    0xFF10B981.toInt(),
    0xFF6B9080.toInt(),
    0xFFF59E0B.toInt(),
    0xFFEA580C.toInt(),
    0xFFEF4444.toInt(),
    0xFFEC4899.toInt(),
    0xFF8B5CF6.toInt(),
    0xFF334155.toInt(),
    0xFF1E1E22.toInt(),
    0xFFF4EDE2.toInt(),
)

val DIY_LOOK_PRESETS: List<DiyLookPreset> = listOf(
    DiyLookPreset(
        id = "default",
        name = "原味默认",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(),
        backdrop = StudioBackdropConfig(),
    ),
    DiyLookPreset(
        id = "liquid_glass",
        name = "液态玻璃",
        category = DiyPresetCategory.PLATE,
        tone = StudioToneConfig(shadow = 24),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.LIQUID_GLASS,
            foregroundScalePercent = 76,
            overlay = StudioPlateOverlay.GLOSS_ARC,
            overlayStrength = 70,
        ),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "ceramic",
        name = "冰瓷浅底",
        category = DiyPresetCategory.PLATE,
        tone = StudioToneConfig(brightness = 2, contrast = 4, shadow = 14),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.CERAMIC_WHITE,
            foregroundScalePercent = 78,
            overlay = StudioPlateOverlay.GLASS_RIM,
            overlayStrength = 55,
        ),
    ),
    DiyLookPreset(
        id = "obsidian_gold",
        name = "黑曜鎏金",
        category = DiyPresetCategory.PLATE,
        tone = StudioToneConfig(fgEffect = StudioFgEffect.DUOTONE_GOLD, shadow = 28),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.OBSIDIAN_GOLD,
            foregroundScalePercent = 74,
            overlay = StudioPlateOverlay.GOLD_FRAME,
            overlayStrength = 60,
        ),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "aurora",
        name = "极光玻璃",
        category = DiyPresetCategory.PLATE,
        tone = StudioToneConfig(fgEffect = StudioFgEffect.MONO_WHITE, shadow = 20),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.GRADIENT_AURORA,
            foregroundScalePercent = 74,
            overlay = StudioPlateOverlay.GLOSS_ARC,
            overlayStrength = 65,
        ),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "keycap",
        name = "立体键帽",
        category = DiyPresetCategory.PLATE,
        tone = StudioToneConfig(emboss = 36, shadow = 22),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.KEYCAP,
            foregroundScalePercent = 70,
            cornerPercent = 22,
        ),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "outline_neon",
        name = "极简线框",
        category = DiyPresetCategory.PLATE,
        tone = StudioToneConfig(glow = 48),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.OUTLINE_NEON,
            foregroundScalePercent = 74,
        ),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "film",
        name = "暖阳胶片",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(warmth = 8, harmony = StudioColorHarmony.FILM, harmonyStrength = 80),
        backdrop = StudioBackdropConfig(overlay = StudioPlateOverlay.SUN_WINDOW, overlayStrength = 52),
    ),
    DiyLookPreset(
        id = "morandi",
        name = "莫兰迪雾",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(saturation = 86, harmony = StudioColorHarmony.MORANDI, harmonyStrength = 82),
        backdrop = StudioBackdropConfig(),
    ),
    DiyLookPreset(
        id = "fuji",
        name = "富士负片",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(contrast = 6, harmony = StudioColorHarmony.FUJI, harmonyStrength = 80),
        backdrop = StudioBackdropConfig(),
    ),
    DiyLookPreset(
        id = "kodak",
        name = "柯达金卷",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(warmth = 6, harmony = StudioColorHarmony.KODAK, harmonyStrength = 82),
        backdrop = StudioBackdropConfig(),
    ),
    DiyLookPreset(
        id = "cyber",
        name = "赛博冷青",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(contrast = 8, harmony = StudioColorHarmony.CYBER, harmonyStrength = 80, glow = 26),
        backdrop = StudioBackdropConfig(),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "matcha",
        name = "奶油抹茶",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(harmony = StudioColorHarmony.MATCHA, harmonyStrength = 82),
        backdrop = StudioBackdropConfig(),
    ),
    DiyLookPreset(
        id = "vapor",
        name = "蒸汽波",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(harmony = StudioColorHarmony.VAPOR, harmonyStrength = 80, glow = 32),
        backdrop = StudioBackdropConfig(),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "nothing_red",
        name = "Nothing红白",
        category = DiyPresetCategory.FILTER,
        tone = StudioToneConfig(contrast = 10, harmony = StudioColorHarmony.NOTHING_RED, harmonyStrength = 85),
        backdrop = StudioBackdropConfig(preset = StudioBackdropPreset.DARK_CHARCOAL, foregroundScalePercent = 78),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "droplet",
        name = "露珠穹顶",
        category = DiyPresetCategory.CRAFT,
        tone = StudioToneConfig(brightness = 2, contrast = 6, emboss = 28),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.LIQUID_GLASS,
            foregroundScalePercent = 76,
            overlay = StudioPlateOverlay.WATER_DROPLET,
            overlayStrength = 88,
        ),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "prism",
        name = "棱镜色散",
        category = DiyPresetCategory.CRAFT,
        tone = StudioToneConfig(saturation = 112, emboss = 24),
        backdrop = StudioBackdropConfig(
            preset = StudioBackdropPreset.DARK_CHARCOAL,
            foregroundScalePercent = 76,
            overlay = StudioPlateOverlay.PRISM,
            overlayStrength = 85,
        ),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "ink_outline",
        name = "漫画描边",
        category = DiyPresetCategory.CRAFT,
        tone = StudioToneConfig(fgEffect = StudioFgEffect.INK_OUTLINE, contrast = 8),
        backdrop = StudioBackdropConfig(),
    ),
    DiyLookPreset(
        id = "sticker",
        name = "贴纸白边",
        category = DiyPresetCategory.CRAFT,
        tone = StudioToneConfig(fgEffect = StudioFgEffect.STICKER, shadow = 28),
        backdrop = StudioBackdropConfig(),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "gold",
        name = "香槟鎏金",
        category = DiyPresetCategory.MONO,
        tone = StudioToneConfig(fgEffect = StudioFgEffect.DUOTONE_GOLD, emboss = 38, shadow = 32),
        backdrop = StudioBackdropConfig(),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "chrome",
        name = "液态铬银",
        category = DiyPresetCategory.MONO,
        tone = StudioToneConfig(fgEffect = StudioFgEffect.DUOTONE_CHROME, emboss = 44, shadow = 28),
        backdrop = StudioBackdropConfig(),
        preferDarkStage = true,
    ),
    DiyLookPreset(
        id = "monet_blue",
        name = "莫奈纯色",
        category = DiyPresetCategory.MONO,
        tone = StudioToneConfig(fgEffect = StudioFgEffect.MONO_CUSTOM, fgAccentArgb = 0xFF5B8DEF.toInt(), emboss = 32, shadow = 20),
        backdrop = StudioBackdropConfig(preset = StudioBackdropPreset.CERAMIC_WHITE, foregroundScalePercent = 76),
    ),
)

fun generateRandomLook(rng: Random = Random.Default): DiyLookPreset {
    val nonDefault = DIY_LOOK_PRESETS.filter { it.id != "default" }
    val base = nonDefault[rng.nextInt(nonDefault.size)]
    val randomShape = StudioPlateShape.entries[rng.nextInt(StudioPlateShape.entries.size)]
    val randomSwatch = DIY_SWATCH_COLORS[rng.nextInt(DIY_SWATCH_COLORS.size)]
    return base.copy(
        tone = base.tone.copy(
            hueShift = if (rng.nextBoolean()) rng.nextInt(-30, 31) else 0,
            fgAccentArgb = randomSwatch,
        ),
        backdrop = if (base.backdrop.isEnabled) {
            base.backdrop.copy(shape = randomShape, customColorArgb = randomSwatch)
        } else {
            base.backdrop
        },
    )
}
