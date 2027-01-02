package com.alice.tusi.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.alice.tusi.catalog.SecurityIo
import iconkit.ThemeArchive
import iconkit.ThemeVendorRules
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Single-source icon margin trimmer & uniform canvas normalizer for tusi-app exporters.
 * Aligns source icons to 280/288 (matching framework/icon_trim.py) and maps vendor theme
 * exports to ThemeVendorRules.packDrawSide content targets without clipping.
 */
object IconCanvasNormalizer {
    const val STANDARD_CANVAS = 288
    const val TARGET_CONTENT_PX = 280
    const val ALPHA_CUTOFF = 12
    const val MIN_REAL_SIDE = 16
    const val IDEMPOTENT_TOLERANCE_PX = 4
    private const val MAX_DECODE_EDGE = 8192
    private const val MAX_MEASURE_PIXELS = 4_096L * 4_096L

    internal fun decodeBoundedBitmap(bytes: ByteArray, targetMaxPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (
            bounds.outWidth <= 0 ||
            bounds.outHeight <= 0 ||
            bounds.outWidth > MAX_DECODE_EDGE ||
            bounds.outHeight > MAX_DECODE_EDGE
        ) {
            return null
        }
        val sample = SecurityIo.computeSampleSize(
            outWidth = bounds.outWidth,
            outHeight = bounds.outHeight,
            maxPx = targetMaxPx,
            maxDecodedPixels = MAX_MEASURE_PIXELS,
        )
        return runCatching {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.getOrNull()
    }

    data class NormalizedGeometry(
        val srcLeft: Int,
        val srcTop: Int,
        val srcRight: Int,
        val srcBottom: Int,
        val dstLeft: Float,
        val dstTop: Float,
        val dstRight: Float,
        val dstBottom: Float,
        val alreadyNormalized: Boolean,
    )

    fun computeOpaqueBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        alphaCutoff: Int = ALPHA_CUTOFF,
    ): IntArray? {
        val totalPixels = width.toLong() * height.toLong()
        if (width <= 0 || height <= 0 || totalPixels > MAX_MEASURE_PIXELS || pixels.size.toLong() < totalPixels) {
            return null
        }
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val alpha = (pixels[row + x] ushr 24) and 0xFF
                if (alpha > alphaCutoff) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return null
        return intArrayOf(minX, minY, maxX + 1, maxY + 1)
    }

    fun computeNormalizedGeometry(
        width: Int,
        height: Int,
        bounds: IntArray?,
        canvasSize: Int,
        targetContentPx: Float,
    ): NormalizedGeometry? {
        if (bounds == null || bounds.size < 4) return null
        if (width <= 0 || height <= 0 || canvasSize <= 0 || targetContentPx <= 0f) return null
        val minX = bounds[0].coerceIn(0, width - 1)
        val minY = bounds[1].coerceIn(0, height - 1)
        val maxX = bounds[2].coerceIn(minX + 1, width)
        val maxY = bounds[3].coerceIn(minY + 1, height)
        val bw = maxX - minX
        val bh = maxY - minY
        val longest = maxOf(bw, bh)
        if (longest < MIN_REAL_SIDE) return null

        val alreadyNormalized = width == canvasSize &&
            height == canvasSize &&
            abs(longest - targetContentPx) <= IDEMPOTENT_TOLERANCE_PX &&
            abs(minX - (canvasSize - maxX)) <= IDEMPOTENT_TOLERANCE_PX &&
            abs(minY - (canvasSize - maxY)) <= IDEMPOTENT_TOLERANCE_PX

        val clampedTarget = targetContentPx.coerceAtMost(canvasSize.toFloat())
        val scale = clampedTarget / longest.toFloat()
        val dstW = (bw * scale).coerceIn(1f, canvasSize.toFloat())
        val dstH = (bh * scale).coerceIn(1f, canvasSize.toFloat())
        val dstLeft = ((canvasSize - dstW) / 2f).coerceIn(0f, canvasSize - dstW)
        val dstTop = ((canvasSize - dstH) / 2f).coerceIn(0f, canvasSize - dstH)
        return NormalizedGeometry(
            srcLeft = minX,
            srcTop = minY,
            srcRight = maxX,
            srcBottom = maxY,
            dstLeft = dstLeft,
            dstTop = dstTop,
            dstRight = dstLeft + dstW,
            dstBottom = dstTop + dstH,
            alreadyNormalized = alreadyNormalized,
        )
    }

