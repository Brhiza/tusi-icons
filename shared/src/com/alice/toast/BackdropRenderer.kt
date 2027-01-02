package com.alice.toast

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.function.BooleanSupplier

/**
 * Renders icon plates (geometry, glass fills, caustics, textures, rims, ambient shadows)
 * with cached normalized squircle vertices and recycled-safe texture tiles.
 */
class BackdropRenderer private constructor() {
    companion object {
        private const val SQUIRCLE_STEPS = 72
        private val UNIT_SQUIRCLE_CACHE: ConcurrentHashMap<Int, FloatArray> = java.util.concurrent.ConcurrentHashMap<Int, FloatArray>()

        @Volatile
        private var sFrostGrainTile: Bitmap? = null
        @Volatile
        private var sFrostGrainShader: BitmapShader? = null
        @Volatile
        private var sBrushedMetalTile: Bitmap? = null
        @Volatile
        private var sMicroGridTile: Bitmap? = null
        @Volatile
        private var sMicroGridShader: BitmapShader? = null
        @Volatile
        private var sPbtGrainTile: Bitmap? = null
        @Volatile
        private var sPbtGrainShader: BitmapShader? = null
        @Volatile
        private var sPaperFiberTile: Bitmap? = null
        @Volatile
        private var sPaperFiberShader: BitmapShader? = null
        @Volatile
        private var sHalftoneTile: Bitmap? = null
        @Volatile
        private var sHalftoneShader: BitmapShader? = null
        @Volatile
        private var sScanlinesTile: Bitmap? = null
        @Volatile
        private var sScanlinesShader: BitmapShader? = null
        @Volatile
        private var sSunburstTile: Bitmap? = null

        /** Assigns a Shader with full 255 alpha so prior translucent setColor() calls never dim gradients. */
        @JvmStatic
        fun setOpaqueShader(paint: Paint, shader: Shader?) {
            paint.setColor(Color.WHITE)
            paint.setShader(shader)
        }

        @JvmStatic
        fun cardRect(bounds: RectF, b: IconBackdrop): RectF {
            val side = Math.min(bounds.width(), bounds.height())
            val inset = side * (b.outerInset / 100f)
            val cardSide = Math.max(1f, side - inset * 2f)
            val cx = bounds.centerX()
            val cy = bounds.centerY()
            return RectF(cx - cardSide / 2f, cy - cardSide / 2f, cx + cardSide / 2f, cy + cardSide / 2f)
        }

        @JvmStatic
        fun buildPlatePath(rect: RectF, cornerPct: Int, squircle: Boolean): Path {
            val path = Path()
            if (cornerPct >= 48) {
                path.addOval(rect, Path.Direction.CW)
            } else if (cornerPct <= 0) {
                path.addRect(rect, Path.Direction.CW)
            } else if (!squircle) {
                val radius = Math.min(rect.width(), rect.height()) * cornerPct / 100f
                path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            } else {
                val unit = UNIT_SQUIRCLE_CACHE.computeIfAbsent(cornerPct, ::computeSquircleUnitVertices)
                val cx = rect.centerX()
                val cy = rect.centerY()
                val hw = rect.width() / 2f
                val hh = rect.height() / 2f
                for (i in 0 until SQUIRCLE_STEPS) {
                    val px = cx + unit[i * 2] * hw
                    val py = cy + unit[i * 2 + 1] * hh
                    if (i == 0) path.moveTo(px, py)
                    else path.lineTo(px, py)
                }
                path.close()
            }
            return path
        }

        @JvmStatic
        internal fun drawClippedLayer(
            canvas: Canvas,
            bounds: RectF,
            clipPath: Path,
            drawContent: () -> Unit,
        ) {
            val outer = canvas.saveLayer(bounds, null)
            try {
                val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                maskPaint.color = Color.WHITE
                maskPaint.style = Paint.Style.FILL
                canvas.drawPath(clipPath, maskPaint)

                val srcInPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                srcInPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
                val inner = canvas.saveLayer(bounds, srcInPaint)
                try {
                    drawContent()
                } finally {
                    canvas.restoreToCount(inner)
                }
            } finally {
                canvas.restoreToCount(outer)
            }
        }

        @JvmStatic
        internal fun computeNormalizedOpaqueBounds(
            pixels: IntArray,
            width: Int,
            height: Int,
            cornerPct: Int,
        ): FloatArray {
            if (width <= 0 || height <= 0 || pixels.size < width * height) {
                return floatArrayOf(0f, 0f, 1f, 1f)
            }
            fun scan(threshold: Int, inclusive: Boolean): IntArray? {
                var minX = width
                var minY = height
                var maxX = -1
                var maxY = -1
                for (y in 0 until height) {
                    val row = y * width
                    for (x in 0 until width) {
                        val a = (pixels[row + x] ushr 24) and 0xFF
                        val hit = if (inclusive) a >= threshold else a > threshold
                        if (hit) {
                            if (x < minX) minX = x
                            if (x > maxX) maxX = x
                            if (y < minY) minY = y
                            if (y > maxY) maxY = y
                        }
                    }
                }
                return if (maxX >= minX && maxY >= minY) intArrayOf(minX, minY, maxX, maxY) else null
            }
            val found = scan(160, inclusive = true) ?: scan(12, inclusive = false)
                ?: return floatArrayOf(0f, 0f, 1f, 1f)
            val visL = found[0].toFloat() / width.toFloat()
            val visT = found[1].toFloat() / height.toFloat()
            val visR = (found[2] + 1).toFloat() / width.toFloat()
            val visB = (found[3] + 1).toFloat() / height.toFloat()
            if (cornerPct >= 48) {
                val side = Math.min(visR - visL, visB - visT)
                val cx = (visL + visR) * 0.5f
                val cy = (visT + visB) * 0.5f
                val half = side * 0.5f
                return floatArrayOf(cx - half, cy - half, cx + half, cy + half)
            }
            return floatArrayOf(visL, visT, visR, visB)
        }

        @JvmStatic
        internal fun computeOpaqueClipRect(
            pixels: IntArray,
            width: Int,
            height: Int,
            dest: RectF,
            cornerPct: Int,
        ): RectF {
            val norm = computeNormalizedOpaqueBounds(pixels, width, height, cornerPct)
            val dw = dest.width()
            val dh = dest.height()
            return RectF(
                dest.left + norm[0] * dw,
                dest.top + norm[1] * dh,
                dest.left + norm[2] * dw,
                dest.top + norm[3] * dh,
            )
        }

        private fun computeSquircleUnitVertices(cornerPct: Int): FloatArray {
            // Match the web preview's exponent and its sharper blend below 20%.
            val t = Math.max(0.0, (cornerPct - 18) / 32.0)
            val exponent = 2 / (2.95 - t * 0.92)
            val sharpExponent = 2 / (2.95 + (20 - cornerPct) * 0.35)
            val blend = Math.min(1.0, cornerPct / 50.0 * 1.18) * 0.5
            val unit = FloatArray(SQUIRCLE_STEPS * 2)
            for (i in 0 until SQUIRCLE_STEPS) {
                val angle = 2 * Math.PI * i / SQUIRCLE_STEPS
                val cos = Math.cos(angle)
                val sin = Math.sin(angle)
                var x = Math.pow(Math.abs(cos), exponent)
                var y = Math.pow(Math.abs(sin), exponent)
                if (cornerPct < 20) {
                    x = x * blend + Math.pow(Math.abs(cos), sharpExponent) * (1 - blend)
                    y = y * blend + Math.pow(Math.abs(sin), sharpExponent) * (1 - blend)
                }
                unit[i * 2] = Math.copySign(x, cos).toFloat()
                unit[i * 2 + 1] = Math.copySign(y, sin).toFloat()
            }
            return unit
        }

        @JvmStatic
        fun resolveTintColor(b: IconBackdrop?, analysis: IconForegroundPipeline.SourceAnalysis?): Int {
            return resolveTintColor(b, null, analysis)
        }

        @JvmStatic
        fun resolveTintColor(b: IconBackdrop?, t: IconTone?, analysis: IconForegroundPipeline.SourceAnalysis?): Int {
            if (b != null && b.tintOverride != 0) return b.tintOverride
            if (t != null && t.brandHint != 0) return t.brandHint
            return analysis!!.tintColor
        }

        @JvmStatic
        fun relativeLuminance(color: Int): Double {
            return 0.2126 * linearChannel(Color.red(color)) + 0.7152 * linearChannel(Color.green(color)) +
                    0.0722 * linearChannel(Color.blue(color))
        }

        private fun linearChannel(channel: Int): Double {
            val s = channel / 255.0
            return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }

        @JvmStatic
        fun rgb(r: Int, g: Int, b: Int): Int {
            return Color.rgb(IconForegroundPipeline.limit(r, 0, 255),
                    IconForegroundPipeline.limit(g, 0, 255),
                    IconForegroundPipeline.limit(b, 0, 255))
        }

        private fun shiftRgb(color: Int, delta: Int): Int {
            return rgb(Color.red(color) + delta, Color.green(color) + delta, Color.blue(color) + delta)
        }

        @JvmStatic
        fun scaledAlpha(rgb: Int, peakAlpha: Int, strength: Float): Int {
            return IconForegroundPipeline.withAlpha(rgb, IconForegroundPipeline.limit(Math.round(peakAlpha * strength), 0, 255))
        }

        private fun contrastingForeground(top: Int, bottom: Int): Int {
            val center = IconForegroundPipeline.mixRgb(top, bottom, 0.5f, 255)
            val background = relativeLuminance(center) + 0.05
            val charcoal = relativeLuminance(IconForegroundPipeline.CHARCOAL) + 0.05
            return if (1.05 / background >= background / charcoal) IconTone.FG_MONO_WHITE else IconTone.FG_MONO_CHARCOAL
        }

        @JvmStatic
        fun foregroundContentRect(bounds: RectF, b: IconBackdrop?): RectF {
            if (b == null || !b.hasPlate()) return RectF(bounds)
            val card = cardRect(bounds, b)
            if (b.isStylized()) return StylizedPlateRenderer.foregroundRect(card, b)
            if (b.isImagePlate()) return StylizedPlateRenderer.imagePlateForegroundRect(card, b)
            return card
        }

        @JvmStatic
        fun isEffectiveDarkPlate(b: IconBackdrop?, t: IconTone?): Boolean {
            if (b == null || !b.hasPlate()) return false
            if (b.style == IconBackdrop.STYLE_DARK || b.isOutline() ||
                    b.isDarkStylizedPlate() || b.isDarkImagePlate()) {
                return true
            }
            if (b.isGlass()) {
                return !(b.glassTint == IconBackdrop.GLASS_TINT_FROST &&
                    (b.fillOpacity >= 45 || b.plateOverlay == IconBackdrop.OVERLAY_CRYSTAL_BUBBLE))
            }
            if (b.style == IconBackdrop.STYLE_BRAND && b.brandMode == IconBackdrop.BRAND_MODE_CUSTOM) {
                val lum = if (b.dualColorPlate)
                        0.5 * (relativeLuminance(b.customColor) + relativeLuminance(b.secondaryColor))
                        else relativeLuminance(b.customColor)
                return lum <= 0.36
            }
            return false
        }

        @JvmStatic
        fun drawPlateMask(canvas: Canvas, bounds: RectF, b: IconBackdrop?) {
            if (bounds.isEmpty || b == null || !b.hasPlate()) return
            val card = cardRect(bounds, b)
            var maskPath: Path
            if (b.style == IconBackdrop.STYLE_COIN) {
                maskPath = Path()
                val r = Math.min(card.width(), card.height()) * (0.406f - 0.02f * ((b.plateDepth - 50) / 50f))
                maskPath.addCircle(card.centerX(), card.centerY(), r, Path.Direction.CW)
            } else if (b.style == IconBackdrop.STYLE_POP) {
                val off = card.width() * (0.044f + 0.016f * ((b.plateDepth - 50) / 50f))
                val pop = RectF(card.left, card.top, card.right - off, card.bottom - off)
                maskPath = buildPlatePath(pop, b.corner, b.squircle)
            } else {
                maskPath = buildPlatePath(card, b.corner, b.squircle)
            }
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            maskPaint.setStyle(Paint.Style.FILL)
            maskPaint.setColor(0xFF000000.toInt())
            canvas.drawPath(maskPath, maskPaint)
        }

        @JvmStatic
        fun drawEmptyPlate(canvas: Canvas?, bounds: RectF, b: IconBackdrop?, tone: IconTone?, fallbackTint: Int) {
            if (canvas == null || bounds.isEmpty || b == null || !b.hasPlate()) return
            val plateCfg = if (b.tintOverride == 0 && fallbackTint != 0) b.withTintOverride(fallbackTint) else b
            val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            val p = Paint((Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            try {
                drawBackdropInternal(canvas, bounds, empty, tone, plateCfg, p, null, false, true)
            } finally {
                empty.recycle()
            }
        }

        @JvmStatic
        fun drawForegroundOnBackdrop(canvas: Canvas, bounds: RectF, source: Bitmap?, tone: IconTone?,
                                             b: IconBackdrop?, fgPaint: Paint, cancelled: BooleanSupplier?) {
            drawBackdropInternal(canvas, bounds, source, tone, b, fgPaint, cancelled, false, false)
        }

        @JvmStatic
        fun drawForegroundOnBackdrop(canvas: Canvas, bounds: RectF, source: Bitmap?, tone: IconTone?,
                                             b: IconBackdrop?, fgPaint: Paint, cancelled: BooleanSupplier?,
                                             lockCenter: Boolean) {
            drawBackdropInternal(canvas, bounds, source, tone, b, fgPaint, cancelled, lockCenter, false)
        }

        private fun computeForegroundDest(bounds: RectF, fgRect: RectF, refBitmap: Bitmap, srcW: Int, srcH: Int,
                                                   hasPlate: Boolean, plateCfg: IconBackdrop, toneCfg: IconTone,
                                                   analysis: IconForegroundPipeline.SourceAnalysis, lockCenter: Boolean): RectF {
            val rawFactor = (if (hasPlate) plateCfg.iconScaleFactor() else 1f) * toneCfg.scaleFactor()
            if (lockCenter) {
                val cx = bounds.centerX()
                val cy = bounds.centerY()
                val halfW = Math.max(0.5f, Math.min(cx - fgRect.left, fgRect.right - cx))
                val halfH = Math.max(0.5f, Math.min(cy - fgRect.top, fgRect.bottom - cy))
                val symSide = Math.min(halfW, halfH) * 2f
                val fit = Math.min(symSide / srcW, symSide / srcH)
                val targetSide = Math.max(1, Math.round(symSide))
                val factor = if (rawFactor > 1f) IconTone.clampScaleFactor(refBitmap, targetSide, targetSide, rawFactor) else rawFactor
                val scale = fit * factor
                val hw = srcW * scale / 2f
                val hh = srcH * scale / 2f
                return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
            }
            val fit = Math.min(fgRect.width() / srcW, fgRect.height() / srcH)
            val fgW = Math.max(1, Math.round(fgRect.width()))
            val fgH = Math.max(1, Math.round(fgRect.height()))
            val factor = if (rawFactor > 1f) IconTone.clampScaleFactor(refBitmap, fgW, fgH, rawFactor) else rawFactor
            val scale = fit * factor
            val hw = srcW * scale / 2f
            val hh = srcH * scale / 2f
            val offset = if (hasPlate) analysis.opticalOffset(fgRect, hw * 2f, hh * 2f) else floatArrayOf(0f, 0f)
            return RectF(
                    fgRect.centerX() - hw + offset[0],
                    fgRect.centerY() - hh + offset[1],
                    fgRect.centerX() + hw + offset[0],
                    fgRect.centerY() + hh + offset[1])
        }

        @JvmStatic
        fun drawOverlayLayerForBackdrop(canvas: Canvas, bounds: RectF, layerSource: Bitmap?,
                                                referenceBase: Bitmap?, tone: IconTone?, b: IconBackdrop?,
                                                fgPaint: Paint, lockCenter: Boolean, cancelled: BooleanSupplier?) {
            drawOverlayLayerForBackdrop(canvas, bounds, layerSource, referenceBase, tone, b,
                    fgPaint, lockCenter, Float.NaN, cancelled)
        }

        @JvmStatic
        fun drawOverlayLayerForBackdrop(canvas: Canvas, bounds: RectF, layerSource: Bitmap?,
                                                referenceBase: Bitmap?, tone: IconTone?, b: IconBackdrop?,
                                                fgPaint: Paint, lockCenter: Boolean, surfaceLumHint: Float,
                                                cancelled: BooleanSupplier?) {
            if (layerSource == null || layerSource.isRecycled || bounds.isEmpty) return
            if (cancelled != null && cancelled.asBoolean) return
            val plateCfg = if (b == null) IconBackdrop.NONE else b
            val toneCfg = if (tone == null) IconTone.DEFAULT else tone
            val hasPlate = plateCfg.hasPlate()
            val card = if (hasPlate) cardRect(bounds, plateCfg) else bounds
            val glass = plateCfg.isGlass()
            var brandColor = false
            var fgStyle = toneCfg.resolvedFgStyle(plateCfg)
            val lightAngle = if (hasPlate) plateCfg.lightAngle else toneCfg.fgLightAngle

            val ref = if (referenceBase != null && !referenceBase.isRecycled) referenceBase else layerSource
            val refAnalysis = IconForegroundPipeline.analyzeForPipeline(ref, null)
            if (cancelled != null && cancelled.asBoolean) return
            val layerAnalysis = if (ref === layerSource)
                    refAnalysis
                    else IconForegroundPipeline.analyzeForPipeline(layerSource, null)
            if (cancelled != null && cancelled.asBoolean) return

            if (hasPlate && !plateCfg.isImagePlate() && !plateCfg.isStylized() && !plateCfg.isOutline()) {
                if (glass) {
                    if (fgStyle == IconTone.FG_AUTO) fgStyle = IconTone.FG_FROSTED_WHITE
                } else {
                    val palette = solidColors(plateCfg, refAnalysis)
                    brandColor = palette[2] != 0
                    if (fgStyle == IconTone.FG_AUTO && brandColor) {
                        fgStyle = if (plateCfg.brandMode == IconBackdrop.BRAND_MODE_MIX) IconTone.FG_MONO_WHITE
                                else contrastingForeground(palette[0], palette[1])
                    }
                }
            }
            val frostLightPlate = glass && plateCfg.glassTint == IconBackdrop.GLASS_TINT_FROST &&
                    (plateCfg.fillOpacity >= 45 || plateCfg.plateOverlay == IconBackdrop.OVERLAY_CRYSTAL_BUBBLE)
            val customBrightPlate = plateCfg.style == IconBackdrop.STYLE_BRAND &&
                    plateCfg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM &&
                    (if (plateCfg.dualColorPlate)
                        0.5 * (relativeLuminance(plateCfg.customColor) + relativeLuminance(plateCfg.secondaryColor))
                        else relativeLuminance(plateCfg.customColor)) > 0.56
            val isLightPlate = (plateCfg.style == IconBackdrop.STYLE_BRAND && !brandColor) ||
                    customBrightPlate ||
                    frostLightPlate ||
                    plateCfg.isLightStylizedPlate() ||
                    (plateCfg.isLightImagePlate() && plateCfg.glassTint != IconBackdrop.GLASS_TINT_BRAND)
            val isDarkPlate = plateCfg.style == IconBackdrop.STYLE_DARK ||
                    plateCfg.isDarkStylizedPlate() ||
                    plateCfg.isDarkImagePlate()
            val safeFgStyle = DynamicIconStyle.handSafeFgStyle(fgStyle, isDarkPlate, isLightPlate)
            var lightTone = false
            var lightShadow = false
            if (((plateCfg.style == IconBackdrop.STYLE_BRAND && !brandColor) || frostLightPlate ||
                    plateCfg.isLightStylizedPlate() || plateCfg.isLightImagePlate()) &&
                    (safeFgStyle == IconTone.FG_ORIGINAL || safeFgStyle == IconTone.FG_AUTO)) {
                lightTone = layerAnalysis.lightTone
                lightShadow = layerAnalysis.lightShadow
            }
            val resolvedBrandTint = resolveTintColor(plateCfg, toneCfg, refAnalysis)
            val foreground = IconForegroundPipeline.processForeground(
                    layerSource, layerAnalysis, safeFgStyle, isDarkPlate, lightTone, toneCfg, lightAngle,
                    resolvedBrandTint, isLightPlate, cancelled, false)
            if (foreground == null) return

            val fgRect = if (plateCfg.isStylized()) StylizedPlateRenderer.foregroundRect(card, plateCfg)
                    else if (plateCfg.isImagePlate()) StylizedPlateRenderer.imagePlateForegroundRect(card, plateCfg) else card
            var drawn = foreground
            try {
                val dest = computeForegroundDest(bounds, fgRect, ref, layerSource.width, layerSource.height,
                        hasPlate, plateCfg, toneCfg, layerAnalysis, lockCenter)
                if (dest.width() >= 16f && foreground.width > dest.width() * 2.1f && foreground.height > dest.height() * 2.1f) {
                    drawn = Bitmap.createScaledBitmap(foreground, Math.max(1, foreground.width / 2),
                            Math.max(1, foreground.height / 2), true)
                }
                val paint = Paint(fgPaint)
                paint.setColorFilter(null)
                var recolorApplied = false
                if (!surfaceLumHint.isNaN()) {
                    val handLum = DynamicIconStyle.measureOpaqueLuminance(drawn, null, if (surfaceLumHint > 0.48f) 0.12f else 0.88f)
                    if (Math.abs(handLum - surfaceLumHint) < 0.30f) {
                        val target = if (surfaceLumHint > 0.48f) 0xFF1E293B.toInt() else 0xFFFFFFFF.toInt()
                        paint.setColorFilter(PorterDuffColorFilter(
                                target, android.graphics.PorterDuff.Mode.SRC_IN))
                        recolorApplied = true
                    }
                }
                if (toneCfg.fgOpacity < IconTone.MAX_FG_OPACITY) {
                    paint.setAlpha(Math.round(paint.getAlpha() * (toneCfg.fgOpacity / 100f)))
                }
                val fgShadow = toneCfg.resolvedFgShadow(plateCfg)
                if (fgShadow > 0 || recolorApplied) {
                    val sh = if (recolorApplied) Math.max(0.45f, fgShadow / 100f) else fgShadow / 100f
                    val lv = IconForegroundPipeline.lightVector(lightAngle)
                    val refSide = Math.min(card.width(), card.height())
                    val dist = refSide * (0.006f + 0.020f * sh)
                    val crispWhite = safeFgStyle == IconTone.FG_FROSTED_WHITE || safeFgStyle == IconTone.FG_MONO_WHITE ||
                            (recolorApplied && surfaceLumHint <= 0.48f)
                    val blurRadius = refSide * (if (crispWhite) (0.008f + 0.020f * sh) else (0.010f + 0.030f * sh))
                    val shadowBase = if (recolorApplied && surfaceLumHint > 0.48f) 0xFFFFFFFF.toInt() else (if (glass) 0x04122B else 0x0B1727)
                    val shadowAlpha = if (recolorApplied && surfaceLumHint > 0.48f) 120 else (if (glass) 168 else 110)
                    paint.setShadowLayer(blurRadius, -lv[0] * dist, -lv[1] * dist,
                            IconForegroundPipeline.withAlpha(shadowBase,
                                    IconForegroundPipeline.limit(Math.round(shadowAlpha * sh), 0, 255)))
                } else if (lightShadow) {
                    paint.setShadowLayer(card.width() * 0.022f, 0f, card.width() * 0.011f, 0x380B1729)
                }
                canvas.drawBitmap(drawn, null, dest, paint)
            } finally {
                if (drawn !== foreground && drawn !== layerSource) drawn.recycle()
                if (foreground !== layerSource) foreground.recycle()
            }
        }

        private fun drawBackdropInternal(canvas: Canvas, bounds: RectF, source: Bitmap?, tone: IconTone?,
                                                 b: IconBackdrop?, fgPaint: Paint, cancelled: BooleanSupplier?,
                                                 lockCenter: Boolean, skipForeground: Boolean) {
            if (source == null || source.isRecycled || bounds.isEmpty) return
            if (cancelled != null && cancelled.asBoolean) return
            val plateCfg = if (b == null) IconBackdrop.NONE else b
            val toneCfg = if (tone == null) IconTone.DEFAULT else tone
            val hasPlate = plateCfg.hasPlate()
            val card = if (hasPlate) cardRect(bounds, plateCfg) else bounds
            val plate = if (hasPlate) buildPlatePath(card, plateCfg.corner, plateCfg.squircle) else null
            val glass = plateCfg.isGlass()
            val outline = plateCfg.isOutline()
            val stylized = plateCfg.isStylized()
            val imagePlate = plateCfg.isImagePlate()
            val imageClipToShape = imagePlate && StylizedPlateRenderer.shouldClipImagePlate(plateCfg)
            var brandColor = false
            var fgStyle = toneCfg.resolvedFgStyle(plateCfg)
            val lightAngle = if (hasPlate) plateCfg.lightAngle else toneCfg.fgLightAngle

            // Single-pass source analysis shared across glass tint, brand plate, guards, and optical centering.
            val srcPixelsReady = BooleanArray(1)
            val analysis = IconForegroundPipeline.analyzeForPipeline(source, srcPixelsReady)
            if (cancelled != null && cancelled.asBoolean) return

            val fgRect = if (stylized) StylizedPlateRenderer.foregroundRect(card, plateCfg)
                    else if (imagePlate) StylizedPlateRenderer.imagePlateForegroundRect(card, plateCfg) else card
            val fgClip = if (stylized) StylizedPlateRenderer.foregroundClipPath(card, plateCfg) else plate

            val platePaint = if (hasPlate) Paint(Paint.ANTI_ALIAS_FLAG) else null
            if (imagePlate) {
                StylizedPlateRenderer.drawImagePlateBackground(canvas, bounds, card, plate, platePaint, plateCfg, analysis)
            } else if (stylized) {
                StylizedPlateRenderer.drawPlateBackground(canvas, bounds, card, plate, platePaint, plateCfg, toneCfg, analysis)
                if (plateCfg.plateTexture != IconBackdrop.TEXTURE_NONE && plateCfg.plateTextureStrength > 0) {
                    val texClip = if (plateCfg.style == IconBackdrop.STYLE_POP) fgClip else plate
                    val texRect = if (plateCfg.style == IconBackdrop.STYLE_POP) fgRect else card
                    drawPlateTexture(canvas, texRect, texClip!!, platePaint!!, plateCfg)
                }
            } else if (hasPlate && !outline) {
                val platePath = plate!!
                val paint = platePaint!!
                drawPlateShadow(canvas, bounds, card, platePath, paint, plateCfg.shadow / 100f)
                if (glass) {
                    drawGlassFill(canvas, card, platePath, paint, plateCfg, analysis)
                    drawGlassCaustics(canvas, card, platePath, paint, plateCfg, toneCfg, analysis)
                    if (fgStyle == IconTone.FG_AUTO) fgStyle = IconTone.FG_FROSTED_WHITE
                } else {
                    val palette = solidColors(plateCfg, analysis)
                    brandColor = palette[2] != 0
                    drawSolidFill(canvas, card, platePath, paint, plateCfg, palette[0], palette[1])
                    if (fgStyle == IconTone.FG_AUTO && brandColor) {
                        fgStyle = if (plateCfg.brandMode == IconBackdrop.BRAND_MODE_MIX) IconTone.FG_MONO_WHITE
                                else contrastingForeground(palette[0], palette[1])
                    }
                }
                drawInnerGlow(canvas, card, platePath, paint, plateCfg, brandColor)
                if (plateCfg.plateTexture != IconBackdrop.TEXTURE_NONE && plateCfg.plateTextureStrength > 0) {
                    drawPlateTexture(canvas, card, platePath, paint, plateCfg)
                }
                if (glass && plateCfg.specularSweep > 0) {
                    drawGlassSpecularSweep(canvas, card, platePath, paint, plateCfg)
                }
            } else if (hasPlate && outline && plateCfg.fillOpacity > 0) {
                val platePath = plate!!
                val paint = platePaint!!
                val backingAlpha = IconForegroundPipeline.limit(Math.round(190 * (plateCfg.fillOpacity / 100f)), 0, 255)
                var backingColor: Int
                if (plateCfg.glassTint == IconBackdrop.GLASS_TINT_BRAND) {
                    backingColor = IconForegroundPipeline.mixRgb(resolveTintColor(plateCfg, toneCfg, analysis), 0xFF0A101D.toInt(), 0.72f, backingAlpha)
                } else if (plateCfg.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) {
                    backingColor = IconForegroundPipeline.mixRgb(plateCfg.customColor, 0xFF0A101D.toInt(), 0.72f, backingAlpha)
                } else {
                    backingColor = IconForegroundPipeline.withAlpha(0x0B1220, backingAlpha)
                }
                paint.setStyle(Paint.Style.FILL)
                paint.setShader(null)
                paint.setColor(backingColor)
                canvas.drawPath(platePath, paint)
            }

            var lightTone = false
            var lightShadow = false
            val frostLightPlate = plateCfg.isGlass() && plateCfg.glassTint == IconBackdrop.GLASS_TINT_FROST &&
                    (plateCfg.fillOpacity >= 45 || plateCfg.plateOverlay == IconBackdrop.OVERLAY_CRYSTAL_BUBBLE)
            val customBrightPlate = plateCfg.style == IconBackdrop.STYLE_BRAND &&
                    plateCfg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM &&
                    (if (plateCfg.dualColorPlate)
                        0.5 * (relativeLuminance(plateCfg.customColor) + relativeLuminance(plateCfg.secondaryColor))
                        else relativeLuminance(plateCfg.customColor)) > 0.56
            val isLightPlate = (plateCfg.style == IconBackdrop.STYLE_BRAND && !brandColor) ||
                    customBrightPlate ||
                    frostLightPlate ||
                    plateCfg.isLightStylizedPlate() ||
                    (plateCfg.isLightImagePlate() && plateCfg.glassTint != IconBackdrop.GLASS_TINT_BRAND)
            if (((plateCfg.style == IconBackdrop.STYLE_BRAND && !brandColor) || frostLightPlate ||
                    plateCfg.isLightStylizedPlate() || plateCfg.isLightImagePlate()) &&
                    (fgStyle == IconTone.FG_ORIGINAL || fgStyle == IconTone.FG_AUTO)) {
                lightTone = analysis.lightTone
                lightShadow = analysis.lightShadow
            }
            val isDarkPlate = plateCfg.style == IconBackdrop.STYLE_DARK ||
                    plateCfg.isDarkStylizedPlate() ||
                    plateCfg.isDarkImagePlate()
            val darkClass = if (isDarkPlate && (fgStyle == IconTone.FG_ORIGINAL || fgStyle == IconTone.FG_AUTO))
                    analysis.darkClass else IconForegroundPipeline.DARK_FG_NONE

            val resolvedBrandTint = resolveTintColor(plateCfg, toneCfg, analysis)
            if (!skipForeground) {
                val foreground = IconForegroundPipeline.processForeground(
                        source, analysis, fgStyle, isDarkPlate, lightTone, toneCfg, lightAngle,
                        resolvedBrandTint, isLightPlate, cancelled, srcPixelsReady[0])
                if (foreground == null) return

                var drawn = foreground
                val checkpoint = canvas.save()
                try {
                    if (hasPlate && (!imagePlate || imageClipToShape)) canvas.clipPath(fgClip!!)
                    else canvas.clipRect(bounds)
                val dest = computeForegroundDest(bounds, fgRect, source, source.width, source.height,
                        hasPlate, plateCfg, toneCfg, analysis, lockCenter)
                val neonAccent = if (fgStyle == IconTone.FG_NEON_GLASS)
                        DesignerStylizeEngine.resolveNeonGlassAccent(foreground, toneCfg, resolvedBrandTint)
                        else 0
                if (fgStyle == IconTone.FG_NEON_GLASS && hasPlate && !outline && plateCfg.innerGlow > 0) {
                    val glowAlpha = IconForegroundPipeline.limit(Math.round(51f * (plateCfg.innerGlow / 42f)), 0, 60)
                    if (glowAlpha > 0) {
                        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                        setOpaqueShader(glowPaint, RadialGradient(
                                card.centerX(), card.top + card.height() * 0.62f,
                                Math.max(1f, card.width() * 0.56f),
                                intArrayOf(
                                        IconForegroundPipeline.withAlpha(neonAccent, glowAlpha),
                                        IconForegroundPipeline.withAlpha(neonAccent, 0),
                                ),
                                floatArrayOf(0f, 1f),
                                Shader.TileMode.CLAMP,
                        ))
                        val bloomCk = canvas.save()
                        canvas.clipPath(plate!!)
                        canvas.drawRect(card, glowPaint)
                        canvas.restoreToCount(bloomCk)
                    }
                }
                if (dest.width() >= 16f && foreground.width > dest.width() * 2.1f && foreground.height > dest.height() * 2.1f) {
                        drawn = Bitmap.createScaledBitmap(foreground, Math.max(1, foreground.width / 2),
                                Math.max(1, foreground.height / 2), true)
                    }
                    if (fgStyle == IconTone.FG_INK_OUTLINE && (plateCfg.style == IconBackdrop.STYLE_POP || toneCfg.resolvedFgShadow(plateCfg) > 0) &&
                            dest.width() >= 16f) {
                        val offX = fgRect.width() * 0.022f
                        val offY = fgRect.height() * 0.025f
                        val hardShPaint = Paint((Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                        hardShPaint.setColorFilter(PorterDuffColorFilter(0xFF111318.toInt(), android.graphics.PorterDuff.Mode.SRC_IN))
                        val shDest = RectF(dest)
                        shDest.offset(offX, offY)
                        canvas.drawBitmap(drawn, null, shDest, hardShPaint)
                    }
                    val stylizedGlow = stylized && plateCfg.ambientGlow > 0 &&
                            ((plateCfg.style == IconBackdrop.STYLE_KEYCAP && (plateCfg.plateVariant == 0 || plateCfg.plateVariant == 3)) ||
                            plateCfg.style == IconBackdrop.STYLE_ACRYLIC ||
                            plateCfg.style == IconBackdrop.STYLE_CRT ||
                            plateCfg.style == IconBackdrop.STYLE_PRISM)
                    val isClearLightLiquid = fgStyle == IconTone.FG_LIQUID_GLASS &&
                            toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER &&
                            relativeLuminance(toneCfg.fgCustomColor) > 0.78
                    if (toneCfg.fgGlow > 0 && dest.width() >= 16f) {
                        val glowStrength = toneCfg.fgGlow / 100f
                        var glowColor: Int
                        if (fgStyle == IconTone.FG_MONO_CUSTOM || fgStyle == IconTone.FG_OUTLINE_CUSTOM ||
                                fgStyle == IconTone.FG_DUOTONE_REMAP || fgStyle == IconTone.FG_METAL_REMAP ||
                                fgStyle == IconTone.FG_ACCENT_REMAP) {
                            glowColor = IconForegroundPipeline.boostGlowColor(toneCfg.fgCustomColor)
                        } else if (fgStyle == IconTone.FG_LINE_NEON) {
                            if (toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER) {
                                val rawGlow = if (toneCfg.fgSecondaryColor != toneCfg.fgCustomColor)
                                        IconForegroundPipeline.mixArgb(toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, 0.5f)
                                        else toneCfg.fgCustomColor
                                glowColor = IconForegroundPipeline.boostGlowColor(rawGlow)
                            } else {
                                val hint = if (toneCfg.brandHint != 0) toneCfg.brandHint else resolvedBrandTint
                                glowColor = IconForegroundPipeline.boostGlowColor(
                                        IconForegroundPipeline.resolveLineNeonBaseColor(hint, toneCfg, false))
                            }
                        } else if (fgStyle == IconTone.FG_STICKER_BORDER) {
                            glowColor = if (toneCfg.colorHarmony == IconTone.HARMONY_CYBER_COOL)
                                    0xFF7DD3FC.toInt()
                                    else IconForegroundPipeline.boostGlowColor(toneCfg.fgCustomColor)
                        } else if (fgStyle == IconTone.FG_DOT_MATRIX) {
                            if (toneCfg.colorHarmony == IconTone.HARMONY_NOTHING_RED) {
                                glowColor = 0xFFFF6E64.toInt()
                            } else {
                                glowColor = IconForegroundPipeline.boostGlowColor(
                                        if (toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER)
                                                toneCfg.fgCustomColor
                                                else resolvedBrandTint)
                            }
                        } else if (fgStyle == IconTone.FG_MINIMAL_IOS18) {
                            if (toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER) {
                                val rawGlow = if (toneCfg.fgSecondaryColor != toneCfg.fgCustomColor)
                                        IconForegroundPipeline.mixArgb(toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, 0.5f)
                                        else toneCfg.fgCustomColor
                                glowColor = IconForegroundPipeline.boostGlowColor(rawGlow)
                            } else {
                                glowColor = IconForegroundPipeline.boostGlowColor(resolvedBrandTint)
                            }
                        } else if (fgStyle == IconTone.FG_LIQUID_GLASS) {
                            if (toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER) {
                                val lum = relativeLuminance(toneCfg.fgCustomColor)
                                glowColor = when {
                                    lum > 0.78 -> 0xFFDCEBFF.toInt()
                                    lum < 0.22 -> IconForegroundPipeline.boostGlowColor(toneCfg.fgSecondaryColor)
                                    else -> IconForegroundPipeline.boostGlowColor(
                                            IconForegroundPipeline.mixArgb(toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, 0.5f))
                                }
                            } else {
                                glowColor = IconForegroundPipeline.boostGlowColor(resolvedBrandTint)
                            }
                        } else if (fgStyle == IconTone.FG_NEON_GLASS) {
                            glowColor = IconForegroundPipeline.boostGlowColor(neonAccent)
                        } else if (fgStyle == IconTone.FG_DUOTONE || fgStyle == IconTone.FG_METAL_RELIEF) {
                            glowColor = IconForegroundPipeline.boostGlowColor(
                                    IconForegroundPipeline.mixArgb(toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, 0.5f))
                        } else if (fgStyle == IconTone.FG_MONO_WHITE || fgStyle == IconTone.FG_FROSTED_WHITE ||
                                fgStyle == IconTone.FG_OUTLINE_WHITE) {
                            glowColor = 0xFFDCEBFF.toInt()
                        } else if (fgStyle == IconTone.FG_MONO_CHARCOAL) {
                            glowColor = 0xFF64748B.toInt()
                        } else {
                            glowColor = IconForegroundPipeline.boostGlowColor(resolvedBrandTint)
                        }
                        val ratio = 64f / Math.max(1, Math.max(drawn.width, drawn.height))
                        val sw = Math.max(1, Math.round(drawn.width * ratio))
                        val sh = Math.max(1, Math.round(drawn.height * ratio))
                        val small = Bitmap.createScaledBitmap(drawn, sw, sh, true)
                        try {
                            drawAmbientGlowLayer(canvas, small, dest, 10.5f, glowColor, Math.round(135 * glowStrength))
                            drawAmbientGlowLayer(canvas, small, dest, 4.2f, glowColor, Math.round(92 * glowStrength))
                            if (isClearLightLiquid) {
                                drawAmbientGlowLayer(canvas, small, dest, Math.max(1.1f, sw * 0.022f), 0x0C1322, 82)
                            }
                    } finally {
                        if (small !== drawn) small.recycle()
                    }
                } else if (isClearLightLiquid && dest.width() >= 16f) {
                    val ratio = 64f / Math.max(1, Math.max(drawn.width, drawn.height))
                    val sw = Math.max(1, Math.round(drawn.width * ratio))
                    val sh = Math.max(1, Math.round(drawn.height * ratio))
                    val small = Bitmap.createScaledBitmap(drawn, sw, sh, true)
                    try {
                        drawAmbientGlowLayer(canvas, small, dest, Math.max(1.1f, sw * 0.022f), 0x0C1322, 82)
                    } finally {
                        if (small !== drawn) small.recycle()
                    }
                } else if ((plateCfg.style == IconBackdrop.STYLE_DARK || stylizedGlow || (imagePlate && plateCfg.ambientGlow > 0)) &&
                        plateCfg.ambientGlow > 0 && dest.width() >= 16f) {
                    val glowStrength = plateCfg.ambientGlow / 100f
                    var glowColor = IconForegroundPipeline.boostGlowColor(resolvedBrandTint)
                    val ratio = 64f / Math.max(1, Math.max(drawn.width, drawn.height))
                    val sw = Math.max(1, Math.round(drawn.width * ratio))
                    val sh = Math.max(1, Math.round(drawn.height * ratio))
                    val small = Bitmap.createScaledBitmap(drawn, sw, sh, true)
                    try {
                        drawAmbientGlowLayer(canvas, small, dest, 9.5f, glowColor, Math.round(115 * glowStrength))
                        drawAmbientGlowLayer(canvas, small, dest, 4.5f, glowColor, Math.round(58 * glowStrength))
                        drawAmbientGlowLayer(canvas, small, dest, Math.max(1.0f, sw * 0.018f),
                                0x0E1118, Math.round(130 * glowStrength))
                    } finally {
                        if (small !== drawn) small.recycle()
                    }
                }
                if (darkClass == IconForegroundPipeline.DARK_FG_MIXED_MASCOT && dest.width() >= 16f) {
                    val ratio = 64f / Math.max(1, Math.max(drawn.width, drawn.height))
                    val sw = Math.max(1, Math.round(drawn.width * ratio))
                    val sh = Math.max(1, Math.round(drawn.height * ratio))
                    val small = Bitmap.createScaledBitmap(drawn, sw, sh, true)
                    try {
                        drawAmbientGlowLayer(canvas, small, dest, Math.max(1.5f, sw * 0.042f), 0xDCE8FF, 0x66)
                    } finally {
                        if (small !== drawn) small.recycle()
                    }
                }
                val paint = Paint(fgPaint)
                // Stage-0 color grading already runs BEFORE stylization in IconForegroundPipeline.processForeground.
                paint.setColorFilter(null)
                if (toneCfg.fgOpacity < IconTone.MAX_FG_OPACITY) {
                    paint.setAlpha(Math.round(paint.getAlpha() * (toneCfg.fgOpacity / 100f)))
                }
                val fgShadow = toneCfg.resolvedFgShadow(plateCfg)
                if (fgShadow > 0) {
                    val sh = fgShadow / 100f
                    val lv = IconForegroundPipeline.lightVector(lightAngle)
                    val refSide = Math.min(card.width(), card.height())
                    val dist = refSide * (0.006f + 0.020f * sh)
                    val crispWhite = fgStyle == IconTone.FG_FROSTED_WHITE || fgStyle == IconTone.FG_MONO_WHITE
                    val blurRadius = refSide * (if (crispWhite) (0.008f + 0.020f * sh) else (0.010f + 0.030f * sh))
                    paint.setShadowLayer(blurRadius, -lv[0] * dist, -lv[1] * dist,
                            IconForegroundPipeline.withAlpha(if (glass) 0x04122B else 0x0B1727,
                                    IconForegroundPipeline.limit(Math.round((if (glass) 168 else 110) * sh), 0, 255)))
                } else if (lightShadow) {
                    paint.setShadowLayer(card.width() * 0.022f, 0f, card.width() * 0.011f, 0x380B1729)
                }
                if (!hasPlate && plateCfg.hasCornerClip()) {
                    val isHardware = android.os.Build.VERSION.SDK_INT >= 26 && source.config == Bitmap.Config.HARDWARE
                    val readableSrc = if (isHardware) source.copy(Bitmap.Config.ARGB_8888, false) else source
                    val clipRect = try {
                        if (readableSrc != null && !readableSrc.isRecycled) {
                            val sw = readableSrc.width
                            val sh = readableSrc.height
                            val srcPixels = IntArray(sw * sh)
                            readableSrc.getPixels(srcPixels, 0, sw, 0, 0, sw, sh)
                            computeOpaqueClipRect(srcPixels, sw, sh, dest, plateCfg.corner)
                        } else {
                            RectF(dest)
                        }
                    } finally {
                        if (readableSrc !== source && readableSrc != null && !readableSrc.isRecycled) {
                            readableSrc.recycle()
                        }
                    }
                    val clipPath = buildPlatePath(clipRect, plateCfg.corner, plateCfg.squircle)
                    drawClippedLayer(canvas, bounds, clipPath) {
                        canvas.drawBitmap(drawn, null, dest, paint)
                        if (plateCfg.hasOverlay()) {
                            StylizedPlateRenderer.drawTopOverlayEffect(
                                canvas, bounds, clipRect, clipPath, Paint(Paint.ANTI_ALIAS_FLAG), plateCfg, drawn, dest,
                            )
                        }
                    }
                } else {
                    canvas.drawBitmap(drawn, null, dest, paint)
                    if (!hasPlate && plateCfg.hasOverlay()) {
                        StylizedPlateRenderer.drawTopOverlayEffect(
                                canvas, bounds, card, plate, Paint(Paint.ANTI_ALIAS_FLAG), plateCfg, drawn, dest)
                    }
                }
                } finally {
                    canvas.restoreToCount(checkpoint)
                    if (drawn !== foreground && drawn !== source) drawn.recycle()
                    if (foreground !== source) foreground.recycle()
                }
            }
            if (hasPlate) {
                val paint = platePaint!!
                if (imagePlate) {
                    StylizedPlateRenderer.drawImagePlateForegroundOverlay(canvas, bounds, card, plate, paint, plateCfg)
                } else if (stylized) {
                    StylizedPlateRenderer.drawPlateForegroundOverlay(canvas, card, paint, plateCfg, analysis)
                } else {
                    drawPlateRim(canvas, card, paint, plateCfg, brandColor, analysis)
                    if (glass && plateCfg.chromatic > 0) drawDispersion(canvas, card, paint, plateCfg)
                }
                if (plateCfg.hasOverlay()) {
                    StylizedPlateRenderer.drawTopOverlayEffect(canvas, bounds, card, plate, paint, plateCfg, null, null)
                }
            }
        }

        private fun drawAmbientGlowLayer(canvas: Canvas, drawn: Bitmap, dest: RectF, blurRadius: Float,
                                                 color: Int, peakAlpha: Int) {
            if (peakAlpha <= 0) return
            val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            blurPaint.setMaskFilter(BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL))
            val offset = IntArray(2)
            val alphaMask: Bitmap? = drawn.extractAlpha(blurPaint, offset)
            if (alphaMask == null) return
            try {
                val sx = dest.width() / Math.max(1f, drawn.width.toFloat())
                val sy = dest.height() / Math.max(1f, drawn.height.toFloat())
                val glowDest = RectF(
                        dest.left + offset[0] * sx,
                        dest.top + offset[1] * sy,
                        dest.left + (offset[0] + alphaMask.width) * sx,
                        dest.top + (offset[1] + alphaMask.height) * sy)
                val glowPaint = Paint((Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                glowPaint.setColor(IconForegroundPipeline.withAlpha(color, IconForegroundPipeline.limit(peakAlpha, 0, 255)))
                canvas.drawBitmap(alphaMask, null, glowDest, glowPaint)
            } finally {
                alphaMask.recycle()
            }
        }

        @JvmStatic
        fun drawPlateShadow(canvas: Canvas, bounds: RectF, card: RectF, plate: Path, paint: Paint,
                                    strength: Float) {
            val pad = Math.min(card.left - bounds.left, card.top - bounds.top)
            if (strength == 0f || pad <= 0f) return
            val blur = Math.min(card.width() * (0.04f + strength * 0.09f), pad * 0.54f)
            val offset = Math.min(card.width() * (0.015f + strength * 0.04f), pad * 0.22f)
            val checkpoint = canvas.save()
            canvas.clipRect(bounds)
            canvas.clipOutPath(plate)
            paint.setColor(Color.BLACK)
            paint.setShadowLayer(blur, 0f, offset, scaledAlpha(0x040A1A, 112, strength))
            canvas.drawPath(plate, paint)
            paint.clearShadowLayer()
            canvas.restoreToCount(checkpoint)
        }

        private fun drawGlassFill(canvas: Canvas, card: RectF, plate: Path, paint: Paint, b: IconBackdrop,
                                          analysis: IconForegroundPipeline.SourceAnalysis) {
            if (b.fillOpacity == 0) return
            val strength = b.fillOpacity / 100f
            var top: Int
            var center: Int
            var bottom: Int
            var auroraColors: IntArray? = null
            var warmBrandGlass = false
            when (b.glassTint) {
                IconBackdrop.GLASS_TINT_ICE -> {
                    top = scaledAlpha(0xC4EAFF, 215, strength)
                    center = scaledAlpha(0x4E98DE, 168, strength)
                    bottom = scaledAlpha(0x7EC5FA, 205, strength)
                }
                IconBackdrop.GLASS_TINT_SMOKE -> {
                    top = scaledAlpha(0x273044, 198, strength)
                    center = scaledAlpha(0x131B2C, 230, strength)
                    bottom = scaledAlpha(0x0A101C, 255, strength)
                }
                IconBackdrop.GLASS_TINT_BRAND -> {
                    val tint = resolveTintColor(b, analysis)
                    val hsv = FloatArray(3)
                    Color.colorToHSV(tint, hsv)
                    if (hsv[0] >= 8f && hsv[0] <= 76f && hsv[1] >= 0.30f) {
                        warmBrandGlass = true
                        val warmStrength = Math.min(1f, strength * 1.48f)
                        hsv[1] = Math.min(1f, Math.max(0.80f, hsv[1] * 1.10f))
                        hsv[2] = Math.max(0.98f, hsv[2])
                        val lifted = Color.HSVToColor(hsv)
                        val botHsv = floatArrayOf(Math.max(16f, hsv[0] - 8f), Math.min(1f, hsv[1] * 1.04f), Math.max(0.90f, hsv[2] * 0.94f))
                        val warmBot = Color.HSVToColor(botHsv)
                        top = IconForegroundPipeline.mixRgb(lifted, 0xFFFFF8E0.toInt(), 0.34f, IconForegroundPipeline.limit(Math.round(252 * warmStrength), 0, 255))
                        center = scaledAlpha(lifted, 232, warmStrength)
                        bottom = IconForegroundPipeline.mixRgb(warmBot, 0xFFFFC233.toInt(), 0.22f, IconForegroundPipeline.limit(Math.round(240 * warmStrength), 0, 255))
                    } else {
                        val grad = analogousBrandGradient(tint, 0.65f, soft = false)
                        top = IconForegroundPipeline.withAlpha(grad[0], IconForegroundPipeline.limit(Math.round(238 * strength), 0, 255))
                        center = scaledAlpha(tint, 192, strength)
                        bottom = IconForegroundPipeline.withAlpha(grad[1], IconForegroundPipeline.limit(Math.round(214 * strength), 0, 255))
                    }
                }
                IconBackdrop.GLASS_TINT_CUSTOM -> {
                    val custom = b.customColor
                    if (b.dualColorPlate) {
                        val sec = b.secondaryColor
                        top = IconForegroundPipeline.withAlpha(custom, IconForegroundPipeline.limit(Math.round(224 * strength), 0, 255))
                        center = IconForegroundPipeline.mixRgb(custom, sec, 0.5f, IconForegroundPipeline.limit(Math.round(188 * strength), 0, 255))
                        bottom = IconForegroundPipeline.withAlpha(sec, IconForegroundPipeline.limit(Math.round(218 * strength), 0, 255))
                    } else {
                        top = IconForegroundPipeline.mixRgb(custom, Color.WHITE, 0.26f, IconForegroundPipeline.limit(Math.round(238 * strength), 0, 255))
                        center = scaledAlpha(custom, 188, strength)
                        bottom = IconForegroundPipeline.mixRgb(custom, Color.BLACK, 0.18f, IconForegroundPipeline.limit(Math.round(212 * strength), 0, 255))
                    }
                }
                IconBackdrop.GLASS_TINT_AURORA -> {
                    auroraColors = intArrayOf(
                            scaledAlpha(0xB2E6FF, 212, strength),
                            scaledAlpha(0xC0BFFF, 180, strength),
                            scaledAlpha(0xF2C6EC, 172, strength),
                            scaledAlpha(0xB4ECFF, 204, strength),
                    )
                    top = auroraColors[0]
                    center = auroraColors[1]
                    bottom = auroraColors[3]
                }
                IconBackdrop.GLASS_TINT_ROSE_GOLD -> {
                    auroraColors = intArrayOf(
                            scaledAlpha(0xFFF5E2, 218, strength),
                            scaledAlpha(0xF8D2A4, 186, strength),
                            scaledAlpha(0xEBB588, 176, strength),
                            scaledAlpha(0xFCE8C8, 208, strength),
                    )
                    top = auroraColors[0]
                    center = auroraColors[1]
                    bottom = auroraColors[3]
                }
                IconBackdrop.GLASS_TINT_FROST -> {
                    top = scaledAlpha(0xFFFFFF, 238, strength)
                    center = scaledAlpha(0xF3F7FC, 196, strength)
                    bottom = scaledAlpha(0xE4EEF9, 220, strength)
                }
                else -> {
                    top = scaledAlpha(0xF2FAFF, 224, strength)
                    center = scaledAlpha(0xF7FCFF, 132, strength)
                    bottom = scaledAlpha(0xE1F5FF, 198, strength)
                }
            }
            val gradDiff = (b.plateGradient - 50) / 50f
            if (auroraColors != null) {
                if (gradDiff < 0f) {
                    val flat = -gradDiff
                    for (i in 0 until auroraColors.size) {
                        auroraColors[i] = IconForegroundPipeline.mixArgb(auroraColors[i], center, flat * 0.75f)
                    }
                } else if (gradDiff > 0f) {
                    auroraColors[0] = IconForegroundPipeline.mixArgb(auroraColors[0], IconForegroundPipeline.withAlpha(Color.WHITE, Color.alpha(auroraColors[0])), gradDiff * 0.24f)
                    auroraColors[3] = IconForegroundPipeline.mixArgb(auroraColors[3], IconForegroundPipeline.withAlpha(0x0B1530, Color.alpha(auroraColors[3])), gradDiff * 0.22f)
                }
            } else if (gradDiff < 0f) {
                val flat = -gradDiff
                top = IconForegroundPipeline.mixArgb(top, center, flat)
                bottom = IconForegroundPipeline.mixArgb(bottom, center, flat)
            } else if (gradDiff > 0f) {
                top = IconForegroundPipeline.mixArgb(top, IconForegroundPipeline.withAlpha(Color.WHITE, Color.alpha(top)), gradDiff * 0.24f)
                val shadowMix = if (warmBrandGlass) 0xFF8A4B00.toInt() else 0x162238
                bottom = IconForegroundPipeline.mixArgb(bottom, IconForegroundPipeline.withAlpha(shadowMix, Color.alpha(bottom)), gradDiff * (if (warmBrandGlass) 0.18f else 0.14f))
            }
            if (b.glassTint == IconBackdrop.GLASS_TINT_ICE) {
                paint.setShader(null)
                paint.setColor(scaledAlpha(0x0B1F42, 42, strength))
                canvas.drawPath(plate, paint)
            } else if (b.glassTint == IconBackdrop.GLASS_TINT_CUSTOM && relativeLuminance(b.customColor) < 0.25) {
                paint.setShader(null)
                paint.setColor(scaledAlpha(0x0B1424, 60, strength))
                canvas.drawPath(plate, paint)
            }
            if (auroraColors != null) {
                setOpaqueShader(paint, directional(card, b.lightAngle, auroraColors, floatArrayOf(0f, 0.34f, 0.68f, 1f)))
            } else {
                setOpaqueShader(paint, directional(card, b.lightAngle, intArrayOf(top, center, bottom), floatArrayOf(0f, 0.55f, 1f)))
            }
            canvas.drawPath(plate, paint)
            paint.setShader(null)
        }

        private fun analogousBrandGradient(baseArgb: Int, gradient: Float, soft: Boolean = false): IntArray {
            val g = gradient.coerceIn(0f, 1f)
            val hsv = FloatArray(3)
            Color.colorToHSV(baseArgb, hsv)
            val h = hsv[0]
            val s = if (soft) hsv[1] else hsv[1].coerceIn(0.46f, 0.90f)
            val v = if (soft) hsv[2] else hsv[2].coerceIn(0.70f, 0.96f)
            val top = if (soft) {
                Color.HSVToColor(floatArrayOf(
                    (h - 8f * g + 360f) % 360f,
                    (s * (1f - 0.10f * g)).coerceIn(0f, 1f),
                    (v + 0.10f * g).coerceAtMost(1f),
                ))
            } else {
                Color.HSVToColor(floatArrayOf(
                    (h - 10f * g + 360f) % 360f,
                    (s * (1f - 0.16f * g)).coerceAtLeast(0.26f),
                    (v + 0.14f * g).coerceAtMost(1f),
                ))
            }
            val bottom = if (soft) {
                Color.HSVToColor(floatArrayOf(
                    (h + 8f * g) % 360f,
                    (s * (1f + 0.08f * g)).coerceAtMost(1f),
                    (v * (1f - 0.16f * g)).coerceAtLeast(0.18f),
                ))
            } else {
                Color.HSVToColor(floatArrayOf(
                    (h + 14f * g) % 360f,
                    (s * (1f + 0.12f * g)).coerceAtMost(0.96f),
                    (v * (1f - 0.22f * g)).coerceAtLeast(0.46f),
                ))
            }
            return intArrayOf(top, bottom)
        }

        private fun solidColors(b: IconBackdrop, analysis: IconForegroundPipeline.SourceAnalysis): IntArray {
            val gradient = b.plateGradient / 100f
            if (b.style == IconBackdrop.STYLE_DARK) {
                val base = Math.round(8 + b.plateLightness * 0.65f)
                val delta = Math.round(6 + gradient * 28)
                val top = base + delta
                val bottom = Math.round(base - delta * 0.45f)
                return intArrayOf(rgb(top, top + 2, top + 6), rgb(bottom, bottom, bottom + 3), 0)
            }
            if (b.brandMode == IconBackdrop.BRAND_MODE_WHITE) {
                val base = Math.round(202 + b.plateLightness * 0.53f)
                val top = base + 4
                val bottom = base - Math.round(4 + gradient * 24)
                return intArrayOf(rgb(top, top, top + 3), rgb(bottom, bottom + 2, bottom + 6), 0)
            }
            if (b.brandMode == IconBackdrop.BRAND_MODE_TINT) {
                val hsv = FloatArray(3)
                Color.colorToHSV(resolveTintColor(b, analysis), hsv)
                val h = hsv[0]
                val top = Color.HSVToColor(floatArrayOf(
                    (h - 6f * gradient + 360f) % 360f,
                    (0.14f + 0.06f * (1f - gradient)).coerceIn(0.10f, 0.22f),
                    0.99f,
                ))
                val bottom = Color.HSVToColor(floatArrayOf(
                    (h + 8f * gradient) % 360f,
                    (0.24f + 0.16f * gradient).coerceIn(0.22f, 0.42f),
                    (0.95f - 0.04f * gradient).coerceIn(0.90f, 0.96f),
                ))
                return intArrayOf(top, bottom, 0)
            }
            if (b.brandMode == IconBackdrop.BRAND_MODE_CUSTOM) {
                if (b.dualColorPlate) {
                    return intArrayOf(IconForegroundPipeline.withAlpha(b.customColor, 255),
                            IconForegroundPipeline.withAlpha(b.secondaryColor, 255), 1)
                }
                val grad = analogousBrandGradient(b.customColor, gradient, soft = true)
                return intArrayOf(grad[0], grad[1], 1)
            }
            if (b.brandMode == IconBackdrop.BRAND_MODE_ALL) {
                val grad = analogousBrandGradient(resolveTintColor(b, analysis), gradient, soft = false)
                return intArrayOf(grad[0], grad[1], 1)
            }
            val brand = analysis.brandPlate
            val mid = IconForegroundPipeline.mixRgb(brand[1], brand[2], 0.5f, 255)
            return intArrayOf(IconForegroundPipeline.mixRgb(mid, brand[1], gradient, 255),
                    IconForegroundPipeline.mixRgb(mid, brand[2], gradient, 255), brand[0])
        }

        private fun drawSolidFill(canvas: Canvas, card: RectF, plate: Path, paint: Paint,
                                          b: IconBackdrop, top: Int, bottom: Int) {
            setOpaqueShader(paint, directional(card, b.lightAngle, intArrayOf(top, bottom), floatArrayOf(0f, 1f)))
            canvas.drawPath(plate, paint)
            val gradient = b.plateGradient / 100f
            val lv = IconForegroundPipeline.lightVector(b.lightAngle)
            if (b.style == IconBackdrop.STYLE_DARK) {
                drawGlow(canvas, card, plate, paint, 0.5f + lv[0] * 0.36f, 0.5f + lv[1] * 0.36f, 0.72f,
                        IconForegroundPipeline.withAlpha(Color.WHITE, 10 + Math.round(23 * gradient)))
            } else if (b.style == IconBackdrop.STYLE_BRAND) {
                drawGlow(canvas, card, plate, paint, 0.5f + lv[0] * 0.36f, 0.5f + lv[1] * 0.36f, 0.78f,
                        IconForegroundPipeline.withAlpha(Color.WHITE, 26 + Math.round(46 * gradient)))
                drawGlow(canvas, card, plate, paint, 0.5f - lv[0] * 0.34f, 0.5f - lv[1] * 0.34f, 0.68f,
                        IconForegroundPipeline.withAlpha(Color.WHITE, 14 + Math.round(22 * gradient)))
            }
            paint.setShader(null)
        }

        private fun drawInnerGlow(canvas: Canvas, card: RectF, plate: Path, paint: Paint,
                                          b: IconBackdrop, brandColor: Boolean) {
            if (b.innerGlow == 0) return
            val strength = b.innerGlow / 100f
            val light = !b.isGlass() && b.style != IconBackdrop.STYLE_DARK && !brandColor
            val bottom = if (light) 0x121C30 else 0xBCECFF
            paint.setColor(Color.WHITE)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(card.width() * 0.055f)
            setOpaqueShader(paint, directional(card, b.lightAngle, intArrayOf(scaledAlpha(Color.WHITE, 117, strength), 0x00FFFFFF,
                    IconForegroundPipeline.withAlpha(bottom, 0), scaledAlpha(bottom, if (light) 31 else 87, strength)),
                    floatArrayOf(0f, 0.28f, 0.72f, 1f)))
            val checkpoint = canvas.save()
            canvas.clipPath(plate)
            canvas.drawPath(plate, paint)
            canvas.restoreToCount(checkpoint)
            paint.setStyle(Paint.Style.FILL)
            paint.setShader(null)
        }

        private fun drawDispersion(canvas: Canvas, card: RectF, paint: Paint, b: IconBackdrop) {
            val strength = b.chromatic / 100f
            val aurora = b.glassTint == IconBackdrop.GLASS_TINT_AURORA
            val boost = if (aurora) 1.2f else 1f
            val rimScale = 0.6f + 0.4f * (b.rimWidth / 100f)
            val offset = Math.min(1.6f * boost, card.width() / 6f) * rimScale
            val lv = IconForegroundPipeline.lightVector(b.lightAngle)
            val ox = lv[0] * offset * 1.414f
            val oy = lv[1] * offset * 1.414f
            val edge = RectF(card)
            edge.inset(1.5f * offset, 1.5f * offset)
            val fringe = buildPlatePath(edge, b.corner, b.squircle)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(offset)
            fringe.offset(ox, oy)
            setOpaqueShader(paint, directional(card, b.lightAngle,
                    intArrayOf(scaledAlpha(0x91F2FF, Math.round(126 * boost), strength), 0x0091F2FF),
                    floatArrayOf(0f, 0.68f)))
            canvas.drawPath(fringe, paint)
            fringe.offset(-2f * ox, -2f * oy)
            setOpaqueShader(paint, directional(card, b.lightAngle,
                    intArrayOf(0x00FFC2EF, scaledAlpha(0xFFC2EF, Math.round(113 * boost), strength)),
                    floatArrayOf(0.32f, 1f)))
            canvas.drawPath(fringe, paint)
        }

        @JvmStatic
        fun directional(card: RectF, angleDeg: Int, colors: IntArray, stops: FloatArray?): LinearGradient {
            val lv = IconForegroundPipeline.lightVector(angleDeg)
            val scale = 1f / Math.max(0.001f, Math.max(Math.abs(lv[0]), Math.abs(lv[1])))
            val hx = lv[0] * scale * card.width() / 2f
            val hy = lv[1] * scale * card.height() / 2f
            return LinearGradient(card.centerX() + hx, card.centerY() + hy,
                    card.centerX() - hx, card.centerY() - hy, colors, stops, Shader.TileMode.CLAMP)
        }

        @JvmStatic
        fun drawGlow(canvas: Canvas, card: RectF, plate: Path, paint: Paint,
                             x: Float, y: Float, radius: Float, color: Int) {
            setOpaqueShader(paint, RadialGradient(card.left + card.width() * x, card.top + card.height() * y,
                    card.width() * radius, color, IconForegroundPipeline.withAlpha(color, 0), Shader.TileMode.CLAMP))
            canvas.drawPath(plate, paint)
        }

        private fun drawGlassCaustics(canvas: Canvas, card: RectF, plate: Path, paint: Paint,
                                              b: IconBackdrop, t: IconTone, analysis: IconForegroundPipeline.SourceAnalysis) {
            if (!b.isGlass() || b.caustics <= 0) return
            val strength = b.caustics / 100f
            val rawTint = if (t.fgStyle == IconTone.FG_MONO_CUSTOM) t.fgCustomColor else resolveTintColor(b, analysis)
            val causticColor = IconForegroundPipeline.boostGlowColor(rawTint)
            val lv = IconForegroundPipeline.lightVector(b.lightAngle)
            val cx = card.centerX() - lv[0] * card.width() * 0.24f
            val cy = card.centerY() - lv[1] * card.height() * 0.28f
            val checkpoint = canvas.save()
            try {
                canvas.clipPath(plate)
                paint.setStyle(Paint.Style.FILL)
                setOpaqueShader(paint, RadialGradient(cx, cy, card.width() * 0.62f,
                        scaledAlpha(causticColor, 128, strength), IconForegroundPipeline.withAlpha(causticColor, 0),
                        Shader.TileMode.CLAMP))
                canvas.drawPath(plate, paint)
                val coreX = card.centerX() - lv[0] * card.width() * 0.32f
                val coreY = card.centerY() - lv[1] * card.height() * 0.35f
                val brightCore = IconForegroundPipeline.mixRgb(causticColor, Color.WHITE, 0.38f,
                        IconForegroundPipeline.limit(Math.round(98 * strength), 0, 255))
                setOpaqueShader(paint, RadialGradient(coreX, coreY, card.width() * 0.32f,
                        brightCore, IconForegroundPipeline.withAlpha(brightCore, 0), Shader.TileMode.CLAMP))
                canvas.drawPath(plate, paint)
            } finally {
                paint.setShader(null)
                canvas.restoreToCount(checkpoint)
            }
        }

        private fun drawGlassSpecularSweep(canvas: Canvas, card: RectF, plate: Path, paint: Paint, b: IconBackdrop) {
            if (!b.isGlass() || b.specularSweep <= 0) return
            val strength = b.specularSweep / 100f
            val checkpoint = canvas.save()
            try {
                canvas.clipPath(plate)
                canvas.rotate(b.lightAngle.toFloat(), card.centerX(), card.centerY())
                val w = card.width()
                val h = card.height()
                val oval = RectF(card.centerX() - w * 0.78f, card.top - h * 0.42f,
                        card.centerX() + w * 0.78f, card.top + h * 0.46f)
                paint.setStyle(Paint.Style.FILL)
                setOpaqueShader(paint, LinearGradient(
                        card.centerX(), card.top, card.centerX(), card.top + h * 0.44f,
                        intArrayOf(scaledAlpha(Color.WHITE, 126, strength), scaledAlpha(0xE8F7FF, 44, strength), 0x00FFFFFF),
                        floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP))
                canvas.drawOval(oval, paint)
            } finally {
                paint.setShader(null)
                canvas.restoreToCount(checkpoint)
            }
        }

        private fun drawPlateRim(canvas: Canvas, card: RectF, paint: Paint, b: IconBackdrop,
                                         brandColor: Boolean, analysis: IconForegroundPipeline.SourceAnalysis) {
            if (!b.hasPlate() || b.rim == 0) return
            val glass = b.isGlass()
            val outline = b.isOutline()
            val strength = b.rim / 100f
            val baseWidth = Math.max(0.85f, card.width() * (if (outline) 0.028f else if (glass) 0.017f else 0.009f))
            val width = Math.min(card.width() / 4f, Math.max(0.65f, baseWidth * (b.rimWidth / 100f)))
            val edge = RectF(card)
            edge.inset(width / 2f, width / 2f)
            val rim = buildPlatePath(edge, b.corner, b.squircle)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(width)
            if (outline) {
                val dualOutline = b.glassTint == IconBackdrop.GLASS_TINT_CUSTOM && b.dualColorPlate
                var baseColor: Int
                if (b.glassTint == IconBackdrop.GLASS_TINT_BRAND) {
                    baseColor = IconForegroundPipeline.boostGlowColor(resolveTintColor(b, analysis))
                } else if (b.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) {
                    baseColor = b.customColor
                } else {
                    baseColor = 0xE8F4FF
                }
                val secColor = if (dualOutline) b.secondaryColor else baseColor
                if (b.ambientGlow > 0) {
                    val glowRadius = Math.max(2f, card.width() * 0.036f)
                    val gAlpha = IconForegroundPipeline.limit(Math.round(165 * (b.ambientGlow / 100f) * strength), 0, 255)
                    paint.setMaskFilter(BlurMaskFilter(glowRadius, BlurMaskFilter.Blur.NORMAL))
                    if (dualOutline) {
                        setOpaqueShader(paint, directional(card, b.lightAngle,
                                intArrayOf(IconForegroundPipeline.withAlpha(baseColor, gAlpha),
                                        IconForegroundPipeline.withAlpha(secColor, gAlpha)),
                                floatArrayOf(0f, 1f)))
                    } else {
                        paint.setShader(null)
                        paint.setColor(IconForegroundPipeline.withAlpha(baseColor, gAlpha))
                    }
                    canvas.drawPath(rim, paint)
                    paint.setMaskFilter(null)
                }
                if (dualOutline) {
                    val lit = IconForegroundPipeline.mixRgb(baseColor, Color.WHITE, 0.36f, IconForegroundPipeline.limit(Math.round(244 * strength), 0, 255))
                    val mid = IconForegroundPipeline.mixRgb(baseColor, secColor, 0.5f, IconForegroundPipeline.limit(Math.round(170 * strength), 0, 255))
                    val tail = IconForegroundPipeline.mixRgb(secColor, Color.WHITE, 0.28f, IconForegroundPipeline.limit(Math.round(230 * strength), 0, 255))
                    setOpaqueShader(paint, directional(card, b.lightAngle,
                            intArrayOf(lit, mid, tail), floatArrayOf(0f, 0.5f, 1f)))
                } else {
                    val lit = IconForegroundPipeline.mixRgb(baseColor, Color.WHITE, 0.42f, IconForegroundPipeline.limit(Math.round(244 * strength), 0, 255))
                    val mid = IconForegroundPipeline.withAlpha(baseColor, IconForegroundPipeline.limit(Math.round(138 * strength), 0, 255))
                    val tail = IconForegroundPipeline.mixRgb(baseColor, Color.WHITE, 0.22f, IconForegroundPipeline.limit(Math.round(204 * strength), 0, 255))
                    setOpaqueShader(paint, directional(card, b.lightAngle,
                            intArrayOf(lit, mid, scaledAlpha(baseColor, 76, strength), mid, tail),
                            floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)))
                }
                canvas.drawPath(rim, paint)
                paint.setShader(null)
                paint.setColor(Color.WHITE)
                return
            }
            if (!glass) {
                if (b.style == IconBackdrop.STYLE_DARK && b.ambientGlow > 0) {
                    setOpaqueShader(paint, directional(card, b.lightAngle,
                            intArrayOf(scaledAlpha(0xEEF5FF, 228, strength),
                                    scaledAlpha(0xA8B8D2, 92, strength),
                                    scaledAlpha(0xBECFE8, 52, strength)),
                            floatArrayOf(0f, 0.45f, 1f)))
                    canvas.drawPath(rim, paint)
                    return
                }
                val top = scaledAlpha(if (b.style == IconBackdrop.STYLE_DARK) 0xD7E8FF else Color.WHITE, 172, strength)
                val bottom = scaledAlpha(if (b.style == IconBackdrop.STYLE_DARK) 0x08101B else 0x182233,
                        if (brandColor) 106 else 85, strength)
                setOpaqueShader(paint, directional(card, b.lightAngle,
                        intArrayOf(top, IconForegroundPipeline.withAlpha(top, 0), bottom), floatArrayOf(0f, 0.54f, 1f)))
                canvas.drawPath(rim, paint)
                return
            }
            paint.setStrokeWidth(width)
            setOpaqueShader(paint, directional(card, b.lightAngle,
                    intArrayOf(scaledAlpha(0xFFFFFF, 250, strength), scaledAlpha(0xE8F8FF, 105, strength),
                            scaledAlpha(0xD7F0FF, 19, strength), scaledAlpha(0xD2F2FF, 84, strength), scaledAlpha(0xF8FDFF, 217, strength)),
                    floatArrayOf(0f, 0.24f, 0.5f, 0.76f, 1f)))
            canvas.drawPath(rim, paint)
            paint.setStrokeWidth(width * 0.62f)
            setOpaqueShader(paint, directional(card, (b.lightAngle + 90) % 360,
                    intArrayOf(scaledAlpha(0xE1F6FF, 91, strength), 0x00E1F6FF, scaledAlpha(0xE1F6FF, 80, strength)),
                    floatArrayOf(0f, 0.5f, 1f)))
            canvas.drawPath(rim, paint)
        }

        @JvmStatic
        fun drawPlateTexture(canvas: Canvas, card: RectF, plate: Path, paint: Paint, b: IconBackdrop) {
            val tile = getTextureTile(b.plateTexture)
            if (tile == null || tile.isRecycled) return
            val strength = b.plateTextureStrength / 100f
            if (strength <= 0f) return
            val peak = if (b.plateTexture == IconBackdrop.TEXTURE_BRUSHED_METAL) 76
                    else if (b.plateTexture == IconBackdrop.TEXTURE_MICRO_GRID) 66
                    else if (b.plateTexture == IconBackdrop.TEXTURE_HALFTONE) 68
                    else if (b.plateTexture == IconBackdrop.TEXTURE_SCANLINES) 58
                    else if (b.plateTexture == IconBackdrop.TEXTURE_PBT_GRAIN) 48
                    else if (b.plateTexture == IconBackdrop.TEXTURE_PAPER_FIBER) 52
                    else if (b.plateTexture == IconBackdrop.TEXTURE_SUNBURST) 64 else 54
            val alpha = IconForegroundPipeline.limit(Math.round(peak * strength), 0, 140)
            var shader: BitmapShader
            if (b.plateTexture == IconBackdrop.TEXTURE_BRUSHED_METAL) {
                shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                val m = Matrix()
                m.setRotate(((b.lightAngle + 90) % 360).toFloat(), card.centerX(), card.centerY())
                shader.setLocalMatrix(m)
            } else if (b.plateTexture == IconBackdrop.TEXTURE_SUNBURST) {
                shader = BitmapShader(tile, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                val m = Matrix()
                val sx = card.width() / Math.max(1f, tile.width.toFloat())
                val sy = card.height() / Math.max(1f, tile.height.toFloat())
                m.setScale(sx, sy)
                m.postTranslate(card.left, card.top)
                shader.setLocalMatrix(m)
            } else {
                shader = getStaticTextureShader(b.plateTexture, tile)
            }
            val checkpoint = canvas.save()
            try {
                canvas.clipPath(plate)
                paint.setStyle(Paint.Style.FILL)
                paint.setColor(Color.WHITE)
                paint.setAlpha(alpha)
                paint.setShader(shader)
                canvas.drawPath(plate, paint)
            } finally {
                paint.setShader(null)
                paint.setAlpha(255)
                canvas.restoreToCount(checkpoint)
            }
        }

        private fun getStaticTextureShader(texture: Int, tile: Bitmap): BitmapShader {
            if (texture == IconBackdrop.TEXTURE_FROST_GRAIN) {
                val cached = sFrostGrainShader
                if (cached != null) return cached
                synchronized (BackdropRenderer::class.java) {
                    if (sFrostGrainShader == null) {
                        sFrostGrainShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sFrostGrainShader!!
                }
            }
            if (texture == IconBackdrop.TEXTURE_MICRO_GRID) {
                val cached = sMicroGridShader
                if (cached != null) return cached
                synchronized (BackdropRenderer::class.java) {
                    if (sMicroGridShader == null) {
                        sMicroGridShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sMicroGridShader!!
                }
            }
            if (texture == IconBackdrop.TEXTURE_PBT_GRAIN) {
                val cached = sPbtGrainShader
                if (cached != null) return cached
                synchronized (BackdropRenderer::class.java) {
                    if (sPbtGrainShader == null) {
                        sPbtGrainShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sPbtGrainShader!!
                }
            }
            if (texture == IconBackdrop.TEXTURE_PAPER_FIBER) {
                val cached = sPaperFiberShader
                if (cached != null) return cached
                synchronized (BackdropRenderer::class.java) {
                    if (sPaperFiberShader == null) {
                        sPaperFiberShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sPaperFiberShader!!
                }
            }
            if (texture == IconBackdrop.TEXTURE_HALFTONE) {
                val cached = sHalftoneShader
                if (cached != null) return cached
                synchronized (BackdropRenderer::class.java) {
                    if (sHalftoneShader == null) {
                        sHalftoneShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sHalftoneShader!!
                }
            }
            if (texture == IconBackdrop.TEXTURE_SCANLINES) {
                val cached = sScanlinesShader
                if (cached != null) return cached
                synchronized (BackdropRenderer::class.java) {
                    if (sScanlinesShader == null) {
                        sScanlinesShader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sScanlinesShader!!
                }
            }
            return BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }

        private fun getTextureTile(texture: Int): Bitmap? {
            if (texture == IconBackdrop.TEXTURE_FROST_GRAIN) {
                val b = sFrostGrainTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sFrostGrainTile?.isRecycled != false) {
                        val sz = 128
                        val px = IntArray(sz * sz)
                        val rnd = Random(20261225L)
                        for (i in 0 until px.size) {
                            val v = if (rnd.nextBoolean()) 255 else 0
                            val a = 40 + rnd.nextInt(110)
                            px[i] = Color.argb(a, v, v, v)
                        }
                        sFrostGrainTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                        sFrostGrainShader = BitmapShader(sFrostGrainTile!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sFrostGrainTile
                }
            }
            if (texture == IconBackdrop.TEXTURE_BRUSHED_METAL) {
                val b = sBrushedMetalTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sBrushedMetalTile?.isRecycled != false) {
                        val sz = 128
                        val px = IntArray(sz * sz)
                        val rnd = Random(20260401L)
                        for (y in 0 until sz) {
                            val rowBright = if (rnd.nextBoolean()) 245 else 18
                            val rowAlpha = 26 + rnd.nextInt(96)
                            for (x in 0 until sz) {
                                val jitter = rnd.nextInt(32) - 16
                                val a = IconForegroundPipeline.limit(rowAlpha + jitter, 0, 145)
                                px[y * sz + x] = Color.argb(a, rowBright, rowBright, rowBright)
                            }
                        }
                        sBrushedMetalTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                    }
                    return sBrushedMetalTile
                }
            }
            if (texture == IconBackdrop.TEXTURE_MICRO_GRID) {
                val b = sMicroGridTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sMicroGridTile?.isRecycled != false) {
                        val sz = 32
                        val px = IntArray(sz * sz)
                        for (y in 0 until sz) {
                            for (x in 0 until sz) {
                                val cell = (((x / 4) + (y / 4)) and 1)
                                val u = (x and 3)
                                val v = (y and 3)
                                if (cell == 0) {
                                    px[y * sz + x] = if (v == 0) 0x60FFFFFF else (if (v == 3) 0x58000000 else 0x18FFFFFF)
                                } else {
                                    px[y * sz + x] = if (u == 0) 0x60FFFFFF else (if (u == 3) 0x58000000 else 0x18FFFFFF)
                                }
                            }
                        }
                        sMicroGridTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                        sMicroGridShader = BitmapShader(sMicroGridTile!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sMicroGridTile
                }
            }
            if (texture == IconBackdrop.TEXTURE_PBT_GRAIN) {
                val b = sPbtGrainTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sPbtGrainTile?.isRecycled != false) {
                        val sz = 64
                        val px = IntArray(sz * sz)
                        val rnd = Random(20261226L)
                        for (i in 0 until px.size) {
                            val v = if (rnd.nextBoolean()) 245 else 22
                            val a = 18 + rnd.nextInt(54)
                            px[i] = Color.argb(a, v, v, v)
                        }
                        sPbtGrainTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                        sPbtGrainShader = BitmapShader(sPbtGrainTile!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sPbtGrainTile
                }
            }
            if (texture == IconBackdrop.TEXTURE_PAPER_FIBER) {
                val b = sPaperFiberTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sPaperFiberTile?.isRecycled != false) {
                        val sz = 128
                        val px = IntArray(sz * sz)
                        val rnd = Random(19880512L)
                        for (i in 0 until px.size) {
                            val v = if (rnd.nextBoolean()) 255 else 158
                            val a = 12 + rnd.nextInt(32)
                            px[i] = Color.argb(a, v, v - 2, v - 6)
                        }
                        for (f in 0 until 90) {
                            val x0 = rnd.nextInt(sz)
                            val y0 = rnd.nextInt(sz)
                            val len = 4 + rnd.nextInt(8)
                            val horiz = rnd.nextBoolean()
                            val col = if (rnd.nextBoolean()) 0x26FFFFFF else 0x228A7E6B
                            for (k in 0 until len) {
                                var x = ((x0 + (if (horiz) k else 0)) and (sz - 1))
                                var y = ((y0 + (if (horiz) 0 else k)) and (sz - 1))
                                px[y * sz + x] = col
                            }
                        }
                        sPaperFiberTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                        sPaperFiberShader = BitmapShader(sPaperFiberTile!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sPaperFiberTile
                }
            }
            if (texture == IconBackdrop.TEXTURE_HALFTONE) {
                val b = sHalftoneTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sHalftoneTile?.isRecycled != false) {
                        val sz = 32
                        val px = IntArray(sz * sz)
                        // Staggered 45° Ben-Day dot pattern
                        val rDot = 2.6f
                        for (y in 0 until sz) {
                            for (x in 0 until sz) {
                                val dx0 = ((x % 16) - 8f)
                                val dy0 = ((y % 16) - 8f)
                                val dx1 = (((x + 8) % 16) - 8f)
                                val dy1 = (((y + 8) % 16) - 8f)
                                val d = Math.min(Math.sqrt((dx0 * dx0 + dy0 * dy0).toDouble()).toFloat(),
                                        Math.sqrt((dx1 * dx1 + dy1 * dy1).toDouble()).toFloat())
                                val cov = Math.max(0f, Math.min(1f, 1f - (d - rDot) / 1.1f))
                                px[y * sz + x] = Color.argb(Math.round(cov * 66f), 17, 19, 24)
                            }
                        }
                        sHalftoneTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                        sHalftoneShader = BitmapShader(sHalftoneTile!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sHalftoneTile
                }
            }
            if (texture == IconBackdrop.TEXTURE_SCANLINES) {
                val b = sScanlinesTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sScanlinesTile?.isRecycled != false) {
                        val sz = 16
                        val px = IntArray(sz * sz)
                        for (y in 0 until sz) {
                            val a = if (y % 4 == 0) 72 else (if (y % 4 == 1) 34 else 0)
                            val col = Color.argb(a, 0, 0, 0)
                            for (x in 0 until sz) {
                                px[y * sz + x] = col
                            }
                        }
                        sScanlinesTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                        sScanlinesShader = BitmapShader(sScanlinesTile!!, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    }
                    return sScanlinesTile
                }
            }
            if (texture == IconBackdrop.TEXTURE_SUNBURST) {
                val b = sSunburstTile
                if (b != null && !b.isRecycled) return b
                synchronized (BackdropRenderer::class.java) {
                    if (sSunburstTile?.isRecycled != false) {
                        val sz = 128
                        val px = IntArray(sz * sz)
                        val c = sz * 0.5f
                        for (y in 0 until sz) {
                            for (x in 0 until sz) {
                                val dx = (x + 0.5f - c) / c
                                val dy = (y + 0.5f - c) / c
                                val dist = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                                val fade = Math.max(0f, 1f - dist)
                                val ring = Math.sin((dist * 72f).toDouble()).toFloat()
                                val v = if (ring >= 0f) 255 else 0
                                val a = Math.round(Math.abs(ring) * fade * 34f)
                                px[y * sz + x] = Color.argb(a, v, v, v)
                            }
                        }
                        sSunburstTile = Bitmap.createBitmap(px, sz, sz, Bitmap.Config.ARGB_8888)
                    }
                    return sSunburstTile
                }
            }
            return null
        }
    }
}
