package com.alice.toast

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import java.util.Arrays
import java.util.WeakHashMap
import java.util.function.BooleanSupplier

/**
 * Single-pass source icon analysis and cancellable foreground pixel pipeline.
 * Separates pixel/color processing from backdrop geometry to break the IconTone <-> IconBackdrop cycle.
 */
object IconForegroundPipeline {
    const val FALLBACK_TINT: Int = 0xFF8EA4C2.toInt()
    const val CERAMIC_BOTTOM: Int = 0xFFEFF3F8.toInt()
    const val CHARCOAL: Int = 0xFF171A20.toInt()

    const val DARK_FG_NONE: Int = 0
    const val DARK_FG_UNIFORM: Int = 1
    const val DARK_FG_MIXED_ACCENT: Int = 2
    const val DARK_FG_MIXED_MASCOT: Int = 3

    private val CARDINAL_DIR_X: IntArray = intArrayOf(1, -1, 0, 0)
    private val CARDINAL_DIR_Y: IntArray = intArrayOf(0, 0, 1, -1)
    private val OCT_DIR_X: IntArray = intArrayOf(1, -1, 0, 0, 1, -1, 1, -1)
    private val OCT_DIR_Y: IntArray = intArrayOf(0, 0, 1, -1, 1, 1, -1, -1)

    private val BUFFERS: ThreadLocal<BufferPool> = ThreadLocal.withInitial(::BufferPool)
    private fun bufferPool(): BufferPool {
        var pool = BUFFERS.get()
        if (pool == null) {
            pool = BufferPool()
            BUFFERS.set(pool)
        }
        return pool
    }
    private const val MAX_ANALYSIS_CACHE_ENTRIES: Int = 512
    private val ANALYSIS_CACHE = WeakHashMap<Bitmap, SourceAnalysis>()

    @JvmStatic
    fun clearCaches() {
        synchronized (ANALYSIS_CACHE) {
            ANALYSIS_CACHE.clear()
        }
    }

    private class BufferPool {
        @JvmField var src: IntArray? = null
        @JvmField var dst: IntArray? = null
        @JvmField var lumScratch: FloatArray? = null
        @JvmField var bfsQueue: IntArray? = null
        @JvmField var bfsDist: IntArray? = null
        @JvmField var lums: FloatArray = FloatArray(24 * 24)
        @JvmField var sats: FloatArray = FloatArray(24 * 24)
        @JvmField var hsv: FloatArray = FloatArray(3)
        @JvmField var anchorHsv: FloatArray = FloatArray(3)
        @JvmField var binWeight: LongArray = LongArray(12)
        @JvmField var binR: LongArray = LongArray(12)
        @JvmField var binG: LongArray = LongArray(12)
        @JvmField var binB: LongArray = LongArray(12)

        fun ensureSrc(len: Int): IntArray {
            val current = src
            if (current != null && current.size >= len) return current
            val grown = IntArray(len)
            src = grown
            return grown
        }

        fun ensureDst(len: Int): IntArray {
            val current = dst
            if (current != null && current.size >= len) return current
            val grown = IntArray(len)
            dst = grown
            return grown
        }

        fun ensureLum(len: Int): FloatArray {
            val current = lumScratch
            if (current != null && current.size >= len) return current
            val grown = FloatArray(len)
            lumScratch = grown
            return grown
        }

        fun ensureBfs(len: Int) {
            if ((bfsQueue?.size ?: -1) < len) bfsQueue = IntArray(len)
            if ((bfsDist?.size ?: -1) < len) bfsDist = IntArray(len)
        }

        fun resetBins() {
            Arrays.fill(binWeight, 0L)
            Arrays.fill(binR, 0L)
            Arrays.fill(binG, 0L)
            Arrays.fill(binB, 0L)
        }
    }

    /** Cached per-render icon statistics sampled once from the untransformed source Bitmap. */
    class SourceAnalysis(
        @JvmField val width: Int,
        @JvmField val height: Int,
        @JvmField val tintColor: Int,
        @JvmField val brandPlate: IntArray, // {isBrandColorPlate (0/1), topColor, bottomColor}
        @JvmField val darkClass: Int,
        @JvmField val lightTone: Boolean,
        @JvmField val lightShadow: Boolean,
        @JvmField val p10: Float,
        @JvmField val p50: Float,
        @JvmField val p90: Float,
        @JvmField val smallWhiteCutout: Boolean,
        @JvmField val largeWhiteGraphic: Boolean,
        @JvmField val recessDark: Boolean,
        @JvmField val hasTonalLayers: Boolean,
        @JvmField val minX: Float,
        @JvmField val maxX: Float,
        @JvmField val minY: Float,
        @JvmField val maxY: Float,
        @JvmField val optX: Float,
        @JvmField val optY: Float,
        @JvmField val hasOpticalBounds: Boolean,
    ) {
        fun opticalOffset(card: RectF, fgWidth: Float, fgHeight: Float): FloatArray {
            if (!hasOpticalBounds || width < 2 || height < 2 || fgWidth <= 0f || fgHeight <= 0f) {
                return floatArrayOf(0f, 0f)
            }
            val dxNorm = Math.max(-0.085f, Math.min(0.085f, 0.5f - optX))
            val dyNorm = Math.max(-0.075f, Math.min(0.075f, 0.5f - optY))
            var shiftX = dxNorm * fgWidth
            var shiftY = dyNorm * fgHeight
            val safeMargin = Math.min(card.width(), card.height()) * 0.08f
            val visLeft = card.centerX() + (minX - 0.5f) * fgWidth
            val visRight = card.centerX() + (maxX - 0.5f) * fgWidth
            val visTop = card.centerY() + (minY - 0.5f) * fgHeight
            val visBottom = card.centerY() + (maxY - 0.5f) * fgHeight
            if (shiftX > 0f) {
                shiftX = Math.min(shiftX, Math.max(0f, (card.right - safeMargin) - visRight))
            } else {
                shiftX = -Math.min(-shiftX, Math.max(0f, visLeft - (card.left + safeMargin)))
            }
            if (shiftY > 0f) {
                shiftY = Math.min(shiftY, Math.max(0f, (card.bottom - safeMargin) - visBottom))
            } else {
                shiftY = -Math.min(-shiftY, Math.max(0f, visTop - (card.top + safeMargin)))
            }
            return floatArrayOf(shiftX, shiftY)
        }
    }

    @JvmStatic
    fun analyze(source: Bitmap?): SourceAnalysis {
        return analyzeForPipeline(source, null)
    }