    fun themeTargetContentPx(format: ThemeArchive.Format): Float = when (format) {
        ThemeArchive.Format.ITZ,
        ThemeArchive.Format.MAGISK_VIVO,
        ThemeArchive.Format.MTZ,
        ThemeArchive.Format.MAGISK,
        -> 212f
        ThemeArchive.Format.ITZ_COMPAT,
        ThemeArchive.Format.HWT,
        ThemeArchive.Format.COLOR,
        -> 182f
        ThemeArchive.Format.HNT -> 174f
        else -> (format.canvas() - format.inset() * 2).coerceAtLeast(16).toFloat()
    }

    internal fun computePreStyledDrawSide(
        width: Int,
        height: Int,
        bounds: IntArray?,
        format: ThemeArchive.Format,
        packStyle: String?,
    ): Float {
        val canvasSize = format.canvas()
        val inset = format.inset()
        val drawSide = ThemeVendorRules.packDrawSide(format, packStyle).toFloat()
        val safeBox = (canvasSize - 2 * inset).coerceAtLeast(16).toFloat()
        if (drawSide <= safeBox) return drawSide
        if (bounds == null || bounds.size < 4 || width <= 0 || height <= 0) return safeBox
        val cx = width / 2f
        val cy = height / 2f
        val spanX = maxOf(1f, 2f * maxOf(cx - bounds[0], bounds[2] - cx))
        val spanY = maxOf(1f, 2f * maxOf(cy - bounds[1], bounds[3] - cy))
        val pad = if (inset == 0) 2f else 0f
        val maxNoClip = (safeBox - 2f * pad) * minOf(width.toFloat() / spanX, height.toFloat() / spanY)
        return minOf(drawSide, maxOf(safeBox, maxNoClip))
    }

