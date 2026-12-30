package com.alice.toast

import android.graphics.Color as AndroidColor

private fun brightenForDark(argb: Int, minValue: Float = 0.72f, targetValue: Float = 0.84f): Int {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(argb, hsv)
    if (hsv[2] < minValue) hsv[2] = targetValue
    return AndroidColor.HSVToColor(hsv)
}

internal fun ToastAppState.applyUniversalWallpaperHarmony() {
    val primary = wallpaperPaletteColors.firstOrNull()
    if (primary == null) {
        toast("暂时无法获取壁纸主色")
        return
    }
    ensureAppearanceDraftInitialized()
    val curTone = effectiveGlobalTone()
    val brightColor = brightenForDark(primary)
    val secondary = wallpaperPaletteColors.getOrNull(1) ?: brightColor
    val nextTone = when (curTone.fgStyle) {
        IconTone.FG_MONO_CUSTOM, IconTone.FG_OUTLINE_CUSTOM ->
            curTone.copy(fgCustomColor = brightColor)
        IconTone.FG_DUOTONE, IconTone.FG_METAL_RELIEF ->
            curTone.copy(fgCustomColor = primary, fgSecondaryColor = secondary)
        IconTone.FG_DUOTONE_REMAP -> {
            val darkBg = IconBackdrop.relativeLuminance(primary) < 0.35
            curTone.copy(
                fgCustomColor = if (darkBg) 0xFFF4EFE6.toInt() else 0xFF1A1A1A.toInt(),
                fgSecondaryColor = primary,
            )
        }
        IconTone.FG_METAL_REMAP -> {
            val lightBase = IconBackdrop.relativeLuminance(primary) >= 0.42
            curTone.copy(
                fgCustomColor = if (lightBase) 0xFF1E3A5F.toInt() else brightColor,
                fgSecondaryColor = primary,
            )
        }
        IconTone.FG_ACCENT_REMAP ->
            curTone.copy(fgCustomColor = brightColor)
        IconTone.FG_STICKER_BORDER ->
            curTone.copy(
                fgCustomColor = primary,
                fgSecondaryColor = secondary,
                colorHarmony = IconTone.HARMONY_NONE,
                colorHarmonyStrength = 0,
            )
        IconTone.FG_DOT_MATRIX ->
            curTone.copy(
                fgCustomColor = brightColor,
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                colorHarmonyStrength = 100,
            )
        IconTone.FG_MINIMAL_IOS18 ->
            curTone.copy(
                fgCustomColor = brightColor,
                fgSecondaryColor = secondary,
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                colorHarmonyStrength = 100,
            )
        IconTone.FG_VOXEL_Y2K, IconTone.FG_LIQUID_GLASS ->
            curTone.copy(
                fgCustomColor = primary,
                fgSecondaryColor = secondary,
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                colorHarmonyStrength = 100,
            )
        else -> if (curTone.colorHarmony == IconTone.HARMONY_SPLIT_TONE) {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(primary, hsv)
            hsv[2] = (hsv[2] * 0.56f).coerceIn(0.14f, 0.45f)
            curTone.copy(
                fgCustomColor = AndroidColor.HSVToColor(hsv),
                fgSecondaryColor = brightColor,
                colorHarmonyStrength = if (curTone.colorHarmonyStrength < 20) 76 else curTone.colorHarmonyStrength,
            )
        } else {
            curTone.copy(
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                fgCustomColor = primary,
                colorHarmonyStrength = if (curTone.colorHarmonyStrength < 20) 68 else curTone.colorHarmonyStrength,
            )
        }
    }
    updateAppearanceLive(toneProfile.backdrop, nextTone)
    toast("已按当前壁纸协同配色")
}

