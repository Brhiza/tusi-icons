package com.alice.toast

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

import java.util.Objects
import java.util.function.BooleanSupplier

/**
 * Immutable adjustable icon backdrop configuration, presets, persistence, and facade.
 * Pixel processing lives in IconForegroundPipeline and geometry/optics in BackdropRenderer.
 */
class IconBackdrop {
    @JvmField val style: Int
    @JvmField val corner: Int
    @JvmField val iconScale: Int
    @JvmField val outerInset: Int
    @JvmField val rim: Int
    @JvmField val glassTint: Int
    @JvmField val fillOpacity: Int
    @JvmField val chromatic: Int
    @JvmField val brandMode: Int
    @JvmField val customColor: Int
    @JvmField val plateLightness: Int
    @JvmField val plateGradient: Int
    @JvmField val innerGlow: Int
    @JvmField val shadow: Int
    @JvmField val lightAngle: Int
    @JvmField val rimWidth: Int
    @JvmField val ambientGlow: Int
    @JvmField val caustics: Int
    @JvmField val specularSweep: Int
    @JvmField val plateTexture: Int
    @JvmField val plateTextureStrength: Int
    @JvmField val secondaryColor: Int
    @JvmField val tintOverride: Int
    @JvmField val plateVariant: Int
    @JvmField val plateDepth: Int
    @JvmField val plateOverlay: Int
    @JvmField val plateOverlayStrength: Int
    @JvmField val official: Boolean
    @JvmField val local: Boolean
    @JvmField val squircle: Boolean
    @JvmField val dualColorPlate: Boolean
    @JvmField val plateImageKey: String
    @JvmField val clipShape: Boolean

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean) : this(style, corner, iconScale, outerInset, official, local, defaultRim(style), isGlass(style))

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean) : this(style, corner, iconScale, outerInset, official, local, rim, squircle,
                if (style == STYLE_LIQUID_GLASS) GLASS_TINT_ICE else GLASS_TINT_CLEAR,
                if (style == STYLE_LIQUID_GLASS) 18 else 0,
                if (style == STYLE_LIQUID_GLASS) 42 else 0,
                BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR, defaultLightness(style), defaultGradient(style),
                defaultInnerGlow(style), defaultShadow(style), defaultLightAngle(style), DEFAULT_RIM_WIDTH,
                0, 0, 0)

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean, glassTint: Int, fillOpacity: Int, chromatic: Int,
                 brandMode: Int, customColor: Int, plateLightness: Int, plateGradient: Int, innerGlow: Int, shadow: Int,
                 lightAngle: Int, rimWidth: Int, ambientGlow: Int, caustics: Int, specularSweep: Int) : this(style, corner, iconScale, outerInset, official, local, rim, squircle, glassTint, fillOpacity,
                chromatic, brandMode, customColor, plateLightness, plateGradient, innerGlow, shadow,
                lightAngle, rimWidth, ambientGlow, caustics, specularSweep,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false)

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean, glassTint: Int, fillOpacity: Int, chromatic: Int,
                 brandMode: Int, customColor: Int, plateLightness: Int, plateGradient: Int, innerGlow: Int, shadow: Int,
                 lightAngle: Int, rimWidth: Int, ambientGlow: Int, caustics: Int, specularSweep: Int,
                 plateTexture: Int, plateTextureStrength: Int, secondaryColor: Int, dualColorPlate: Boolean) : this(style, corner, iconScale, outerInset, official, local, rim, squircle, glassTint, fillOpacity,
                chromatic, brandMode, customColor, plateLightness, plateGradient, innerGlow, shadow,
                lightAngle, rimWidth, ambientGlow, caustics, specularSweep,
                plateTexture, plateTextureStrength, secondaryColor, dualColorPlate, 0)

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean, glassTint: Int, fillOpacity: Int, chromatic: Int,
                 brandMode: Int, customColor: Int, plateLightness: Int, plateGradient: Int, innerGlow: Int, shadow: Int,
                 lightAngle: Int, rimWidth: Int, ambientGlow: Int, caustics: Int, specularSweep: Int,
                 plateTexture: Int, plateTextureStrength: Int, secondaryColor: Int, dualColorPlate: Boolean,
                 tintOverride: Int) : this(style, corner, iconScale, outerInset, official, local, rim, squircle, glassTint, fillOpacity,
                chromatic, brandMode, customColor, plateLightness, plateGradient, innerGlow, shadow,
                lightAngle, rimWidth, ambientGlow, caustics, specularSweep,
                plateTexture, plateTextureStrength, secondaryColor, dualColorPlate, tintOverride,
                DEFAULT_PLATE_VARIANT, DEFAULT_PLATE_DEPTH)

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean, glassTint: Int, fillOpacity: Int, chromatic: Int,
                 brandMode: Int, customColor: Int, plateLightness: Int, plateGradient: Int, innerGlow: Int, shadow: Int,
                 lightAngle: Int, rimWidth: Int, ambientGlow: Int, caustics: Int, specularSweep: Int,
                 plateTexture: Int, plateTextureStrength: Int, secondaryColor: Int, dualColorPlate: Boolean,
                 tintOverride: Int, plateVariant: Int, plateDepth: Int) : this(style, corner, iconScale, outerInset, official, local, rim, squircle, glassTint, fillOpacity,
                chromatic, brandMode, customColor, plateLightness, plateGradient, innerGlow, shadow,
                lightAngle, rimWidth, ambientGlow, caustics, specularSweep,
                plateTexture, plateTextureStrength, secondaryColor, dualColorPlate, tintOverride,
                plateVariant, plateDepth, "")

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean, glassTint: Int, fillOpacity: Int, chromatic: Int,
                 brandMode: Int, customColor: Int, plateLightness: Int, plateGradient: Int, innerGlow: Int, shadow: Int,
                 lightAngle: Int, rimWidth: Int, ambientGlow: Int, caustics: Int, specularSweep: Int,
                 plateTexture: Int, plateTextureStrength: Int, secondaryColor: Int, dualColorPlate: Boolean,
                 tintOverride: Int, plateVariant: Int, plateDepth: Int, plateImageKey: String?) : this(style, corner, iconScale, outerInset, official, local, rim, squircle, glassTint, fillOpacity,
                chromatic, brandMode, customColor, plateLightness, plateGradient, innerGlow, shadow,
                lightAngle, rimWidth, ambientGlow, caustics, specularSweep,
                plateTexture, plateTextureStrength, secondaryColor, dualColorPlate, tintOverride,
                plateVariant, plateDepth, plateImageKey, OVERLAY_NONE, 0)

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean, glassTint: Int, fillOpacity: Int, chromatic: Int,
                 brandMode: Int, customColor: Int, plateLightness: Int, plateGradient: Int, innerGlow: Int, shadow: Int,
                 lightAngle: Int, rimWidth: Int, ambientGlow: Int, caustics: Int, specularSweep: Int,
                 plateTexture: Int, plateTextureStrength: Int, secondaryColor: Int, dualColorPlate: Boolean,
                 tintOverride: Int, plateVariant: Int, plateDepth: Int, plateImageKey: String?,
                 plateOverlay: Int, plateOverlayStrength: Int) : this(style, corner, iconScale, outerInset, official, local,
                rim, squircle, glassTint, fillOpacity, chromatic, brandMode, customColor, plateLightness, plateGradient,
                innerGlow, shadow, lightAngle, rimWidth, ambientGlow, caustics, specularSweep, plateTexture,
                plateTextureStrength, secondaryColor, dualColorPlate, tintOverride, plateVariant, plateDepth,
                plateImageKey, plateOverlay, plateOverlayStrength, false)

    constructor(style: Int, corner: Int, iconScale: Int, outerInset: Int, official: Boolean, local: Boolean,
                 rim: Int, squircle: Boolean, glassTint: Int, fillOpacity: Int, chromatic: Int,
                 brandMode: Int, customColor: Int, plateLightness: Int, plateGradient: Int, innerGlow: Int, shadow: Int,
                 lightAngle: Int, rimWidth: Int, ambientGlow: Int, caustics: Int, specularSweep: Int,
                 plateTexture: Int, plateTextureStrength: Int, secondaryColor: Int, dualColorPlate: Boolean,
                 tintOverride: Int, plateVariant: Int, plateDepth: Int, plateImageKey: String?,
                 plateOverlay: Int, plateOverlayStrength: Int, clipShape: Boolean) {
        this.style = normalizeStyle(style)
        this.corner = IconForegroundPipeline.limit(corner, MIN_CORNER, MAX_CORNER)
        this.iconScale = IconForegroundPipeline.limit(iconScale, MIN_ICON_SCALE, MAX_ICON_SCALE)
        this.outerInset = IconForegroundPipeline.limit(outerInset, MIN_INSET, MAX_INSET)
        this.official = official
        this.local = local
        this.rim = IconForegroundPipeline.limit(rim, 0, 100)
        this.squircle = squircle
        this.glassTint = IconForegroundPipeline.limit(glassTint, GLASS_TINT_CLEAR, GLASS_TINT_ROSE_GOLD)
        this.fillOpacity = IconForegroundPipeline.limit(fillOpacity, MIN_FILL, MAX_FILL)
        this.chromatic = IconForegroundPipeline.limit(chromatic, 0, 100)
        this.brandMode = IconForegroundPipeline.limit(brandMode, BRAND_MODE_MIX, BRAND_MODE_TINT)
        this.customColor = IconForegroundPipeline.withAlpha(customColor, 255)
        this.plateLightness = IconForegroundPipeline.limit(plateLightness, 0, 100)
        this.plateGradient = IconForegroundPipeline.limit(plateGradient, 0, 100)
        this.innerGlow = IconForegroundPipeline.limit(innerGlow, 0, 100)
        this.shadow = IconForegroundPipeline.limit(shadow, 0, 100)
        this.lightAngle = ((lightAngle % 360) + 360) % 360
        this.rimWidth = IconForegroundPipeline.limit(rimWidth, MIN_RIM_WIDTH, MAX_RIM_WIDTH)
        this.ambientGlow = IconForegroundPipeline.limit(ambientGlow, 0, 100)
        this.caustics = IconForegroundPipeline.limit(caustics, 0, 100)
        this.specularSweep = IconForegroundPipeline.limit(specularSweep, 0, 100)
        this.plateTexture = IconForegroundPipeline.limit(plateTexture, TEXTURE_NONE, TEXTURE_SUNBURST)
        this.plateTextureStrength = IconForegroundPipeline.limit(plateTextureStrength, 0, 100)
        this.secondaryColor = IconForegroundPipeline.withAlpha(secondaryColor, 255)
        this.dualColorPlate = dualColorPlate
        this.tintOverride = if (tintOverride == 0) 0 else IconForegroundPipeline.withAlpha(tintOverride, 255)
        this.plateVariant = IconForegroundPipeline.limit(plateVariant, 0, MAX_PLATE_VARIANT)
        this.plateDepth = IconForegroundPipeline.limit(plateDepth, 0, 100)
        this.plateImageKey = if (plateImageKey == null) "" else plateImageKey
        this.plateOverlay = IconForegroundPipeline.limit(plateOverlay, OVERLAY_NONE, MAX_PLATE_OVERLAY)
        this.plateOverlayStrength = if (this.plateOverlay == OVERLAY_NONE)
                0 else IconForegroundPipeline.limit(plateOverlayStrength, 0, 100)
        this.clipShape = clipShape
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IconBackdrop) return false
        return style == other.style && corner == other.corner && iconScale == other.iconScale &&
                outerInset == other.outerInset && rim == other.rim &&
                glassTint == other.glassTint && fillOpacity == other.fillOpacity &&
                chromatic == other.chromatic && brandMode == other.brandMode &&
                customColor == other.customColor && plateLightness == other.plateLightness &&
                plateGradient == other.plateGradient && innerGlow == other.innerGlow &&
                shadow == other.shadow && lightAngle == other.lightAngle &&
                rimWidth == other.rimWidth && ambientGlow == other.ambientGlow &&
                caustics == other.caustics && specularSweep == other.specularSweep &&
                plateTexture == other.plateTexture && plateTextureStrength == other.plateTextureStrength &&
                secondaryColor == other.secondaryColor && tintOverride == other.tintOverride &&
                plateVariant == other.plateVariant && plateDepth == other.plateDepth &&
                plateOverlay == other.plateOverlay && plateOverlayStrength == other.plateOverlayStrength &&
                official == other.official && local == other.local &&
                squircle == other.squircle && dualColorPlate == other.dualColorPlate &&
                plateImageKey.equals(other.plateImageKey) && clipShape == other.clipShape
    }

    override fun hashCode(): Int {
        return Objects.hash(style, corner, iconScale, outerInset, rim, glassTint, fillOpacity,
                chromatic, brandMode, customColor, plateLightness, plateGradient, innerGlow,
                shadow, lightAngle, rimWidth, ambientGlow, caustics, specularSweep,
                plateTexture, plateTextureStrength, secondaryColor, tintOverride,
                plateVariant, plateDepth, plateOverlay, plateOverlayStrength,
                official, local, squircle, dualColorPlate, plateImageKey, clipShape)
    }

    fun withTintOverride(color: Int): IconBackdrop {
        val norm = if (color == 0) 0 else IconForegroundPipeline.withAlpha(color, 255)
        if (this.tintOverride == norm) return this
        return IconBackdrop(style, corner, iconScale, outerInset, official, local,
                rim, squircle, glassTint, fillOpacity, chromatic, brandMode, customColor,
                plateLightness, plateGradient, innerGlow, shadow, lightAngle, rimWidth,
                ambientGlow, caustics, specularSweep, plateTexture, plateTextureStrength,
                secondaryColor, dualColorPlate, norm, plateVariant, plateDepth, plateImageKey,
                plateOverlay, plateOverlayStrength, clipShape)
    }

    fun withPlateImageKey(key: String?): IconBackdrop {
        val norm = if (key == null) "" else key
        if (this.plateImageKey.equals(norm)) return this
        return IconBackdrop(style, corner, iconScale, outerInset, official, local,
                rim, squircle, glassTint, fillOpacity, chromatic, brandMode, customColor,
                plateLightness, plateGradient, innerGlow, shadow, lightAngle, rimWidth,
                ambientGlow, caustics, specularSweep, plateTexture, plateTextureStrength,
                secondaryColor, dualColorPlate, tintOverride, plateVariant, plateDepth, norm,
                plateOverlay, plateOverlayStrength, clipShape)
    }

    fun withOverlay(overlay: Int, strength: Int): IconBackdrop {
        val ov = IconForegroundPipeline.limit(overlay, OVERLAY_NONE, MAX_PLATE_OVERLAY)
        val st = if (ov == OVERLAY_NONE) 0 else IconForegroundPipeline.limit(strength, 0, 100)
        if (this.plateOverlay == ov && this.plateOverlayStrength == st) return this
        return IconBackdrop(style, corner, iconScale, outerInset, official, local,
                rim, squircle, glassTint, fillOpacity, chromatic, brandMode, customColor,
                plateLightness, plateGradient, innerGlow, shadow, lightAngle, rimWidth,
                ambientGlow, caustics, specularSweep, plateTexture, plateTextureStrength,
                secondaryColor, dualColorPlate, tintOverride, plateVariant, plateDepth, plateImageKey,
                ov, st, clipShape)
    }

    @JvmOverloads
    fun withCornerClip(corner: Int, squircle: Boolean, enabled: Boolean = true): IconBackdrop {
        val nextCorner = if (!enabled && !hasPlate()) DEFAULT_CORNER else IconForegroundPipeline.limit(corner, MIN_CORNER, MAX_CORNER)
        val nextSquircle = if (!enabled && !hasPlate()) false else squircle
        if (this.corner == nextCorner && this.squircle == nextSquircle && this.clipShape == enabled) return this
        return IconBackdrop(style, nextCorner, iconScale, outerInset, official, local,
                rim, nextSquircle, glassTint, fillOpacity, chromatic, brandMode, customColor,
                plateLightness, plateGradient, innerGlow, shadow, lightAngle, rimWidth,
                ambientGlow, caustics, specularSweep, plateTexture, plateTextureStrength,
                secondaryColor, dualColorPlate, tintOverride, plateVariant, plateDepth, plateImageKey,
                plateOverlay, plateOverlayStrength, enabled)
    }

    fun overlayName(): String {
        return when (plateOverlay) {
            OVERLAY_RAINDROPS -> "微距雨滴"
            OVERLAY_GOLD_FLAKES -> "滴胶金箔"
            OVERLAY_FROST_RIM -> "冬日冰霜"
            OVERLAY_VINTAGE_FILM -> "复古噪点"
            OVERLAY_RESIN_DOME -> "凸面滴胶"
            OVERLAY_GOLD_FRAME -> "非遗金框"
            OVERLAY_POSTMARK -> "邮戳暗印"
            OVERLAY_HOLO_FOIL -> "幻彩镭射"
            OVERLAY_CRT_SCANLINES -> "复古扫描线"
            OVERLAY_PAPER_GRAIN -> "水彩纸纹"
            OVERLAY_GLOSS_ARC -> "经典高光弧"
            OVERLAY_GLASS_RIM -> "细玻描边"
            OVERLAY_VIGNETTE_GLOW -> "柔焦暗角"
            OVERLAY_WATER_DROPLET -> "露珠穹顶"
            OVERLAY_PRISM_CRYSTAL -> "棱镜色散"
            OVERLAY_SUN_WINDOW -> "暖阳窗棂"
            OVERLAY_LIQUID_CHROME -> "液银流框"
            OVERLAY_OPAL_PEARL -> "贝母流光"
            OVERLAY_AMBER_CAUSTIC -> "琥珀流金"
            OVERLAY_LIQUID_GLASS -> "液态玻罩"
            OVERLAY_CRYSTAL_BUBBLE -> "水滴晶玻"
            else -> ""
        }
    }

    @get:JvmName("getIsGlass")
    val isGlass: Boolean
        get() = isGlass()

    fun isGlass(): Boolean { return isGlass(style) }
    @get:JvmName("getIsOutline")
    val isOutline: Boolean
        get() = isOutline()

    fun isOutline(): Boolean { return style == STYLE_OUTLINE }
    fun isStylized(): Boolean { return style >= STYLE_KEYCAP && style <= STYLE_PRISM }
    @get:JvmName("getIsImagePlate")
    val isImagePlate: Boolean
        get() = isImagePlate()

    fun isImagePlate(): Boolean { return style == STYLE_IMAGE_PLATE }
    fun isDarkImagePlate(): Boolean { return isImagePlate() && BackdropImageStore.isDark(this) }
    fun isLightImagePlate(): Boolean { return isImagePlate() && !BackdropImageStore.isDark(this) }

    fun isDarkStylizedPlate(): Boolean {
        return when (style) {
            STYLE_KEYCAP -> plateVariant == 0 || plateVariant == 3
            STYLE_BEZEL, STYLE_ACRYLIC, STYLE_CARTRIDGE, STYLE_CRT, STYLE_PRISM -> true
            STYLE_SCULPT -> plateVariant == 1
            STYLE_FRAME, STYLE_STAMP -> plateVariant == 2
            else -> false
        }
    }

    fun isLightStylizedPlate(): Boolean {
        return when (style) {
            STYLE_KEYCAP -> plateVariant == 1
            STYLE_FRAME, STYLE_STAMP -> plateVariant != 2
            STYLE_SCULPT -> plateVariant != 1
            else -> false
        }
    }

    fun cacheKey(): String {
        return style.toString() + ":" + corner + ":" + iconScale + ":" + outerInset +
                ":" + official + ":" + local + ":" + rim + ":" + squircle +
                ":" + glassTint + ":" + fillOpacity + ":" + chromatic + ":" + brandMode + ":" + customColor +
                ":" + plateLightness + ":" + plateGradient + ":" + innerGlow + ":" + shadow +
                ":" + lightAngle + ":" + rimWidth + ":" + ambientGlow +
                ":" + caustics + ":" + specularSweep +
                ":" + plateTexture + ":" + plateTextureStrength + ":" + secondaryColor + ":" + dualColorPlate +
                ":" + plateVariant + ":" + plateDepth +
                (if (plateImageKey.isEmpty()) "" else ":" + plateImageKey) +
                (if (plateOverlay == OVERLAY_NONE) "" else ":o" + plateOverlay + ":" + plateOverlayStrength) +
                (if (clipShape) ":cs1" else "") +
                (if (tintOverride != 0) ":" + tintOverride else "")
    }

    fun matchesPreset(other: IconBackdrop?): Boolean {
        if (other == null) return false
        return style == other.style && corner == other.corner && iconScale == other.iconScale &&
                outerInset == other.outerInset && rim == other.rim &&
                squircle == other.squircle && glassTint == other.glassTint &&
                fillOpacity == other.fillOpacity && chromatic == other.chromatic &&
                brandMode == other.brandMode && customColor == other.customColor &&
                plateLightness == other.plateLightness && plateGradient == other.plateGradient &&
                innerGlow == other.innerGlow && shadow == other.shadow &&
                lightAngle == other.lightAngle && rimWidth == other.rimWidth &&
                ambientGlow == other.ambientGlow && caustics == other.caustics &&
                specularSweep == other.specularSweep &&
                plateTexture == other.plateTexture &&
                plateTextureStrength == other.plateTextureStrength &&
                plateVariant == other.plateVariant &&
                plateDepth == other.plateDepth &&
                plateOverlay == other.plateOverlay &&
                (plateOverlay == OVERLAY_NONE || plateOverlayStrength == other.plateOverlayStrength) &&
                dualColorPlate == other.dualColorPlate &&
                plateImageKey.equals(other.plateImageKey) &&
                clipShape == other.clipShape &&
                (!dualColorPlate || secondaryColor == other.secondaryColor)
    }

    fun hasPlate(): Boolean { return style != STYLE_NONE }
    fun hasOverlay(): Boolean { return plateOverlay != OVERLAY_NONE && plateOverlayStrength > 0 }
    fun hasCornerClip(): Boolean { return !hasPlate() && clipShape }
    @get:JvmName("getIsEnabled")
    val isEnabled: Boolean
        get() = isEnabled()

    fun isEnabled(): Boolean { return hasPlate() || hasOverlay() || hasCornerClip() }

    fun iconScaleFactor(): Float { return iconScale / 100f }

    fun applies(key: String?): Boolean {
        val active = if (Product.BACKDROP) isEnabled() else (hasOverlay() || hasCornerClip())
        return active && key != null && (key.startsWith("t/") || key.startsWith("r/") ||
                (Product.SMARTISAN && official && key.startsWith("s/")) ||
                (local && key.startsWith("u/")))
    }

    fun styleName(): String {
        when (style) {
            STYLE_DARK -> return if (ambientGlow > 0 && squircle && corner < 48) "黑曜" else "曜石暗"
            STYLE_BRAND -> {
                return when (brandMode) {
                    BRAND_MODE_WHITE -> if (plateLightness <= 88) "柔灰" else "纯白"
                    BRAND_MODE_TINT -> "柔彩"
                    BRAND_MODE_ALL -> "全彩"
                    BRAND_MODE_CUSTOM -> "自选色"
                    else -> "浅混搭"
                }
            }
            STYLE_LIQUID_GLASS -> {
                if (glassTint == GLASS_TINT_AURORA) return "极光玻璃"
                if (glassTint == GLASS_TINT_FROST) return "乳霜玻璃"
                if (glassTint == GLASS_TINT_ROSE_GOLD) return "暖珀玻璃"
                if (glassTint == GLASS_TINT_BRAND) return "微染玻璃"
                return "液态玻璃"
            }
            STYLE_OUTLINE -> return if (ambientGlow > 0) "霓虹细框" else "细框"
            STYLE_KEYCAP -> {
                return when (plateVariant) {
                    1 -> "奶键"
                    2 -> "透键"
                    3 -> "撞色键"
                    else -> "黑键"
                }
            }
            STYLE_BEZEL -> {
                return when (plateVariant) {
                    1 -> "冷钛表圈"
                    2 -> "玫瑰金圈"
                    3 -> "精钢表圈"
                    else -> "黑金表圈"
                }
            }
            STYLE_POP -> return if (plateVariant == 1) "复古报刊" else if (plateVariant == 2) "自选波普" else "波普漫卡"
            STYLE_FRAME -> return if (plateVariant == 1) "宽边画框" else if (plateVariant == 2) "暗夜画框" else "胶片画框"
            STYLE_ACRYLIC -> return if (plateVariant == 1) "霓虹灯框" else if (plateVariant == 2) "自选灯牌" else "导光灯牌"
            STYLE_CARTRIDGE -> return if (plateVariant == 1) "暗炭卡带" else if (plateVariant == 2) "彩壳卡带" else "复古卡带"
            STYLE_SCULPT -> return if (plateVariant == 1) "暗曜软雕" else if (plateVariant == 2) "彩瓷软雕" else "陶瓷软雕"
            STYLE_COIN -> return if (plateVariant == 1) "鎏金银徽" else if (plateVariant == 2) "暗黑徽章" else "滚边银徽"
            STYLE_CRT -> return if (plateVariant == 1) "绿磷荧屏" else if (plateVariant == 2) "琥珀荧屏" else "荧光机匣"
            STYLE_STAMP -> return if (plateVariant == 1) "素白邮票" else if (plateVariant == 2) "暗夜邮票" else "齿孔邮票"
            STYLE_PRISM -> return if (plateVariant == 1) "玫瑰冰砖" else if (plateVariant == 2) "翡翠冰砖" else "棱镜冰砖"
            STYLE_IMAGE_PLATE -> return if (!plateImageKey.isEmpty())
                        BackdropImageStore.customLabel(plateImageKey)
                        else BackdropImageStore.builtinLabel(plateVariant)
            else -> return "无底板"
        }
    }

    fun shortTag(): String {
        if (hasPlate()) return if (hasOverlay()) styleName() + "底板·" + overlayName() else styleName() + "底板"
        if (hasCornerClip() && hasOverlay()) return cornerLabel() + "·" + overlayName()
        if (hasCornerClip()) return cornerLabel()
        return if (hasOverlay()) "无底·" + overlayName() else "无底板"
    }

    fun cornerLabel(): String {
        if (corner >= 48) return "正圆"
        if (corner == 0) return "直角"
        return (if (squircle) "超椭圆 " else "圆角 ") + corner + "%"
    }

    fun summary(): String {
        if (!hasPlate()) {
            return when {
                hasCornerClip() && hasOverlay() -> cornerLabel() + " · " + overlayName()
                hasCornerClip() -> cornerLabel()
                hasOverlay() -> overlayName()
                else -> "关闭"
            }
        }
        val base = styleName() + "底板 · " + cornerLabel() + " · 图标 " + iconScale + "%"
        return if (hasOverlay()) base + " · " + overlayName() else base
    }

    fun save(p: SharedPreferences) {
        if (!Product.BACKDROP) {
            p.edit()
                .putInt("backdrop_plate_overlay", plateOverlay)
                .putInt("backdrop_plate_overlay_strength", plateOverlayStrength)
                .putBoolean("backdrop_clip_shape", clipShape)
                .putInt("backdrop_corner", corner)
                .putBoolean("backdrop_squircle", squircle)
                .putBoolean("backdrop_official", official)
                .putBoolean("backdrop_local", local)
                .apply()
            return
        }
        p.edit()
            .putInt("backdrop_style", style)
            .putInt("backdrop_corner", corner)
            .putInt("backdrop_icon_scale", iconScale)
            .putInt("backdrop_inset", outerInset)
            .putBoolean("backdrop_official", official)
            .putBoolean("backdrop_local", local)
            .putInt("backdrop_rim", rim)
            .putBoolean("backdrop_squircle", squircle)
            .putBoolean("backdrop_clip_shape", clipShape)
            .putInt("backdrop_glass_tint", glassTint)
            .putInt("backdrop_fill_opacity", fillOpacity)
            .putInt("backdrop_chromatic", chromatic)
            .putInt("backdrop_brand_mode", brandMode)
            .putInt("backdrop_custom_color", customColor)
            .putInt("backdrop_plate_lightness", plateLightness)
            .putInt("backdrop_plate_gradient", plateGradient)
            .putInt("backdrop_inner_glow", innerGlow)
            .putInt("backdrop_shadow", shadow)
            .putInt("backdrop_light_angle", lightAngle)
            .putInt("backdrop_rim_width", rimWidth)
            .putInt("backdrop_ambient_glow", ambientGlow)
            .putInt("backdrop_caustics", caustics)
            .putInt("backdrop_specular_sweep", specularSweep)
            .putInt("backdrop_plate_texture", plateTexture)
            .putInt("backdrop_plate_texture_strength", plateTextureStrength)
            .putInt("backdrop_secondary_color", secondaryColor)
            .putBoolean("backdrop_dual_color", dualColorPlate)
            .putInt("backdrop_plate_variant", plateVariant)
            .putInt("backdrop_plate_depth", plateDepth)
            .putString("backdrop_plate_image_key", if (style == STYLE_IMAGE_PLATE) plateImageKey else "")
            .putInt("backdrop_plate_overlay", plateOverlay)
            .putInt("backdrop_plate_overlay_strength", plateOverlayStrength)
            .apply()
    }

    companion object {
        const val STYLE_NONE = 0
        private const val LEGACY_STYLE_WHITE = 1
        private const val LEGACY_STYLE_SOFT = 2
        const val STYLE_DARK = 3
        private const val LEGACY_STYLE_TINT = 4
        const val STYLE_BRAND = 5
        const val STYLE_LIQUID_GLASS = 6
        private const val LEGACY_STYLE_CLEAR_GLASS = 7
        const val STYLE_OUTLINE = 8
        const val STYLE_KEYCAP = 9
        const val STYLE_BEZEL = 10
        const val STYLE_POP = 11
        const val STYLE_FRAME = 12
        const val STYLE_ACRYLIC = 13
        const val STYLE_CARTRIDGE = 14
        const val STYLE_SCULPT = 15
        const val STYLE_COIN = 16
        const val STYLE_CRT = 17
        const val STYLE_STAMP = 18
        const val STYLE_PRISM = 19
        const val STYLE_IMAGE_PLATE = 20

        const val GLASS_TINT_CLEAR = 0
        const val GLASS_TINT_ICE = 1
        const val GLASS_TINT_SMOKE = 2
        const val GLASS_TINT_BRAND = 3
        const val GLASS_TINT_CUSTOM = 4
        const val GLASS_TINT_AURORA = 5
        const val GLASS_TINT_FROST = 6
        const val GLASS_TINT_ROSE_GOLD = 7
        const val MIN_FILL = 0
        const val MAX_FILL = 100

        const val DEFAULT_LIGHT_ANGLE = 315
        const val MIN_RIM_WIDTH = 20
        const val MAX_RIM_WIDTH = 200
        const val DEFAULT_RIM_WIDTH = 100

        const val BRAND_MODE_MIX = 0
        const val BRAND_MODE_ALL = 1
        const val BRAND_MODE_CUSTOM = 2
        const val BRAND_MODE_WHITE = 3
        const val BRAND_MODE_TINT = 4
        const val DEFAULT_CUSTOM_COLOR = 0xFF3B6DF6.toInt()
        const val DEFAULT_SECONDARY_COLOR = 0xFF8B5CF6.toInt()

        const val TEXTURE_NONE = 0
        const val TEXTURE_FROST_GRAIN = 1
        const val TEXTURE_BRUSHED_METAL = 2
        const val TEXTURE_MICRO_GRID = 3
        const val TEXTURE_PBT_GRAIN = 4
        const val TEXTURE_PAPER_FIBER = 5
        const val TEXTURE_HALFTONE = 6
        const val TEXTURE_SCANLINES = 7
        const val TEXTURE_SUNBURST = 8

        const val MAX_PLATE_VARIANT = 63
        const val DEFAULT_PLATE_VARIANT = 0
        const val DEFAULT_PLATE_DEPTH = 50

        const val OVERLAY_NONE = 0
        const val OVERLAY_RAINDROPS = 1
        const val OVERLAY_GOLD_FLAKES = 2
        const val OVERLAY_FROST_RIM = 3
        const val OVERLAY_VINTAGE_FILM = 4
        const val OVERLAY_RESIN_DOME = 5
        const val OVERLAY_GOLD_FRAME = 6
        const val OVERLAY_POSTMARK = 7
        const val OVERLAY_HOLO_FOIL = 8
        const val OVERLAY_CRT_SCANLINES = 9
        const val OVERLAY_PAPER_GRAIN = 10
        const val OVERLAY_GLOSS_ARC = 11
        const val OVERLAY_GLASS_RIM = 12
        const val OVERLAY_VIGNETTE_GLOW = 13
        const val OVERLAY_WATER_DROPLET = 14
        const val OVERLAY_PRISM_CRYSTAL = 15
        const val OVERLAY_SUN_WINDOW = 16
        const val OVERLAY_LIQUID_CHROME = 17
        const val OVERLAY_OPAL_PEARL = 18
        const val OVERLAY_AMBER_CAUSTIC = 19
        const val OVERLAY_LIQUID_GLASS = 20
        const val OVERLAY_CRYSTAL_BUBBLE = 21
        const val MAX_PLATE_OVERLAY = OVERLAY_CRYSTAL_BUBBLE
        const val DEFAULT_OVERLAY_STRENGTH = 72

        const val MIN_CORNER = 0
        const val MAX_CORNER = 50
        const val DEFAULT_CORNER = 26
        const val MIN_ICON_SCALE = 42
        const val MAX_ICON_SCALE = 86
        const val DEFAULT_ICON_SCALE = 68
        const val MIN_INSET = 0
        const val MAX_INSET = 14
        const val DEFAULT_INSET = 2

        @JvmField val NONE: IconBackdrop = IconBackdrop(STYLE_NONE, DEFAULT_CORNER, DEFAULT_ICON_SCALE, DEFAULT_INSET, false, false)
        @JvmField val OBSIDIAN_ROUND: IconBackdrop = IconBackdrop(STYLE_DARK, 50, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, defaultRim(STYLE_DARK), false)
        @JvmField val OBSIDIAN_SQUIRCLE: IconBackdrop = IconBackdrop(STYLE_DARK, 23, 65, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 28, 0, 24, 0, 125, 88, 0, 0)
        @JvmField val OBSIDIAN_MONO: IconBackdrop = IconBackdrop(STYLE_DARK, 23, 64, DEFAULT_INSET,
                false, false, 88, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 26, 0, 24, 0, 120, 24, 0, 0)
        @JvmField val LIGHT_ADAPTIVE: IconBackdrop = IconBackdrop(STYLE_BRAND, 25, 64, DEFAULT_INSET,
                false, false, 36, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 20, 34, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
        @JvmField val CERAMIC_SQUIRCLE: IconBackdrop = IconBackdrop(STYLE_BRAND, 24, 66, DEFAULT_INSET,
                false, false, 30, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_WHITE, DEFAULT_CUSTOM_COLOR,
                98, 32, 14, 38, 0, DEFAULT_RIM_WIDTH, 0, 0, 0)
        @JvmField val PASTEL_SQUIRCLE: IconBackdrop = IconBackdrop(STYLE_BRAND, 25, 66, DEFAULT_INSET,
                false, false, 34, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_TINT, DEFAULT_CUSTOM_COLOR,
                95, 56, 20, 34, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
        @JvmField val HYPER_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 92, true)
        @JvmField val CLEAR_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 84, true, GLASS_TINT_CLEAR, 8, 32, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 52, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
        @JvmField val IOS_LIQUID_DEFAULT_PLATE: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 0, true, GLASS_TINT_CLEAR, 16, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 0, 30, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_LIQUID_GLASS, 92)
        @JvmField val IOS_LIQUID_BRAND_PLATE: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 0, true, GLASS_TINT_BRAND, 62, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 54, 0, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_LIQUID_GLASS, 90)
        @JvmField val IOS_LIQUID_CLEAR_PLATE: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 0, true, GLASS_TINT_FROST, 16, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 0, 24, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_LIQUID_GLASS, 92)
        @JvmField val IOS_LIQUID_DARK_PLATE: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 0, true, GLASS_TINT_SMOKE, 74, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 0, 54, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_LIQUID_GLASS, 92)
        @JvmField val IOS_LIQUID_TINTED_PLATE: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 0, true, GLASS_TINT_CUSTOM, 72, 0, BRAND_MODE_MIX, 0xFF0E223D.toInt(),
                50, 52, 0, 52, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, 0xFF081224.toInt(), true)
                .withOverlay(OVERLAY_LIQUID_GLASS, 92)
        @JvmField val IOS_NEON_DARK_PLATE: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 0, true, GLASS_TINT_SMOKE, 78, 18, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                42, 56, 42, 56, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 26, 0, 0)
                .withOverlay(OVERLAY_LIQUID_GLASS, 94)
        @JvmField val DEW_DROP_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, 60, DEFAULT_INSET,
                false, false, 14, true, GLASS_TINT_CLEAR, 14, 22, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 48, 22, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_WATER_DROPLET, 95)
        @JvmField val CRYSTAL_BUBBLE_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 29, 64, 5,
                false, false, 0, true, GLASS_TINT_FROST, 18, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 38, 0, 0, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_CRYSTAL_BUBBLE, 96)
        @JvmField val CRYSTAL_BUBBLE_CLEAR: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 29, 64, 5,
                false, false, 0, true, GLASS_TINT_SMOKE, 28, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 44, 0, 0, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_CRYSTAL_BUBBLE, 96)
        @JvmField val PRISM_CRYSTAL_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, 58, DEFAULT_INSET,
                false, false, 12, true, GLASS_TINT_ICE, 16, 24, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 20, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_PRISM_CRYSTAL, 94)
        @JvmField val SUN_WINDOW_PLATE: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, 62, DEFAULT_INSET,
                false, false, 18, true, GLASS_TINT_CUSTOM, 58, 0, BRAND_MODE_MIX, 0xFFF5E6D0.toInt(),
                50, 38, 18, 36, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_SUN_WINDOW, 90)
        @JvmField val OPAL_PEARL_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, 56, DEFAULT_INSET,
                false, false, 12, true, GLASS_TINT_FROST, 58, 12, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 36, 18, 36, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_OPAL_PEARL, 94)
        @JvmField val AMBER_CAUSTIC_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, 58, DEFAULT_INSET,
                false, false, 12, true, GLASS_TINT_CUSTOM, 28, 16, BRAND_MODE_MIX, 0xFFD68A2E.toInt(),
                50, 48, 22, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
                .withOverlay(OVERLAY_AMBER_CAUSTIC, 95)
        @JvmField val LIQUID_CHROME_PLATE: IconBackdrop = IconBackdrop(STYLE_DARK, 25, 56, DEFAULT_INSET,
                false, false, 12, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                12, 30, 12, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 16, 0, 0)
                .withOverlay(OVERLAY_LIQUID_CHROME, 95)
        @JvmField val SMOKE_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 82, true, GLASS_TINT_SMOKE, 48, 24, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 48, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
        @JvmField val CRYSTAL_CAUSTICS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 90, true, GLASS_TINT_ICE, 16, 46, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 54, 62, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 72, 64)
        @JvmField val AURORA_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 82, true, GLASS_TINT_AURORA, 42, 24, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 56, 42, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 22, 38)
        @JvmField val FROST_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 82, true, GLASS_TINT_FROST, 62, 18, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 42, 48, 38, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 42)
        @JvmField val TINTED_BRAND_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 82, true, GLASS_TINT_BRAND, 48, 20, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 54, 44, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 28, 36)
        @JvmField val AMBER_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 82, true, GLASS_TINT_ROSE_GOLD, 44, 18, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 52, 44, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 22, 38)
        @JvmField val OBSIDIAN_GOLD: IconBackdrop = IconBackdrop(STYLE_DARK, 25, 64, DEFAULT_INSET,
                false, false, 88, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                14, 32, 18, 34, 0, 118, 42, 0, 0)
        @JvmField val VIVID_BRAND: IconBackdrop = IconBackdrop(STYLE_BRAND, 25, 64, DEFAULT_INSET,
                false, false, 46, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_ALL, DEFAULT_CUSTOM_COLOR,
                56, 64, 28, 36, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
        @JvmField val SAGE_PLATE: IconBackdrop = IconBackdrop(STYLE_BRAND, 25, 64, DEFAULT_INSET,
                false, false, 44, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_CUSTOM, 0xFF84A695.toInt(),
                56, 42, 24, 34, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, 0xFF5C7F6E.toInt(), true)
        @JvmField val MINIMAL_FRAME: IconBackdrop = IconBackdrop(STYLE_OUTLINE, 25, 66, DEFAULT_INSET,
                false, false, 88, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 0, 0, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0)
        @JvmField val NEON_FRAME: IconBackdrop = IconBackdrop(STYLE_OUTLINE, 25, 66, DEFAULT_INSET,
                false, false, 96, true, GLASS_TINT_BRAND, 26, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 0, 0, DEFAULT_LIGHT_ANGLE, 115, 76, 0, 0)
        @JvmField val MONET_PLATE: IconBackdrop = IconBackdrop(STYLE_BRAND, 25, 64, DEFAULT_INSET,
                false, false, 44, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_CUSTOM, 0xFF7B9EC2.toInt(),
                58, 44, 24, 34, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, 0xFF4F6F94.toInt(), true)
        @JvmField val AG_FROST_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_ICE, 24, 38, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 48, 60, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 32, 48,
                TEXTURE_FROST_GRAIN, 68, DEFAULT_SECONDARY_COLOR, false)
        @JvmField val DUAL_PEACH_CYAN_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 82, true, GLASS_TINT_CUSTOM, 46, 22, BRAND_MODE_MIX, 0xFF7CC8F8.toInt(),
                50, 56, 42, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 20, 38,
                TEXTURE_NONE, 0, 0xFFF3A6C8.toInt(), true)
        @JvmField val BRUSHED_TITANIUM: IconBackdrop = IconBackdrop(STYLE_DARK, 25, 64, DEFAULT_INSET,
                false, false, 90, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                22, 38, 22, 36, DEFAULT_LIGHT_ANGLE, 118, 28, 0, 0,
                TEXTURE_BRUSHED_METAL, 74, DEFAULT_SECONDARY_COLOR, false)
        @JvmField val CARBON_DARK: IconBackdrop = IconBackdrop(STYLE_DARK, 25, 65, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 28, 12, 30, DEFAULT_LIGHT_ANGLE, 122, 82, 0, 0,
                TEXTURE_MICRO_GRID, 72, DEFAULT_SECONDARY_COLOR, false)
        @JvmField val WIRE_CYBER_FRAME: IconBackdrop = IconBackdrop(STYLE_OUTLINE, 25, 68, DEFAULT_INSET,
                false, false, 96, true, GLASS_TINT_BRAND, 34, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 0, 0, DEFAULT_LIGHT_ANGLE, 116, 78, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false)
        @JvmField val WIRE_GLASS_SHELL: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, 68, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_ICE, 16, 44, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 50, 62, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 42, 54,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false)
        @JvmField val MORANDI_CERAMIC: IconBackdrop = IconBackdrop(STYLE_BRAND, 24, 66, DEFAULT_INSET,
                false, false, 30, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_WHITE, DEFAULT_CUSTOM_COLOR,
                96, 30, 14, 38, 0, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_FROST_GRAIN, 42, DEFAULT_SECONDARY_COLOR, false)
        @JvmField val FILM_FROST_GLASS: IconBackdrop = IconBackdrop(STYLE_LIQUID_GLASS, 25, DEFAULT_ICON_SCALE, DEFAULT_INSET,
                false, false, 82, true, GLASS_TINT_FROST, 58, 18, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                50, 42, 48, 38, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 40,
                TEXTURE_FROST_GRAIN, 36, DEFAULT_SECONDARY_COLOR, false)

        // Glass Studio 2.0: 12 stylized procedural architectures + key parametric variants
        @JvmField val KEYCAP_DARK: IconBackdrop = IconBackdrop(STYLE_KEYCAP, 24, 70, DEFAULT_INSET,
                false, false, 88, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                24, 52, 22, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 46, 0, 0,
                TEXTURE_PBT_GRAIN, 48, DEFAULT_SECONDARY_COLOR, false, 0, 0, 55)
        @JvmField val KEYCAP_CREAM: IconBackdrop = IconBackdrop(STYLE_KEYCAP, 24, 70, DEFAULT_INSET,
                false, false, 86, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 42, 18, 36, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_PBT_GRAIN, 34, DEFAULT_SECONDARY_COLOR, false, 0, 1, 55)
        @JvmField val KEYCAP_ICE: IconBackdrop = IconBackdrop(STYLE_KEYCAP, 24, 70, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_ICE, 42, 34, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                72, 54, 48, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 18, 42, 36,
                TEXTURE_FROST_GRAIN, 36, DEFAULT_SECONDARY_COLOR, false, 0, 2, 55)
        @JvmField val KEYCAP_TWOTONE: IconBackdrop = IconBackdrop(STYLE_KEYCAP, 24, 70, DEFAULT_INSET,
                false, false, 88, true, GLASS_TINT_BRAND, 65, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                28, 52, 20, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 20, 0, 0,
                TEXTURE_PBT_GRAIN, 44, DEFAULT_SECONDARY_COLOR, false, 0, 3, 55)
        @JvmField val BEZEL_GOLD: IconBackdrop = IconBackdrop(STYLE_BEZEL, 25, 71, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, 0xFFD4A853.toInt(),
                18, 58, 28, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 18, 0, 24,
                TEXTURE_SUNBURST, 34, 0xFF6D4D1C.toInt(), false, 0, 0, 52)
        @JvmField val BEZEL_TITANIUM: IconBackdrop = IconBackdrop(STYLE_BEZEL, 25, 71, DEFAULT_INSET,
                false, false, 90, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, 0xFF9AA6B8.toInt(),
                22, 54, 24, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 10, 0, 24,
                TEXTURE_BRUSHED_METAL, 48, 0xFF5A6373.toInt(), false, 0, 1, 52)
        @JvmField val BEZEL_ROSE_GOLD: IconBackdrop = IconBackdrop(STYLE_BEZEL, 25, 71, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, 0xFFDF9F8E.toInt(),
                18, 56, 26, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 14, 0, 24,
                TEXTURE_SUNBURST, 30, 0xFF8E5246.toInt(), false, 0, 2, 52)
        @JvmField val BEZEL_STEEL: IconBackdrop = IconBackdrop(STYLE_BEZEL, 25, 71, DEFAULT_INSET,
                false, false, 90, true, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, 0xFFBAC4D2.toInt(),
                18, 54, 24, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 8, 0, 28,
                TEXTURE_SUNBURST, 26, 0xFF6E7786.toInt(), false, 0, 3, 52)
        @JvmField val POP_COMIC: IconBackdrop = IconBackdrop(STYLE_POP, 24, 71, DEFAULT_INSET,
                false, false, 94, true, GLASS_TINT_BRAND, 80, 0, BRAND_MODE_MIX, 0xFFFFE047.toInt(),
                78, 44, 0, 62, DEFAULT_LIGHT_ANGLE, 118, 0, 0, 48,
                TEXTURE_HALFTONE, 62, DEFAULT_SECONDARY_COLOR, false, 0, 0, 54)
        @JvmField val POP_NEWSPAPER: IconBackdrop = IconBackdrop(STYLE_POP, 24, 71, DEFAULT_INSET,
                false, false, 94, true, GLASS_TINT_CLEAR, 80, 0, BRAND_MODE_MIX, 0xFFF2E9D6.toInt(),
                84, 38, 0, 58, DEFAULT_LIGHT_ANGLE, 118, 0, 0, 20,
                TEXTURE_HALFTONE, 56, DEFAULT_SECONDARY_COLOR, false, 0, 1, 52)
        @JvmField val POLAROID_FRAME: IconBackdrop = IconBackdrop(STYLE_FRAME, 20, 71, DEFAULT_INSET,
                false, false, 78, true, GLASS_TINT_BRAND, 28, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 34, 14, 32, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_PAPER_FIBER, 42, DEFAULT_SECONDARY_COLOR, false, 0, 0, 50)
        @JvmField val ACRYLIC_NEON: IconBackdrop = IconBackdrop(STYLE_ACRYLIC, 24, 69, DEFAULT_INSET,
                false, false, 92, true, GLASS_TINT_BRAND, 55, 42, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 56, 36, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 74, 52, 52,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 0, 56)
        @JvmField val ACRYLIC_FULL_RIM: IconBackdrop = IconBackdrop(STYLE_ACRYLIC, 24, 69, DEFAULT_INSET,
                false, false, 94, true, GLASS_TINT_BRAND, 62, 48, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 58, 42, 54, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 86, 60, 40,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 1, 56)
        @JvmField val RETRO_CARTRIDGE: IconBackdrop = IconBackdrop(STYLE_CARTRIDGE, 20, 72, DEFAULT_INSET,
                false, false, 84, true, GLASS_TINT_BRAND, 24, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                82, 42, 18, 40, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 20, 0, 0,
                TEXTURE_PBT_GRAIN, 36, DEFAULT_SECONDARY_COLOR, false, 0, 0, 52)
        @JvmField val SOFT_SCULPT: IconBackdrop = IconBackdrop(STYLE_SCULPT, 26, 73, DEFAULT_INSET,
                false, false, 72, true, GLASS_TINT_BRAND, 18, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                90, 48, 22, 34, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_FROST_GRAIN, 28, DEFAULT_SECONDARY_COLOR, false, 0, 0, 55)
        @JvmField val COIN_MEDALLION: IconBackdrop = IconBackdrop(STYLE_COIN, 50, 72, DEFAULT_INSET,
                false, false, 92, false, GLASS_TINT_BRAND, 72, 0, BRAND_MODE_MIX, 0xFFD5DCE6.toInt(),
                34, 58, 28, 52, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 10, 0, 32,
                TEXTURE_SUNBURST, 38, 0xFF6B778C.toInt(), false, 0, 0, 54)
        @JvmField val CRT_DISPLAY: IconBackdrop = IconBackdrop(STYLE_CRT, 24, 71, DEFAULT_INSET,
                false, false, 88, true, GLASS_TINT_BRAND, 34, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                24, 52, 26, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 68, 0, 44,
                TEXTURE_SCANLINES, 64, DEFAULT_SECONDARY_COLOR, false, 0, 0, 54)
        @JvmField val POSTAGE_STAMP: IconBackdrop = IconBackdrop(STYLE_STAMP, 8, 72, DEFAULT_INSET,
                false, false, 80, false, GLASS_TINT_BRAND, 36, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                94, 32, 12, 36, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_PAPER_FIBER, 48, DEFAULT_SECONDARY_COLOR, false, 0, 0, 52)
        @JvmField val ICE_PRISM: IconBackdrop = IconBackdrop(STYLE_PRISM, 24, 71, DEFAULT_INSET,
                false, false, 94, true, GLASS_TINT_ICE, 56, 66, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                30, 62, 46, 50, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 48, 68, 56,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 0, 58)

        // 12 specially-tuned AI material plate presets (STYLE_IMAGE_PLATE = 20)
        @JvmField val PLATE_WOOL_FELT: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 66, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 0, 50, "")
        @JvmField val PLATE_WOOL_TINTED: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 66, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_BRAND, 82, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                82, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 0, 50, "")
        @JvmField val PLATE_JADE_WHITE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 66, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 40, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 52,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 1, 50, "")
        @JvmField val PLATE_JADE_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 24,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 1, 50, "")
        @JvmField val PLATE_RESIN_FLOWER: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                94, 0, 0, 38, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 76,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 2, 50, "")
        @JvmField val PLATE_STONEWARE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 66, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 22,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 3, 50, "")
        @JvmField val PLATE_LEATHER_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 60, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 16,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 4, 50, "")
        @JvmField val PLATE_LEATHER_EMBOSS: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 60, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 10,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 4, 50, "")
        @JvmField val PLATE_CARBON_TITANIUM: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 66, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 64, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 24, 0, 26,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 5, 50, "")
        @JvmField val PLATE_CARBON_NEON: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 66, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 64, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 68, 0, 18,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 5, 50, "")
        @JvmField val PLATE_VINYL_RECORD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 50, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 30, 0, 32,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 6, 58, "")
        @JvmField val PLATE_WALNUT_BRASS: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                24, 0, 0, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 18,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 7, 50, "")

        // 6 festive red material presets (STYLE_IMAGE_PLATE = 20, variants 8..11)
        @JvmField val PLATE_CINNABAR_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                14, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 32,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 8, 50, "")
        @JvmField val PLATE_CINNABAR_IVORY: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                14, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 28,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 8, 50, "")
        @JvmField val PLATE_BROCADE_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 54, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 12,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 9, 50, "")
        @JvmField val PLATE_AGATE_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                24, 0, 0, 56, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 42,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 10, 50, "")
        @JvmField val PLATE_XUAN_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                22, 0, 0, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 8,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 11, 50, "")
        @JvmField val PLATE_XUAN_PAPERCUT: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                22, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 11, 50, "")

        // 12 jewel, porcelain & tactile expansion presets (STYLE_IMAGE_PLATE = 20, variants 12..19)
        @JvmField val PLATE_MOTHER_OF_PEARL_SILVER: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                8, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 30,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 12, 50, "")
        @JvmField val PLATE_MOTHER_OF_PEARL_NEON: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                8, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 72, 0, 26,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 12, 50, "")
        @JvmField val PLATE_PORCELAIN_BLUE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 34,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 13, 50, "")
        @JvmField val PLATE_PORCELAIN_COLOR: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 28,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 13, 50, "")
        @JvmField val PLATE_EMERALD_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                26, 0, 0, 56, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 44,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 14, 50, "")
        @JvmField val PLATE_LAPIS_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 22,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 15, 50, "")
        @JvmField val PLATE_DENIM_WHITE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                20, 0, 0, 54, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 16, 50, "")
        @JvmField val PLATE_DENIM_COLOR: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                20, 0, 0, 52, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 16, 50, "")
        @JvmField val PLATE_FROSTED_ICE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                82, 0, 0, 50, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 42,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 17, 50, "")
        @JvmField val PLATE_HAMMERED_COPPER: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                28, 0, 0, 64, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 24,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 18, 50, "")
        @JvmField val PLATE_ROSE_QUARTZ_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 60, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                74, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 16,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 19, 50, "")
        @JvmField val PLATE_ROSE_QUARTZ_COLOR: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                74, 0, 0, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 14,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 19, 50, "")

        // 6 shaped plate presets (variants 20..23) + 4 three-layer sandwich showcase presets
        @JvmField val PLATE_WAX_SEAL_GOLD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 50, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 18,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 20, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_WAX_SEAL_IVORY: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 50, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 12,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 20, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_OCTAGON_JADE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 18, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                84, 0, 0, 52, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 22,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 21, 50, "", OVERLAY_RESIN_DOME, 38)
        @JvmField val PLATE_CLOUD_SILICONE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 32, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 22, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CLOUD_TINTED: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 32, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_BRAND, 82, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                80, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 22, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_VINTAGE_TICKET: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 14, 45, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 23, 50, "", OVERLAY_POSTMARK, 78)
        @JvmField val PLATE_CARBON_RAINDROPS: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 64, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 48, 0, 12,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 5, 50, "", OVERLAY_RAINDROPS, 92)
        @JvmField val PLATE_MOP_GOLD_FLAKES: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                8, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 20,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 12, 50, "", OVERLAY_GOLD_FLAKES, 92)
        @JvmField val PLATE_LAPIS_FROST: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 60, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 14,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 15, 50, "", OVERLAY_FROST_RIM, 92)
        @JvmField val PLATE_CARBON_HOLO: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 64, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 16, 0, 18,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 5, 50, "", OVERLAY_HOLO_FOIL, 48)

        // Wave 3: 12 geek hardware & cozy/shaped presets (variants 24..31)
        @JvmField val PLATE_PCB_CYBER: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 0, 0, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 58, 0, 22,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 24, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_PCB_TITANIUM: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 0, 0, 64, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 18, 0, 26,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 24, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CAMERA_LENS: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 50, 50, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                10, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 28, 0, 52,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 25, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CAMERA_SILVER: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 50, 50, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                10, 0, 0, 62, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 50,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 25, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_ANODIZED_ALU: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                86, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 20,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 26, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_BRICK_TINTED: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 46, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_BRAND, 86, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                82, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 16,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 27, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_BISCUIT_COCOA: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 22, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 28, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_BISCUIT_ICING: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 22, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                72, 0, 0, 68, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 28, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_TERRAZZO: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 54, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 29, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_BAMBOO_WEAVE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 54, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                90, 0, 0, 36, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 30, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CAT_EAR_PINK: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 28, 54, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 28,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 31, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CAT_EAR_TINTED: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 28, 54, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_BRAND, 86, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                82, 0, 0, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 28,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 31, 50, "", OVERLAY_NONE, 0)

        // Wave 4: 12 pack-themed backplates (variants 32..43: line / sticker / mac84)
        @JvmField val PLATE_BLUEPRINT_GRID: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                16, 0, 0, 54, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 28, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 32, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_NEON_BRICK: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                14, 0, 0, 60, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 56, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 33, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CHALK_SLATE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                20, 0, 0, 50, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 14, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 34, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_OSCILLOSCOPE_CRT: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 54, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                10, 0, 0, 58, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 48, 0, 28,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 35, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_GRID_NOTEBOOK: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 38, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 36, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CORK_BOARD: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                76, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 37, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_KRAFT_JOURNAL: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                78, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 38, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_SUITCASE_RIBBED: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                82, 0, 0, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 18,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 39, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_FLOPPY_DISK: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 10, 46, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                86, 0, 0, 48, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 40, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_MAC_BEZEL: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 54, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 14,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 41, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_TRACTOR_PAPER: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 12, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 38, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 42, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CLASSIC_WINDOW: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 8, 52, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 43, 50, "", OVERLAY_NONE, 0)

        // Wave 5: 9 retro PC / LED / craft / Y2K backplates (variants 44..52)
        @JvmField val PLATE_WIN95_BUTTON: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 4, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                80, 0, 0, 30, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 44, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_WIN95_WINDOW: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 4, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                90, 0, 0, 32, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 45, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_CD_JEWEL_CASE: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 6, 58, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                18, 0, 0, 54, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 18,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 46, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_LED_DOT_PANEL: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 62, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                10, 0, 0, 54, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 28, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 47, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_EMBROIDERY_HOOP: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 50, 56, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 42, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 48, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_WATERCOLOR_PAPER: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 12, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                92, 0, 0, 24, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 49, 50, "", OVERLAY_PAPER_GRAIN, 65)
        @JvmField val PLATE_WASHI_FRAME: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                88, 0, 0, 44, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 50, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_Y2K_ICE_BOX: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 24, 66, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                32, 0, 0, 46, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 22,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 51, 50, "", OVERLAY_NONE, 0)
        @JvmField val PLATE_WIN95_TEAL: IconBackdrop = IconBackdrop(STYLE_IMAGE_PLATE, 8, 64, DEFAULT_INSET,
                false, false, 0, false, GLASS_TINT_CLEAR, 0, 0, BRAND_MODE_MIX, DEFAULT_CUSTOM_COLOR,
                34, 0, 0, 40, DEFAULT_LIGHT_ANGLE, DEFAULT_RIM_WIDTH, 0, 0, 0,
                TEXTURE_NONE, 0, DEFAULT_SECONDARY_COLOR, false, 0, 52, 50, "", OVERLAY_NONE, 0)

        private fun normalizeStyle(rawStyle: Int): Int {
            return when (rawStyle) {
                STYLE_DARK, STYLE_BRAND, STYLE_LIQUID_GLASS, STYLE_OUTLINE, STYLE_KEYCAP, STYLE_BEZEL, STYLE_POP, STYLE_FRAME, STYLE_ACRYLIC, STYLE_CARTRIDGE, STYLE_SCULPT, STYLE_COIN, STYLE_CRT, STYLE_STAMP, STYLE_PRISM, STYLE_IMAGE_PLATE -> rawStyle
                LEGACY_STYLE_WHITE, LEGACY_STYLE_SOFT, LEGACY_STYLE_TINT -> STYLE_BRAND
                LEGACY_STYLE_CLEAR_GLASS -> STYLE_LIQUID_GLASS
                else -> STYLE_NONE
            }
        }

        private fun isGlass(style: Int): Boolean {
            return style == STYLE_LIQUID_GLASS
        }

        @JvmStatic
        fun defaultRim(style: Int): Int {
            return when (style) {
                STYLE_LIQUID_GLASS, STYLE_OUTLINE, STYLE_KEYCAP, STYLE_BEZEL, STYLE_POP, STYLE_ACRYLIC, STYLE_COIN, STYLE_CRT, STYLE_PRISM -> 88
                STYLE_BRAND -> 24
                STYLE_FRAME, STYLE_STAMP, STYLE_SCULPT -> 76
                STYLE_CARTRIDGE -> 84
                STYLE_IMAGE_PLATE -> 0
                else -> 30
            }
        }

        private fun defaultLightness(style: Int): Int {
            return when (style) {
                STYLE_DARK -> 14
                STYLE_BRAND -> 96
                STYLE_KEYCAP, STYLE_CRT -> 24
                STYLE_BEZEL, STYLE_ACRYLIC -> 18
                STYLE_PRISM -> 30
                STYLE_COIN -> 34
                STYLE_FRAME, STYLE_STAMP, STYLE_SCULPT, STYLE_IMAGE_PLATE -> 92
                STYLE_CARTRIDGE -> 82
                else -> 50
            }
        }

        private fun defaultGradient(style: Int): Int {
            return when (style) {
                STYLE_DARK, STYLE_BEZEL, STYLE_COIN, STYLE_PRISM -> 58
                STYLE_BRAND -> 42
                else -> 50
            }
        }

        private fun defaultInnerGlow(style: Int): Int {
            return when (style) {
                STYLE_LIQUID_GLASS -> 62
                STYLE_PRISM -> 46
                STYLE_ACRYLIC -> 36
                STYLE_DARK -> 20
                STYLE_BRAND -> 16
                else -> 18
            }
        }

        private fun defaultShadow(style: Int): Int {
            return when (style) {
                STYLE_LIQUID_GLASS -> 48
                STYLE_DARK, STYLE_KEYCAP, STYLE_BEZEL, STYLE_POP, STYLE_ACRYLIC, STYLE_CRT -> 60
                STYLE_COIN, STYLE_PRISM -> 52
                STYLE_IMAGE_PLATE -> 54
                STYLE_BRAND -> 42
                STYLE_FRAME, STYLE_STAMP, STYLE_SCULPT -> 34
                STYLE_CARTRIDGE -> 40
                STYLE_NONE -> 0
                else -> 40
            }
        }

        @JvmStatic
        fun defaultLightAngle(style: Int): Int {
            return if (style == STYLE_LIQUID_GLASS || style == STYLE_OUTLINE || (style >= STYLE_KEYCAP && style <= STYLE_IMAGE_PLATE))
                    DEFAULT_LIGHT_ANGLE else 0
        }

        @JvmStatic
        fun defaultFgShadow(style: Int): Int {
            return when (style) {
                STYLE_LIQUID_GLASS -> 65
                STYLE_OUTLINE -> 36
                STYLE_BRAND -> 35
                STYLE_BEZEL, STYLE_COIN -> 68
                STYLE_KEYCAP, STYLE_ACRYLIC, STYLE_CARTRIDGE, STYLE_PRISM -> 52
                STYLE_IMAGE_PLATE -> 42
                STYLE_FRAME, STYLE_STAMP, STYLE_SCULPT -> 28
                else -> 0
            }
        }

        @JvmStatic
        fun defaultPresetFor(style: Int): IconBackdrop {
            return when (normalizeStyle(style)) {
                STYLE_DARK -> OBSIDIAN_ROUND
                STYLE_BRAND -> LIGHT_ADAPTIVE
                STYLE_LIQUID_GLASS -> HYPER_GLASS
                STYLE_OUTLINE -> MINIMAL_FRAME
                STYLE_KEYCAP -> KEYCAP_DARK
                STYLE_BEZEL -> BEZEL_GOLD
                STYLE_POP -> POP_COMIC
                STYLE_FRAME -> POLAROID_FRAME
                STYLE_ACRYLIC -> ACRYLIC_NEON
                STYLE_CARTRIDGE -> RETRO_CARTRIDGE
                STYLE_SCULPT -> SOFT_SCULPT
                STYLE_COIN -> COIN_MEDALLION
                STYLE_CRT -> CRT_DISPLAY
                STYLE_STAMP -> POSTAGE_STAMP
                STYLE_PRISM -> ICE_PRISM
                STYLE_IMAGE_PLATE -> PLATE_WOOL_FELT
                else -> NONE
            }
        }

        @JvmStatic
        fun needsDarkPreview(b: IconBackdrop?, t: IconTone?): Boolean {
            if (b != null && (b.isGlass() || b.isOutline() ||
                    b.style == STYLE_ACRYLIC || b.style == STYLE_PRISM ||
                    b.style == STYLE_CRT || b.style == STYLE_BEZEL ||
                    b.style == STYLE_COIN || b.isDarkStylizedPlate() ||
                    b.isDarkImagePlate())) {
                return true
            }
            if ("line".equals(Product.STYLE) && (b == null || !b.hasPlate()) &&
                    (t == null || t.fgStyle == IconTone.FG_AUTO || t.fgStyle == IconTone.FG_ORIGINAL)) {
                return true
            }
            return (b == null || !b.hasPlate()) && t != null && t.needsDarkPreviewWithoutPlate()
        }

        @JvmStatic
        fun load(p: SharedPreferences): IconBackdrop {
            if (!Product.BACKDROP) {
                val ov = p.getInt("backdrop_plate_overlay", OVERLAY_NONE)
                val st = p.getInt("backdrop_plate_overlay_strength", 0)
                val clip = p.getBoolean("backdrop_clip_shape", false)
                val c = if (clip) p.getInt("backdrop_corner", DEFAULT_CORNER) else NONE.corner
                val sq = if (clip) p.getBoolean("backdrop_squircle", false) else NONE.squircle
                val off = p.getBoolean("backdrop_official", false)
                val loc = p.getBoolean("backdrop_local", false)
                val effOv = if (ov == OVERLAY_NONE || st <= 0) OVERLAY_NONE else ov
                val effSt = if (effOv == OVERLAY_NONE) 0 else st
                return IconBackdrop(STYLE_NONE, c, NONE.iconScale, NONE.outerInset, off, loc,
                        NONE.rim, sq, NONE.glassTint, NONE.fillOpacity, NONE.chromatic, NONE.brandMode, NONE.customColor,
                        NONE.plateLightness, NONE.plateGradient, NONE.innerGlow, NONE.shadow, NONE.lightAngle, NONE.rimWidth,
                        NONE.ambientGlow, NONE.caustics, NONE.specularSweep, NONE.plateTexture, NONE.plateTextureStrength,
                        NONE.secondaryColor, NONE.dualColorPlate, NONE.tintOverride, NONE.plateVariant, NONE.plateDepth, "",
                        effOv, effSt, clip)
            }
            if (!p.contains("backdrop_style")) {
                if ("glass".equals(Product.STYLE)) return HYPER_GLASS
                if ("line".equals(Product.STYLE)) return OBSIDIAN_SQUIRCLE
                return NONE
            }
            val rawStyle = p.getInt("backdrop_style", STYLE_NONE)
            val style = normalizeStyle(rawStyle)
            val defaults = defaultPresetFor(style)
            var rim = p.getInt("backdrop_rim", defaultRim(style))
            var glassTint = p.getInt("backdrop_glass_tint", defaults.glassTint)
            var fillOpacity = p.getInt("backdrop_fill_opacity", defaults.fillOpacity)
            var chromatic = p.getInt("backdrop_chromatic", defaults.chromatic)
            var brandMode = p.getInt("backdrop_brand_mode", defaults.brandMode)
            var plateLightness = p.getInt("backdrop_plate_lightness", defaults.plateLightness)
            if (rawStyle == LEGACY_STYLE_WHITE) {
                brandMode = BRAND_MODE_WHITE
                plateLightness = 96
            } else if (rawStyle == LEGACY_STYLE_SOFT) {
                brandMode = BRAND_MODE_WHITE
                plateLightness = 88
            } else if (rawStyle == LEGACY_STYLE_TINT) {
                brandMode = BRAND_MODE_TINT
            } else if (rawStyle == LEGACY_STYLE_CLEAR_GLASS) {
                glassTint = GLASS_TINT_CLEAR
                fillOpacity = 5
                chromatic = 26
                rim = 78
            }
            return IconBackdrop(
                style,
                p.getInt("backdrop_corner", DEFAULT_CORNER),
                p.getInt("backdrop_icon_scale", DEFAULT_ICON_SCALE),
                p.getInt("backdrop_inset", DEFAULT_INSET),
                p.getBoolean("backdrop_official", false),
                p.getBoolean("backdrop_local", false),
                rim,
                p.getBoolean("backdrop_squircle", isGlass(style)),
                glassTint,
                fillOpacity,
                chromatic,
                brandMode,
                p.getInt("backdrop_custom_color", defaults.customColor),
                plateLightness,
                p.getInt("backdrop_plate_gradient", defaults.plateGradient),
                p.getInt("backdrop_inner_glow", defaults.innerGlow),
                p.getInt("backdrop_shadow", defaults.shadow),
                p.getInt("backdrop_light_angle", defaults.lightAngle),
                p.getInt("backdrop_rim_width", defaults.rimWidth),
                p.getInt("backdrop_ambient_glow", defaults.ambientGlow),
                p.getInt("backdrop_caustics", defaults.caustics),
                p.getInt("backdrop_specular_sweep", defaults.specularSweep),
                p.getInt("backdrop_plate_texture", defaults.plateTexture),
                p.getInt("backdrop_plate_texture_strength", defaults.plateTextureStrength),
                p.getInt("backdrop_secondary_color", defaults.secondaryColor),
                p.getBoolean("backdrop_dual_color", defaults.dualColorPlate),
                0,
                p.getInt("backdrop_plate_variant", defaults.plateVariant),
                p.getInt("backdrop_plate_depth", defaults.plateDepth),
                if (style == STYLE_IMAGE_PLATE) p.getString("backdrop_plate_image_key", "") else "",
                p.getInt("backdrop_plate_overlay", defaults.plateOverlay),
                p.getInt("backdrop_plate_overlay_strength", defaults.plateOverlayStrength),
                p.getBoolean("backdrop_clip_shape", false),
            )
        }

        // Facade for the renderer and foreground pipeline.
        @JvmStatic
        fun extractTintColor(source: Bitmap?): Int {
            return IconForegroundPipeline.extractTintColor(source)
        }

        @JvmStatic
        fun cardRect(bounds: RectF, b: IconBackdrop): RectF {
            return BackdropRenderer.cardRect(bounds, b)
        }

        @JvmStatic
        fun buildPlatePath(rect: RectF, cornerPct: Int, squircle: Boolean): Path {
            return BackdropRenderer.buildPlatePath(rect, cornerPct, squircle)
        }

        @JvmStatic
        fun analyzeBrandPlate(source: Bitmap?): IntArray {
            return IconForegroundPipeline.analyzeBrandPlate(source)
        }

        @JvmStatic
        fun relativeLuminance(color: Int): Double {
            return BackdropRenderer.relativeLuminance(color)
        }

        @JvmStatic
        fun transformForeground(source: Bitmap?, effFgStyle: Int, fgTint: Int, fgCustomColor: Int,
                                          fgSecondaryColor: Int, lightAngle: Int): Bitmap? {
            return IconForegroundPipeline.transformForeground(source, effFgStyle, fgTint, fgCustomColor, fgSecondaryColor, lightAngle)
        }

        @JvmStatic
        fun drawForegroundOnBackdrop(canvas: Canvas, bounds: RectF, source: Bitmap?, tone: IconTone?,
                                             b: IconBackdrop?, fgPaint: Paint) {
            BackdropRenderer.drawForegroundOnBackdrop(canvas, bounds, source, tone, b, fgPaint, null)
        }

        @JvmStatic
        fun drawForegroundOnBackdrop(canvas: Canvas, bounds: RectF, source: Bitmap?, tone: IconTone?,
                                             b: IconBackdrop?, fgPaint: Paint, cancelled: BooleanSupplier?) {
            BackdropRenderer.drawForegroundOnBackdrop(canvas, bounds, source, tone, b, fgPaint, cancelled)
        }
    }
}