    private fun measureOpaqueBounds(bmp: Bitmap): IntArray? {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0 || w.toLong() * h.toLong() > MAX_MEASURE_PIXELS) return null
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        return computeOpaqueBounds(px, w, h, ALPHA_CUTOFF)
    }

    /**
     * Decodes raw icon bytes once and normalizes to a 288x288 bitmap without PNG re-encoding.
     * Pair.second is true when the decoded source bitmap was already normalized (or kept as-is).
     */
    fun normalizeToBitmap288(rawBytes: ByteArray): Pair<Bitmap, Boolean>? {
        val raw = decodeBoundedBitmap(rawBytes, targetMaxPx = STANDARD_CANVAS * 2) ?: return null
        val geom = computeNormalizedGeometry(
            width = raw.width,
            height = raw.height,
            bounds = measureOpaqueBounds(raw),
            canvasSize = STANDARD_CANVAS,
            targetContentPx = TARGET_CONTENT_PX.toFloat(),
        ) ?: return raw to true
        if (geom.alreadyNormalized) return raw to true
        return try {
            val dst = Bitmap.createBitmap(STANDARD_CANVAS, STANDARD_CANVAS, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(dst)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(
                raw,
                Rect(geom.srcLeft, geom.srcTop, geom.srcRight, geom.srcBottom),
                RectF(geom.dstLeft, geom.dstTop, geom.dstRight, geom.dstBottom),
                paint,
            )
            raw.recycle()
            dst to false
        } catch (t: Throwable) {
            if (!raw.isRecycled) raw.recycle()
            throw t
        }
    }

    /**
     * Normalizes raw PNG/WebP icon bytes to 280px max opaque side centered inside 288x288.
     * Already-normalized 280/288 icons are returned untouched without re-encoding.
     */
    fun normalizePngBytesTo288(rawBytes: ByteArray): ByteArray {
        val raw = decodeBoundedBitmap(rawBytes, targetMaxPx = STANDARD_CANVAS * 2) ?: return rawBytes
        var outBmp: Bitmap? = null
        return try {
            val geom = computeNormalizedGeometry(
                width = raw.width,
                height = raw.height,
                bounds = measureOpaqueBounds(raw),
                canvasSize = STANDARD_CANVAS,
                targetContentPx = TARGET_CONTENT_PX.toFloat(),
            ) ?: return rawBytes
            if (geom.alreadyNormalized) return rawBytes
            val dst = Bitmap.createBitmap(STANDARD_CANVAS, STANDARD_CANVAS, Bitmap.Config.ARGB_8888)
            outBmp = dst
            val canvas = Canvas(dst)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(
                raw,
                Rect(geom.srcLeft, geom.srcTop, geom.srcRight, geom.srcBottom),
                RectF(geom.dstLeft, geom.dstTop, geom.dstRight, geom.dstBottom),
                paint,
            )
            val buf = ByteArrayOutputStream(rawBytes.size.coerceAtLeast(16 * 1024))
            if (dst.compress(Bitmap.CompressFormat.PNG, 100, buf)) buf.toByteArray() else rawBytes
        } finally {
            outBmp?.let { if (!it.isRecycled) it.recycle() }
            if (!raw.isRecycled) raw.recycle()
        }
    }

    /**
     * Renders an unstyled icon cropped to its opaque bounds and uniformly centered to
     * themeTargetContentPx(format) inside format.canvas().
     */
    fun renderNormalizedThemeBitmap(bmp: Bitmap, format: ThemeArchive.Format): Bitmap {
        val canvasSize = format.canvas()
        val inset = format.inset()
        val canvasBmp = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val geom = computeNormalizedGeometry(
            width = bmp.width,
            height = bmp.height,
            bounds = measureOpaqueBounds(bmp),
            canvasSize = canvasSize,
            targetContentPx = themeTargetContentPx(format),
        )
        if (geom != null) {
            canvas.drawBitmap(
                bmp,
                Rect(geom.srcLeft, geom.srcTop, geom.srcRight, geom.srcBottom),
                RectF(geom.dstLeft, geom.dstTop, geom.dstRight, geom.dstBottom),
                paint,
            )
        } else {
            val inner = (canvasSize - inset * 2).coerceAtLeast(16).toFloat()
            val ratio = minOf(inner / bmp.width.coerceAtLeast(1), inner / bmp.height.coerceAtLeast(1))
            val w = bmp.width * ratio
            val h = bmp.height * ratio
            val left = (canvasSize - w) / 2f
            val top = (canvasSize - h) / 2f
            canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), paint)
        }
        return canvasBmp
    }

    fun computePlateDestRect(format: ThemeArchive.Format): FloatArray {
        val canvasSize = format.canvas().toFloat()
        val pi = ThemeVendorRules.plateInset(format).toFloat()
        return floatArrayOf(pi, pi, canvasSize - pi, canvasSize - pi)
    }

    /**
     * Renders a DIY-plated icon aligned to ThemeVendorRules.plateInset(format),
     * matching independent icon packs' ThemeExport.plateRect().
     */
    fun renderPlatedThemeBitmap(bmp: Bitmap, format: ThemeArchive.Format): Bitmap {
        val canvasSize = format.canvas()
        val dst = computePlateDestRect(format)
        val canvasBmp = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bmp, null, RectF(dst[0], dst[1], dst[2], dst[3]), paint)
        return canvasBmp
    }

    /**
     * Renders an already DIY-styled or masked icon without re-trimming transparent margins,
     * preserving intentional user scaling while clamping draw size via packDrawSide.
     */
    fun renderPreStyledThemeBitmap(
        bmp: Bitmap,
        format: ThemeArchive.Format,
        packStyle: String?,
    ): Bitmap {
        val canvasSize = format.canvas()
        val canvasBmp = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val drawSide = computePreStyledDrawSide(
            width = bmp.width,
            height = bmp.height,
            bounds = measureOpaqueBounds(bmp),
            format = format,
            packStyle = packStyle,
        )
        val scale = drawSide / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
        val w = bmp.width * scale
        val h = bmp.height * scale
        val left = (canvasSize - w) / 2f
        val top = (canvasSize - h) / 2f
        canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), paint)
        return canvasBmp
    }
}
