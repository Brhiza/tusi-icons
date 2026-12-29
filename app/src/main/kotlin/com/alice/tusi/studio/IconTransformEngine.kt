package com.alice.tusi.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.pow

/**
 * Lightweight 2D post-processing pipeline for icons:
 * - global scale, brightness, saturation, warmth
 * - optional unified squircle backdrop plate
 * - regional series compact badge overlay (e.g., "京" / "沪" / "粤")
 * - unadapted app soft plate wrapper
 */
object IconTransformEngine {
    const val DEFAULT_OUTPUT_SIZE = 288

    fun needsTransform(
        tone: StudioToneConfig,
        backdrop: StudioBackdropConfig,
        regionBadge: String?,
        forcePlateForUnadapted: Boolean = false,
    ): Boolean = !tone.isIdentity || backdrop.isEnabled || !regionBadge.isNullOrBlank() || forcePlateForUnadapted

    fun transformPngBytes(
        srcBytes: ByteArray,
        tone: StudioToneConfig,
        backdrop: StudioBackdropConfig,
        brandHex: String? = null,
        regionBadge: String? = null,
        outputSize: Int = DEFAULT_OUTPUT_SIZE,
    ): ByteArray {
        val raw = BitmapFactory.decodeByteArray(srcBytes, 0, srcBytes.size) ?: return srcBytes
        val rendered = renderBitmap(
            src = raw,
            tone = tone,
            backdrop = backdrop,
            brandHex = brandHex,
            regionBadge = regionBadge,
            forcePlate = false,
            outputSize = outputSize,
        )
        return try {
            val out = ByteArrayOutputStream(32 * 1024)
            rendered.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } finally {
            if (rendered !== raw && !rendered.isRecycled) rendered.recycle()
            if (!raw.isRecycled) raw.recycle()
        }
    }

    fun renderBitmap(
        src: Bitmap,
        tone: StudioToneConfig,
        backdrop: StudioBackdropConfig,
        brandHex: String? = null,
        regionBadge: String? = null,
        forcePlate: Boolean = false,
        outputSize: Int = DEFAULT_OUTPUT_SIZE,
    ): Bitmap {
        val result = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val useBackdrop = backdrop.isEnabled || forcePlate
        if (useBackdrop) {
            val preset = if (backdrop.isEnabled) backdrop.preset else StudioBackdropPreset.WARM_CREAM
            val fill = if (preset == StudioBackdropPreset.BRAND_TINT && !brandHex.isNullOrBlank()) {
                runCatching { Color.parseColor(brandHex) }.getOrDefault(preset.fillArgb)
            } else {
                preset.fillArgb
            }
            val pad = outputSize * 0.08f
            val path = buildSquirclePath(outputSize.toFloat(), pad, 4.6)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = fill
            }
            canvas.drawPath(path, bgPaint)
            if (preset.borderArgb ushr 24 > 0) {
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = outputSize * 0.012f
                    color = preset.borderArgb
                }
                canvas.drawPath(path, strokePaint)
            }
        }

        val scaleFactor = (tone.scalePercent / 100f) *
            if (useBackdrop) (backdrop.foregroundScalePercent / 100f) else 1f
        val drawW = outputSize * scaleFactor
        val drawH = outputSize * scaleFactor
        val left = (outputSize - drawW) / 2f
        val top = (outputSize - drawH) / 2f

        val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        buildColorMatrix(tone)?.let { fgPaint.colorFilter = ColorMatrixColorFilter(it) }
        val ratio = minOf(drawW / src.width.coerceAtLeast(1), drawH / src.height.coerceAtLeast(1))
        val rw = src.width * ratio
        val rh = src.height * ratio
        val rLeft = left + (drawW - rw) / 2f
        val rTop = top + (drawH - rh) / 2f
        canvas.drawBitmap(src, null, RectF(rLeft, rTop, rLeft + rw, rTop + rh), fgPaint)

        if (!regionBadge.isNullOrBlank()) {
            drawRegionBadge(canvas, outputSize.toFloat(), regionBadge.take(2), brandHex)
        }
        return result
    }

    private fun buildColorMatrix(tone: StudioToneConfig): ColorMatrix? {
        if (tone.brightness == 0 && tone.saturation == 100 && tone.warmth == 0) return null
        val cm = ColorMatrix()
        if (tone.saturation != 100) {
            val sat = ColorMatrix()
            sat.setSaturation((tone.saturation / 100f).coerceIn(0f, 2f))
            cm.postConcat(sat)
        }
        val b = tone.brightness * 1.4f
        val w = tone.warmth * 0.7f
        if (b != 0f || w != 0f) {
            val shift = ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, b + w,
                    0f, 1f, 0f, 0f, b + w * 0.15f,
                    0f, 0f, 1f, 0f, b - w,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            cm.postConcat(shift)
        }
        return cm
    }

    private fun buildSquirclePath(size: Float, pad: Float, exponent: Double): Path {
        val path = Path()
        val half = (size - pad * 2f) / 2f
        val cx = size / 2f
        val cy = size / 2f
        val steps = 72
        for (i in 0..steps) {
            val angle = (2.0 * Math.PI * i) / steps
            val cosA = Math.cos(angle)
            val sinA = Math.sin(angle)
            val x = cx + Math.signum(cosA) * abs(cosA).pow(2.0 / exponent) * half
            val y = cy + Math.signum(sinA) * abs(sinA).pow(2.0 / exponent) * half
            if (i == 0) path.moveTo(x.toFloat(), y.toFloat())
            else path.lineTo(x.toFloat(), y.toFloat())
        }
        path.close()
        return path
    }

    private fun drawRegionBadge(canvas: Canvas, size: Float, badge: String, brandHex: String?) {
        val accent = if (!brandHex.isNullOrBlank()) {
            runCatching { Color.parseColor(brandHex) }.getOrDefault(0xFF334155.toInt())
        } else {
            0xFF334155.toInt()
        }
        val radius = size * 0.145f
        val cx = size - size * 0.19f
        val cy = size - size * 0.19f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(242, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = size * 0.022f
        }
        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = if (badge.length > 1) radius * 0.92f else radius * 1.15f
        }
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(badge, cx, baseline, textPaint)
    }
}
