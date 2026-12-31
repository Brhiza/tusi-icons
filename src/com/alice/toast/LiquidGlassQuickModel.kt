package com.alice.toast

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Top-level iOS 27-inspired icon appearance modes exposed by the intuitive Quick Studio.
 */
enum class LiquidGlassMode(val label: String) {
    DEFAULT("原彩"),
    DARK("深色"),
    CLEAR("清透"),
    TINTED("染色"),
}

/**
 * Simplified, user-facing snapshot derived from or applied to `(IconBackdrop, IconTone)`.
 */
data class LiquidGlassQuickSnapshot(
    val mode: LiquidGlassMode,
    val variant: Int,
    val frost: Int,
    val hue: Float,
    val intensity: Int,
    val withPlate: Boolean,
    val largeIcons: Boolean,
    val isLiquidGlassActive: Boolean = true,
)

/**
 * Pure Kotlin state & optical mapping layer for the iOS 27 intuitive Liquid Glass panel.
 * Uses pure RGB <-> HSV math (zero `android.graphics.Color.colorToHSV` calls) for JVM host tests.
 */
object LiquidGlassQuickModel {
    const val STANDARD_ICON_SCALE = 100
    const val LARGE_ICON_SCALE = 112
    const val DEFAULT_FROST = 50
    const val DEFAULT_HUE = 200f
    const val DEFAULT_INTENSITY = 80

    private const val CLEAR_LIGHT_PRIMARY = 0xFFF2F7FF.toInt()
    private const val CLEAR_LIGHT_SECONDARY = 0xFFC8DCF4.toInt()
    private const val DARK_OBSIDIAN_PRIMARY = 0xFF141A24.toInt()
    private const val DARK_OBSIDIAN_SECONDARY = 0xFFE8F1FC.toInt()
    private const val CLEAR_DARK_BARE_PRIMARY = 0xFF1E2736.toInt()
    private const val CLEAR_DARK_BARE_SECONDARY = 0xFFD8E6FA.toInt()
    private const val CLEAR_DARK_PLATE_LIGHTNESS = 34

    private fun clampInt(v: Int, lo: Int, hi: Int): Int = if (v < lo) lo else if (v > hi) hi else v
    private fun clampFloat(v: Float, lo: Float, hi: Float): Float = if (v < lo) lo else if (v > hi) hi else v
    private fun wrapHue(h: Float): Float {
        val m = h % 360f
        return if (m < 0f) m + 360f else m
    }

    private fun lerp3(v0: Int, v50: Int, v100: Int, frost: Int): Int {
        val f = clampInt(frost, 0, 100)
        return if (f <= 50) {
            (v0 + (v50 - v0) * (f / 50f)).roundToInt()
        } else {
            (v50 + (v100 - v50) * ((f - 50) / 50f)).roundToInt()
        }
    }

    private fun invLerp3(v: Int, v0: Int, v50: Int, v100: Int): Int {
        val increasing = v100 >= v0
        return if (increasing) {
            when {
                v <= v0 -> 0
                v >= v100 -> 100
                v <= v50 -> ((v - v0).toFloat() / max(1, v50 - v0) * 50f).roundToInt()
                else -> (50f + (v - v50).toFloat() / max(1, v100 - v50) * 50f).roundToInt()
            }
        } else {
            when {
                v >= v0 -> 0
                v <= v100 -> 100
                v >= v50 -> ((v0 - v).toFloat() / max(1, v0 - v50) * 50f).roundToInt()
                else -> (50f + (v50 - v).toFloat() / max(1, v50 - v100) * 50f).roundToInt()
            }
        }.let { clampInt(it, 0, 100) }
    }

    private fun red(argb: Int): Int = (argb ushr 16) and 0xFF
    private fun green(argb: Int): Int = (argb ushr 8) and 0xFF
    private fun blue(argb: Int): Int = argb and 0xFF
    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @JvmStatic
    fun rgbToHsv(argb: Int): FloatArray {
        val r = red(argb) / 255f
        val g = green(argb) / 255f
        val b = blue(argb) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val h = if (delta <= 1e-5f) {
            0f
        } else {
            val raw = when (maxC) {
                r -> ((g - b) / delta) % 6f
                g -> ((b - r) / delta) + 2f
                else -> ((r - g) / delta) + 4f
            }
            wrapHue(raw * 60f)
        }
        val s = if (maxC <= 1e-5f) 0f else clampFloat(delta / maxC, 0f, 1f)
        return floatArrayOf(h, s, maxC)
    }

