package com.alice.toast

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Objects
import java.util.regex.Pattern

/** Immutable global tone + foreground material/effect parameters and per-icon override Profile. */
class IconTone : PackWriter.Transform {
    @JvmField
    val brightness: Int
    @JvmField
    val warmth: Int
    @JvmField
    val saturation: Int
    @JvmField
    val contrast: Int
    @JvmField
    val scale: Int
    @JvmField
    val fgStyle: Int
    @JvmField
    val fgCustomColor: Int
    @JvmField
    val fgSecondaryColor: Int
    @JvmField
    val fgOpacity: Int
    @JvmField
    val fgTint: Int
    @JvmField
    val fgEmboss: Int
    @JvmField
    val fgGlow: Int
    @JvmField
    val fgShadow: Int
    @JvmField
    val fgLightAngle: Int
    @JvmField
    val hasFgCustomColor: Boolean
    @JvmField
    val colorHarmony: Int
    @JvmField
    val colorHarmonyStrength: Int
    @JvmField
    val preShadows: Int
    @JvmField
    val effectMix: Int
    @JvmField
    val brandHint: Int // Transient per-icon brand tint (not persisted in recipes/prefs).
    @JvmField
    val colorMatrix: ColorMatrix
    @JvmField
    val filter: ColorMatrixColorFilter?
    @JvmField
    val official: Boolean
    @JvmField
    val local: Boolean

    constructor(brightness: Int, warmth: Int, saturation: Int, contrast: Int) : this(
        brightness, warmth, saturation, contrast, DEFAULT_SCALE, false, false,
    )

    constructor(
        brightness: Int, warmth: Int, saturation: Int, contrast: Int, scale: Int, official: Boolean, local: Boolean,
    ) : this(
        brightness, warmth, saturation, contrast, scale, official, local,
        FG_AUTO, DEFAULT_FG_CUSTOM_COLOR, DEFAULT_FG_OPACITY, DEFAULT_FG_TINT,
        0, 0, FG_SHADOW_AUTO, DEFAULT_FG_LIGHT_ANGLE,
    )

    constructor(
        brightness: Int, warmth: Int, saturation: Int, contrast: Int, scale: Int, official: Boolean, local: Boolean,
        fgStyle: Int, fgCustomColor: Int, fgOpacity: Int, fgTint: Int,
        fgEmboss: Int, fgGlow: Int, fgShadow: Int, fgLightAngle: Int,
    ) : this(
        brightness, warmth, saturation, contrast, scale, official, local,
        fgStyle, fgCustomColor, fgOpacity, fgTint, fgEmboss, fgGlow, fgShadow, fgLightAngle,
        DEFAULT_FG_SECONDARY_COLOR, HARMONY_NONE, 0,
    )

    constructor(
        brightness: Int, warmth: Int, saturation: Int, contrast: Int, scale: Int, official: Boolean, local: Boolean,
        fgStyle: Int, fgCustomColor: Int, fgOpacity: Int, fgTint: Int,
        fgEmboss: Int, fgGlow: Int, fgShadow: Int, fgLightAngle: Int,
        fgSecondaryColor: Int, colorHarmony: Int, colorHarmonyStrength: Int,
    ) : this(
        brightness, warmth, saturation, contrast, scale, official, local,
        fgStyle, fgCustomColor, fgOpacity, fgTint, fgEmboss, fgGlow, fgShadow, fgLightAngle,
        fgSecondaryColor, colorHarmony, colorHarmonyStrength, 0,
    )

    constructor(
        brightness: Int, warmth: Int, saturation: Int, contrast: Int, scale: Int, official: Boolean, local: Boolean,
        fgStyle: Int, fgCustomColor: Int, fgOpacity: Int, fgTint: Int,
        fgEmboss: Int, fgGlow: Int, fgShadow: Int, fgLightAngle: Int,
        fgSecondaryColor: Int, colorHarmony: Int, colorHarmonyStrength: Int, brandHint: Int,
    ) : this(
        brightness, warmth, saturation, contrast, scale, official, local,
        fgStyle, fgCustomColor, fgOpacity, fgTint, fgEmboss, fgGlow, fgShadow, fgLightAngle,
        fgSecondaryColor, colorHarmony, colorHarmonyStrength, DEFAULT_PRE_SHADOWS, DEFAULT_EFFECT_MIX, brandHint,
    )

    constructor(
        brightness: Int, warmth: Int, saturation: Int, contrast: Int, scale: Int, official: Boolean, local: Boolean,
        fgStyle: Int, fgCustomColor: Int, fgOpacity: Int, fgTint: Int,
        fgEmboss: Int, fgGlow: Int, fgShadow: Int, fgLightAngle: Int,
        fgSecondaryColor: Int, colorHarmony: Int, colorHarmonyStrength: Int,
        preShadows: Int, effectMix: Int, brandHint: Int,
    ) {
        this.official = official
        this.local = local
        this.brightness = limit(brightness, -30, 30)
        this.warmth = limit(warmth, -40, 40)
        this.saturation = limit(saturation, 0, 160)
        this.contrast = limit(contrast, -30, 30)
        this.scale = limit(scale, MIN_SCALE, MAX_SCALE)
        this.fgStyle = limit(fgStyle, FG_AUTO, MAX_FG_STYLE)
        val normCustom = if (fgCustomColor == 0) 0 else ((fgCustomColor and 0x00FFFFFF) or 0xFF000000.toInt())
        this.hasFgCustomColor = normCustom != 0 && normCustom != DEFAULT_FG_CUSTOM_COLOR
        this.fgCustomColor = if (normCustom == 0) DEFAULT_FG_CUSTOM_COLOR else normCustom
        this.fgSecondaryColor = ((fgSecondaryColor and 0x00FFFFFF) or 0xFF000000.toInt())
        this.fgOpacity = limit(fgOpacity, MIN_FG_OPACITY, MAX_FG_OPACITY)
        this.fgTint = limit(fgTint, 0, 100)
        this.fgEmboss = limit(fgEmboss, 0, 100)
        this.fgGlow = limit(fgGlow, 0, 100)
        this.fgShadow = if (fgShadow < 0) FG_SHADOW_AUTO else limit(fgShadow, 0, 100)
        this.fgLightAngle = ((fgLightAngle % 360) + 360) % 360
        this.colorHarmony = limit(colorHarmony, HARMONY_NONE, MAX_HARMONY)
        this.colorHarmonyStrength = limit(colorHarmonyStrength, 0, 100)
        this.preShadows = limit(preShadows, -50, 50)
        this.effectMix = limit(effectMix, 0, 100)
        this.brandHint = if (brandHint == 0) 0 else ((brandHint and 0x00FFFFFF) or 0xFF000000.toInt())
        val matrix = ColorMatrix()
        matrix.setSaturation(this.saturation / 100f)
        val gain = 1 + this.contrast / 100f
        val offset = this.brightness * 1.5f + 128 * (1 - gain)
        val temp = this.warmth * 0.8f
        matrix.postConcat(ColorMatrix(floatArrayOf(
            gain, 0f, 0f, 0f, offset + temp,
            0f, gain, 0f, 0f, offset,
            0f, 0f, gain, 0f, offset - temp,
            0f, 0f, 0f, 1f, 0f
        )))
        colorMatrix = matrix
        filter = if (isColorDefault) null else ColorMatrixColorFilter(matrix)
    }