    @JvmStatic
    fun analyzeForPipeline(source: Bitmap?, srcPixelsReadyOut: BooleanArray?): SourceAnalysis {
        if (srcPixelsReadyOut != null && srcPixelsReadyOut.size > 0) srcPixelsReadyOut[0] = false
        val ceramic = intArrayOf(0, Color.WHITE, CERAMIC_BOTTOM)
        if (source == null || source.isRecycled()) {
            return SourceAnalysis(0, 0, FALLBACK_TINT, ceramic, DARK_FG_NONE,
                    false, false, 0f, 128f, 255f, false, false, false, false,
                    0f, 0f, 0f, 0f, 0.5f, 0.5f, false)
        }
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) {
            return SourceAnalysis(width, height, FALLBACK_TINT, ceramic, DARK_FG_NONE,
                    false, false, 0f, 128f, 255f, false, false, false, false,
                    0f, 0f, 0f, 0f, 0.5f, 0.5f, false)
        }
        synchronized (ANALYSIS_CACHE) {
            val cached: SourceAnalysis? = ANALYSIS_CACHE[source]
            if (cached != null && cached.width == width && cached.height == height) {
                return cached
            }
        }
        val pool = bufferPool()
        val len = width * height
        val pixels = pool.ensureSrc(len)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val result = analyzePixels(pixels, width, height, pool)
        synchronized (ANALYSIS_CACHE) {
            if (ANALYSIS_CACHE.size >= MAX_ANALYSIS_CACHE_ENTRIES) {
                ANALYSIS_CACHE.clear()
            }
            ANALYSIS_CACHE[source] = result
        }
        if (srcPixelsReadyOut != null && srcPixelsReadyOut.size > 0) srcPixelsReadyOut[0] = true
        return result
    }

    @JvmStatic
    private fun analyzePixels(pixels: IntArray, width: Int, height: Int, pool: BufferPool): SourceAnalysis {
        val ceramic = intArrayOf(0, Color.WHITE, CERAMIC_BOTTOM)
        pool.resetBins()
        val hsv = pool.hsv
        val lums = pool.lums
        val sats = pool.sats

        // 24x24 pass computes tint histogram, brand-plate uniformity, tonal spread, dark & light guards.
        val grid = 24
        var visible = 0
        var saturated = 0
        var lumCount = 0
        var dark68 = 0
        var dark60 = 0
        var vivid = 0
        var white = 0
        var brightWhite = 0
        var hueX = 0.0
        var hueY = 0.0
        var satSum = 0f
        var valSum = 0f

        for (row in 0 until grid) {
            val y = Math.min(height - 1, sampleCoordinate(row, height, grid))
            val rowOff = y * width
            for (col in 0 until grid) {
                val x = Math.min(width - 1, sampleCoordinate(col, width, grid))
                val pixel = pixels[rowOff + x]
                if (Color.alpha(pixel) < 96) continue
                visible++
                val lum = luminance(pixel)
                val ch = chroma(pixel)
                Color.colorToHSV(pixel, hsv)

                lums[lumCount] = lum
                sats[lumCount] = hsv[1]
                lumCount++

                if (lum < 68f) dark68++
                if (lum < 60f) dark60++
                if (ch > 80) vivid++
                if (lum > 200f && ch < 55) white++
                if (lum > 205f && ch < 50) brightWhite++

                if (hsv[1] >= 0.42f && hsv[2] >= 0.35f) {
                    saturated++
                    val angle = Math.toRadians(hsv[0].toDouble())
                    hueX += Math.cos(angle)
                    hueY += Math.sin(angle)
                    satSum += hsv[1]
                    valSum += hsv[2]
                }

                // Tint bin accumulation (12x12 equivalent weight across odd/even cells stays balanced).
                if ((row and 1) == 0 && (col and 1) == 0) {
                    if (!((lum > 220f && ch < 45) || (lum < 32f && ch < 30)) && ch >= 28) {
                        var bin = ((hsv[0] / 30f).toInt()) % 12
                        if (bin < 0) bin = 0
                        val w = (ch.toLong() * ch) / 64L + ch
                        pool.binWeight[bin] += w
                        pool.binR[bin] += Color.red(pixel).toLong() * w
                        pool.binG[bin] += Color.green(pixel).toLong() * w
                        pool.binB[bin] += Color.blue(pixel).toLong() * w
                    }
                }
            }
        }

        // Dominant tint from 12-bin histogram
        var best = -1
        var peakWeight = 0.toLong()
        for (i in 0 until 12) {
            if (pool.binWeight[i] > peakWeight) {
                peakWeight = pool.binWeight[i]
                best = i
            }
        }
        var tintColor = FALLBACK_TINT
        if (best >= 0 && peakWeight > 0) {
            var sumR = pool.binR[best]
            var sumG = pool.binG[best]
            var sumB = pool.binB[best]
            var totalW = peakWeight
            val prev = (best + 11) % 12
            val next = (best + 1) % 12
            val neighborFloor = peakWeight * 0.35
            if (pool.binWeight[prev] >= neighborFloor) {
                sumR += pool.binR[prev]
                sumG += pool.binG[prev]
                sumB += pool.binB[prev]
                totalW += pool.binWeight[prev]
            }
            if (pool.binWeight[next] >= neighborFloor) {
                sumR += pool.binR[next]
                sumG += pool.binG[next]
                sumB += pool.binB[next]
                totalW += pool.binWeight[next]
            }
            val avgR = (sumR / totalW).toInt()
            val avgG = (sumG / totalW).toInt()
            val avgB = (sumB / totalW).toInt()
            val max = Math.max(avgR, Math.max(avgG, avgB))
            val min = Math.min(avgR, Math.min(avgG, avgB))
            if (max - min >= 18) tintColor = Color.rgb(avgR, avgG, avgB)
        }

        // Brand plate classification
        var brandPlate = ceramic
        val concentration: Double = if (saturated > 0) Math.hypot(hueX, hueY) / saturated else 0.toDouble()
        val singleHue = saturated >= visible * 0.48f && concentration >= 0.88
        val tightGradient = saturated >= visible * 0.82f && concentration >= 0.82
        if (visible >= 20 && saturated >= 20 && (singleHue || tightGradient)) {
            val hue = ((Math.toDegrees(Math.atan2(hueY, hueX)) + 360) % 360).toFloat()
            val yellow = hue >= 38f && hue <= 68f
            val baseS = Math.min(0.92f, Math.max(0.46f, satSum / saturated * 1.06f))
            val baseV = Math.min((if (yellow) 0.94f else 0.90f), Math.max(0.66f, valSum / saturated))
            hsv[0] = (hue - 8f + 360f) % 360f
            hsv[1] = Math.max(0.28f, baseS * 0.90f)
            hsv[2] = Math.min(0.97f, baseV + 0.08f)
            val topCol = Color.HSVToColor(hsv)
            hsv[0] = (hue + 12f) % 360f
            hsv[1] = Math.min(0.96f, baseS * 1.08f)
            hsv[2] = Math.max(0.50f, baseV * 0.82f)
            val botCol = Color.HSVToColor(hsv)
            brandPlate = intArrayOf(1, topCol, botCol)
        }

        // Tonal percentiles + dark/light guards
        var p10 = 0f
        var p25 = 0f
        var p50 = 128f
        var p75 = 255f
        var p85 = 255f
        var p90 = 255f
        var sat50 = 0f
        var darkClass = DARK_FG_NONE
        var lightTone = false
        var lightShadow = false
        if (lumCount > 0) {
            Arrays.sort(lums, 0, lumCount)
            Arrays.sort(sats, 0, lumCount)
            p10 = lums[(lumCount * 0.10f).toInt()]
            p25 = lums[(lumCount * 0.25f).toInt()]
            p50 = lums[lumCount / 2]
            p75 = lums[(lumCount * 0.75f).toInt()]
            p85 = lums[(lumCount * 0.85f).toInt()]
            p90 = lums[(lumCount * 0.90f).toInt()]
            sat50 = sats[lumCount / 2]

            val darkFrac = dark60 / lumCount.toFloat()
            val whiteFrac = brightWhite / lumCount.toFloat()
            if (p50 < 116f && p85 < 142f && whiteFrac < 0.10f) darkClass = DARK_FG_UNIFORM
            else if (p50 < 88f && darkFrac >= 0.40f) {
                darkClass = if (whiteFrac >= 0.08f) DARK_FG_MIXED_MASCOT else DARK_FG_MIXED_ACCENT
            }
            lightTone = p50 >= 200f && p25 >= 170f && sat50 < 0.24f
            lightShadow = lightTone || p50 >= 190f || (p75 >= 225f && sat50 < 0.30f)
        }

        val smallWhiteCutout = white > 0 && white <= visible * 0.16f && vivid >= visible * 0.32f
        val largeWhiteGraphic = !smallWhiteCutout && white > visible * 0.16f && white <= visible * 0.42f && vivid >= visible * 0.35f
        val recessDark = !smallWhiteCutout && dark68 > 0 && dark68 <= visible * 0.28f && p50 >= 96f
        val hasTonalLayers = (p90 - p10) >= 42f

        // 32x32 alpha center-of-mass pass for optical centering (zero JNI getPixel calls)
        val og = 32
        var minX = 1f
        var maxX = 0f
        var minY = 1f
        var maxY = 0f
        var sumAlpha = 0.0
        var sumX = 0.0
        var sumY = 0.0
        for (row in 0 until og) {
            val y = Math.min(height - 1, sampleCoordinate(row, height, og))
            val rowOff = y * width
            val ny = (y + 0.5f) / height
            for (col in 0 until og) {
                val x = Math.min(width - 1, sampleCoordinate(col, width, og))
                val alpha = Color.alpha(pixels[rowOff + x])
                if (alpha < 24) continue
                val nx = (x + 0.5f) / width
                if (nx < minX) minX = nx
                if (nx > maxX) maxX = nx
                if (ny < minY) minY = ny
                if (ny > maxY) maxY = ny
                sumAlpha += alpha
                sumX += nx * alpha
                sumY += ny * alpha
            }
        }
        val hasOpt = sumAlpha > 0.0 && minX <= maxX && minY <= maxY
        val optX: Float = if (hasOpt) (0.5f * (minX + maxX) + 0.72f * ((sumX / sumAlpha).toFloat() - 0.5f * (minX + maxX))) else 0.5f
        val optY: Float = if (hasOpt) (0.5f * (minY + maxY) + 0.55f * ((sumY / sumAlpha).toFloat() - 0.5f * (minY + maxY))) else 0.5f

        return SourceAnalysis(width, height, tintColor, brandPlate, darkClass,
                lightTone, lightShadow, p10, p50, p90,
                smallWhiteCutout, largeWhiteGraphic, recessDark, hasTonalLayers,
                minX, maxX, minY, maxY, optX, optY, hasOpt)
    }

    @JvmStatic
    fun extractTintColor(source: Bitmap?): Int {
        return analyze(source).tintColor
    }

    @JvmStatic
    fun analyzeBrandPlate(source: Bitmap?): IntArray {
        return analyze(source).brandPlate
    }

    @JvmStatic
    fun sampleCoordinate(index: Int, length: Int, grid: Int): Int {
        return ((index + 0.5f) * length / grid).toInt()
    }

    @JvmStatic
    fun luminance(pixel: Int): Float {
        return 0.2126f * Color.red(pixel) + 0.7152f * Color.green(pixel) + 0.0722f * Color.blue(pixel)
    }

    @JvmStatic
    fun chroma(pixel: Int): Int {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b))
    }

    @JvmStatic
    fun smoothStep(low: Float, high: Float, value: Float): Float {
        val t = Math.max(0f, Math.min(1f, (value - low) / (high - low)))
        return t * t * (3f - 2f * t)
    }

    @JvmStatic
    fun limit(n: Int, lo: Int, hi: Int): Int {
        return Math.max(lo, Math.min(hi, n))
    }

    @JvmStatic
    fun withAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }

    @JvmStatic
    fun mixRgb(baseColor: Int, tintColor: Int, ratio: Float, alpha: Int): Int {
        val r = Math.round(Color.red(baseColor) * (1f - ratio) + Color.red(tintColor) * ratio)
        val g = Math.round(Color.green(baseColor) * (1f - ratio) + Color.green(tintColor) * ratio)
        val b = Math.round(Color.blue(baseColor) * (1f - ratio) + Color.blue(tintColor) * ratio)
        return Color.argb(alpha, r, g, b)
    }

    @JvmStatic
    fun mixArgb(c1: Int, c2: Int, ratio: Float): Int {
        val a = Math.round(Color.alpha(c1) * (1f - ratio) + Color.alpha(c2) * ratio)
        val r = Math.round(Color.red(c1) * (1f - ratio) + Color.red(c2) * ratio)
        val g = Math.round(Color.green(c1) * (1f - ratio) + Color.green(c2) * ratio)
        val b = Math.round(Color.blue(c1) * (1f - ratio) + Color.blue(c2) * ratio)
        return Color.argb(limit(a, 0, 255), limit(r, 0, 255), limit(g, 0, 255), limit(b, 0, 255))
    }

    @JvmStatic
    fun lightVector(angleDeg: Int): FloatArray {
        val rad = Math.toRadians(angleDeg.toDouble())
        return floatArrayOf(Math.sin(rad).toFloat(), (-Math.cos(rad)).toFloat())
    }

    @JvmStatic
    fun boostGlowColor(rawTint: Int): Int {
        val r = Color.red(rawTint)
        val g = Color.green(rawTint)
        val b = Color.blue(rawTint)
        val max = Math.max(r, Math.max(g, b))
        val min = Math.min(r, Math.min(g, b))
        if (max - min < 18) return 0xFF8CA8D2.toInt()
        val hsv = FloatArray(3)
        Color.colorToHSV(rawTint, hsv)
        hsv[1] = Math.max(0.75f, Math.min(1f, hsv[1] * 1.15f))
        hsv[2] = 0.92f
        return Color.HSVToColor(hsv)
    }

    @JvmStatic
    private fun isCancelled(cancelled: BooleanSupplier?, row: Int): Boolean {
        return cancelled != null && (row and 15) == 0 && cancelled.getAsBoolean()
    }

    @JvmStatic
    fun processForeground(
        source: Bitmap?,
        analysis: SourceAnalysis?,
        fgStyle: Int,
        isDarkPlate: Boolean,
        lightTone: Boolean,
        toneCfg: IconTone,
        lightAngle: Int,
        cancelled: BooleanSupplier?,
    ): Bitmap? {
        return processForeground(source, analysis, fgStyle, isDarkPlate, lightTone, toneCfg,
                lightAngle, cancelled, false)
    }

    @JvmStatic
    fun processForeground(
        source: Bitmap?,
        analysis: SourceAnalysis?,
        fgStyle: Int,
        isDarkPlate: Boolean,
        lightTone: Boolean,
        toneCfg: IconTone,
        lightAngle: Int,
        cancelled: BooleanSupplier?,
        srcPixelsReady: Boolean,
    ): Bitmap? {
        return processForeground(source, analysis, fgStyle, isDarkPlate, lightTone, toneCfg,
                lightAngle, (if (analysis != null) analysis.tintColor else FALLBACK_TINT), cancelled, srcPixelsReady)
    }

    @JvmStatic
    fun processForeground(
        source: Bitmap?,
        analysis: SourceAnalysis?,
        fgStyle: Int,
        isDarkPlate: Boolean,
        lightTone: Boolean,
        toneCfg: IconTone,
        lightAngle: Int,
        resolvedBrandTint: Int,
        cancelled: BooleanSupplier?,
        srcPixelsReady: Boolean,
    ): Bitmap? {
        return processForeground(source, analysis, fgStyle, isDarkPlate, lightTone, toneCfg,
                lightAngle, resolvedBrandTint, false, cancelled, srcPixelsReady)
    }

    @JvmStatic
    fun processForeground(
        source: Bitmap?,
        analysis: SourceAnalysis?,
        fgStyle: Int,
        isDarkPlate: Boolean,
        lightTone: Boolean,
        toneCfg: IconTone,
        lightAngle: Int,
        resolvedBrandTint: Int,
        isLightPlate: Boolean,
        cancelled: BooleanSupplier?,
        srcPixelsReady: Boolean,
    ): Bitmap? {
        if (source == null || source.isRecycled()) return source
        if (cancelled != null && cancelled.getAsBoolean()) return null

        val width = source.width
        val height = source.height
        val darkBranch = isDarkPlate && (fgStyle == IconTone.FG_ORIGINAL || fgStyle == IconTone.FG_AUTO)
        val doDarkLift = darkBranch && analysis!!.darkClass != DARK_FG_NONE
        val doLightTone = !darkBranch && lightTone
        val isOutlineStyle = fgStyle == IconTone.FG_OUTLINE_BRAND
                || fgStyle == IconTone.FG_OUTLINE_WHITE
                || fgStyle == IconTone.FG_OUTLINE_CUSTOM
        val isCraftStyle = fgStyle >= IconTone.FG_INK_OUTLINE && fgStyle <= IconTone.MAX_FG_STYLE
        val doFgStyle = !darkBranch && !lightTone && fgStyle > IconTone.FG_ORIGINAL
                && (!isOutlineStyle || (width >= 4 && height >= 4))
                && (!isCraftStyle || (width >= 3 && height >= 3))
        val doPreGrade = toneCfg.hasPreGrade()
        val doHarmony = toneCfg.colorHarmony > IconTone.HARMONY_NONE && toneCfg.colorHarmonyStrength > 0
                && (fgStyle == IconTone.FG_ORIGINAL || fgStyle == IconTone.FG_AUTO
                || fgStyle == IconTone.FG_TINTED_GLASS || fgStyle == IconTone.FG_DEBOSSED
                || fgStyle == IconTone.FG_INK_OUTLINE || fgStyle == IconTone.FG_STICKER_BORDER
                || fgStyle == IconTone.FG_MINIMAL_IOS18 || fgStyle == IconTone.FG_VOXEL_Y2K
                || fgStyle == IconTone.FG_SDF_RELIGHT || fgStyle == IconTone.FG_EXTRUDE_3D
                || fgStyle == IconTone.FG_CEL_GOUACHE
                || (fgStyle == IconTone.FG_LIQUID_GLASS && toneCfg.colorHarmony != IconTone.HARMONY_WALLPAPER))
        val doEmboss = toneCfg.fgEmboss > 0 && fgStyle < IconTone.FG_LINE_NEON && width >= 3 && height >= 3
        if (!doPreGrade && !doDarkLift && !doLightTone && !doFgStyle && !doHarmony && !doEmboss) {
            return source
        }

        val len = width * height
        val pool = bufferPool()
        val srcPixels: IntArray
        val readyPixels = if (srcPixelsReady) pool.src else null
        if (readyPixels != null && readyPixels.size >= len) {
            srcPixels = readyPixels
        } else {
            srcPixels = pool.ensureSrc(len)
            source.getPixels(srcPixels, 0, width, 0, 0, width, height)
        }
        var cur = srcPixels
        var alt = pool.ensureDst(len)
        var modified = false

        // Stage 0: Non-destructive pre-process grading BEFORE any stylization / harmony / emboss.
        if (doPreGrade) {
            if (!DesignerStylizeEngine.applyPreProcessPixels(cur, alt, len,
                    toneCfg.brightness, toneCfg.warmth, toneCfg.saturation,
                    toneCfg.contrast, toneCfg.preShadows, cancelled)) return null
            val swap = cur
            cur = alt
            alt = swap
            modified = true
        }

        val hasStage1Fx = doDarkLift || doLightTone || doFgStyle || doHarmony || doEmboss
        var preGradedSnapshot: IntArray? = null
        if (hasStage1Fx && toneCfg.effectMix < IconTone.DEFAULT_EFFECT_MIX) {
            preGradedSnapshot = IntArray(len)
            System.arraycopy(cur, 0, preGradedSnapshot, 0, len)
        }

        // Run color harmony BEFORE geometric/lighting crafts so speculars, extrusions & ink lines stay crisp.
        val harmonyBeforeCraft = doHarmony && (
                fgStyle == IconTone.FG_SDF_RELIGHT
                || fgStyle == IconTone.FG_EXTRUDE_3D
                || fgStyle == IconTone.FG_CEL_GOUACHE
                || fgStyle == IconTone.FG_LIQUID_GLASS
                || fgStyle == IconTone.FG_INK_OUTLINE
                || fgStyle == IconTone.FG_STICKER_BORDER)
        if (harmonyBeforeCraft) {
            if (!applyColorHarmonyPixels(cur, alt, len, toneCfg.colorHarmony,
                    toneCfg.colorHarmonyStrength, toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, pool, cancelled)) return null
            val swap = cur
            cur = alt
            alt = swap
            modified = true
        }

        if (doDarkLift) {
            if (!liftDarkPixels(cur, alt, len, analysis!!, cancelled)) return null
            val swap = cur
            cur = alt
            alt = swap
            modified = true
        } else if (doLightTone) {
            if (!toneLightPixels(cur, alt, len, pool.hsv, cancelled)) return null
            val swap = cur
            cur = alt
            alt = swap
            modified = true
        } else if (doFgStyle) {
            if (isOutlineStyle) {
                if (!extractWireframePixels(cur, alt, width, height, fgStyle,
                        toneCfg.fgTint, toneCfg.fgCustomColor, pool.hsv, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_INK_OUTLINE) {
                if (!applyInkOutlinePixels(cur, alt, width, height, toneCfg.fgTint, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_METAL_RELIEF) {
                if (!applyMetalReliefPixels(cur, alt, width, height, toneCfg.fgCustomColor,
                        toneCfg.fgSecondaryColor, lightAngle, toneCfg.fgTint, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_DEBOSSED) {
                if (!applyDebossedPixels(cur, alt, width, height, lightAngle, toneCfg.fgTint, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_PHOSPHOR) {
                if (!applyPhosphorPixels(cur, alt, width, height, analysis!!, toneCfg.fgTint, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_LINE_NEON) {
                val neonHint: Int = if (toneCfg.brandHint != 0) toneCfg.brandHint else resolvedBrandTint
                if (!applyLineNeonPixels(cur, alt, width, height, neonHint, toneCfg, isLightPlate, lightAngle, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_DUOTONE_REMAP) {
                if (!applyDuotoneRemapPixels(cur, alt, width, height,
                        toneCfg.fgSecondaryColor, toneCfg.fgCustomColor, toneCfg.fgTint, toneCfg.fgEmboss, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_METAL_REMAP) {
                if (!applyMetalRemapPixels(cur, alt, width, height,
                        toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, toneCfg.fgTint, toneCfg.fgEmboss, lightAngle, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_ACCENT_REMAP) {
                if (!applyAccentRemapPixels(cur, alt, width, height,
                        toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, toneCfg.fgTint, toneCfg.fgEmboss, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_STICKER_BORDER) {
                if (!applyStickerBorderPixels(cur, alt, width, height, toneCfg, lightAngle, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_DOT_MATRIX) {
                if (!applyDotMatrixPixels(cur, alt, width, height, toneCfg, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_MINIMAL_IOS18) {
                if (!applyMinimalIos18Pixels(cur, alt, width, height, toneCfg, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_VOXEL_Y2K) {
                if (!applyVoxelY2kPixels(cur, alt, width, height, toneCfg, pool, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_SDF_RELIGHT) {
                if (!DesignerStylizeEngine.applySdfRelightPixels(cur, alt, width, height, toneCfg, lightAngle, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_EXTRUDE_3D) {
                if (!DesignerStylizeEngine.applyExtrude3DPixels(cur, alt, width, height, toneCfg, lightAngle, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_CEL_GOUACHE) {
                if (!DesignerStylizeEngine.applyCelGouachePixels(cur, alt, width, height, toneCfg, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_RISOGRAPH) {
                if (!DesignerStylizeEngine.applyRisographPixels(cur, alt, width, height, toneCfg, lightAngle, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_HALFTONE_DITHER) {
                if (!DesignerStylizeEngine.applyHalftoneDitherPixels(cur, alt, width, height, toneCfg, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_GRADIENT_MAP) {
                if (!DesignerStylizeEngine.applyGradientMapPixels(cur, alt, width, height, toneCfg, lightAngle, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_LIQUID_GLASS) {
                if (!DesignerStylizeEngine.applyLiquidGlassPixels(cur, alt, width, height, toneCfg, lightAngle, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else if (fgStyle == IconTone.FG_NEON_GLASS) {
                if (!DesignerStylizeEngine.applyNeonGlassPixels(cur, alt, width, height, toneCfg, lightAngle, cancelled)) return null
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            } else {
                if (!transformPixels(cur, alt, width, height, analysis!!, fgStyle,
                        toneCfg.fgTint, toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, lightAngle, cancelled)) {
                    return null
                }
                val swap = cur
                cur = alt
                alt = swap
                modified = true
            }
        }

        if (doHarmony && !harmonyBeforeCraft) {
            if (!applyColorHarmonyPixels(cur, alt, len, toneCfg.colorHarmony,
                    toneCfg.colorHarmonyStrength, toneCfg.fgCustomColor, toneCfg.fgSecondaryColor, pool, cancelled)) return null
            val swap = cur
            cur = alt
            alt = swap
            modified = true
        }

        if (doEmboss) {
            if (!applyEmbossPixels(cur, alt, width, height, toneCfg.fgEmboss, lightAngle, cancelled)) return null
            val swap = cur
            cur = alt
            alt = swap
            modified = true
        }

        if (preGradedSnapshot != null) {
            DesignerStylizeEngine.blendWithMix(preGradedSnapshot, cur, alt, len, toneCfg.effectMix)
            val swap = cur
            cur = alt
            alt = swap
            modified = true
        }

        if (!modified) return source
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(cur, 0, width, 0, 0, width, height)
        return result
    }

    @JvmStatic
    fun transformForeground(
        source: Bitmap?,
        effFgStyle: Int,
        fgTint: Int,
        fgCustomColor: Int,
        fgSecondaryColor: Int,
        lightAngle: Int,
    ): Bitmap? {
        if (effFgStyle <= IconTone.FG_ORIGINAL || source == null || source.isRecycled()) return source
        val analysis = analyze(source)
        val cfg = IconTone(0, 0, 100, 0, IconTone.DEFAULT_SCALE, false, false,
                effFgStyle, fgCustomColor, IconTone.DEFAULT_FG_OPACITY, fgTint,
                0, 0, IconTone.FG_SHADOW_AUTO, lightAngle,
                fgSecondaryColor, IconTone.HARMONY_NONE, 0)
        val out = processForeground(source, analysis, effFgStyle, false, false, cfg, lightAngle, null)
        return if (out == null) source else out
    }

    @JvmStatic
    private fun transformPixels(
        srcPixels: IntArray,
        outPixels: IntArray,
        width: Int,
        height: Int,
        analysis: SourceAnalysis,
        effFgStyle: Int,
        fgTint: Int,
        fgCustomColor: Int,
        fgSecondaryColor: Int,
        lightAngle: Int,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val tintFactor = limit(fgTint, 0, 100) / 100f
        val lv = lightVector(lightAngle)
        val gradDenom = Math.max(1f, (Math.abs(lv[0]) * width + Math.abs(lv[1]) * height))
        val span = Math.max(1f, analysis.p90 - analysis.p10)
        val darkHigh = Math.min(72f, analysis.p50 - 28f)
        val darkLow = Math.max(8f, darkHigh - 44f)
        val seamStep = Math.max(1, Math.round(Math.min(width, height) * 0.008f))
        val depth = 1f - 0.55f * tintFactor
        val baseCustom = withAlpha(fgCustomColor, 255)
        val baseSecondary = withAlpha(fgSecondaryColor, 255)

        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val sheen = y / Math.max(1, height - 1).toFloat()
            val tintPearl = Color.rgb(242 - Math.round(sheen * 15), 249 - Math.round(sheen * 10), 255)
            val rowStart = y * width
            for (x in 0 until width) {
                val index = rowStart + x
                val pixel = srcPixels[index]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    outPixels[index] = 0
                    continue
                }
                if (effFgStyle == IconTone.FG_TINTED_GLASS) {
                    val mixRatio = 0.14f + 0.72f * tintFactor
                    val alphaScale = 0.76f + 0.20f * tintFactor
                    outPixels[index] = mixRgb(tintPearl, pixel, mixRatio, Math.round(alpha * alphaScale))
                    continue
                }
                val lightness = luminance(pixel)
                var tone: Float = if (analysis.hasTonalLayers) Math.max(0f, Math.min(1f, (lightness - analysis.p10) / span)) else smoothStep(35f, 230f, lightness)
                if (analysis.largeWhiteGraphic) {
                    tone = 0.18f + 0.82f * tone
                }
                var cutout = 1f
                if (analysis.recessDark) {
                    val darkCut = 1f - smoothStep(darkLow, Math.max(darkLow + 20f, darkHigh), lightness)
                    cutout *= 1f - 0.88f * darkCut
                }
                if (analysis.smallWhiteCutout) {
                    val minChannel = Math.min(Color.red(pixel), Math.min(Color.green(pixel), Color.blue(pixel)))
                    val whiteMark = smoothStep(175f, 238f, minChannel.toFloat())
                    cutout *= 1f - 0.82f * whiteMark
                }
                if (alpha >= 160) {
                    var maxJump = 0f
                    val r0 = Color.red(pixel)
                    val g0 = Color.green(pixel)
                    val b0 = Color.blue(pixel)
                    for (sd in 0 until 4) {
                        val nx = x + CARDINAL_DIR_X[sd] * seamStep
                        val ny = y + CARDINAL_DIR_Y[sd] * seamStep
                        if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue
                        val np = srcPixels[ny * width + nx]
                        if (Color.alpha(np) >= 160) {
                            val dr = Math.abs(r0 - Color.red(np))
                            val dg = Math.abs(g0 - Color.green(np))
                            val db = Math.abs(b0 - Color.blue(np))
                            val meanDiff = (dr + dg + db) / (3f * 255f)
                            val maxChDiff = Math.max(dr, Math.max(dg, db)) / 255f
                            val diff = Math.max(meanDiff, maxChDiff * 0.72f)
                            if (diff > maxJump) maxJump = diff
                        }
                    }
                    if (maxJump > 0.11f) {
                        val seam = smoothStep(0.11f, 0.28f, maxJump)
                        cutout *= 1f - ((if (analysis.largeWhiteGraphic) (0.68f * depth + 0.22f) else (0.58f * depth + 0.18f))) * seam
                    }
                }
                cutout = Math.max(0.06f, Math.min(1f, cutout))
                if (effFgStyle == IconTone.FG_DUOTONE) {
                    val gx = (x - width * 0.5f) * (-lv[0])
                    val gy = (y - height * 0.5f) * (-lv[1])
                    val g = Math.max(0f, Math.min(1f, 0.5f + (gx + gy) / gradDenom))
                    val baseGrad = mixArgb(baseCustom, baseSecondary, g)
                    val bodyOp: Float = if (analysis.hasTonalLayers) (0.90f + 0.10f * tone) else 1f
                    val shaded: Int = if (tone < 0.5f) mixRgb(baseGrad, 0x0A1220, (0.5f - tone) * 0.52f * depth, 255) else mixRgb(baseGrad, Color.WHITE, (tone - 0.5f) * 0.60f * depth, 255)
                    outPixels[index] = withAlpha(shaded, Math.round(alpha * bodyOp * cutout))
                } else if (effFgStyle == IconTone.FG_MONO_CUSTOM) {
                    val bodyOp: Float = if (analysis.hasTonalLayers) (0.90f + 0.10f * tone) else 1f
                    val shaded: Int = if (tone < 0.5f) mixRgb(baseCustom, 0x0A1220, (0.5f - tone) * 0.62f * depth, 255) else mixRgb(baseCustom, Color.WHITE, (tone - 0.5f) * 0.68f * depth, 255)
                    outPixels[index] = withAlpha(shaded, Math.round(alpha * bodyOp * cutout))
                } else if (effFgStyle == IconTone.FG_MONO_CHARCOAL) {
                    val bodyOp: Float = if (analysis.hasTonalLayers) (0.90f + 0.10f * (1f - tone)) else 1f
                    val shaded = mixRgb(CHARCOAL, 0x6A768C, tone * 0.88f * depth, 255)
                    outPixels[index] = withAlpha(shaded, Math.round(alpha * bodyOp * cutout))
                } else if (effFgStyle == IconTone.FG_MONO_WHITE) {
                    val bodyOp: Float = if (analysis.hasTonalLayers) (0.68f + 0.32f * tone) else 1f
                    val whiteMix = Math.max(0f, Math.min(1f, 1f - (1f - tone) * 0.72f * depth))
                    val shaded = mixRgb(0xC8D6E8, Color.WHITE, whiteMix, 255)
                    outPixels[index] = withAlpha(shaded, Math.round(alpha * bodyOp * cutout))
                } else {
                    val baseOp = 0.76f + 0.20f * tintFactor
                    val bodyOp: Float = if (analysis.hasTonalLayers) (baseOp + (1f - baseOp) * smoothStep(0f, 1f, tone)) else 1f
                    val spread = 0.5f + tintFactor
                    val pearl = limit(Math.round(255 - (44 * (1f - tone) + 8 * sheen) * spread), 184, 255)
                    outPixels[index] = Color.argb(Math.round(alpha * bodyOp * cutout), pearl,
                            Math.min(255, pearl + 3), Math.min(255, pearl + 7))
                }
            }
        }
        return true
    }

    @JvmStatic
    private fun liftDarkPixels(
        src: IntArray,
        dst: IntArray,
        len: Int,
        analysis: SourceAnalysis,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val pool = bufferPool()
        val hsv = pool.hsv
        if (analysis.darkClass == DARK_FG_MIXED_MASCOT) {
            for (i in 0 until len) {
                if ((i and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
                val pixel = src[i]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[i] = 0
                    continue
                }
                val lum = luminance(pixel)
                if (lum < 44f) {
                    Color.colorToHSV(pixel, hsv)
                    if (hsv[1] < 0.36f) {
                        val w = 1f - smoothStep(18f, 44f, lum)
                        if (w > 0.01f) {
                            dst[i] = mixRgb(pixel, 0xFF28303E.toInt(), 0.18f * w, alpha)
                            continue
                        }
                    }
                }
                dst[i] = pixel
            }
            return true
        }
        val mixedDark = analysis.darkClass == DARK_FG_MIXED_ACCENT
        val lift = Math.max(0.26f, Math.min(0.78f, (168f - analysis.p50) / Math.max(1f, 255f - analysis.p50)))
        val silverLift = Math.min(0.88f, lift + 0.22f)
        for (i in 0 until len) {
            if ((i and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val pixel = src[i]
            val alpha = Color.alpha(pixel)
            if (alpha == 0) {
                dst[i] = 0
                continue
            }
            val w: Float = if (mixedDark) (1f - smoothStep(48f, 132f, luminance(pixel))) else 1f
            if (w <= 0.01f) {
                dst[i] = pixel
                continue
            }
            Color.colorToHSV(pixel, hsv)
            val silverW = 1f - smoothStep(0.22f, 0.50f, hsv[1])
            val silverColor = mixRgb(pixel, 0xFFE2ECF8.toInt(), silverLift * w, alpha)
            var hueColor = pixel
            if (hsv[2] < 0.96f) {
                hsv[2] = Math.min(0.96f, hsv[2] + (1f - hsv[2]) * lift * w)
                hsv[1] = Math.min(1f, hsv[1] * (1f - 0.10f * w))
                hueColor = withAlpha(Color.HSVToColor(hsv), alpha)
            }
            dst[i] = mixRgb(hueColor, silverColor, silverW, alpha)
        }
        return true
    }

    @JvmStatic
    private fun toneLightPixels(
        src: IntArray,
        dst: IntArray,
        len: Int,
        hsv: FloatArray,
        cancelled: BooleanSupplier?,
    ): Boolean {
        for (i in 0 until len) {
            if ((i and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val pixel = src[i]
            val alpha = Color.alpha(pixel)
            if (alpha == 0) {
                dst[i] = 0
                continue
            }
            val lum = luminance(pixel)
            if (lum > 150f) {
                Color.colorToHSV(pixel, hsv)
                if (hsv[1] < 0.30f) {
                    val toneRatio = Math.max(0.35f, Math.min(0.72f, (lum - 140f) / 115f))
                    dst[i] = mixRgb(pixel, 0xFF3E4C63.toInt(), toneRatio, alpha)
                    continue
                }
            }
            dst[i] = pixel
        }
        return true
    }

    @JvmStatic
    private fun extractWireframePixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        fgStyle: Int,
        fgTint: Int,
        fgCustomColor: Int,
        hsv: FloatArray,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val tintFactor = limit(fgTint, 0, 100) / 100f
        val radius = Math.max(1, Math.min(6, Math.round(Math.min(width, height) * (0.013f + 0.020f * tintFactor))))
        val diag = Math.max(1, Math.round(radius * 0.71f))
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val rowStart = y * width
            for (x in 0 until width) {
                val index = rowStart + x
                val pixel = src[index]
                val alpha = Color.alpha(pixel)
                if (alpha < 20) {
                    dst[index] = 0
                    continue
                }
                var maxAlphaDiff = 0
                var maxColorDiff = 0f
                val r0 = Color.red(pixel)
                val g0 = Color.green(pixel)
                val b0 = Color.blue(pixel)
                for (d in 0 until 8) {
                    val step: Int = if (d < 4) radius else diag
                    val nx = x + OCT_DIR_X[d] * step
                    val ny = y + OCT_DIR_Y[d] * step
                    val nPixel: Int = if (nx < 0 || nx >= width || ny < 0 || ny >= height) 0 else src[ny * width + nx]
                    val nAlpha = Color.alpha(nPixel)
                    val aDiff = Math.abs(alpha - nAlpha)
                    if (aDiff > maxAlphaDiff) maxAlphaDiff = aDiff
                    if (nAlpha >= 140 && alpha >= 140) {
                        val dr = Math.abs(r0 - Color.red(nPixel))
                        val dg = Math.abs(g0 - Color.green(nPixel))
                        val db = Math.abs(b0 - Color.blue(nPixel))
                        val meanDiff = (dr + dg + db) / (3f * 255f)
                        val maxChDiff = Math.max(dr, Math.max(dg, db)) / 255f
                        val cDiff = Math.max(meanDiff, maxChDiff * 0.78f)
                        if (cDiff > maxColorDiff) maxColorDiff = cDiff
                    }
                }
                val alphaEdge = smoothStep(48f, 180f, maxAlphaDiff.toFloat())
                val colorEdge: Float = if (maxColorDiff > 0.13f) smoothStep(0.13f, 0.27f, maxColorDiff) * 0.96f else 0f
                val edge = Math.max(alphaEdge, colorEdge)
                if (edge <= 0.04f) {
                    dst[index] = 0
                    continue
                }
                var outColor: Int
                if (fgStyle == IconTone.FG_OUTLINE_WHITE) {
                    outColor = 0xFFF4FAFF.toInt()
                } else if (fgStyle == IconTone.FG_OUTLINE_CUSTOM) {
                    outColor = mixRgb(fgCustomColor, Color.WHITE, 0.14f, 255)
                } else {
                    Color.colorToHSV(pixel, hsv)
                    if (hsv[1] < 0.18f && hsv[2] < 0.55f) {
                        outColor = 0xFFE6EFFB.toInt()
                    } else {
                        hsv[1] = Math.min(1f, hsv[1] * 1.14f)
                        hsv[2] = Math.max(0.88f, hsv[2])
                        outColor = Color.HSVToColor(hsv)
                        val outLum = luminance(outColor)
                        if (outLum < 178f) {
                            val lift = Math.max(0f, Math.min(0.50f, (178f - outLum) / 195f))
                            outColor = mixRgb(outColor, Color.WHITE, lift, 255)
                        }
                    }
                }
                dst[index] = withAlpha(outColor, limit(Math.round(edge * 255f), 0, 255))
            }
        }
        return true
    }

    @JvmStatic
    private fun applyEmbossPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        fgEmboss: Int,
        lightAngle: Int,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val lv = lightVector(lightAngle)
        val step = Math.max(1, Math.round(Math.min(width, height) * 0.011f))
        var dx = Math.round(lv[0] * step)
        var dy = Math.round(lv[1] * step)
        if (dx == 0 && dy == 0) {
            dx = if (lv[0] >= 0) step else -step
            dy = if (lv[1] >= 0) step else -step
        }
        val strength = limit(fgEmboss, 0, 100) / 100f
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val yPos = limit(y + dy, 0, height - 1) * width
            val yNeg = limit(y - dy, 0, height - 1) * width
            val rowStart = y * width
            for (x in 0 until width) {
                val index = rowStart + x
                val pixel = src[index]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[index] = 0
                    continue
                }
                val xPos = limit(x + dx, 0, width - 1)
                val xNeg = limit(x - dx, 0, width - 1)
                val pLit = src[yPos + xPos]
                val pDark = src[yNeg + xNeg]
                val aLit = Color.alpha(pLit) / 255f
                val aDark = Color.alpha(pDark) / 255f
                val lLit = luminance(pLit) / 255f * aLit
                val lDark = luminance(pDark) / 255f * aDark
                val edgeDiff = (aDark - aLit) * 0.90f + (lDark - lLit) * 0.35f
                if (Math.abs(edgeDiff) < 0.02f) {
                    dst[index] = pixel
                    continue
                }
                var r = Color.red(pixel)
                var g = Color.green(pixel)
                var b = Color.blue(pixel)
                var outA = alpha
                if (edgeDiff > 0f) {
                    val amt = Math.min(0.76f, edgeDiff * strength * 0.78f)
                    r = Math.round(r + (255 - r) * amt)
                    g = Math.round(g + (255 - g) * amt)
                    b = Math.round(b + (255 - b) * amt)
                    outA = limit(Math.round(alpha + (255 - alpha) * amt * 0.55f), 0, 255)
                } else {
                    val amt = Math.min(0.62f, -edgeDiff * strength * 0.62f)
                    r = Math.round(r * (1f - amt) + 12 * amt)
                    g = Math.round(g * (1f - amt) + 22 * amt)
                    b = Math.round(b * (1f - amt) + 42 * amt)
                }
                dst[index] = Color.argb(outA, limit(r, 0, 255), limit(g, 0, 255), limit(b, 0, 255))
            }
        }
        return true
    }

    @JvmStatic
    private fun applyColorHarmonyPixels(
        src: IntArray,
        dst: IntArray,
        len: Int,
        mode: Int,
        strengthPct: Int,
        anchorColor: Int,
        secondaryColor: Int,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val s = limit(strengthPct, 0, 100) / 100f
        val hsv = pool.hsv
        val anchorHsv = pool.anchorHsv
        if (mode == IconTone.HARMONY_WALLPAPER || mode == IconTone.HARMONY_HUE_SHIFT) {
            Color.colorToHSV(withAlpha(anchorColor, 255), anchorHsv)
        }
        val shadowTint = withAlpha(anchorColor, 255)
        val highlightTint = withAlpha(secondaryColor, 255)
        for (i in 0 until len) {
            if ((i and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val pixel = src[i]
            val alpha = Color.alpha(pixel)
            if (alpha == 0) {
                dst[i] = 0
                continue
            }
            var out: Int
            when (mode) {
                IconTone.HARMONY_FILM -> {
                    val lum = luminance(pixel) / 255f
                    val toned = mixRgb(pixel, (if (lum < 0.45f) 0xFF1F3B4D.toInt() else 0xFFFFF0D4.toInt()), 0.22f * s, 255)
                    Color.colorToHSV(toned, hsv)
                    hsv[1] *= (1f - 0.26f * s)
                    hsv[2] = Math.min(0.96f, hsv[2] + (0.04f - lum * 0.02f) * s)
                    out = withAlpha(Color.HSVToColor(hsv), alpha)
                }
                IconTone.HARMONY_MORANDI -> {
                    Color.colorToHSV(pixel, hsv)
                    hsv[1] = hsv[1] * (1f - 0.48f * s)
                    hsv[2] = hsv[2] + (0.82f - hsv[2]) * 0.24f * s
                    val base = Color.HSVToColor(hsv)
                    out = mixRgb(base, 0xFFE6DED8.toInt(), 0.20f * s, alpha)
                }
                IconTone.HARMONY_WARM_AUTUMN -> {
                    // Dampen hue pull near 212° (opposite 32°) to prevent ±180° branch-cut green speckles on blue icons
                    Color.colorToHSV(pixel, hsv)
                    val diff = shortestHueDelta(hsv[0], 32f)
                    val antipodeFade = Math.max(0f, Math.min(1f, (180f - Math.abs(diff)) / 24f))
                    hsv[0] = (hsv[0] + diff * 0.42f * s * antipodeFade + 360f) % 360f
                    hsv[1] = Math.min(1f, hsv[1] * (1f - 0.14f * s - 0.24f * s * (1f - antipodeFade)))
                    out = mixRgb(Color.HSVToColor(hsv), 0xFFE6A15C.toInt(), 0.22f * s, alpha)
                }
                IconTone.HARMONY_CYBER_COOL -> {
                    Color.colorToHSV(pixel, hsv)
                    val targetHue: Float = if (hsv[0] > 235f || hsv[0] < 35f) 278f else 196f
                    val diff = shortestHueDelta(hsv[0], targetHue)
                    hsv[0] = (hsv[0] + diff * 0.46f * s + 360f) % 360f
                    hsv[1] = Math.min(1f, hsv[1] * (1f + 0.08f * s))
                    out = mixRgb(Color.HSVToColor(hsv), 0xFF38BDF8.toInt(), 0.14f * s, alpha)
                }
                IconTone.HARMONY_WALLPAPER -> {
                    Color.colorToHSV(pixel, hsv)
                    val diff = shortestHueDelta(hsv[0], anchorHsv[0])
                    hsv[0] = (hsv[0] + diff * 0.45f * s + 360f) % 360f
                    hsv[1] = hsv[1] * (1f - 0.18f * s) + anchorHsv[1] * 0.18f * s
                    out = withAlpha(Color.HSVToColor(hsv), alpha)
                }
                IconTone.HARMONY_FUJI_CC -> {
                    // Fuji Classic Chrome: cool muted slate shadows + slightly crisp reds/greens
                    val lum = luminance(pixel) / 255f
                    val toned = mixRgb(pixel, (if (lum < 0.45f) 0xFF1F3640.toInt() else 0xFFEBF0EA.toInt()), 0.20f * s, 255)
                    Color.colorToHSV(toned, hsv)
                    hsv[1] *= (1f - 0.22f * s)
                    if (hsv[0] > 10f && hsv[0] < 50f) hsv[1] *= (1f - 0.10f * s)
                    hsv[2] = Math.min(0.95f, hsv[2] + (0.03f - 0.04f * (1f - lum)) * s)
                    out = withAlpha(Color.HSVToColor(hsv), alpha)
                }
                IconTone.HARMONY_KODAK_GOLD -> {
                    // Kodak Gold 200: nostalgic amber warmth + creamy sunlit highlights
                    val lum = luminance(pixel) / 255f
                    val toned = mixRgb(pixel, (if (lum > 0.55f) 0xFFFFEBBE.toInt() else 0xFF5A391A.toInt()), 0.22f * s, 255)
                    Color.colorToHSV(toned, hsv)
                    hsv[0] = (hsv[0] + shortestHueDelta(hsv[0], 42f) * 0.16f * s + 360f) % 360f
                    hsv[1] = Math.min(1f, hsv[1] * (1f + 0.06f * s))
                    out = withAlpha(Color.HSVToColor(hsv), alpha)
                }
                IconTone.HARMONY_MATCHA_MILK -> {
                    // Matcha Milk: airy soft sage-cream calm palette
                    Color.colorToHSV(pixel, hsv)
                    hsv[1] *= (1f - 0.44f * s)
                    hsv[2] = hsv[2] + (0.86f - hsv[2]) * 0.28f * s
                    out = mixRgb(Color.HSVToColor(hsv), 0xFFD9E6D0.toInt(), 0.28f * s, alpha)
                }
                IconTone.HARMONY_NOIR_CHROME -> {
                    // High-contrast Leica silver-gelatin monochrome
                    val lum = luminance(pixel) / 255f
                    val curved = smoothStep(0.08f, 0.90f, lum)
                    val g = limit(Math.round(curved * 255f), 0, 255)
                    val mono = Color.rgb(g, g, limit(Math.round(g * 1.02f), 0, 255))
                    out = mixRgb(pixel, mono, s, alpha)
                }
                IconTone.HARMONY_NEON_VAPOR -> {
                    // Vaporwave split-tone: magenta highlights / electric cyan shadows
                    val lum = luminance(pixel) / 255f
                    val split: Int = if (lum > 0.52f) 0xFFF472B6.toInt() else 0xFF22D3EE.toInt()
                    Color.colorToHSV(pixel, hsv)
                    hsv[1] = Math.min(1f, hsv[1] * (1f + 0.18f * s))
                    out = mixRgb(Color.HSVToColor(hsv), split, 0.28f * s, alpha)
                }
                IconTone.HARMONY_NOTHING_RED -> {
                    // Selective red accent (#FF3B30) + crisp silver monochrome elsewhere
                    Color.colorToHSV(pixel, hsv)
                    val warmRed = (hsv[0] <= 34f || hsv[0] >= 316f) && hsv[1] >= 0.34f && hsv[2] >= 0.26f
                    if (warmRed) {
                        out = mixRgb(pixel, 0xFFFF3B30.toInt(), 0.72f * s, alpha)
                    } else {
                        val lum = luminance(pixel) / 255f
                        val g = limit(Math.round(smoothStep(0.08f, 0.90f, lum) * 255f), 0, 255)
                        out = mixRgb(pixel, Color.rgb(g, g, g), 0.92f * s, alpha)
                    }
                }
                IconTone.HARMONY_SPLIT_TONE -> {
                    // Dual-tone shadow / highlight tinting preserving icon legibility
                    val lum = luminance(pixel) / 255f
                    val shadowW = 1f - smoothStep(0.16f, 0.68f, lum)
                    val highW = smoothStep(0.30f, 0.86f, lum)
                    val toned = mixRgb(pixel, shadowTint, shadowW * 0.44f * s, 255)
                    out = mixRgb(toned, highlightTint, highW * 0.44f * s, alpha)
                }
                IconTone.HARMONY_HUE_SHIFT -> {
                    // Global hue rotation (stored in anchorHsv[0], preserving neutral whites/blacks)
                    Color.colorToHSV(pixel, hsv)
                    if (hsv[1] > 0.04f) {
                        hsv[0] = (hsv[0] + anchorHsv[0]) % 360f
                        out = mixRgb(pixel, Color.HSVToColor(hsv), s, alpha)
                    } else {
                        out = pixel
                    }
                }
                else -> out = pixel
            }
            dst[i] = out
        }
        return true
    }

    @JvmStatic
    private fun applyInkOutlinePixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        fgTint: Int,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val t = limit(fgTint, 0, 100) / 100f
        val radius = Math.max(1, Math.min(6, Math.round(Math.min(width, height) * (0.014f + 0.022f * t))))
        val rSq = radius * radius
        val aaBand = Math.max(0.9f, radius * 0.30f)
        val maxDist = radius + aaBand
        val inkRgb = 0x111318
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val y0 = Math.max(0, y - radius - 1)
            val y1 = Math.min(height - 1, y + radius + 1)
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val pixel = src[idx]
                val alpha = Color.alpha(pixel)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                var fgOut = 0
                if (alpha > 0) {
                    val mean = (r + g + b) / 3f
                    var rf = mean + (r - mean) * 1.16f
                    var gf = mean + (g - mean) * 1.16f
                    var bf = mean + (b - mean) * 1.16f
                    val lum = 0.2126f * rf + 0.7152f * gf + 0.0722f * bf
                    val chr = Math.max(rf, Math.max(gf, bf)) - Math.min(rf, Math.min(gf, bf))
                    val lift = (1f - smoothStep(45f, 120f, lum)) * (1f - smoothStep(35f, 95f, chr)) * 0.32f
                    rf = rf * (1f - lift) + 236f * lift
                    gf = gf * (1f - lift) + 240f * lift
                    bf = bf * (1f - lift) + 250f * lift
                    fgOut = Color.argb(alpha, limit(Math.round(rf), 0, 255),
                            limit(Math.round(gf), 0, 255), limit(Math.round(bf), 0, 255))
                }
                if (alpha >= 245) {
                    dst[idx] = fgOut
                    continue
                }
                val x0 = Math.max(0, x - radius - 1)
                val x1 = Math.min(width - 1, x + radius + 1)
                var minD2 = (radius + 2) * (radius + 2)
                var hitInside = false
                for (ny in y0..y1) {
                    if (hitInside) break
                    val dy = ny - y
                    val dy2 = dy * dy
                    val row = ny * width
                    for (nx in x0..x1) {
                        val nA = Color.alpha(src[row + nx])
                        if (nA < 48) continue
                        val dx = nx - x
                        val d2 = dx * dx + dy2
                        if (d2 < minD2) {
                            minD2 = d2
                            if (d2 <= rSq - radius) {
                                hitInside = true
                                break
                            }
                        }
                    }
                }
                val dist = Math.sqrt(minD2.toDouble()).toFloat()
                val outlineCoverage: Float = if (dist <= radius) 1f else ((if (dist >= maxDist) 0f else (1f - smoothStep(radius.toFloat(), maxDist, dist))))
                val outA = limit(Math.round(outlineCoverage * 255f), 0, 255)
                if (alpha == 0) {
                    dst[idx] = withAlpha(inkRgb, outA)
                } else if (outA == 0) {
                    dst[idx] = fgOut
                } else {
                    val sa = alpha / 255f
                    val da = outA / 255f
                    val finalA = sa + da * (1f - sa)
                    val mr = Math.round((Color.red(fgOut) * sa + 0x11 * da * (1f - sa)) / finalA)
                    val mg = Math.round((Color.green(fgOut) * sa + 0x13 * da * (1f - sa)) / finalA)
                    val mb = Math.round((Color.blue(fgOut) * sa + 0x18 * da * (1f - sa)) / finalA)
                    dst[idx] = Color.argb(limit(Math.round(finalA * 255f), 0, 255),
                            limit(mr, 0, 255), limit(mg, 0, 255), limit(mb, 0, 255))
                }
            }
        }
        return true
    }

    @JvmStatic
    private fun applyMetalReliefPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        fgCustomColor: Int,
        fgSecondaryColor: Int,
        lightAngle: Int,
        fgTint: Int,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val len = width * height
        val lumBuf = pool.ensureLum(len)
        for (i in 0 until len) {
            val p = src[i]
            lumBuf[i] = if (Color.alpha(p) == 0) 0f else luminance(p) / 255f
        }
        val lv = lightVector(lightAngle)
        var lx = -lv[0] * 0.75f
        var ly = -lv[1] * 0.75f
        var lz = 0.66f
        val nlenL = Math.sqrt((lx * lx + ly * ly + lz * lz).toDouble()).toFloat()
        lx /= nlenL
        ly /= nlenL
        lz /= nlenL
        var hx = lx
        var hy = ly
        var hz = lz + 1f
        val hlen = Math.sqrt((hx * hx + hy * hy + hz * hz).toDouble()).toFloat()
        hx /= hlen
        hy /= hlen
        hz /= hlen

        val cHi = withAlpha(fgCustomColor, 255)
        val cLo = withAlpha(fgSecondaryColor, 255)
        val stop0 = mixRgb(cLo, 0xFF140C04.toInt(), 0.42f, 255)
        val stop1 = cLo
        val stop2 = mixRgb(cLo, cHi, 0.56f, 255)
        val stop3 = cHi
        val stop4 = mixRgb(cHi, 0xFFFFFBEA.toInt(), 0.74f, 255)

        val blurStep = Math.max(2, Math.round(Math.min(width, height) * 0.022f))
        val reliefGain = 1.6f + 1.4f * (limit(fgTint, 0, 100) / 100f)

        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val ym = Math.max(0, y - 1) * width
            val yp = Math.min(height - 1, y + 1) * width
            val ybM = Math.max(0, y - blurStep) * width
            val ybP = Math.min(height - 1, y + blurStep) * width
            val nyNorm = y / Math.max(1, height - 1).toFloat()
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val pixel = src[idx]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[idx] = 0
                    continue
                }
                val xm = Math.max(0, x - 1)
                val xp = Math.min(width - 1, x + 1)
                val xbM = Math.max(0, x - blurStep)
                val xbP = Math.min(width - 1, x + blurStep)

                val aX0 = Color.alpha(src[y * width + xm]) / 255f
                val aX1 = Color.alpha(src[y * width + xp]) / 255f
                val aY0 = Color.alpha(src[ym + x]) / 255f
                val aY1 = Color.alpha(src[yp + x]) / 255f

                val lum = lumBuf[idx]
                val hX0 = aX0 * 0.58f + lumBuf[y * width + xm] * aX0 * 0.42f
                val hX1 = aX1 * 0.58f + lumBuf[y * width + xp] * aX1 * 0.42f
                val hY0 = aY0 * 0.58f + lumBuf[ym + x] * aY0 * 0.42f
                val hY1 = aY1 * 0.58f + lumBuf[yp + x] * aY1 * 0.42f

                var nx = -(hX1 - hX0) * reliefGain
                var ny = -(hY1 - hY0) * reliefGain
                var nz = 1f
                val nLen = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
                nx /= nLen
                ny /= nLen
                nz /= nLen

                val diff = Math.max(0f, Math.min(1f, nx * lx + ny * ly + nz * lz))
                val specBase = Math.max(0f, Math.min(1f, nx * hx + ny * hy + nz * hz))
                var spec = specBase * specBase
                spec = spec * spec
                spec = spec * spec * spec

                val nxNorm = x / Math.max(1, width - 1).toFloat()
                val diag = Math.max(0f, Math.min(1f, (nxNorm * 0.62f + nyNorm * 0.38f - 0.12f) / 0.76f))
                val aniso = 0.50f + 0.34f * Math.cos((diag - 0.28f) * Math.PI * 2.1).toFloat()

                val localAvg = (lumBuf[ybM + x] + lumBuf[ybP + x] + lumBuf[y * width + xbM] + lumBuf[y * width + xbP]) * 0.25f
                val chr = chroma(pixel) / 255f
                val darkAccent = (1f - smoothStep(0.28f, 0.72f, lum)) * (0.55f + 0.45f * chr)
                val detail = Math.max(0f, Math.min(1f, lum + (lum - localAvg) * 0.92f - darkAccent * 0.30f))

                val tone = Math.max(0f, Math.min(1f, 0.12f + 0.38f * detail + 0.25f * diff + 0.24f * aniso + 0.38f * spec))
                var metal: Int
                if (tone < 0.22f) {
                    metal = mixRgb(stop0, stop1, tone / 0.22f, alpha)
                } else if (tone < 0.50f) {
                    metal = mixRgb(stop1, stop2, (tone - 0.22f) / 0.28f, alpha)
                } else if (tone < 0.80f) {
                    metal = mixRgb(stop2, stop3, (tone - 0.50f) / 0.30f, alpha)
                } else {
                    metal = mixRgb(stop3, stop4, (tone - 0.80f) / 0.20f, alpha)
                }
                dst[idx] = metal
            }
        }
        return true
    }

    @JvmStatic
    private fun applyDebossedPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        lightAngle: Int,
        fgTint: Int,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val lv = lightVector(lightAngle)
        var dx = Math.round(lv[0])
        var dy = Math.round(lv[1])
        if (dx == 0 && dy == 0) {
            dx = -1
            dy = -1
        }
        val strength = 0.45f + 0.55f * (limit(fgTint, 0, 100) / 100f)
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val yUp = limit(y + dy, 0, height - 1) * width
            val yDn = limit(y - dy, 0, height - 1) * width
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val pixel = src[idx]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[idx] = 0
                    continue
                }
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val chr = (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b))).toFloat()
                val anchor = smoothStep(160f, 225f, lum) * smoothStep(55f, 130f, chr)
                val mean = (r + g + b) / 3f
                var rf = (mean + (r - mean) * (1f + 0.14f * anchor)) * (1f - 0.10f * anchor)
                var gf = (mean + (g - mean) * (1f + 0.14f * anchor)) * (1f - 0.10f * anchor)
                var bf = (mean + (b - mean) * (1f + 0.14f * anchor)) * (1f - 0.10f * anchor)

                val xUp = limit(x + dx, 0, width - 1)
                val xDn = limit(x - dx, 0, width - 1)
                val aUp = Color.alpha(src[yUp + xUp])
                val aDn = Color.alpha(src[yDn + xDn])
                if (aUp < 40 && aDn >= 40) {
                    // Inner top edge shadowed slightly (debossed into porcelain/cream plate)
                    val s = 0.16f * strength
                    rf = rf * (1f - s) + 38f * s
                    gf = gf * (1f - s) + 34f * s
                    bf = bf * (1f - s) + 28f * s
                } else if (aDn < 40 && aUp >= 40) {
                    // Inner bottom edge softly lifted
                    val s = 0.12f * strength
                    rf = rf + (255f - rf) * s
                    gf = gf + (255f - gf) * s
                    bf = bf + (255f - bf) * s
                }
                dst[idx] = Color.argb(alpha, limit(Math.round(rf), 0, 255),
                        limit(Math.round(gf), 0, 255), limit(Math.round(bf), 0, 255))
            }
        }
        return true
    }

    @JvmStatic
    private fun applyPhosphorPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        analysis: SourceAnalysis,
        fgTint: Int,
        cancelled: BooleanSupplier?,
    ): Boolean {
        if (analysis.darkClass != DARK_FG_NONE) {
            if (!liftDarkPixels(src, dst, width * height, analysis, cancelled)) return false
        } else {
            System.arraycopy(src, 0, dst, 0, width * height)
        }
        val pitch = Math.max(2, Math.round(height / 36f))
        val depth = 0.06f + 0.12f * (limit(fgTint, 0, 100) / 100f)
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val wave = 0.5f + 0.5f * Math.cos((y % pitch) * (2.0 * Math.PI / pitch)).toFloat()
            val scanMul = (1f - depth) + depth * wave
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val pixel = dst[idx]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) continue
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val mean = (r + g + b) / 3f
                val rf = (mean + (r - mean) * 1.16f + 10f) * scanMul
                val gf = (mean + (g - mean) * 1.16f + 10f) * scanMul
                val bf = (mean + (b - mean) * 1.16f + 10f) * scanMul
                dst[idx] = Color.argb(alpha, limit(Math.round(rf), 0, 255),
                        limit(Math.round(gf), 0, 255), limit(Math.round(bf), 0, 255))
            }
        }
        return true
    }

    @JvmStatic
    fun shapeLineNeonColor(rawColor: Int, isLightPlate: Boolean): Int {
        var color = rawColor
        val hsv = bufferPool().hsv
        if (isLightPlate) {
            if (chroma(color) < 18) return 0xFF334155.toInt()
            if (luminance(color) > 155f) {
                Color.colorToHSV(color, hsv)
                val maxVal: Float = if (hsv[0] >= 32f && hsv[0] <= 88f) 0.72f else 0.78f
                hsv[2] = Math.min(hsv[2], maxVal)
                hsv[1] = Math.max(0.78f, Math.min(1f, hsv[1]))
                color = Color.HSVToColor(hsv)
            }
        } else if (chroma(color) >= 18) {
            Color.colorToHSV(color, hsv)
            hsv[1] = Math.max(0.72f, Math.min(1f, hsv[1] * 1.12f))
            hsv[2] = Math.max(0.90f, hsv[2])
            color = Color.HSVToColor(hsv)
        }
        return withAlpha(color, 255)
    }

    @JvmStatic
    fun resolveLineNeonBaseColor(resolvedTint: Int, toneCfg: IconTone?, isLightPlate: Boolean): Int {
        var color: Int
        if (toneCfg != null && toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER) {
            color = withAlpha(toneCfg.fgCustomColor, 255)
        } else if (resolvedTint != 0 && chroma(resolvedTint) >= 18) {
            color = withAlpha(resolvedTint, 255)
        } else {
            color = if (isLightPlate) 0xFF334155.toInt() else 0xFFDCEBFF.toInt()
        }
        val hsv = bufferPool().hsv
        if (toneCfg != null && toneCfg.colorHarmony > IconTone.HARMONY_NONE
                && toneCfg.colorHarmony != IconTone.HARMONY_WALLPAPER
                && toneCfg.colorHarmonyStrength > 0) {
            val s = limit(toneCfg.colorHarmonyStrength, 0, 100) / 100f
            when (toneCfg.colorHarmony) {
                IconTone.HARMONY_FILM -> {
                    val lum = luminance(color) / 255f
                    val toned = mixRgb(color, (if (lum < 0.45f) 0xFF1F3B4D.toInt() else 0xFFFFF0D4.toInt()), 0.22f * s, 255)
                    Color.colorToHSV(toned, hsv)
                    hsv[1] *= (1f - 0.26f * s)
                    hsv[2] = Math.min(0.96f, hsv[2] + (0.04f - lum * 0.02f) * s)
                    color = Color.HSVToColor(hsv)
                }
                IconTone.HARMONY_MORANDI -> {
                    Color.colorToHSV(color, hsv)
                    hsv[1] *= (1f - 0.48f * s)
                    hsv[2] = hsv[2] + (0.82f - hsv[2]) * 0.24f * s
                    color = mixRgb(Color.HSVToColor(hsv), 0xFFE6DED8.toInt(), 0.20f * s, 255)
                }
                IconTone.HARMONY_WARM_AUTUMN -> {
                    Color.colorToHSV(color, hsv)
                    val diff = shortestHueDelta(hsv[0], 32f)
                    hsv[0] = (hsv[0] + diff * 0.42f * s + 360f) % 360f
                    hsv[1] = Math.min(1f, hsv[1] * (1f - 0.14f * s))
                    color = mixRgb(Color.HSVToColor(hsv), 0xFFE6A15C.toInt(), 0.16f * s, 255)
                }
                IconTone.HARMONY_CYBER_COOL -> {
                    Color.colorToHSV(color, hsv)
                    val targetHue: Float = if (hsv[0] > 235f || hsv[0] < 35f) 278f else 196f
                    val diff = shortestHueDelta(hsv[0], targetHue)
                    hsv[0] = (hsv[0] + diff * 0.46f * s + 360f) % 360f
                    hsv[1] = Math.min(1f, hsv[1] * (1f + 0.08f * s))
                    color = mixRgb(Color.HSVToColor(hsv), 0xFF38BDF8.toInt(), 0.14f * s, 255)
                }
            }
        }
        return shapeLineNeonColor(color, isLightPlate)
    }

    @JvmStatic
    private fun applyLineNeonPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        resolvedTint: Int,
        toneCfg: IconTone,
        isLightPlate: Boolean,
        lightAngle: Int,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val len = width * height
        val alphaBuf = pool.ensureLum(len)
        val weight = limit(toneCfg.fgTint, 0, 100)
        if (weight > 52) {
            val radiusF = Math.max(0.5f, Math.min(4.0f, Math.min(width, height) * 0.015f * ((weight - 52) / 48f)))
            val rad = Math.ceil(radiusF.toDouble()).toInt()
            for (y in 0 until height) {
                if (isCancelled(cancelled, y)) return false
                val y0 = Math.max(0, y - rad)
                val y1 = Math.min(height - 1, y + rad)
                val rowStart = y * width
                for (x in 0 until width) {
                    val idx = rowStart + x
                    var bestA = Color.alpha(src[idx]).toFloat()
                    if (bestA < 254f) {
                        val x0 = Math.max(0, x - rad)
                        val x1 = Math.min(width - 1, x + rad)
                        for (ny in y0..y1) {
                            val dy = ny - y
                            val dy2 = dy * dy
                            val row = ny * width
                            for (nx in x0..x1) {
                                val nA = Color.alpha(src[row + nx]).toFloat()
                                if (nA <= bestA) continue
                                val dx = nx - x
                                val dist = Math.sqrt((dx * dx + dy2).toDouble()).toFloat()
                                val cov = 1f - Math.max(0f, dist - radiusF)
                                if (cov > 0f) {
                                    val cand = nA * Math.min(1f, cov)
                                    if (cand > bestA) bestA = cand
                                }
                            }
                        }
                    }
                    alphaBuf[idx] = bestA
                }
            }
        } else if (weight < 48) {
            val radiusF = Math.max(0.35f, Math.min(1.6f, Math.min(width, height) * 0.0055f * ((48 - weight) / 48f)))
            val rad = Math.ceil(radiusF.toDouble()).toInt()
            for (y in 0 until height) {
                if (isCancelled(cancelled, y)) return false
                val y0 = Math.max(0, y - rad)
                val y1 = Math.min(height - 1, y + rad)
                val rowStart = y * width
                for (x in 0 until width) {
                    val idx = rowStart + x
                    val origA = Color.alpha(src[idx]).toFloat()
                    if (origA < 4f) {
                        alphaBuf[idx] = 0f
                        continue
                    }
                    var minA = origA
                    val x0 = Math.max(0, x - rad)
                    val x1 = Math.min(width - 1, x + rad)
                    for (ny in y0..y1) {
                        val dy = ny - y
                        val dy2 = dy * dy
                        val row = ny * width
                        for (nx in x0..x1) {
                            val dx = nx - x
                            val dist = Math.sqrt((dx * dx + dy2).toDouble()).toFloat()
                            if (dist > radiusF) continue
                            val nA = Color.alpha(src[row + nx]).toFloat()
                            if (nA < minA) minA = nA
                        }
                    }
                    alphaBuf[idx] = minA
                }
            }
        } else {
            for (i in 0 until len) {
                if ((i and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
                alphaBuf[i] = Color.alpha(src[i]).toFloat()
            }
        }

        val dualNeon = toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER
                && toneCfg.fgSecondaryColor != toneCfg.fgCustomColor
        val baseColor = resolveLineNeonBaseColor(resolvedTint, toneCfg, isLightPlate)
        val neonC1: Int = if (dualNeon) shapeLineNeonColor(withAlpha(toneCfg.fgCustomColor, 255), isLightPlate) else baseColor
        val neonC2: Int = if (dualNeon) shapeLineNeonColor(withAlpha(toneCfg.fgSecondaryColor, 255), isLightPlate) else baseColor
        val lv: FloatArray? = if (dualNeon) lightVector(lightAngle) else null
        val gradDenom: Float = if (lv != null) Math.max(1f, Math.abs(lv[0]) * width + Math.abs(lv[1]) * height) else 1f
        var coreStrength = limit(toneCfg.fgEmboss, 0, 100) / 100f
        if (isLightPlate) coreStrength *= 0.25f
        val coreStep = Math.max(1, Math.round(Math.min(width, height) * 0.007f))
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val yUp = Math.max(0, y - coreStep) * width
            val yDn = Math.min(height - 1, y + coreStep) * width
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val outA = limit(Math.round(alphaBuf[idx]), 0, 255)
                if (outA == 0) {
                    dst[idx] = 0
                    continue
                }
                var pxColor = baseColor
                if (lv != null) {
                    val gx = (x - width * 0.5f) * (-lv[0])
                    val gy = (y - height * 0.5f) * (-lv[1])
                    val g = Math.max(0f, Math.min(1f, 0.5f + (gx + gy) / gradDenom))
                    pxColor = mixRgb(neonC1, neonC2, g, 255)
                }
                if (coreStrength > 0.01f && outA > 180) {
                    val xL = Math.max(0, x - coreStep)
                    val xR = Math.min(width - 1, x + coreStep)
                    val minA = Math.min(
                            Math.min(alphaBuf[yUp + x], alphaBuf[yDn + x]),
                            Math.min(alphaBuf[y * width + xL], alphaBuf[y * width + xR]))
                    if (minA > 180f) {
                        val blend = coreStrength * smoothStep(180f, 250f, minA) * 0.85f
                        dst[idx] = mixRgb(pxColor, 0xFFFFFDF8.toInt(), blend, outA)
                        continue
                    }
                }
                dst[idx] = withAlpha(pxColor, outA)
            }
        }
        return true
    }

    @JvmStatic
    private fun applyDuotoneRemapPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        lightColor: Int,
        darkColor: Int,
        scanlinePct: Int,
        crispnessPct: Int,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val cDark = withAlpha(darkColor, 255)
        val cLight = withAlpha(lightColor, 255)
        val pitch = Math.max(2, Math.round(height / 40f))
        val scanDepth = 0.28f * (limit(scanlinePct, 0, 100) / 100f)
        val crisp = limit(crispnessPct, 0, 100) / 100f
        val lo = 0.18f + 0.24f * crisp
        val hi = 0.82f - 0.24f * crisp
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            var scanMul = 1f
            if (scanDepth > 0.005f) {
                val wave = 0.5f + 0.5f * Math.cos((y % pitch) * (2.0 * Math.PI / pitch)).toFloat()
                scanMul = (1f - scanDepth) + scanDepth * wave
            }
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val pixel = src[idx]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[idx] = 0
                    continue
                }
                val t = smoothStep(lo, hi, luminance(pixel) / 255f)
                var out = mixRgb(cDark, cLight, t, alpha)
                if (scanMul < 0.999f) {
                    out = Color.argb(alpha,
                            limit(Math.round(Color.red(out) * scanMul), 0, 255),
                            limit(Math.round(Color.green(out) * scanMul), 0, 255),
                            limit(Math.round(Color.blue(out) * scanMul), 0, 255))
                }
                dst[idx] = out
            }
        }
        return true
    }

    @JvmStatic
    private fun applyMetalRemapPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        metalColor: Int,
        baseColor: Int,
        sheenPct: Int,
        reliefPct: Int,
        lightAngle: Int,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val len = width * height
        val cMetal = withAlpha(metalColor, 255)
        val cBase = withAlpha(baseColor, 255)
        val lightBase = BackdropRenderer.relativeLuminance(cBase) >= 0.42
        val sheen = limit(sheenPct, 0, 100) / 100f
        val relief = limit(reliefPct, 0, 100) / 100f
        var lumBuf: FloatArray? = null
        var dx = 0
        var dy = 0
        if (relief > 0.005f) {
            lumBuf = pool.ensureLum(len)
            for (i in 0 until len) {
                val p = src[i]
                lumBuf[i] = if (Color.alpha(p) == 0) 0f else luminance(p) / 255f
            }
            val lv = lightVector(lightAngle)
            val step = Math.max(1, Math.round(Math.min(width, height) * 0.009f))
            dx = Math.round(lv[0] * step)
            dy = Math.round(lv[1] * step)
            if (dx == 0 && dy == 0) {
                dx = -step
                dy = -step
            }
        }
        val baseLow: Int = if (lightBase) mixRgb(cBase, 0xFFD6DCE5.toInt(), 0.14f, 255) else mixRgb(cBase, 0xFF05070B.toInt(), 0.36f, 255)
        val baseHigh: Int = if (lightBase) mixRgb(cBase, Color.WHITE, 0.12f, 255) else mixRgb(cBase, Color.WHITE, 0.14f, 255)
        val metalDark: Int = if (lightBase) mixRgb(cMetal, 0xFF0E131D.toInt(), 0.46f, 255) else mixRgb(cMetal, 0xFF0E1118.toInt(), 0.48f - 0.16f * sheen, 255)
        val metalMid: Int = if (lightBase) mixRgb(cMetal, 0xFF0E131D.toInt(), Math.max(0f, 0.22f - 0.10f * sheen), 255) else cMetal
        val metalHi: Int = if (lightBase) mixRgb(cMetal, 0xFFE2E8F0.toInt(), 0.08f * sheen, 255) else mixRgb(cMetal, 0xFFFFFCEF.toInt(), 0.38f + 0.34f * sheen, 255)
        val maxMetalTone: Float = if (lightBase) 0.84f else 1f
        val invW = 1f / Math.max(1, width - 1)
        val invH = 1f / Math.max(1, height - 1)

        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val yPos: Int = if (lumBuf != null) limit(y + dy, 0, height - 1) * width else 0
            val yNeg: Int = if (lumBuf != null) limit(y - dy, 0, height - 1) * width else 0
            val ny = y * invH
            val rowStart = y * width
            for (x in 0 until width) {
                val i = rowStart + x
                val pixel = src[i]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[i] = 0
                    continue
                }
                val lumN: Float = if (lumBuf != null) lumBuf[i] else (luminance(pixel) / 255f)
                val chrN = chroma(pixel) / 255f
                val metalW: Float = if (lightBase) Math.max(smoothStep(0.20f, 0.42f, lumN), smoothStep(0.08f, 0.20f, chrN) * 0.96f) else Math.max(smoothStep(0.14f, 0.34f, lumN), smoothStep(0.05f, 0.16f, chrN) * 0.92f)
                val baseTone = Math.max(0f, Math.min(1f, lumN * ((if (lightBase) 3.2f else 2.3f))))
                val baseOut = mixRgb(baseLow, baseHigh, baseTone, 255)
                var metalTone: Float = if (lightBase) smoothStep(0.18f, 0.85f, lumN) * 0.82f else smoothStep(0.10f, 0.88f, lumN)
                if (lumBuf != null) {
                    val xPos = limit(x + dx, 0, width - 1)
                    val xNeg = limit(x - dx, 0, width - 1)
                    val grad = (lumBuf[yPos + xPos] - lumBuf[yNeg + xNeg]) * 1.8f
                    val nx = x * invW
                    val brushed = 0.5f + 0.5f * Math.cos((nx * 0.65f + ny * 0.35f - 0.3f) * Math.PI * 2.2).toFloat()
                    val delta = (grad * 0.24f + (brushed - 0.5f) * 0.16f) * relief
                    metalTone = Math.max(0f, Math.min(maxMetalTone, metalTone + delta))
                }
                val metalOut: Int = if (metalTone < 0.52f) mixRgb(metalDark, metalMid, metalTone / 0.52f, 255) else mixRgb(metalMid, metalHi, (metalTone - 0.52f) / 0.48f, 255)
                dst[i] = mixRgb(baseOut, metalOut, metalW, alpha)
            }
        }
        return true
    }

    @JvmStatic
    private fun applyAccentRemapPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        accentColor: Int,
        shellColor: Int,
        vividPct: Int,
        contrastPct: Int,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val len = width * height
        val hsv = pool.hsv
        val accentHsv = pool.anchorHsv
        Color.colorToHSV(withAlpha(accentColor, 255), accentHsv)
        val cShell = withAlpha(shellColor, 255)
        val darkShell = BackdropRenderer.relativeLuminance(cShell) < 0.38
        val vivid = limit(vividPct, 0, 100) / 100f
        val k = 1f + 0.65f * (limit(contrastPct, 0, 100) / 100f)
        val darkGlyph = mixRgb(0xFF1A1D22.toInt(), cShell, 0.14f, 255)
        val lightGlyph = mixRgb(0xFFE8EDF2.toInt(), cShell, 0.08f, 255)

        for (i in 0 until len) {
            if ((i and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val pixel = src[i]
            val alpha = Color.alpha(pixel)
            if (alpha == 0) {
                dst[i] = 0
                continue
            }
            val lumN = luminance(pixel) / 255f
            val glyphW = 1f - smoothStep(0.32f, 0.62f, lumN)
            var shellOut: Int
            var glyphOut: Int
            if (darkShell) {
                var shade = Math.max(0f, Math.min(1f, (lumN - 0.50f) / 0.42f))
                shade = Math.max(0f, Math.min(1f, 0.5f + (shade - 0.5f) * k))
                shellOut = mixRgb(mixRgb(cShell, 0xFF07090E.toInt(), 0.24f, 255),
                        mixRgb(cShell, Color.WHITE, 0.18f, 255), shade, 255)
                var gShade = Math.max(0f, Math.min(1f, lumN / 0.35f))
                gShade = Math.max(0f, Math.min(1f, 0.5f + (gShade - 0.5f) * k))
                glyphOut = mixRgb(lightGlyph, mixRgb(cShell, 0xFFCBD5E1.toInt(), 0.55f, 255), gShade, 255)
            } else {
                var shade = Math.max(0f, Math.min(1f, (lumN - 0.52f) / 0.40f))
                shade = Math.max(0f, Math.min(1f, 0.5f + (shade - 0.5f) * k))
                shellOut = mixRgb(mixRgb(cShell, 0xFF475569.toInt(), 0.18f, 255),
                        mixRgb(cShell, Color.WHITE, 0.24f, 255), shade, 255)
                var gShade = Math.max(0f, Math.min(1f, lumN / 0.40f))
                gShade = Math.max(0f, Math.min(1f, 0.5f + (gShade - 0.5f) * k))
                glyphOut = mixRgb(darkGlyph, mixRgb(0xFF475569.toInt(), cShell, 0.28f, 255), gShade, 255)
            }
            val body = mixRgb(shellOut, glyphOut, glyphW, 255)

            Color.colorToHSV(pixel, hsv)
            val hueDist = Math.abs(shortestHueDelta(hsv[0], 20f))
            val accentW = (1f - smoothStep(18f, 38f, hueDist)) * smoothStep(0.22f, 0.46f, hsv[1])
            if (accentW > 0.01f) {
                hsv[0] = accentHsv[0]
                hsv[1] = Math.max(0f, Math.min(1f, accentHsv[1] * (0.72f + 0.40f * vivid)))
                hsv[2] = Math.max(0.18f, Math.min(1f, hsv[2] * (0.78f + 0.28f * accentHsv[2])))
                val recolored = Color.HSVToColor(hsv)
                dst[i] = mixRgb(body, recolored, accentW, alpha)
            } else {
                dst[i] = withAlpha(body, alpha)
            }
        }
        return true
    }

    @JvmStatic
    private fun holoRainbow(t: Float): Int {
        val stops = intArrayOf(0xFFFF7CE5.toInt(), 0xFF7DD3FC.toInt(), 0xFFA7F3D0.toInt(), 0xFFFDE68A.toInt(), 0xFFC084FC.toInt())
        val u = Math.max(0f, Math.min(1f, t)) * (stops.size - 1)
        val idx = Math.min(stops.size - 2, u.toInt())
        return mixRgb(stops[idx], stops[idx + 1], u - idx, 255)
    }

    @JvmStatic
    private fun isStickerBorderWhite(pixel: Int, lumMin: Float, chromaMax: Int): Boolean {
        return Color.alpha(pixel) >= 16 && luminance(pixel) >= lumMin && chroma(pixel) <= chromaMax
    }

    @JvmStatic
    private fun applyStickerBorderPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        toneCfg: IconTone,
        lightAngle: Int,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val len = width * height
        pool.ensureBfs(len)
        val queue = pool.bfsQueue!!
        val dist = pool.bfsDist!!
        Arrays.fill(dist, 0, len, -1)

        val maxDepth = Math.max(3, Math.round(Math.min(width, height) * 0.085f))
        var head = 0
        var tail = 0
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val edgeY = (y == 0 || y == height - 1)
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val p = src[idx]
                val a = Color.alpha(p)
                if (a < 32) {
                    dist[idx] = 0
                    queue[tail++] = idx
                } else if ((edgeY || x == 0 || x == width - 1) && isStickerBorderWhite(p, 195f, 46)) {
                    dist[idx] = 1
                    queue[tail++] = idx
                }
            }
        }

        var bfsIter = 0
        while (head < tail) {
            if (((bfsIter++) and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val idx = queue[head++]
            val d = dist[idx]
            if (d >= maxDepth) continue
            val y = idx / width
            val x = idx - y * width
            if (x > 0) {
                val n = idx - 1
                if (dist[n] == -1 && isStickerBorderWhite(src[n], 195f, 46)) {
                    dist[n] = d + 1
                    queue[tail++] = n
                }
            }
            if (x + 1 < width) {
                val n = idx + 1
                if (dist[n] == -1 && isStickerBorderWhite(src[n], 195f, 46)) {
                    dist[n] = d + 1
                    queue[tail++] = n
                }
            }
            if (y > 0) {
                val n = idx - width
                if (dist[n] == -1 && isStickerBorderWhite(src[n], 195f, 46)) {
                    dist[n] = d + 1
                    queue[tail++] = n
                }
            }
            if (y + 1 < height) {
                val n = idx + width
                if (dist[n] == -1 && isStickerBorderWhite(src[n], 195f, 46)) {
                    dist[n] = d + 1
                    queue[tail++] = n
                }
            }
        }

        val borderW = pool.ensureLum(len)
        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                if (dist[idx] >= 1) {
                    borderW[idx] = 1f
                } else if (dist[idx] == -1 && isStickerBorderWhite(src[idx], 170f, 65)) {
                    val touch = (x > 0 && dist[idx - 1] >= 1)
                            || (x + 1 < width && dist[idx + 1] >= 1)
                            || (y > 0 && dist[idx - width] >= 1)
                            || (y + 1 < height && dist[idx + width] >= 1)
                    borderW[idx] = if (touch) 0.5f else 0f
                } else {
                    borderW[idx] = 0f
                }
            }
        }

        val holo = toneCfg.colorHarmony == IconTone.HARMONY_CYBER_COOL
        val cStart = withAlpha(toneCfg.fgCustomColor, 255)
        val cEnd = withAlpha(toneCfg.fgSecondaryColor, 255)
        val dual = !holo && cEnd != cStart
        val lv = lightVector(lightAngle)
        val denom = Math.max(1f, Math.abs(lv[0]) * width + Math.abs(lv[1]) * height)
        val borderOpacity = limit(toneCfg.fgTint, 0, 100) / 100f
        val sheen = limit(toneCfg.fgEmboss, 0, 100) / 100f
        val invW = 1f / Math.max(1, width - 1)
        val invH = 1f / Math.max(1, height - 1)

        for (y in 0 until height) {
            if (isCancelled(cancelled, y)) return false
            val ny = y * invH
            val rowStart = y * width
            for (x in 0 until width) {
                val idx = rowStart + x
                val pixel = src[idx]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[idx] = 0
                    continue
                }
                val nx = x * invW
                var sheenWave = 0f
                if (sheen > 0.01f) {
                    val diag = nx * 0.65f + ny * 0.35f
                    val base = 0.5 + 0.5 * Math.cos((diag - 0.35) * Math.PI * 3.0)
                    val sq = base * base
                    sheenWave = (sq * sq).toFloat() * sheen
                }
                val bw = borderW[idx]
                if (bw <= 0f) {
                    if (sheenWave > 0.005f) {
                        dst[idx] = mixRgb(pixel, Color.WHITE, 0.12f * sheenWave, alpha)
                    } else {
                        dst[idx] = pixel
                    }
                    continue
                }
                var borderColor: Int
                if (holo || dual) {
                    val gx = (x - width * 0.5f) * (-lv[0])
                    val gy = (y - height * 0.5f) * (-lv[1])
                    val g = Math.max(0f, Math.min(1f, 0.5f + (gx + gy) / denom))
                    borderColor = if (holo) holoRainbow(g) else mixRgb(cStart, cEnd, g, 255)
                } else {
                    borderColor = cStart
                }
                if (sheenWave > 0.005f) {
                    borderColor = mixRgb(borderColor, Color.WHITE, 0.28f * sheenWave, 255)
                }
                if (bw >= 0.99f) {
                    val outA = limit(Math.round(alpha * borderOpacity), 0, 255)
                    dst[idx] = if (outA == 0) 0 else withAlpha(borderColor, outA)
                } else {
                    val mixAmt = 0.5f * borderOpacity
                    dst[idx] = mixRgb(pixel, borderColor, mixAmt, alpha)
                }
            }
        }
        return true
    }

    @JvmStatic
    private fun applyDotMatrixPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        toneCfg: IconTone,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val len = width * height
        val hsv = pool.hsv
        val cPanel = withAlpha(toneCfg.fgSecondaryColor, 255)
        val lightPanel = BackdropRenderer.relativeLuminance(cPanel) >= 0.42
        val monoLed = toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER
        val nothingRed = toneCfg.colorHarmony == IconTone.HARMONY_NOTHING_RED
        val ledBase: Int = if (monoLed) shapeLineNeonColor(withAlpha(toneCfg.fgCustomColor, 255), lightPanel) else 0
        val boost = limit(toneCfg.fgTint, 0, 100) / 100f
        val crisp = limit(toneCfg.fgEmboss, 0, 100) / 100f
        val k = 1f + 1.2f * crisp
        val panelLow: Int = if (lightPanel) mixRgb(cPanel, 0xFF94A3B8.toInt(), 0.20f + 0.14f * crisp, 255) else mixRgb(cPanel, 0xFF04060A.toInt(), 0.32f + 0.24f * crisp, 255)
        val panelHigh: Int = if (lightPanel) mixRgb(cPanel, Color.WHITE, 0.16f, 255) else mixRgb(cPanel, 0xFF334155.toInt(), 0.14f, 255)

        for (i in 0 until len) {
            if ((i and 4095) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val pixel = src[i]
            val alpha = Color.alpha(pixel)
            if (alpha == 0) {
                dst[i] = 0
                continue
            }
            val lumN = luminance(pixel) / 255f
            val chrN = chroma(pixel) / 255f
            var beadW = Math.max(smoothStep(0.16f, 0.34f, lumN), smoothStep(0.10f, 0.22f, chrN))
            beadW = Math.max(0f, Math.min(1f, 0.5f + (beadW - 0.5f) * k))

            val pTone = Math.max(0f, Math.min(1f, lumN * 2.8f))
            val panelOut = mixRgb(panelLow, panelHigh, pTone, 255)

            var beadOut: Int
            if (nothingRed) {
                Color.colorToHSV(pixel, hsv)
                val warmRed = (hsv[0] <= 34f || hsv[0] >= 316f) && hsv[1] >= 0.34f && hsv[2] >= 0.26f
                val targetLed: Int = if (warmRed) 0xFFFF3B30.toInt() else 0xFFF8FAFC.toInt()
                val emit = Math.pow(smoothStep(0.10f, 0.82f, lumN).toDouble(), 0.62).toFloat()
                val dimLed = mixRgb(cPanel, targetLed, 0.25f, 255)
                beadOut = mixRgb(dimLed, targetLed, Math.min(1f, emit * (0.85f + 0.25f * boost)), 255)
                val hot = Math.max(0f, (emit - 0.58f) * 1.4f) * 0.42f * boost
                beadOut = mixRgb(beadOut, 0xFFFFFDF8.toInt(), Math.min(0.55f, hot), 255)
            } else if (monoLed) {
                if (lightPanel) {
                    // Reflective LCD ramp: keep mid-tone colored bodies light sage so white glyphs invert crisply dark.
                    val lcdT = smoothStep(0.32f, 0.86f, lumN)
                    val bodySage = mixRgb(cPanel, ledBase, 0.20f + 0.14f * boost, 255)
                    beadOut = mixRgb(bodySage, ledBase, lcdT, 255)
                } else {
                    val emit = Math.pow(smoothStep(0.10f, 0.82f, lumN).toDouble(), 0.62).toFloat()
                    val dimLed = mixRgb(cPanel, ledBase, 0.25f, 255)
                    beadOut = mixRgb(dimLed, ledBase, Math.min(1f, emit * (0.85f + 0.25f * boost)), 255)
                    val hot = Math.max(0f, (emit - 0.58f) * 1.4f) * 0.55f * boost
                    beadOut = mixRgb(beadOut, 0xFFFFFDF8.toInt(), Math.min(0.68f, hot), 255)
                }
            } else {
                Color.colorToHSV(pixel, hsv)
                hsv[1] = Math.max(0f, Math.min(1f, hsv[1] * (0.86f + 0.34f * boost)))
                if (lightPanel) {
                    if (luminance(pixel) > 175f) hsv[2] = Math.min(hsv[2], 0.78f)
                } else {
                    hsv[2] = Math.max(0f, Math.min(1f, hsv[2] * (0.82f + 0.30f * boost)))
                }
                beadOut = Color.HSVToColor(hsv)
            }
            dst[i] = mixRgb(panelOut, beadOut, beadW, alpha)
        }
        return true
    }

    @JvmStatic
    private fun applyMinimalIos18Pixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        toneCfg: IconTone,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        var x0 = width
        var x1 = -1
        var y0 = height
        var y1 = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (Color.alpha(src[row + x]) > 120) {
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    if (y > y1) y1 = y
                }
            }
        }
        if (x1 <= x0 || y1 <= y0) return false
        val bw = x1 - x0
        val bh = y1 - y0

        val topBg = sampleBandMedianRgb(src, width, x0 + Math.round(bw * 0.28f), x0 + Math.round(bw * 0.72f),
                y0 + Math.round(bh * 0.08f), y0 + Math.round(bh * 0.18f))
        val botBg = sampleBandMedianRgb(src, width, x0 + Math.round(bw * 0.28f), x0 + Math.round(bw * 0.72f),
                y1 - Math.round(bh * 0.18f), y1 - Math.round(bh * 0.08f))
        val midBg = mixRgb(topBg, botBg, 0.5f, 255)
        val bgLum = luminance(midBg)
        val alreadyDark = bgLum < 58f

        val customTint = toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER
        val dualGrad = customTint && toneCfg.fgSecondaryColor != toneCfg.fgCustomColor
        val darkLiftPct = limit(toneCfg.fgTint, 0, 100)
        val liftFactor = 0.72f + 0.58f * (darkLiftPct / 100f)
        val cardTop = Color.rgb(limit(Math.round(42 * liftFactor), 18, 72),
                limit(Math.round(48 * liftFactor), 20, 78),
                limit(Math.round(60 * liftFactor), 24, 92))
        val cardBot = Color.rgb(limit(Math.round(18 * liftFactor), 8, 36),
                limit(Math.round(21 * liftFactor), 10, 40),
                limit(Math.round(28 * liftFactor), 12, 48))

        var brandGlyph = midBg
        if (!alreadyDark) {
            val hsv = pool.hsv
            Color.colorToHSV(midBg, hsv)
            hsv[1] = Math.min(0.92f, Math.max(0.58f, hsv[1] * 1.05f))
            hsv[2] = Math.min(1f, Math.max(0.92f, hsv[2]))
            brandGlyph = Color.HSVToColor(hsv)
        }
        val rimStrength = limit(toneCfg.fgEmboss, 0, 100)
        val er = Math.max(2, Math.round(Math.min(width, height) * 0.015f))

        for (y in 0 until height) {
            if ((y and 15) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val tRow = Math.max(0f, Math.min(1f, (y - (y0 + bh * 0.13f)) / Math.max(1f, bh * 0.74f)))
            val estBg = mixRgb(topBg, botBg, tRow, 255)
            val baseCard = mixRgb(cardTop, cardBot, tRow, 255)
            val topWeight = Math.max(0f, 1f - tRow * 1.4f)
            val rowOff = y * width

            for (x in 0 until width) {
                val idx = rowOff + x
                val pixel = src[idx]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[idx] = 0
                    continue
                }
                val dEst = rgbDist(pixel, estBg)
                val dTop = rgbDist(pixel, topBg)
                val dBot = rgbDist(pixel, botBg)
                val minD = Math.min(dEst, Math.min(dTop, dBot))
                var fgMask = Math.max(0f, Math.min(1f, (minD - 24f) / 38f))

                // Suppress outer bevel rim pixels so card edges stay clean obsidian
                var nearBg: Int = if (x - er < 0 || x + er >= width || y - er < 0 || y + er >= height) 1 else 0
                if (nearBg == 0) {
                    if (Color.alpha(src[idx - er]) < 120 || Color.alpha(src[idx + er]) < 120
                            || Color.alpha(src[idx - er * width]) < 120 || Color.alpha(src[idx + er * width]) < 120) {
                        nearBg = 1
                    }
                }
                if (nearBg != 0) fgMask = 0f

                var cardCol = baseCard
                if (rimStrength > 0 && nearBg != 0) {
                    val boost = (0.28f + 0.72f * topWeight) * (rimStrength / 100f) * 44f
                    cardCol = Color.rgb(
                            limit(Math.round(Color.red(baseCard) + boost), 0, 255),
                            limit(Math.round(Color.green(baseCard) + boost), 0, 255),
                            limit(Math.round(Color.blue(baseCard) + boost * 1.1f), 0, 255))
                }

                var glyphCol: Int
                if (customTint) {
                    val tintBase: Int = if (dualGrad) mixRgb(toneCfg.fgCustomColor, toneCfg.fgSecondaryColor,
                                    Math.max(0f, Math.min(1f, ((x / Math.max(1, width - 1).toFloat()) + (y / Math.max(1, height - 1).toFloat())) * 0.5f)), 255) else withAlpha(toneCfg.fgCustomColor, 255)
                    if (alreadyDark) {
                        val fl = Math.max(0.28f, Math.min(1f, luminance(pixel) / 255f))
                        glyphCol = Color.rgb(
                                limit(Math.round(Color.red(tintBase) * (0.46f + 0.62f * fl)), 0, 255),
                                limit(Math.round(Color.green(tintBase) * (0.46f + 0.62f * fl)), 0, 255),
                                limit(Math.round(Color.blue(tintBase) * (0.46f + 0.62f * fl)), 0, 255))
                    } else {
                        val sheen = 1.12f - 0.26f * tRow
                        glyphCol = Color.rgb(
                                limit(Math.round(Color.red(tintBase) * sheen + (1f - tRow) * 10f), 0, 255),
                                limit(Math.round(Color.green(tintBase) * sheen + (1f - tRow) * 10f), 0, 255),
                                limit(Math.round(Color.blue(tintBase) * sheen + (1f - tRow) * 10f), 0, 255))
                    }
                } else if (alreadyDark) {
                    glyphCol = Color.rgb(
                            limit(Math.round(Color.red(pixel) * 1.08f), 0, 255),
                            limit(Math.round(Color.green(pixel) * 1.08f), 0, 255),
                            limit(Math.round(Color.blue(pixel) * 1.08f), 0, 255))
                } else {
                    val sheen = 1.12f - 0.24f * tRow
                    glyphCol = Color.rgb(
                            limit(Math.round(Color.red(brandGlyph) * sheen + (1f - tRow) * 10f), 0, 255),
                            limit(Math.round(Color.green(brandGlyph) * sheen + (1f - tRow) * 10f), 0, 255),
                            limit(Math.round(Color.blue(brandGlyph) * sheen + (1f - tRow) * 10f), 0, 255))
                }
                dst[idx] = mixRgb(cardCol, glyphCol, fgMask, alpha)
            }
        }
        return true
    }

    @JvmStatic
    private fun sampleBandMedianRgb(src: IntArray, width: Int, x0: Int, x1: Int, y0: Int, y1: Int): Int {
        val height = src.size / width
        val sx0 = Math.max(0, Math.min(width - 1, x0))
        val sx1 = Math.max(sx0 + 1, Math.min(width, x1))
        val sy0 = Math.max(0, Math.min(height - 1, y0))
        val sy1 = Math.max(sy0 + 1, Math.min(height, y1))
        val cap = Math.max(1, (sx1 - sx0) * (sy1 - sy0))
        val rs = IntArray(cap)
        val gs = IntArray(cap)
        val bs = IntArray(cap)
        var n = 0
        for (y in sy0 until sy1) {
            val row = y * width
            for (x in sx0 until sx1) {
                val c = src[row + x]
                if (Color.alpha(c) > 200) {
                    rs[n] = Color.red(c)
                    gs[n] = Color.green(c)
                    bs[n] = Color.blue(c)
                    n++
                }
            }
        }
        if (n == 0) return 0xFF808080.toInt()
        java.util.Arrays.sort(rs, 0, n)
        java.util.Arrays.sort(gs, 0, n)
        java.util.Arrays.sort(bs, 0, n)
        return Color.rgb(rs[n / 2], gs[n / 2], bs[n / 2])
    }

    @JvmStatic
    private fun rgbDist(a: Int, b: Int): Float {
        val dr = (Color.red(a) - Color.red(b)).toFloat()
        val dg = (Color.green(a) - Color.green(b)).toFloat()
        val db = (Color.blue(a) - Color.blue(b)).toFloat()
        return Math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toFloat()
    }

    @JvmStatic
    private fun applyVoxelY2kPixels(
        src: IntArray,
        dst: IntArray,
        width: Int,
        height: Int,
        toneCfg: IconTone,
        pool: BufferPool,
        cancelled: BooleanSupplier?,
    ): Boolean {
        val hsv = pool.hsv
        val recolor = toneCfg.colorHarmony == IconTone.HARMONY_WALLPAPER
        val targetRgb = withAlpha(toneCfg.fgCustomColor, 255)
        val tHsv = pool.anchorHsv
        Color.colorToHSV(targetRgb, tHsv)
        val smokeDesat = recolor && tHsv[1] < 0.22f
        val tr = Color.red(targetRgb) / 255f
        val tg = Color.green(targetRgb) / 255f
        val tb = Color.blue(targetRgb) / 255f
        val shellAlpha = 1f - 0.26f * (limit(toneCfg.fgTint, 0, 100) / 100f)
        val rimLift = (limit(toneCfg.fgEmboss, 0, 100) / 100f) * 0.68f
        val er = 2

        for (y in 0 until height) {
            if ((y and 15) == 0 && cancelled != null && cancelled.getAsBoolean()) return false
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                val pixel = src[idx]
                val alpha = Color.alpha(pixel)
                if (alpha == 0) {
                    dst[idx] = 0
                    continue
                }
                var r = Color.red(pixel) / 255f
                var g = Color.green(pixel) / 255f
                var b = Color.blue(pixel) / 255f
                var lum = 0.2126f * r + 0.7152f * g + 0.0722f * b

                // Lightweight white-matte defringe on semi-transparent exterior pixels
                if (alpha < 245 && lum > 0.70f) {
                    val an = Math.max(0.24f, alpha / 255f)
                    val wMix = Math.min(1f, (lum - 0.70f) / 0.28f) * 0.80f
                    r = r * (1f - wMix) + Math.max(0f, Math.min(1f, (r - (1f - an)) / an)) * wMix
                    g = g * (1f - wMix) + Math.max(0f, Math.min(1f, (g - (1f - an)) / an)) * wMix
                    b = b * (1f - wMix) + Math.max(0f, Math.min(1f, (b - (1f - an)) / an)) * wMix
                    lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                }

                val mx = Math.max(r, Math.max(g, b))
                val mn = Math.min(r, Math.min(g, b))
                val sat: Float = if (mx > 0.01f) (mx - mn) / mx else 0f

                val isSpec = Math.max(0f, Math.min(1f, (lum - 0.82f) / 0.16f)) *
                        Math.max(0f, Math.min(1f, 1f - sat / 0.35f))
                val isCore = Math.max(0f, Math.min(1f, (0.20f - lum) / 0.16f))
                val rw = (1f - isSpec) * (1f - isCore * 0.70f)

                var nr = r
                var ng = g
                var nb = b
                if (recolor) {
                    if (smokeDesat) {
                        val bv = Math.max(0f, Math.min(1f, lum * 0.92f + 0.16f))
                        nr = bv * 0.93f
                        ng = bv * 0.98f
                        nb = Math.min(1f, bv * 1.08f)
                    } else {
                        val v = Math.max(0f, Math.min(1f, lum * 1.02f + 0.04f))
                        val hiBoost = Math.max(0f, v - 0.78f) * 0.36f
                        nr = Math.min(1f, v * (0.24f + 0.90f * tr) + hiBoost)
                        ng = Math.min(1f, v * (0.24f + 0.90f * tg) + hiBoost)
                        nb = Math.min(1f, v * (0.24f + 0.90f * tb) + hiBoost)
                    }
                    r = r * (1f - rw) + nr * rw
                    g = g * (1f - rw) + ng * rw
                    b = b * (1f - rw) + nb * rw
                }

                if (rimLift > 0f && alpha > 180) {
                    val edge = x < er || x + er >= width || y < er || y + er >= height
                            || Color.alpha(src[idx - er]) <= 120 || Color.alpha(src[idx + er]) <= 120
                            || Color.alpha(src[idx - er * width]) <= 120 || Color.alpha(src[idx + er * width]) <= 120
                    if (edge) {
                        r = Math.min(1f, r + 0.82f * rimLift)
                        g = Math.min(1f, g + 0.88f * rimLift)
                        b = Math.min(1f, b + 0.98f * rimLift)
                    }
                }

                val transMask = rw * Math.max(0f, 1f - isCore * 0.9f)
                val outA = limit(Math.round(alpha * (1f - transMask * (1f - shellAlpha))), 0, 255)
                dst[idx] = Color.argb(outA,
                        limit(Math.round(r * 255f), 0, 255),
                        limit(Math.round(g * 255f), 0, 255),
                        limit(Math.round(b * 255f), 0, 255))
            }
        }
        return true
    }

    @JvmStatic
    private fun shortestHueDelta(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}