    @JvmStatic
    fun hsvToRgb(h: Float, s: Float, v: Float): Int {
        val hh = wrapHue(h)
        val ss = clampFloat(s, 0f, 1f)
        val vv = clampFloat(v, 0f, 1f)
        val c = vv * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = vv - c
        val (r1, g1, b1) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = clampInt(((r1 + m) * 255f).roundToInt(), 0, 255)
        val g = clampInt(((g1 + m) * 255f).roundToInt(), 0, 255)
        val b = clampInt(((b1 + m) * 255f).roundToInt(), 0, 255)
        return rgb(r, g, b)
    }

    private fun relLum(argb: Int): Float {
        val r = red(argb) / 255f
        val g = green(argb) / 255f
        val b = blue(argb) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    private fun colorSat(argb: Int): Float {
        val r = red(argb) / 255f
        val g = green(argb) / 255f
        val b = blue(argb) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        return if (mx > 0.001f) (mx - mn) / mx else 0f
    }

    private fun isClearLightFg(tone: IconTone): Boolean {
        if (tone.colorHarmony != IconTone.HARMONY_WALLPAPER) return false
        return relLum(tone.fgCustomColor) >= 0.78f && colorSat(tone.fgCustomColor) <= 0.22f
    }

    private fun isClearDarkFg(tone: IconTone): Boolean {
        if (tone.colorHarmony != IconTone.HARMONY_WALLPAPER) return false
        return relLum(tone.fgCustomColor) <= 0.24f && colorSat(tone.fgCustomColor) <= 0.50f
    }

    @JvmStatic
    fun subVariantLabels(mode: LiquidGlassMode, hasBackdrop: Boolean): List<String> = when (mode) {
        LiquidGlassMode.DEFAULT -> if (hasBackdrop) listOf("品牌琉璃", "原彩通透") else listOf("原彩液玻", "原图")
        LiquidGlassMode.DARK -> if (hasBackdrop) listOf("深色原彩", "暗夜清玻") else emptyList()
        LiquidGlassMode.CLEAR -> listOf("浅色", "深色")
        LiquidGlassMode.TINTED -> if (hasBackdrop) listOf("深邃", "通透") else emptyList()
    }

    /**
     * Derives harmonious `[fgPrimary, fgSecondary, plateStart, plateEnd]` for Tinted Liquid Glass.
     * Keeps foreground saturation >= 0.26 and luminance well above 0.24 so `DesignerStylizeEngine`
     * always routes it to `mode == 3` (Tinted) across all hues and intensities.
     */
    @JvmStatic
    fun deriveTintedColors(hue: Float, intensity: Int, airy: Boolean): IntArray {
        val h = wrapHue(hue)
        val t = clampInt(intensity, 0, 100) / 100f
        val fgPrimary = hsvToRgb(h, 0.26f + 0.44f * t, 0.90f + 0.08f * t)
        val fgSecondary = hsvToRgb(h + 8f, 0.34f + 0.44f * t, 0.88f + 0.08f * t)
        val plateStart: Int
        val plateEnd: Int
        if (airy) {
            plateStart = hsvToRgb(h, 0.16f + 0.36f * t, 0.94f - 0.10f * t)
            plateEnd = hsvToRgb(h + 10f, 0.24f + 0.40f * t, 0.80f - 0.12f * t)
        } else {
            plateStart = hsvToRgb(h + 10f, 0.36f + 0.42f * t, 0.20f + 0.05f * t)
            plateEnd = hsvToRgb(h + 14f, 0.42f + 0.38f * t, 0.11f + 0.04f * t)
        }
        return intArrayOf(fgPrimary, fgSecondary, plateStart, plateEnd)
    }

    private fun copyBackdropWith(
        base: IconBackdrop,
        fillOpacity: Int = base.fillOpacity,
        customColor: Int = base.customColor,
        secondaryColor: Int = base.secondaryColor,
        plateLightness: Int = base.plateLightness,
        overlayStrength: Int = base.plateOverlayStrength,
        official: Boolean = base.official,
        local: Boolean = base.local,
    ): IconBackdrop = IconBackdrop(
        base.style, base.corner, base.iconScale, base.outerInset, official, local,
        base.rim, base.squircle, base.glassTint, fillOpacity, base.chromatic,
        base.brandMode, customColor, plateLightness, base.plateGradient, base.innerGlow, base.shadow,
        base.lightAngle, base.rimWidth, base.ambientGlow, base.caustics, base.specularSweep,
        base.plateTexture, base.plateTextureStrength, secondaryColor, base.dualColorPlate,
        base.tintOverride, base.plateVariant, base.plateDepth, base.plateImageKey,
        base.plateOverlay, overlayStrength,
    )

    private fun buildLiquidTone(
        base: IconTone,
        fgStyle: Int,
        fgCustomColor: Int,
        fgSecondaryColor: Int,
        fgTint: Int,
        fgEmboss: Int,
        fgShadow: Int,
        colorHarmony: Int,
        colorHarmonyStrength: Int,
        scale: Int,
        official: Boolean,
        local: Boolean,
        fgGlow: Int = 0,
    ): IconTone = IconTone(
        0, 0, 100, 0, scale, official, local,
        fgStyle, fgCustomColor, 100, fgTint, fgEmboss, fgGlow, fgShadow, base.fgLightAngle,
        fgSecondaryColor, colorHarmony, colorHarmonyStrength, 0, 100, 0,
    )

    @JvmStatic
    fun inspect(backdrop: IconBackdrop, tone: IconTone, hasBackdrop: Boolean): LiquidGlassQuickSnapshot {
        val withPlate = hasBackdrop && backdrop.hasPlate()
        val largeIcons = tone.scale >= 108
        val isLiquidActive = tone.fgStyle == IconTone.FG_LIQUID_GLASS ||
            (!hasBackdrop && tone.fgStyle == IconTone.FG_ORIGINAL)

        if (!isLiquidActive) {
            return LiquidGlassQuickSnapshot(
                mode = LiquidGlassMode.DEFAULT,
                variant = 0,
                frost = DEFAULT_FROST,
                hue = DEFAULT_HUE,
                intensity = DEFAULT_INTENSITY,
                withPlate = withPlate,
                largeIcons = largeIcons,
                isLiquidGlassActive = false,
            )
        }

        if (!hasBackdrop && tone.fgStyle == IconTone.FG_ORIGINAL) {
            return LiquidGlassQuickSnapshot(
                mode = LiquidGlassMode.DEFAULT,
                variant = 1,
                frost = DEFAULT_FROST,
                hue = DEFAULT_HUE,
                intensity = DEFAULT_INTENSITY,
                withPlate = false,
                largeIcons = largeIcons,
                isLiquidGlassActive = true,
            )
        }

        val customFg = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
        val clearLight = isClearLightFg(tone)
        val clearDark = isClearDarkFg(tone)
        val tintedFg = customFg && !clearLight && !clearDark

        val mode: LiquidGlassMode
        val variant: Int
        when {
            tintedFg -> {
                mode = LiquidGlassMode.TINTED
                variant = if (withPlate && backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM && relLum(backdrop.customColor) > 0.36f) 1 else 0
            }
            withPlate && backdrop.glassTint == IconBackdrop.GLASS_TINT_BRAND && clearLight -> {
                mode = LiquidGlassMode.DEFAULT
                variant = 0
            }
            withPlate && backdrop.glassTint == IconBackdrop.GLASS_TINT_SMOKE -> {
                if (!customFg) {
                    mode = LiquidGlassMode.DARK
                    variant = 0
                } else if (clearDark && backdrop.plateLightness < 42) {
                    mode = LiquidGlassMode.CLEAR
                    variant = 1
                } else {
                    mode = LiquidGlassMode.DARK
                    variant = 1
                }
            }
            clearLight -> {
                mode = LiquidGlassMode.CLEAR
                variant = 0
            }
            clearDark -> {
                if (tone.fgCustomColor == DARK_OBSIDIAN_PRIMARY && tone.fgSecondaryColor == DARK_OBSIDIAN_SECONDARY) {
                    mode = LiquidGlassMode.DARK
                    variant = 0
                } else {
                    mode = LiquidGlassMode.CLEAR
                    variant = 1
                }
            }
            withPlate -> {
                mode = LiquidGlassMode.DEFAULT
                variant = 1
            }
            else -> {
                mode = LiquidGlassMode.DEFAULT
                variant = 0
            }
        }

        val frost = recoverFrost(mode, variant, backdrop, tone, hasBackdrop, withPlate)
        val hue: Float
        val intensity: Int
        if (mode == LiquidGlassMode.TINTED) {
            val hsv = rgbToHsv(tone.fgCustomColor)
            hue = if (hsv[1] > 0.05f) hsv[0] else DEFAULT_HUE
            intensity = clampInt(((hsv[1] - 0.26f) / 0.44f * 100f).roundToInt(), 0, 100)
        } else {
            hue = DEFAULT_HUE
            intensity = DEFAULT_INTENSITY
        }

        return LiquidGlassQuickSnapshot(
            mode = mode,
            variant = variant,
            frost = frost,
            hue = hue,
            intensity = intensity,
            withPlate = withPlate,
            largeIcons = largeIcons,
            isLiquidGlassActive = true,
        )
    }

    private fun recoverFrost(
        mode: LiquidGlassMode,
        variant: Int,
        backdrop: IconBackdrop,
        tone: IconTone,
        hasBackdrop: Boolean,
        withPlate: Boolean,
    ): Int {
        if (withPlate && backdrop.style == IconBackdrop.STYLE_LIQUID_GLASS) {
            return when (mode) {
                LiquidGlassMode.DEFAULT -> if (variant == 0) invLerp3(backdrop.fillOpacity, 32, 62, 88)
                else invLerp3(backdrop.fillOpacity, 6, 16, 48)
                LiquidGlassMode.DARK -> invLerp3(backdrop.fillOpacity, 40, 74, 94)
                LiquidGlassMode.CLEAR -> if (variant == 0) invLerp3(backdrop.fillOpacity, 6, 16, 58)
                else invLerp3(backdrop.fillOpacity, 24, 52, 82)
                LiquidGlassMode.TINTED -> if (variant == 0) invLerp3(backdrop.fillOpacity, 42, 72, 94)
                else invLerp3(backdrop.fillOpacity, 16, 40, 72)
            }
        }
        return when (mode) {
            LiquidGlassMode.DEFAULT -> invLerp3(tone.fgTint, 88, 62, 18)
            LiquidGlassMode.DARK -> invLerp3(tone.fgTint, 88, 68, 22)
            LiquidGlassMode.CLEAR -> if (variant == 0) invLerp3(tone.fgTint, 88, 56, 16)
            else invLerp3(tone.fgTint, 88, 68, 22)
            LiquidGlassMode.TINTED -> invLerp3(tone.fgTint, 88, 66, 22)
        }
    }

    @JvmStatic
    fun apply(
        snapshot: LiquidGlassQuickSnapshot,
        curBackdrop: IconBackdrop,
        curTone: IconTone,
        hasBackdrop: Boolean,
    ): Pair<IconBackdrop, IconTone> {
        val officialBd = curBackdrop.official
        val localBd = curBackdrop.local
        val officialTone = curTone.official
        val localTone = curTone.local
        val prevLarge = curTone.scale >= 108
        val targetScale = when {
            snapshot.largeIcons != prevLarge -> if (snapshot.largeIcons) LARGE_ICON_SCALE else STANDARD_ICON_SCALE
            else -> curTone.scale
        }
        val frost = clampInt(snapshot.frost, 0, 100)
        val usePlate = hasBackdrop && snapshot.withPlate
        val maxVar = (subVariantLabels(snapshot.mode, hasBackdrop).size - 1).coerceAtLeast(0)
        val variant = clampInt(snapshot.variant, 0, maxVar)

        if (!hasBackdrop && snapshot.mode == LiquidGlassMode.DEFAULT && variant == 1) {
            val bareBd = IconBackdrop.NONE.let {
                copyBackdropWith(it, official = officialTone, local = localTone)
            }
            val origTone = buildLiquidTone(
                base = curTone,
                fgStyle = IconTone.FG_ORIGINAL,
                fgCustomColor = IconTone.DEFAULT_FG_CUSTOM_COLOR,
                fgSecondaryColor = IconTone.DEFAULT_FG_SECONDARY_COLOR,
                fgTint = IconTone.DEFAULT_FG_TINT,
                fgEmboss = 0,
                fgShadow = IconTone.FG_SHADOW_AUTO,
                colorHarmony = IconTone.HARMONY_NONE,
                colorHarmonyStrength = 0,
                scale = targetScale,
                official = officialTone,
                local = localTone,
            )
            return bareBd to origTone
        }

        val nextBd: IconBackdrop
        val nextTone: IconTone

        when (snapshot.mode) {
            LiquidGlassMode.DEFAULT -> {
                if (usePlate) {
                    if (variant == 0) {
                        val fill = lerp3(32, 62, 88, frost)
                        val ov = lerp3(86, 90, 96, frost)
                        val fgTint = lerp3(88, 74, 34, frost)
                        nextBd = copyBackdropWith(
                            IconBackdrop.IOS_LIQUID_BRAND_PLATE,
                            fillOpacity = fill,
                            overlayStrength = ov,
                            official = officialBd,
                            local = localBd,
                        )
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            CLEAR_LIGHT_PRIMARY, CLEAR_LIGHT_SECONDARY,
                            fgTint, 84, 42, IconTone.HARMONY_WALLPAPER, 100,
                            targetScale, officialTone, localTone, fgGlow = 20,
                        )
                    } else {
                        val fill = lerp3(6, 16, 48, frost)
                        val ov = lerp3(84, 92, 96, frost)
                        val fgTint = lerp3(84, 54, 18, frost)
                        nextBd = copyBackdropWith(
                            IconBackdrop.IOS_LIQUID_DEFAULT_PLATE,
                            fillOpacity = fill,
                            overlayStrength = ov,
                            official = officialBd,
                            local = localBd,
                        )
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            IconTone.DEFAULT_FG_CUSTOM_COLOR, IconTone.DEFAULT_FG_SECONDARY_COLOR,
                            fgTint, 78, 28, IconTone.HARMONY_NONE, 0,
                            targetScale, officialTone, localTone, fgGlow = 22,
                        )
                    }
                } else {
                    val fgTint = lerp3(88, 62, 18, frost)
                    nextBd = copyBackdropWith(IconBackdrop.NONE, official = officialBd, local = localBd)
                    nextTone = buildLiquidTone(
                        curTone, IconTone.FG_LIQUID_GLASS,
                        IconTone.DEFAULT_FG_CUSTOM_COLOR, IconTone.DEFAULT_FG_SECONDARY_COLOR,
                        fgTint, 76, 28, IconTone.HARMONY_NONE, 0,
                        targetScale, officialTone, localTone, fgGlow = 20,
                    )
                }
            }
            LiquidGlassMode.DARK -> {
                if (usePlate) {
                    val fill = lerp3(40, 74, 94, frost)
                    val ov = lerp3(86, 92, 98, frost)
                    nextBd = copyBackdropWith(
                        IconBackdrop.IOS_LIQUID_DARK_PLATE,
                        fillOpacity = fill,
                        plateLightness = 50,
                        overlayStrength = ov,
                        official = officialBd,
                        local = localBd,
                    )
                    if (variant == 0) {
                        val fgTint = lerp3(84, 48, 16, frost)
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            IconTone.DEFAULT_FG_CUSTOM_COLOR, IconTone.DEFAULT_FG_SECONDARY_COLOR,
                            fgTint, 80, 44, IconTone.HARMONY_NONE, 0,
                            targetScale, officialTone, localTone, fgGlow = 20,
                        )
                    } else {
                        val fgTint = lerp3(88, 76, 28, frost)
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            DARK_OBSIDIAN_PRIMARY, DARK_OBSIDIAN_SECONDARY,
                            fgTint, 88, 42, IconTone.HARMONY_WALLPAPER, 100,
                            targetScale, officialTone, localTone, fgGlow = 24,
                        )
                    }
                } else {
                    val fgTint = lerp3(88, 68, 22, frost)
                    nextBd = copyBackdropWith(IconBackdrop.NONE, official = officialBd, local = localBd)
                    nextTone = buildLiquidTone(
                        curTone, IconTone.FG_LIQUID_GLASS,
                        DARK_OBSIDIAN_PRIMARY, DARK_OBSIDIAN_SECONDARY,
                        fgTint, 82, 28, IconTone.HARMONY_WALLPAPER, 100,
                        targetScale, officialTone, localTone, fgGlow = 18,
                    )
                }
            }
            LiquidGlassMode.CLEAR -> {
                if (variant == 0) {
                    if (usePlate) {
                        val fill = lerp3(6, 16, 58, frost)
                        val ov = lerp3(84, 92, 98, frost)
                        val fgTint = lerp3(88, 56, 16, frost)
                        nextBd = copyBackdropWith(
                            IconBackdrop.IOS_LIQUID_CLEAR_PLATE,
                            fillOpacity = fill,
                            overlayStrength = ov,
                            official = officialBd,
                            local = localBd,
                        )
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            CLEAR_LIGHT_PRIMARY, CLEAR_LIGHT_SECONDARY,
                            fgTint, 86, 24, IconTone.HARMONY_WALLPAPER, 100,
                            targetScale, officialTone, localTone, fgGlow = 28,
                        )
                    } else {
                        val fgTint = lerp3(88, 56, 16, frost)
                        nextBd = copyBackdropWith(IconBackdrop.NONE, official = officialBd, local = localBd)
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            CLEAR_LIGHT_PRIMARY, CLEAR_LIGHT_SECONDARY,
                            fgTint, 82, 20, IconTone.HARMONY_WALLPAPER, 100,
                            targetScale, officialTone, localTone, fgGlow = 22,
                        )
                    }
                } else {
                    if (usePlate) {
                        val fill = lerp3(24, 52, 82, frost)
                        val ov = lerp3(86, 92, 98, frost)
                        val fgTint = lerp3(88, 76, 24, frost)
                        nextBd = copyBackdropWith(
                            IconBackdrop.IOS_LIQUID_DARK_PLATE,
                            fillOpacity = fill,
                            plateLightness = CLEAR_DARK_PLATE_LIGHTNESS,
                            overlayStrength = ov,
                            official = officialBd,
                            local = localBd,
                        )
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            DARK_OBSIDIAN_PRIMARY, DARK_OBSIDIAN_SECONDARY,
                            fgTint, 88, 42, IconTone.HARMONY_WALLPAPER, 100,
                            targetScale, officialTone, localTone, fgGlow = 24,
                        )
                    } else {
                        val fgTint = lerp3(88, 68, 22, frost)
                        nextBd = copyBackdropWith(IconBackdrop.NONE, official = officialBd, local = localBd)
                        nextTone = buildLiquidTone(
                            curTone, IconTone.FG_LIQUID_GLASS,
                            CLEAR_DARK_BARE_PRIMARY, CLEAR_DARK_BARE_SECONDARY,
                            fgTint, 82, 28, IconTone.HARMONY_WALLPAPER, 100,
                            targetScale, officialTone, localTone, fgGlow = 18,
                        )
                    }
                }
            }
            LiquidGlassMode.TINTED -> {
                val airy = usePlate && variant == 1
                val pal = deriveTintedColors(snapshot.hue, snapshot.intensity, airy)
                if (usePlate) {
                    val fill = if (airy) lerp3(16, 40, 72, frost) else lerp3(42, 72, 94, frost)
                    val ov = if (airy) lerp3(84, 90, 96, frost) else lerp3(86, 92, 98, frost)
                    val fgTint = if (airy) lerp3(86, 62, 20, frost) else lerp3(88, 72, 24, frost)
                    nextBd = copyBackdropWith(
                        IconBackdrop.IOS_LIQUID_TINTED_PLATE,
                        fillOpacity = fill,
                        customColor = pal[2],
                        secondaryColor = pal[3],
                        overlayStrength = ov,
                        official = officialBd,
                        local = localBd,
                    )
                    nextTone = buildLiquidTone(
                        curTone, IconTone.FG_LIQUID_GLASS,
                        pal[0], pal[1],
                        fgTint, 86, 42, IconTone.HARMONY_WALLPAPER, 100,
                        targetScale, officialTone, localTone, fgGlow = if (airy) 24 else 26,
                    )
                } else {
                    val fgTint = lerp3(88, 66, 22, frost)
                    nextBd = copyBackdropWith(IconBackdrop.NONE, official = officialBd, local = localBd)
                    nextTone = buildLiquidTone(
                        curTone, IconTone.FG_LIQUID_GLASS,
                        pal[0], pal[1],
                        fgTint, 78, 26, IconTone.HARMONY_WALLPAPER, 100,
                        targetScale, officialTone, localTone, fgGlow = 20,
                    )
                }
            }
        }
        return nextBd to nextTone
    }

    @JvmStatic
    fun previewPair(
        mode: LiquidGlassMode,
        variant: Int,
        hue: Float,
        intensity: Int,
        frost: Int,
        hasBackdrop: Boolean,
        withPlate: Boolean,
    ): Pair<IconBackdrop, IconTone> {
        val snap = LiquidGlassQuickSnapshot(
            mode = mode,
            variant = variant,
            frost = frost,
            hue = hue,
            intensity = intensity,
            withPlate = withPlate,
            largeIcons = false,
            isLiquidGlassActive = true,
        )
        return apply(snap, IconBackdrop.NONE, IconTone.DEFAULT, hasBackdrop)
    }
}