internal fun ToastAppState.applyGlassWallpaperHarmony() {
    val primary = wallpaperPaletteColors.firstOrNull()
    if (primary == null) {
        toast("暂时无法获取壁纸主色")
        return
    }
    ensureAppearanceDraftInitialized()
    val curBackdrop = effectiveBackdrop()
    val curTone = effectiveGlobalTone()
    val brightBg = IconBackdrop.relativeLuminance(primary) > 0.48
    val brightColor = if (brightBg) {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(primary, hsv)
        hsv[2] = hsv[2].coerceAtLeast(0.78f)
        AndroidColor.HSVToColor(hsv)
    } else {
        brightenForDark(primary)
    }
    val secondary = wallpaperPaletteColors.getOrNull(1) ?: brightColor
    var nextBackdrop = curBackdrop
    var nextTone = curTone
    when {
        "line" == Product.STYLE && curTone.fgStyle == IconTone.FG_LINE_NEON -> {
            nextTone = curTone.copy(
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                colorHarmonyStrength = 100,
                fgCustomColor = brightColor,
            )
        }
        curTone.fgStyle == IconTone.FG_VOXEL_Y2K ||
            curTone.fgStyle == IconTone.FG_MINIMAL_IOS18 ||
            curTone.fgStyle == IconTone.FG_LIQUID_GLASS -> {
            nextTone = curTone.copy(
                fgCustomColor = if (curTone.fgStyle == IconTone.FG_MINIMAL_IOS18) brightColor else primary,
                fgSecondaryColor = secondary,
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                colorHarmonyStrength = 100,
            )
        }
        curTone.fgStyle == IconTone.FG_DOT_MATRIX -> {
            nextTone = curTone.copy(
                fgCustomColor = brightColor,
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                colorHarmonyStrength = 100,
            )
        }
        curTone.colorHarmony == IconTone.HARMONY_SPLIT_TONE -> {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(primary, hsv)
            hsv[2] = (hsv[2] * 0.56f).coerceIn(0.14f, 0.45f)
            nextTone = curTone.copy(
                fgCustomColor = AndroidColor.HSVToColor(hsv),
                fgSecondaryColor = brightColor,
                colorHarmonyStrength = if (curTone.colorHarmonyStrength < 20) 76 else curTone.colorHarmonyStrength,
            )
        }
        curTone.colorHarmony == IconTone.HARMONY_WALLPAPER -> {
            nextTone = curTone.copy(
                fgCustomColor = primary,
                colorHarmonyStrength = if (curTone.colorHarmonyStrength < 20) 65 else curTone.colorHarmonyStrength,
            )
        }
        curBackdrop.isImagePlate() -> {
            nextBackdrop = curBackdrop.copy(
                glassTint = IconBackdrop.GLASS_TINT_CUSTOM,
                customColor = primary,
                fillOpacity = curBackdrop.fillOpacity.coerceIn(58, 82),
            )
        }
        !curBackdrop.hasPlate() -> {
            nextTone = curTone.copy(
                fgStyle = IconTone.FG_MONO_CUSTOM,
                fgCustomColor = brightColor,
                fgTint = 68,
                fgEmboss = 48,
                fgGlow = if (brightBg) 0 else 28,
                fgShadow = if (brightBg) 28 else 36,
            )
        }
        curBackdrop.style == IconBackdrop.STYLE_ACRYLIC ||
            curBackdrop.style == IconBackdrop.STYLE_POP ||
            curBackdrop.style == IconBackdrop.STYLE_SCULPT -> {
            nextBackdrop = curBackdrop.copy(
                plateVariant = 2,
                customColor = primary,
                secondaryColor = secondary,
            )
            if (curBackdrop.style == IconBackdrop.STYLE_POP) {
                nextTone = curTone.copy(fgStyle = IconTone.FG_INK_OUTLINE, fgTint = 56)
            }
        }
        curBackdrop.isStylized() -> {
            nextTone = curTone.copy(
                colorHarmony = IconTone.HARMONY_WALLPAPER,
                fgCustomColor = primary,
                colorHarmonyStrength = if (curTone.colorHarmonyStrength < 20) 65 else curTone.colorHarmonyStrength,
            )
        }
        curBackdrop.isGlass() -> {
            nextBackdrop = curBackdrop.copy(
                glassTint = IconBackdrop.GLASS_TINT_CUSTOM,
                customColor = primary,
                secondaryColor = if (curBackdrop.dualColorPlate) secondary else curBackdrop.secondaryColor,
                fillOpacity = if (curBackdrop.fillOpacity < 26) 36 else curBackdrop.fillOpacity,
            )
            nextTone = curTone.copy(
                fgStyle = if (brightBg) IconTone.FG_MONO_CHARCOAL else IconTone.FG_FROSTED_WHITE,
                fgOpacity = 100,
            )
        }
        curBackdrop.isOutline() -> {
            nextBackdrop = curBackdrop.copy(
                glassTint = IconBackdrop.GLASS_TINT_CUSTOM,
                customColor = brightColor,
                secondaryColor = if (curBackdrop.dualColorPlate) secondary else curBackdrop.secondaryColor,
                ambientGlow = curBackdrop.ambientGlow.coerceAtLeast(68),
                fillOpacity = curBackdrop.fillOpacity.coerceAtLeast(24),
            )
            nextTone = curTone.copy(
                fgStyle = IconTone.FG_MONO_CUSTOM,
                fgCustomColor = brightColor,
                fgTint = 72,
                fgGlow = 42,
            )
        }
        curBackdrop.style == IconBackdrop.STYLE_DARK -> {
            nextBackdrop = curBackdrop.copy(ambientGlow = curBackdrop.ambientGlow.coerceAtLeast(64))
            nextTone = curTone.copy(
                fgStyle = IconTone.FG_MONO_CUSTOM,
                fgCustomColor = brightColor,
                fgTint = 64,
                fgGlow = 48,
                fgEmboss = 36,
            )
        }
        else -> {
            nextBackdrop = curBackdrop.copy(
                brandMode = IconBackdrop.BRAND_MODE_CUSTOM,
                customColor = primary,
            )
            nextTone = curTone.copy(
                fgStyle = if (brightBg) IconTone.FG_MONO_CHARCOAL else IconTone.FG_MONO_WHITE,
                fgOpacity = 100,
            )
        }
    }
    updateAppearanceLive(nextBackdrop, nextTone)
    toast("已按当前壁纸协同配色")
}