    fun matrixArray(): FloatArray {
        return colorMatrix.getArray()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IconTone) return false
        return brightness == other.brightness && warmth == other.warmth &&
                saturation == other.saturation && contrast == other.contrast &&
                scale == other.scale && fgStyle == other.fgStyle &&
                fgCustomColor == other.fgCustomColor && fgSecondaryColor == other.fgSecondaryColor &&
                fgOpacity == other.fgOpacity && fgTint == other.fgTint &&
                fgEmboss == other.fgEmboss && fgGlow == other.fgGlow &&
                fgShadow == other.fgShadow && fgLightAngle == other.fgLightAngle &&
                colorHarmony == other.colorHarmony && colorHarmonyStrength == other.colorHarmonyStrength &&
                preShadows == other.preShadows && effectMix == other.effectMix &&
                brandHint == other.brandHint &&
                official == other.official && local == other.local
    }

    override fun hashCode(): Int {
        return Objects.hash(brightness, warmth, saturation, contrast, scale,
                fgStyle, fgCustomColor, fgSecondaryColor, fgOpacity, fgTint,
                fgEmboss, fgGlow, fgShadow, fgLightAngle,
                colorHarmony, colorHarmonyStrength, preShadows, effectMix, brandHint, official, local)
    }

    val isColorDefault: Boolean
        get() = brightness == 0 && warmth == 0 && saturation == 100 && contrast == 0 && preShadows == DEFAULT_PRE_SHADOWS

    fun hasPreGrade(): Boolean = !isColorDefault

    fun hasPixelEffect(): Boolean {
        return fgStyle > FG_ORIGINAL || fgOpacity < MAX_FG_OPACITY ||
                fgEmboss > 0 || fgGlow > 0 || fgShadow > 0 ||
                preShadows != DEFAULT_PRE_SHADOWS ||
                (colorHarmony > HARMONY_NONE && colorHarmonyStrength > 0)
    }

    // Kotlin callers use both the former Java synthetic property and the method.
    @get:JvmName("getIsOutlineStyle")
    val isOutlineStyle: Boolean
        get() = isOutlineStyle()

    fun isOutlineStyle(): Boolean {
        return fgStyle == FG_OUTLINE_BRAND || fgStyle == FG_OUTLINE_WHITE || fgStyle == FG_OUTLINE_CUSTOM
    }

    fun hasColorOrFx(): Boolean = !isColorDefault || hasPixelEffect()

    val isDefault: Boolean
        get() = !hasColorOrFx() && scale == DEFAULT_SCALE

    fun scaleFactor(): Float = scale / 100f

    fun withoutScale(): IconTone {
        if (scale == DEFAULT_SCALE) return this
        return IconTone(
            brightness, warmth, saturation, contrast, DEFAULT_SCALE, official, local,
            fgStyle, fgCustomColor, fgOpacity, fgTint,
            fgEmboss, fgGlow, fgShadow, fgLightAngle,
            fgSecondaryColor, colorHarmony, colorHarmonyStrength,
            preShadows, effectMix, brandHint
        )
    }

    fun withUserScaleLimit(): IconTone {
        if (scale <= USER_MAX_SCALE) return this
        return IconTone(
            brightness, warmth, saturation, contrast, USER_MAX_SCALE, official, local,
            fgStyle, fgCustomColor, fgOpacity, fgTint,
            fgEmboss, fgGlow, fgShadow, fgLightAngle,
            fgSecondaryColor, colorHarmony, colorHarmonyStrength,
            preShadows, effectMix, brandHint
        )
    }

    fun needsDarkPreviewWithoutPlate(): Boolean {
        if (fgGlow > 0) return true
        if (fgStyle == FG_FROSTED_WHITE || fgStyle == FG_TINTED_GLASS || fgStyle == FG_MONO_WHITE ||
                fgStyle == FG_OUTLINE_WHITE || fgStyle == FG_OUTLINE_BRAND || fgStyle == FG_PHOSPHOR ||
                fgStyle == FG_LINE_NEON || fgStyle == FG_MINIMAL_IOS18 || fgStyle == FG_LIQUID_GLASS ||
                fgStyle == FG_NEON_GLASS) {
            return true
        }
        if (fgStyle == FG_VOXEL_Y2K) {
            return IconBackdrop.relativeLuminance(fgCustomColor) < 0.20
        }
        if (fgStyle == FG_GRADIENT_MAP) {
            return IconBackdrop.relativeLuminance(fgSecondaryColor) < 0.22 && IconBackdrop.relativeLuminance(fgCustomColor) < 0.55
        }
        if (fgStyle == FG_RISOGRAPH || fgStyle == FG_HALFTONE_DITHER) {
            return false
        }
        if (fgStyle == FG_DUOTONE_REMAP) {
            return IconBackdrop.relativeLuminance(fgSecondaryColor) < 0.30
        }
        if (fgStyle == FG_METAL_REMAP || fgStyle == FG_ACCENT_REMAP || fgStyle == FG_DOT_MATRIX) {
            return IconBackdrop.relativeLuminance(fgSecondaryColor) < 0.35
        }
        if (fgStyle == FG_STICKER_BORDER) {
            return IconBackdrop.relativeLuminance(fgCustomColor) < 0.25 || fgTint < 35
        }
        if (fgStyle == FG_METAL_RELIEF) {
            return 0.5 * (IconBackdrop.relativeLuminance(fgCustomColor) +
                    IconBackdrop.relativeLuminance(fgSecondaryColor)) >= 0.35
        }
        if (fgStyle == FG_OUTLINE_CUSTOM) {
            return IconBackdrop.relativeLuminance(fgCustomColor) >= 0.35
        }
        if (fgStyle == FG_DUOTONE) {
            return 0.5 * (IconBackdrop.relativeLuminance(fgCustomColor) +
                    IconBackdrop.relativeLuminance(fgSecondaryColor)) >= 0.42
        }
        return fgStyle == FG_MONO_CUSTOM && IconBackdrop.relativeLuminance(fgCustomColor) >= 0.42
    }

    fun resolvedFgShadow(b: IconBackdrop?): Int {
        if (fgShadow >= 0) return fgShadow
        return if (b != null && b.hasPlate()) IconBackdrop.defaultFgShadow(b.style) else 0
    }

    fun resolvedFgStyle(b: IconBackdrop?): Int {
        if ((b == null || !b.hasPlate()) && fgStyle == FG_AUTO) return FG_ORIGINAL
        return fgStyle
    }

    fun withBrandHint(hint: Int): IconTone {
        val normalized = if (hint == 0) 0 else ((hint and 0x00FFFFFF) or 0xFF000000.toInt())
        if (normalized == this.brandHint) return this
        return IconTone(
            brightness, warmth, saturation, contrast, scale, official, local,
            fgStyle, fgCustomColor, fgOpacity, fgTint,
            fgEmboss, fgGlow, fgShadow, fgLightAngle,
            fgSecondaryColor, colorHarmony, colorHarmonyStrength,
            preShadows, effectMix, normalized
        )
    }

    fun withForegroundFrom(source: IconTone?): IconTone {
        if (source == null) return this
        return IconTone(
            brightness, warmth, saturation, contrast, scale, official, local,
            source.fgStyle, source.fgCustomColor, source.fgOpacity, source.fgTint,
            source.fgEmboss, source.fgGlow, source.fgShadow, source.fgLightAngle,
            source.fgSecondaryColor, source.colorHarmony, source.colorHarmonyStrength,
            preShadows, source.effectMix, brandHint
        )
    }

    /** Applies a per-icon pre-process delta (brightness/warmth/sat/contrast/scale/preShadows) on top of this preset. */
    fun applyPreProcessDelta(delta: IconTone?): IconTone {
        if (delta == null) return this
        return IconTone(
            brightness + delta.brightness,
            warmth + delta.warmth,
            saturation + (delta.saturation - 100),
            contrast + delta.contrast,
            scale + (delta.scale - DEFAULT_SCALE),
            official, local,
            fgStyle, fgCustomColor, fgOpacity, fgTint,
            fgEmboss, fgGlow, fgShadow, fgLightAngle,
            fgSecondaryColor, colorHarmony, colorHarmonyStrength,
            preShadows + delta.preShadows, effectMix, brandHint
        )
    }

    fun matchesPreset(other: IconTone?): Boolean {
        if (other == null) return false
        return brightness == other.brightness && warmth == other.warmth &&
                saturation == other.saturation && contrast == other.contrast &&
                scale == other.scale && fgStyle == other.fgStyle &&
                fgCustomColor == other.fgCustomColor &&
                fgSecondaryColor == other.fgSecondaryColor &&
                fgOpacity == other.fgOpacity &&
                fgTint == other.fgTint && fgEmboss == other.fgEmboss &&
                fgGlow == other.fgGlow && fgShadow == other.fgShadow &&
                fgLightAngle == other.fgLightAngle &&
                colorHarmony == other.colorHarmony &&
                colorHarmonyStrength == other.colorHarmonyStrength &&
                preShadows == other.preShadows &&
                effectMix == other.effectMix
    }

    fun cacheKey(): String {
        return brightness.toString() + "," + warmth + "," + saturation + "," + contrast + "," + scale +
                ":" + official + ":" + local + ":" + fgStyle + ":" + fgCustomColor +
                ":" + fgSecondaryColor + ":" + fgOpacity + ":" + fgTint + ":" + fgEmboss +
                ":" + fgGlow + ":" + fgShadow + ":" + fgLightAngle +
                ":" + colorHarmony + ":" + colorHarmonyStrength +
                ":" + preShadows + ":" + effectMix +
                (if (brandHint != 0) ":bh" + brandHint else "")
    }

    /** Compact 5/6-field format used exclusively for per-icon pre-process delta overrides. */
    fun encode(): String {
        val base = brightness.toString() + "," + warmth + "," + saturation + "," + contrast + "," + scale
        return if (preShadows != DEFAULT_PRE_SHADOWS) base + "," + preShadows else base
    }

    fun fgStyleName(): String {
        return when (fgStyle) {
            FG_FROSTED_WHITE -> "霜白"
            FG_TINTED_GLASS -> "淡彩"
            FG_MONO_WHITE -> "纯白"
            FG_MONO_CHARCOAL -> "深炭"
            FG_MONO_CUSTOM -> "纯色"
            FG_OUTLINE_BRAND -> "原彩线框"
            FG_OUTLINE_WHITE -> "纯白线框"
            FG_OUTLINE_CUSTOM -> "自选线框"
            FG_DUOTONE -> "双色渐变"
            FG_INK_OUTLINE -> "漫画描边"
            FG_METAL_RELIEF -> "金属浮雕"
            FG_DEBOSSED -> "热升华凹印"
            FG_PHOSPHOR -> "荧光扫描"
            FG_LINE_NEON -> "霓虹彩线"
            FG_DUOTONE_REMAP -> "双色重映"
            FG_METAL_REMAP -> "金属换色"
            FG_ACCENT_REMAP -> "点睛换色"
            FG_STICKER_BORDER -> "贴纸边框"
            FG_DOT_MATRIX -> "点阵灯珠"
            FG_MINIMAL_IOS18 -> "iOS18暗黑"
            FG_VOXEL_Y2K -> "Y2K透壳"
            FG_SDF_RELIGHT -> "3D重打光"
            FG_EXTRUDE_3D -> "立体挤出"
            FG_CEL_GOUACHE -> "水粉手绘"
            FG_RISOGRAPH -> "孔版错印"
            FG_HALFTONE_DITHER -> "半调抖动"
            FG_GRADIENT_MAP -> "多色渐变"
            FG_LIQUID_GLASS -> "iOS液态玻璃"
            FG_NEON_GLASS -> "暗黑霓虹玻"
            FG_ORIGINAL -> "原彩"
            else -> "自动"
        }
    }

    fun harmonyShortName(): String {
        return when (colorHarmony) {
            HARMONY_FILM -> "胶片"
            HARMONY_MORANDI -> "莫兰迪"
            HARMONY_WARM_AUTUMN -> "焦糖"
            HARMONY_CYBER_COOL -> "冷青"
            HARMONY_WALLPAPER -> "氛围"
            HARMONY_FUJI_CC -> "富士负片"
            HARMONY_KODAK_GOLD -> "柯达金卷"
            HARMONY_MATCHA_MILK -> "奶油抹茶"
            HARMONY_NOIR_CHROME -> "黑银"
            HARMONY_NEON_VAPOR -> "蒸汽波"
            HARMONY_NOTHING_RED -> "红白"
            HARMONY_SPLIT_TONE -> "影调分离"
            HARMONY_HUE_SHIFT -> "色相偏移"
            else -> ""
        }
    }

    fun foregroundTag(): String {
        if (fgStyle > FG_ORIGINAL) return fgStyleName()
        if (colorHarmony > HARMONY_NONE && colorHarmonyStrength > 0) return harmonyShortName()
        if (fgGlow > 0) return "辉光"
        if (fgEmboss > 0) return "浮雕"
        if (fgOpacity < MAX_FG_OPACITY) return "透明 " + fgOpacity + "%"
        if (fgShadow > 0) return "前景投影"
        return ""
    }

    fun summary(): String {
        val sb = StringBuilder()
        val fgTag = foregroundTag()
        if (!fgTag.isEmpty()) sb.append(fgTag)
        if (scale != DEFAULT_SCALE) appendPart(sb, "大小 " + scale + "%")
        if (preShadows != 0) appendPart(sb, "暗部 " + (if (preShadows > 0) "+" else "") + preShadows)
        if (brightness != 0) appendPart(sb, "亮度 " + (if (brightness > 0) "+" else "") + brightness)
        if (warmth != 0) appendPart(sb, (if (warmth < 0) "偏冷 " else "偏暖 ") + Math.abs(warmth))
        if (saturation != 100) appendPart(sb, "饱和 " + saturation + "%")
        if (contrast != 0) appendPart(sb, "对比 " + (if (contrast > 0) "+" else "") + contrast)
        if (effectMix < DEFAULT_EFFECT_MIX && (fgStyle > FG_ORIGINAL || colorHarmony > HARMONY_NONE)) {
            appendPart(sb, "强度 " + effectMix + "%")
        }
        return if (sb.length == 0) "默认" else sb.toString()
    }

    fun save(p: SharedPreferences) {
        p.edit()
            .putInt("tone_light", brightness)
            .putInt("tone_temp", warmth)
            .putInt("tone_sat", saturation)
            .putInt("tone_contrast", contrast)
            .putInt("tone_scale", limit(scale, MIN_SCALE, USER_MAX_SCALE))
            .putBoolean("tone_official", official)
            .putBoolean("tone_local", local)
            .putInt("tone_fg_style", fgStyle)
            .putInt("tone_fg_custom_color", fgCustomColor)
            .putInt("tone_fg_opacity", fgOpacity)
            .putInt("tone_fg_tint", fgTint)
            .putInt("tone_fg_emboss", fgEmboss)
            .putInt("tone_fg_glow", fgGlow)
            .putInt("tone_fg_shadow", fgShadow)
            .putInt("tone_fg_light_angle", fgLightAngle)
            .putInt("tone_fg_secondary_color", fgSecondaryColor)
            .putInt("tone_color_harmony", colorHarmony)
            .putInt("tone_color_harmony_strength", colorHarmonyStrength)
            .putInt("tone_pre_shadows", preShadows)
            .putInt("tone_effect_mix", effectMix)
            .apply()
    }

    fun appliesColor(key: String?): Boolean {
        return key != null && (key.startsWith("t/") || key.startsWith("r/") ||
                (Product.SMARTISAN && official && key.startsWith("s/")) ||
                (local && key.startsWith("u/")))
    }

    fun scaleOnly(): IconTone? {
        return if (scale == DEFAULT_SCALE) null else IconTone(0, 0, 100, 0, scale, false, false)
    }

    fun resolveFor(key: String?): IconTone? {
        if (key == null) return null
        if (appliesColor(key)) return if (isDefault) null else this
        if (Product.SMARTISAN && key.startsWith("s/") && scale != DEFAULT_SCALE) return scaleOnly()
        if (key.startsWith("u/") && scale != DEFAULT_SCALE) return scaleOnly()
        return null
    }

    override fun applies(key: String?): Boolean {
        return resolveFor(key) != null
    }

    @Throws(IOException::class)
    override fun write(input: InputStream, out: OutputStream) {
        encodeStream(input, out, this, null, false, CUSTOM_PACK_SIZE)
    }

    /** Combined global tone, adjustable backdrop, and per-icon overrides. Single-icon overrides keep global foreground fx. */
    class Profile : PackWriter.Transform {
        @JvmField
        val global: IconTone
        @JvmField
        val backdrop: IconBackdrop
        @JvmField
        val overrides: Map<String, IconTone>
        @JvmField
        val styleOverrides: Map<String, AppearanceRecipe.Entry>
        @JvmField
        val tuning: GlassIconTuning
        @JvmField
        val brandColors: BrandColorTable
        @JvmField
        val dynamicCalendarKey: String?
        @JvmField
        val dynamicClockKey: String?
        @JvmField
        val dynamicWeatherKey: String?

        constructor(global: IconTone?, backdrop: IconBackdrop?, overrides: Map<String, IconTone?>?) : this(
            global, backdrop, overrides, Collections.emptyMap(), GlassIconTuning.EMPTY, BrandColorTable.EMPTY,
        )

        constructor(
            global: IconTone?, backdrop: IconBackdrop?, overrides: Map<String, IconTone?>?,
            styleOverrides: Map<String, AppearanceRecipe.Entry?>?, tuning: GlassIconTuning?,
        ) : this(
            global, backdrop, overrides, styleOverrides, tuning, BrandColorTable.EMPTY,
        )

        constructor(
            global: IconTone?, backdrop: IconBackdrop?, overrides: Map<String, IconTone?>?,
            styleOverrides: Map<String, AppearanceRecipe.Entry?>?, tuning: GlassIconTuning?,
            brandColors: BrandColorTable?,
        ) : this(
            global, backdrop, overrides, styleOverrides, tuning, brandColors, null, null, null,
        )

        constructor(
            global: IconTone?, backdrop: IconBackdrop?, overrides: Map<String, IconTone?>?,
            styleOverrides: Map<String, AppearanceRecipe.Entry?>?, tuning: GlassIconTuning?,
            brandColors: BrandColorTable?,
            dynamicCalendarKey: String?, dynamicClockKey: String?, dynamicWeatherKey: String?,
        ) {
            this.global = if (global == null) DEFAULT else global
            this.backdrop = if (backdrop == null) IconBackdrop.NONE else backdrop
            this.tuning = if (tuning == null) GlassIconTuning.EMPTY else tuning
            this.brandColors = if (brandColors == null) BrandColorTable.EMPTY else brandColors
            this.dynamicCalendarKey = dynamicCalendarKey
            this.dynamicClockKey = dynamicClockKey
            this.dynamicWeatherKey = dynamicWeatherKey
            val styleCopy = LinkedHashMap<String, AppearanceRecipe.Entry>()
            val suppliedStyles: Map<out String?, AppearanceRecipe.Entry?>? = styleOverrides
            if (suppliedStyles != null) {
                for ((key, value) in suppliedStyles) {
                    if (key != null && value != null) {
                        styleCopy[key] = value
                    }
                }
            }
            this.styleOverrides = Collections.unmodifiableMap(styleCopy)
            val copy = LinkedHashMap<String, IconTone>()
            val suppliedOverrides: Map<out String?, IconTone?>? = overrides
            if (suppliedOverrides != null) {
                for ((key, value) in suppliedOverrides) {
                    if (key != null && !styleCopy.containsKey(key) && value != null && !value.isDefault) {
                        copy[key] = value
                    }
                }
            }
            this.overrides = Collections.unmodifiableMap(copy)
        }

        private fun tuningActive(): Boolean {
            return !tuning.isEmpty && ((Product.BACKDROP && backdrop.isEnabled()) || !global.isDefault)
        }

        fun resolve(key: String?): IconTone? {
            if (key == null) return null
            var resolved: IconTone?
            if (Product.SMARTISAN || !key.startsWith("s/")) {
                val full = styleOverrides[key]
                if (full != null) {
                    resolved = if (full.tone.isDefault) null else full.tone
                    return attachBrandHint(key, resolved)
                }
                val single = overrides[key]
                if (single != null) {
                    val base = global.resolveFor(key)
                    var activeBase = base
                    if (tuningActive()) {
                        val resolvedBd = resolveBackdrop(key)
                        activeBase = tuning.applyTone(key, base, resolvedBd)
                    }
                    resolved = (if (activeBase != null) activeBase else IconTone.DEFAULT).applyPreProcessDelta(single)
                    return attachBrandHint(key, resolved)
                }
            }
            val base = global.resolveFor(key)
            if (tuningActive()) {
                val resolvedBd = resolveBackdrop(key)
                resolved = tuning.applyTone(key, base, resolvedBd)
            } else {
                resolved = base
            }
            return attachBrandHint(key, resolved)
        }

        private fun attachBrandHint(key: String?, tone: IconTone?): IconTone? {
            if (tone == null || tone.brandHint != 0 || brandColors.isEmpty()) return tone
            val bc = brandColors.colorForKey(key)
            return if (bc != 0) tone.withBrandHint(bc) else tone
        }

        fun resolveBackdrop(key: String?): IconBackdrop? {
            if (key == null) return null
            var resolved: IconBackdrop? = null
            if (Product.SMARTISAN || !key.startsWith("s/")) {
                val full = styleOverrides[key]
                if (full != null) {
                    if (!Product.BACKDROP || !full.backdrop.isEnabled()) {
                        if (full.backdrop.hasOverlay()) {
                            return IconBackdrop.NONE.withOverlay(full.backdrop.plateOverlay, full.backdrop.plateOverlayStrength)
                        }
                        return null
                    }
                    resolved = if (tuning.isEmpty) full.backdrop else tuning.applyBackdrop(key, full.backdrop)
                }
            }
            if (resolved == null) {
                if (Product.BACKDROP) {
                    if (!backdrop.applies(key)) return null
                } else {
                    if (!backdrop.hasOverlay() || !backdrop.applies(key)) return null
                }
                resolved = if (tuningActive()) tuning.applyBackdrop(key, backdrop) else backdrop
            }
            if (resolved.tintOverride == 0 && !brandColors.isEmpty()) {
                val bc = brandColors.colorForKey(key)
                if (bc != 0) resolved = resolved.withTintOverride(bc)
            }
            return resolved
        }

        fun hasOverride(key: String?): Boolean {
            return key != null && (styleOverrides.containsKey(key) || overrides.containsKey(key))
        }

        fun hasFullStyleOverride(key: String?): Boolean {
            return key != null && styleOverrides.containsKey(key)
        }

        fun allOverrideKeys(): List<String> {
            val keys = ArrayList<String>(styleOverrides.size + overrides.size)
            keys.addAll(styleOverrides.keys)
            for (k in overrides.keys) {
                if (!styleOverrides.containsKey(k)) keys.add(k)
            }
            return keys
        }

        fun overrideSummary(key: String?): String {
            val full = styleOverrides[key]
            if (full != null) {
                val tn = full.tone.summary()
                if (!Product.BACKDROP) {
                    return if (full.backdrop.hasOverlay()) tn + " · " + full.backdrop.overlayName() else tn
                }
                val hasBd = full.backdrop.hasPlate()
                if (!hasBd) {
                    val ov = if (full.backdrop.hasOverlay()) " · " + full.backdrop.overlayName() else ""
                    return "无底板" + ov + " · " + tn
                }
                val bd = full.backdrop.styleName() + "底板" + (if (full.backdrop.hasOverlay()) "·" + full.backdrop.overlayName() else "")
                return if ("默认".equals(tn)) bd else bd + " · " + tn
            }
            val t = overrides[key]
            return if (t == null) "默认" else t.summary()
        }

        fun overrideCount(): Int { return styleOverrides.size + overrides.size }
        fun hasAny(): Boolean {
            return !global.isDefault || backdrop.isEnabled() ||
                    !overrides.isEmpty() || !styleOverrides.isEmpty()
        }

        override fun applies(key: String?): Boolean {
            return resolve(key) != null || resolveBackdrop(key) != null
        }

        override fun supportsWebp(): Boolean {
            return true
        }

        override fun alwaysCompress(): Boolean {
            return true
        }

        override fun progressLabel(): String {
            return if (hasAny()) "正在微调并打包" else "正在压缩并打包"
        }

        @Throws(IOException::class)
        override fun write(input: InputStream, out: OutputStream) {
            global.write(input, out)
        }

        @Throws(IOException::class)
        override fun write(key: String?, input: InputStream, out: OutputStream) {
            encodeStream(input, out, resolve(key), resolveBackdrop(key), false, CUSTOM_PACK_SIZE)
        }

        @Throws(IOException::class)
        override fun writeWebp(key: String?, input: InputStream, out: OutputStream) {
            encodeStream(input, out, resolve(key), resolveBackdrop(key), true, CUSTOM_PACK_SIZE)
        }

        override fun hasDynamicTransform(): Boolean {
            return hasAny()
        }

        override fun hasDynamicOverride(key: String?): Boolean {
            return hasOverride(key)
        }

        override fun withDynamicKeys(calKey: String?, clkKey: String?, wthKey: String?): PackWriter.Transform {
            return Profile(global, backdrop, overrides, styleOverrides, tuning, brandColors, calKey, clkKey, wthKey)
        }

        @Throws(IOException::class)
        override fun transformDynamicDrawable(
            entryName: String?, rawBytes: ByteArray?,
            clockDialBytes: ByteArray?,
        ): ByteArray? {
            return transformDynamicDrawable(entryName, rawBytes, clockDialBytes, null, null)
        }

        @Throws(IOException::class)
        override fun transformDynamicDrawable(
            entryName: String?, rawBytes: ByteArray?,
            clockDialBytes: ByteArray?, cleanWeatherBytes: ByteArray?,
            dynamicMetaBytes: ByteArray?,
        ): ByteArray? {
            if (rawBytes == null || rawBytes.size == 0) return rawBytes
            val role = DynamicIconStyle.classifyApkDrawable(entryName)
            if (role === DynamicIconStyle.Role.NONE) return rawBytes
            val key = DynamicIconStyle.kindKey(role, dynamicCalendarKey, dynamicClockKey, dynamicWeatherKey)
            val active = resolve(key)
            val bg = resolveBackdrop(key)
            if (active == null && bg == null) return rawBytes
            val srcBytes = if (role === DynamicIconStyle.Role.BASE_WEATHER &&
                    cleanWeatherBytes != null && cleanWeatherBytes.size > 0)
                    cleanWeatherBytes else rawBytes
            val raw = BitmapFactory.decodeByteArray(srcBytes, 0, srcBytes.size)
            if (raw == null) return rawBytes
            val w = raw.getWidth()
            val h = raw.getHeight()
            var refBase: Bitmap? = null
            val dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                if (role === DynamicIconStyle.Role.OVERLAY_CLOCK && clockDialBytes != null && clockDialBytes.size > 0) {
                    refBase = BitmapFactory.decodeByteArray(clockDialBytes, 0, clockDialBytes.size)
                }
                val c = Canvas(dst)
                val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                val f = if (active == null) 1f else active.scaleFactor()
                val targetSize = Math.max(w, h)
                val fill = if (role === DynamicIconStyle.Role.OVERLAY_CLOCK && refBase != null)
                        DynamicIconStyle.measureOpaqueFill(refBase)
                        else DynamicIconStyle.measureOpaqueFill(raw)
                val scaledSide = if (f <= 1f) Math.max(1f, targetSize * f)
                        else DynamicIconStyle.clampScaledSide(targetSize, targetSize.toFloat(), fill, f)
                val hw = scaledSide * (w / targetSize.toFloat()) / 2f
                val hh = scaledSide * (h / targetSize.toFloat()) / 2f
                val cx = w / 2f
                val cy = h / 2f
                val unplatedDst = RectF(cx - hw, cy - hh, cx + hw, cy + hh)
                if (role === DynamicIconStyle.Role.OVERLAY_CLOCK) {
                    var surfLum = Float.NaN
                    if (refBase != null && ((bg != null && bg.hasPlate()) || (active != null && (active.hasPixelEffect() || active.hasPreGrade())))) {
                        val rw = scaledSide * (refBase.getWidth() / targetSize.toFloat()) / 2f
                        val rh = scaledSide * (refBase.getHeight() / targetSize.toFloat()) / 2f
                        val dialDst = RectF(refBase.getWidth() / 2f - rw, refBase.getHeight() / 2f - rh,
                                refBase.getWidth() / 2f + rw, refBase.getHeight() / 2f + rh)
                        surfLum = DynamicIconStyle.measureRenderedClockLum(
                                targetSize, 0, null, refBase, dialDst, active, bg, null)
                    }
                    DynamicIconStyle.drawOverlayLayer(c, targetSize, 0, null, raw, refBase,
                            unplatedDst, active, bg, p, true, surfLum, null)
                } else {
                    val lockCenter = role === DynamicIconStyle.Role.BASE_CLOCK
                    DynamicIconStyle.drawBaseLayer(c, targetSize, 0, null, raw,
                            unplatedDst, active, bg, p, lockCenter, null)
                    if (role === DynamicIconStyle.Role.BASE_WEATHER &&
                            cleanWeatherBytes != null && cleanWeatherBytes.size > 0) {
                        // Re-composite high-contrast dark capsule on top so foreground filters never wash out temp text.
                        val meta = iconkit.ThemeArchive.DynamicMeta.parse(dynamicMetaBytes)
                        val cyRatio = Math.min(0.86f, Math.max(0.14f, meta.weatherPillY))
                        val pillArea = DynamicIconStyle.weatherPillContentBounds(null, targetSize, 0, unplatedDst, bg)
                        DynamicIconStyle.compositeWeatherPill(c, pillArea, targetSize, meta, cyRatio)
                    }
                }
                val buf = java.io.ByteArrayOutputStream(rawBytes.size)
                return if (dst.compress(Bitmap.CompressFormat.PNG, 100, buf)) buf.toByteArray() else rawBytes
            } finally {
                if (refBase != null && !refBase.isRecycled()) refBase.recycle()
                raw.recycle()
                dst.recycle()
            }
        }

        override fun transformDynamicXml(rawXmlName: String?, xmlBytes: ByteArray?): ByteArray? {
            return transformDynamicXml(rawXmlName, xmlBytes, false)
        }

        override fun transformDynamicXml(rawXmlName: String?, xmlBytes: ByteArray?, weatherProtectedPill: Boolean): ByteArray? {
            if (rawXmlName == null || xmlBytes == null) return xmlBytes
            val role = if (rawXmlName.endsWith("calendar.xml"))
                    DynamicIconStyle.Role.BASE_CALENDAR
                    else (if (rawXmlName.endsWith("weather.xml")) DynamicIconStyle.Role.BASE_WEATHER
                    else DynamicIconStyle.Role.NONE)
            if (role === DynamicIconStyle.Role.NONE) return xmlBytes
            if (role === DynamicIconStyle.Role.BASE_WEATHER && weatherProtectedPill) {
                return DynamicIconStyle.forceXmlTextColor(xmlBytes, 0xFFFFFFFF.toInt())
            }
            val key = DynamicIconStyle.kindKey(role, dynamicCalendarKey, dynamicClockKey, dynamicWeatherKey)
            return DynamicIconStyle.adaptColorOsDynamicXml(rawXmlName, xmlBytes, resolveBackdrop(key), resolve(key))
        }

        companion object {
            const val OVERRIDE_PREFIX = "tone_item:"
            const val STYLE_OVERRIDE_PREFIX = "style_item:"
            @JvmField
            val EXPORT_DEFAULT: Profile = Profile(DEFAULT, IconBackdrop.NONE, Collections.emptyMap())
            @Volatile
            private var sGlassTuningCache: GlassIconTuning? = null
            @Volatile
            private var sBrandColorsCache: BrandColorTable? = null

            @JvmStatic
            fun loadGlassTuning(ctx: Context?): GlassIconTuning {
                if (ctx == null) return GlassIconTuning.EMPTY
                val cached = sGlassTuningCache
                if (cached != null) return cached
                synchronized (Profile::class.java) {
                    if (sGlassTuningCache == null) {
                        var loaded = GlassIconTuning.EMPTY
                        val candidates = arrayOf("icon-tuning.tsv", GlassIconTuning.ASSET_NAME)
                        for (assetName in candidates) {
                            try {
                                ctx.getAssets().open(assetName).use { input ->
                                    loaded = GlassIconTuning.parse(input)
                                }
                                if (!loaded.isEmpty) break
                            } catch (ignored: IOException) {
                            }
                        }
                        sGlassTuningCache = loaded
                    }
                    return sGlassTuningCache!!
                }
            }

            @JvmStatic
            fun loadBrandColors(ctx: Context?): BrandColorTable {
                if ((!"line".equals(Product.STYLE) && !"clear".equals(Product.STYLE)) || ctx == null) return BrandColorTable.EMPTY
                val cached = sBrandColorsCache
                if (cached != null) return cached
                synchronized (Profile::class.java) {
                    if (sBrandColorsCache == null) {
                        try {
                            ctx.getAssets().open(BrandColorTable.ASSET_NAME).use { input ->
                                sBrandColorsCache = BrandColorTable.parse(input)
                            }
                        } catch (e: IOException) {
                            sBrandColorsCache = BrandColorTable.EMPTY
                        }
                    }
                    return sBrandColorsCache!!
                }
            }

            @JvmStatic
            fun load(ctx: Context): Profile {
                BackdropImageStore.init(ctx)
                return load(appearancePrefs(ctx), loadGlassTuning(ctx), loadBrandColors(ctx))
            }

            @JvmStatic
            fun load(p: SharedPreferences): Profile {
                return load(p, GlassIconTuning.EMPTY, BrandColorTable.EMPTY)
            }

            @JvmStatic
            fun load(p: SharedPreferences, tuning: GlassIconTuning): Profile {
                return load(p, tuning, BrandColorTable.EMPTY)
            }

            @JvmStatic
            fun load(p: SharedPreferences, tuning: GlassIconTuning, brandColors: BrandColorTable): Profile {
                val g = IconTone.load(p)
                val b = IconBackdrop.load(p)
                val styleMap = LinkedHashMap<String, AppearanceRecipe.Entry>()
                val map = LinkedHashMap<String, IconTone>()
                val all = p.all
                for (entry in all.entries) {
                    val k = entry.key
                    if (k.startsWith(STYLE_OVERRIDE_PREFIX) && entry.value is String) {
                        val targetKey = k.substring(STYLE_OVERRIDE_PREFIX.length)
                        if (!Product.SMARTISAN && targetKey.startsWith("s/")) continue
                        val decoded = AppearanceRecipe.decode((entry.value as String), false, false, false, false)
                        if (decoded != null) {
                            val clamped = decoded.tone.withUserScaleLimit()
                            styleMap.put(targetKey, if (clamped === decoded.tone) decoded else AppearanceRecipe.Entry(decoded.backdrop, clamped))
                        }
                    }
                }
                for (entry in all.entries) {
                    val k = entry.key
                    if (k.startsWith(OVERRIDE_PREFIX) && entry.value is String) {
                        val targetKey = k.substring(OVERRIDE_PREFIX.length)
                        if (!Product.SMARTISAN && targetKey.startsWith("s/")) continue
                        if (styleMap.containsKey(targetKey)) continue
                        val t = decode((entry.value as String))
                        if (t != null) map.put(targetKey, t)
                    }
                }
                return Profile(g, b, map, styleMap, tuning, brandColors)
            }

            @JvmStatic
            fun saveOverride(p: SharedPreferences, key: String?, t: IconTone?) {
                if (key == null || key.isEmpty()) return
                val ed = p.edit()
                ed.remove(STYLE_OVERRIDE_PREFIX + key)
                val clamped = if (t == null) null else t.withUserScaleLimit()
                if (clamped == null || clamped.isDefault) ed.remove(OVERRIDE_PREFIX + key)
                else ed.putString(OVERRIDE_PREFIX + key, clamped.encode())
                ed.apply()
            }

            @JvmStatic
            fun saveStyleOverride(p: SharedPreferences, key: String?, b: IconBackdrop?, t: IconTone?) {
                if (key == null || key.isEmpty()) return
                val ed = p.edit()
                ed.remove(OVERRIDE_PREFIX + key)
                ed.putString(STYLE_OVERRIDE_PREFIX + key, AppearanceRecipe.encode(b, if (t == null) null else t.withUserScaleLimit()))
                ed.apply()
            }

            @JvmStatic
            fun clearOverride(p: SharedPreferences, key: String?) {
                if (key == null || key.isEmpty()) return
                p.edit()
                    .remove(OVERRIDE_PREFIX + key)
                    .remove(STYLE_OVERRIDE_PREFIX + key)
                    .apply()
            }

            @JvmStatic
            fun clearAllOverrides(p: SharedPreferences) {
                val ed = p.edit()
                for (k in p.all.keys) {
                    if (k.startsWith(OVERRIDE_PREFIX) || k.startsWith(STYLE_OVERRIDE_PREFIX)) ed.remove(k)
                }
                ed.apply()
            }

            @JvmStatic
            fun forCustomExport(tone: Profile?): Profile {
                return if (tone != null) tone else EXPORT_DEFAULT
            }
        }
    }

    companion object {
        const val APPEARANCE_PREFS = "toast_appearance"
        private const val LEGACY_PREFS = "personal_pack"
        private const val PREF_APPEARANCE_MIGRATED = "appearance_prefs_migrated_v1"
        @Volatile
        private var sAppearanceMigrated: Boolean = false

        @JvmStatic
        fun appearancePrefs(ctx: Context): SharedPreferences {
            val app = if (ctx.getApplicationContext() != null) ctx.getApplicationContext() else ctx
            BackdropImageStore.init(app)
            migrateAppearancePrefsIfNeeded(app)
            return app.getSharedPreferences(APPEARANCE_PREFS, Context.MODE_PRIVATE)
        }

        private fun isAppearanceKey(k: String?): Boolean {
            if (k == null) return false
            return k.startsWith("tone_") || k.startsWith("backdrop_") ||
                    k.startsWith(Profile.OVERRIDE_PREFIX) ||
                    k.startsWith(Profile.STYLE_OVERRIDE_PREFIX) ||
                    AppearanceRecipe.PREF_SAVED_KEY.equals(k)
        }

        @JvmStatic
        fun migrateAppearancePrefsIfNeeded(ctx: Context?) {
            if (sAppearanceMigrated || ctx == null) return
            synchronized (IconTone::class.java) {
                if (sAppearanceMigrated) return
                val target = ctx.getSharedPreferences(APPEARANCE_PREFS, Context.MODE_PRIVATE)
                if (!target.getBoolean(PREF_APPEARANCE_MIGRATED, false)) {
                    val legacy = ctx.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
                    val all = legacy.all
                    val dst = target.edit()
                    val src = legacy.edit()
                    var changedLegacy = false
                    for (e in all.entries) {
                        val k = e.key
                        if (!isAppearanceKey(k)) continue
                        val v = e.value
                        if (!target.contains(k)) {
                            if (v is Boolean) dst.putBoolean(k, v)
                            else if (v is Int) dst.putInt(k, v)
                            else if (v is Long) dst.putLong(k, v)
                            else if (v is Float) dst.putFloat(k, v)
                            else if (v is String) dst.putString(k, v)
                            else if (v is Set<*>) {
                                val copy = HashSet<String>()
                                for (item in v) {
                                    if (item is String) copy.add(item)
                                }
                                dst.putStringSet(k, copy)
                            }
                        }
                        src.remove(k)
                        changedLegacy = true
                    }
                    dst.putBoolean(PREF_APPEARANCE_MIGRATED, true).commit()
                    if (changedLegacy) src.apply()
                }
                sAppearanceMigrated = true
            }
        }

        const val MIN_SCALE = 70
        const val MAX_SCALE = 128
        const val USER_MAX_SCALE = 120
        const val DEFAULT_SCALE = 100
        const val CUSTOM_PACK_SIZE = 192
        const val CUSTOM_WEBP_QUALITY = 90

        const val FG_AUTO = 0
        const val FG_ORIGINAL = 1
        const val FG_FROSTED_WHITE = 2
        const val FG_TINTED_GLASS = 3
        const val FG_MONO_WHITE = 4
        const val FG_MONO_CHARCOAL = 5
        const val FG_MONO_CUSTOM = 6
        const val FG_OUTLINE_BRAND = 7
        const val FG_OUTLINE_WHITE = 8
        const val FG_OUTLINE_CUSTOM = 9
        const val FG_DUOTONE = 10
        const val FG_INK_OUTLINE = 11
        const val FG_METAL_RELIEF = 12
        const val FG_DEBOSSED = 13
        const val FG_PHOSPHOR = 14
        const val FG_LINE_NEON = 15
        const val FG_DUOTONE_REMAP = 16
        const val FG_METAL_REMAP = 17
        const val FG_ACCENT_REMAP = 18
        const val FG_STICKER_BORDER = 19
        const val FG_DOT_MATRIX = 20
        const val FG_MINIMAL_IOS18 = 21
        const val FG_VOXEL_Y2K = 22
        const val FG_SDF_RELIGHT = 23
        const val FG_EXTRUDE_3D = 24
        const val FG_CEL_GOUACHE = 25
        const val FG_RISOGRAPH = 26
        const val FG_HALFTONE_DITHER = 27
        const val FG_GRADIENT_MAP = 28
        const val FG_LIQUID_GLASS = 29
        const val FG_NEON_GLASS = 30
        const val MAX_FG_STYLE = FG_NEON_GLASS

        const val HARMONY_NONE = 0
        const val HARMONY_FILM = 1
        const val HARMONY_MORANDI = 2
        const val HARMONY_WARM_AUTUMN = 3
        const val HARMONY_CYBER_COOL = 4
        const val HARMONY_WALLPAPER = 5
        const val HARMONY_FUJI_CC = 6
        const val HARMONY_KODAK_GOLD = 7
        const val HARMONY_MATCHA_MILK = 8
        const val HARMONY_NOIR_CHROME = 9
        const val HARMONY_NEON_VAPOR = 10
        const val HARMONY_NOTHING_RED = 11
        const val HARMONY_SPLIT_TONE = 12
        const val HARMONY_HUE_SHIFT = 13
        const val MAX_HARMONY = HARMONY_HUE_SHIFT

        const val MIN_FG_OPACITY = 25
        const val MAX_FG_OPACITY = 100
        const val DEFAULT_FG_OPACITY = 100
        const val DEFAULT_FG_TINT = 50
        const val DEFAULT_PRE_SHADOWS = 0
        const val DEFAULT_EFFECT_MIX = 100
        const val FG_SHADOW_AUTO = -1
        const val DEFAULT_FG_LIGHT_ANGLE = 315
        const val DEFAULT_FG_CUSTOM_COLOR = 0xFF3B6DF6.toInt()
        const val DEFAULT_FG_SECONDARY_COLOR = 0xFF8B5CF6.toInt()

        @JvmField
        val DEFAULT: IconTone = IconTone(0, 0, 100, 0)

        private fun limit(n: Int, lo: Int, hi: Int): Int { return Math.max(lo, Math.min(hi, n)) }

        @JvmStatic
        fun decode(raw: String?): IconTone? {
            if (raw == null || raw.isEmpty()) return null
            // Match Java String.split, including its treatment of trailing empty fields.
            val p = Pattern.compile(",").split(raw)
            if (p.size != 5 && p.size != 6) return null
            try {
                val preSh = if (p.size == 6) Integer.parseInt(p[5].trim { it <= ' ' }) else DEFAULT_PRE_SHADOWS
                val t = IconTone(
                    Integer.parseInt(p[0].trim { it <= ' ' }),
                    Integer.parseInt(p[1].trim { it <= ' ' }),
                    Integer.parseInt(p[2].trim { it <= ' ' }),
                    Integer.parseInt(p[3].trim { it <= ' ' }),
                    limit(Integer.parseInt(p[4].trim { it <= ' ' }), MIN_SCALE, USER_MAX_SCALE),
                    false, false,
                    FG_AUTO, DEFAULT_FG_CUSTOM_COLOR, DEFAULT_FG_OPACITY, DEFAULT_FG_TINT,
                    0, 0, FG_SHADOW_AUTO, DEFAULT_FG_LIGHT_ANGLE,
                    DEFAULT_FG_SECONDARY_COLOR, HARMONY_NONE, 0,
                    preSh, DEFAULT_EFFECT_MIX, 0)
                return if (t.isDefault) null else t
            } catch (e: NumberFormatException) {
                return null
            }
        }

        private fun appendPart(sb: StringBuilder, part: String) {
            if (sb.length > 0) sb.append(" · ")
            sb.append(part)
        }

        @JvmStatic
        fun load(p: SharedPreferences): IconTone {
            val brightness = p.getInt("tone_light", 0)
            val warmth = p.getInt("tone_temp", 0)
            val saturation = p.getInt("tone_sat", 100)
            val contrast = p.getInt("tone_contrast", 0)
            val scale = limit(p.getInt("tone_scale", DEFAULT_SCALE), MIN_SCALE, USER_MAX_SCALE)
            val official = p.getBoolean("tone_official", false)
            val local = p.getBoolean("tone_local", false)
            if (p.contains("tone_fg_style")) {
                return IconTone(
                    brightness, warmth, saturation, contrast, scale, official, local,
                    p.getInt("tone_fg_style", FG_AUTO),
                    p.getInt("tone_fg_custom_color", DEFAULT_FG_CUSTOM_COLOR),
                    p.getInt("tone_fg_opacity", DEFAULT_FG_OPACITY),
                    p.getInt("tone_fg_tint", DEFAULT_FG_TINT),
                    p.getInt("tone_fg_emboss", 0),
                    p.getInt("tone_fg_glow", 0),
                    p.getInt("tone_fg_shadow", FG_SHADOW_AUTO),
                    p.getInt("tone_fg_light_angle", DEFAULT_FG_LIGHT_ANGLE),
                    p.getInt("tone_fg_secondary_color", DEFAULT_FG_SECONDARY_COLOR),
                    p.getInt("tone_color_harmony", HARMONY_NONE),
                    p.getInt("tone_color_harmony_strength", 0),
                    p.getInt("tone_pre_shadows", DEFAULT_PRE_SHADOWS),
                    p.getInt("tone_effect_mix", DEFAULT_EFFECT_MIX),
                    0)
            }
            // One-time silent read migration from legacy backdrop_fg_* keys.
            if (Product.BACKDROP && p.contains("backdrop_fg_style")) {
                return IconTone(
                    brightness, warmth, saturation, contrast, scale, official, local,
                    p.getInt("backdrop_fg_style", FG_AUTO),
                    p.getInt("backdrop_fg_custom_color", DEFAULT_FG_CUSTOM_COLOR),
                    p.getInt("backdrop_fg_opacity", DEFAULT_FG_OPACITY),
                    p.getInt("backdrop_fg_tint", DEFAULT_FG_TINT),
                    p.getInt("backdrop_fg_emboss", 0),
                    p.getInt("backdrop_fg_glow", 0),
                    p.getInt("backdrop_fg_shadow", FG_SHADOW_AUTO),
                    p.getInt("backdrop_light_angle", DEFAULT_FG_LIGHT_ANGLE))
            }
            return IconTone(brightness, warmth, saturation, contrast, scale, official, local)
        }

        private val THREAD_PAINT: ThreadLocal<Paint> = ThreadLocal.withInitial(::Paint)

        @JvmStatic
        fun measureOpaqueBounds(raw: Bitmap?): IntArray? {
            if (raw == null || raw.isRecycled) return null
            val w = raw.width
            val h = raw.height
            if (w <= 0 || h <= 0) return null
            if (Build.VERSION.SDK_INT >= 26 && raw.config == Bitmap.Config.HARDWARE) return null
            return try {
                val px = IntArray(w * h)
                raw.getPixels(px, 0, w, 0, 0, w, h)
                var minX = w
                var minY = h
                var maxX = -1
                var maxY = -1
                for (y in 0 until h) {
                    val row = y * w
                    for (x in 0 until w) {
                        if (((px[row + x] ushr 24) and 0xFF) > 12) {
                            if (x < minX) minX = x
                            if (x > maxX) maxX = x
                            if (y < minY) minY = y
                            if (y > maxY) maxY = y
                        }
                    }
                }
                if (maxX < minX || maxY < minY) null else intArrayOf(minX, minY, maxX + 1, maxY + 1)
            } catch (_: IllegalStateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        @JvmStatic
        fun computeCenteredFill(w: Int, h: Int, bounds: IntArray?): Float {
            if (w <= 0 || h <= 0 || bounds == null || bounds.size < 4) return 1f
            val cx = w / 2f
            val cy = h / 2f
            val spanX = Math.max(1f, 2f * Math.max(cx - bounds[0], bounds[2] - cx))
            val spanY = Math.max(1f, 2f * Math.max(cy - bounds[1], bounds[3] - cy))
            return Math.max(0.1f, Math.min(1f, Math.max(spanX / w, spanY / h)))
        }

        @JvmStatic
        fun measureCenteredOpaqueFill(raw: Bitmap?): Float {
            if (raw == null || raw.isRecycled) return 1f
            return computeCenteredFill(raw.width, raw.height, measureOpaqueBounds(raw))
        }

        @JvmStatic
        fun clampScaledSide(targetSize: Int, baseSide: Float, fill: Float, userScale: Float): Float {
            if (userScale <= 1.0f) return Math.max(1f, baseSide * userScale)
            val desired = baseSide * userScale
            val canvasSafe = Math.max(1f, targetSize - 4f)
            val maxNoClip = canvasSafe / Math.max(0.1f, fill)
            return Math.min(desired, Math.max(baseSide, maxNoClip))
        }

        @JvmStatic
        fun clampScaleFactorForBounds(
            srcW: Int, srcH: Int, bounds: IntArray?,
            targetW: Int, targetH: Int, desiredScale: Float,
        ): Float {
            if (desiredScale <= 1.0f || srcW <= 0 || srcH <= 0 || targetW <= 0 || targetH <= 0) return desiredScale
            if (bounds == null || bounds.size < 4) return 1.0f
            val cx = srcW / 2f
            val cy = srcH / 2f
            val spanX = Math.max(1f, 2f * Math.max(cx - bounds[0], bounds[2] - cx))
            val spanY = Math.max(1f, 2f * Math.max(cy - bounds[1], bounds[3] - cy))
            val fit = Math.min(targetW.toFloat() / srcW, targetH.toFloat() / srcH)
            val safeW = Math.max(1f, targetW - 4f)
            val safeH = Math.max(1f, targetH - 4f)
            val maxNoClip = Math.min(safeW / Math.max(1f, fit * spanX), safeH / Math.max(1f, fit * spanY))
            return Math.min(desiredScale, Math.max(1.0f, maxNoClip))
        }

        @JvmStatic
        fun clampScaleFactor(source: Bitmap?, targetW: Int, targetH: Int, desiredScale: Float): Float {
            if (desiredScale <= 1.0f || source == null || source.isRecycled || targetW <= 0 || targetH <= 0) return desiredScale
            return clampScaleFactorForBounds(source.width, source.height, measureOpaqueBounds(source), targetW, targetH, desiredScale)
        }

        @JvmStatic
        fun applyBitmap(source: Bitmap, t: IconTone?, b: IconBackdrop?): Bitmap {
            return applyBitmap(source, t, b, 0)
        }

        @JvmStatic
        fun applyBitmap(source: Bitmap, t: IconTone?, b: IconBackdrop?, maxSide: Int): Bitmap {
            val sw = source.getWidth()
            val sh = source.getHeight()
            var w = sw
            var h = sh
            if (maxSide > 0 && Math.max(sw, sh) > maxSide) {
                val ratio = maxSide.toFloat() / Math.max(sw, sh)
                w = Math.max(1, Math.round(sw * ratio))
                h = Math.max(1, Math.round(sh * ratio))
            }
            val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            result.setDensity(source.getDensity())
            val paint = THREAD_PAINT.get()!!
            paint.reset()
            paint.setFilterBitmap(true)
            paint.setAntiAlias(true)
            val canvas = Canvas(result)
            if ((b != null && b.isEnabled()) || (t != null && (t.hasPixelEffect() || t.hasPreGrade()))) {
                IconBackdrop.drawForegroundOnBackdrop(canvas, RectF(0f, 0f, w.toFloat(), h.toFloat()), source, t, b, paint)
                return result
            }
            paint.setColorFilter(if (t == null) null else t.filter)
            if (t == null || t.scale == DEFAULT_SCALE) {
                if (w == sw && h == sh) canvas.drawBitmap(source, 0f, 0f, paint)
                else canvas.drawBitmap(source, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
            } else {
                val f = clampScaleFactor(source, w, h, t.scaleFactor())
                val hw = w * f / 2f
                val hh = h * f / 2f
                canvas.drawBitmap(source, null, RectF(w / 2f - hw, h / 2f - hh, w / 2f + hw, h / 2f + hh), paint)
            }
            return result
        }

        @Suppress("DEPRECATION")
        private fun compressWebpLossy(bitmap: Bitmap, quality: Int, out: OutputStream): Boolean {
            val format = if (Build.VERSION.SDK_INT >= 30)
                    Bitmap.CompressFormat.WEBP_LOSSY
                    else Bitmap.CompressFormat.WEBP
            return bitmap.compress(format, quality, out)
        }

        @Throws(IOException::class)
        private fun encodeStream(
            input: InputStream, out: OutputStream, active: IconTone?, backdrop: IconBackdrop?,
            webpLossy: Boolean, maxSide: Int,
        ) {
            val hasEffect = (active != null && !active.isDefault) || (backdrop != null && backdrop.isEnabled())
            if (!hasEffect && !webpLossy && maxSide > 0 && input is java.io.ByteArrayInputStream) {
                input.mark(0)
                val bounds = BitmapFactory.Options()
                bounds.inJustDecodeBounds = true
                BitmapFactory.decodeStream(input, null, bounds)
                input.reset()
                if (bounds.outWidth > 0 && bounds.outHeight > 0 && Math.max(bounds.outWidth, bounds.outHeight) <= maxSide) {
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                    }
                    return
                }
            }
            val source = BitmapFactory.decodeStream(input)
            if (source == null) throw IOException("读取图标失败，请重新安装完整图标包")
            var result: Bitmap? = null
            try {
                val needsResize = maxSide > 0 && Math.max(source.getWidth(), source.getHeight()) > maxSide
                var target = source
                if (hasEffect || needsResize) {
                    result = applyBitmap(source, active, backdrop, maxSide)
                    target = result
                }
                val ok = if (webpLossy)
                        compressWebpLossy(target, CUSTOM_WEBP_QUALITY, out)
                        else target.compress(Bitmap.CompressFormat.PNG, 100, out)
                if (!ok) {
                    throw IOException("图标压缩保存失败，请检查剩余空间")
                }
            } finally {
                if (result != null) result.recycle()
                source.recycle()
            }
        }
    }
}
