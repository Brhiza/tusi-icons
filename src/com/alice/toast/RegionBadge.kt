package com.alice.toast

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Composites a restrained, brand-harmonized region badge (e.g. 京 / 沪 / 粤 / 桂)
 * onto the lower-right safe area of a base icon Bitmap without mutating the source.
 */
class RegionBadge private constructor() {
    companion object {
        private val BADGE_TYPEFACE = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        @JvmStatic
        fun apply(source: Bitmap?, badge: String?): Bitmap? {
            if (source == null || source.isRecycled || badge == null) return source
            val text = badge.trim { it <= ' ' }
            if (text.isEmpty()) return source
            val w = maxOf(1, source.width)
            val h = maxOf(1, source.height)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.density = source.density
            val canvas = Canvas(out)
            canvas.drawBitmap(source, 0f, 0f, null)

            val base = minOf(w, h)
            val singleChar = text.codePointCount(0, text.length) <= 1
            val badgeH = base * 0.34f
            val badgeW = if (singleChar) badgeH else base * 0.48f
            val margin = base * 0.048f
            val right = w - margin
            val bottom = h - margin
            val rect = RectF(right - badgeW, bottom - badgeH, right, bottom)
            val radius = badgeH * 0.34f

            val (fill, stroke, textColor) = samplePalette(source)

            // Subtle ambient contact shadow so the pill floats gently across light & dark wallpapers.
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x42000000 }
            val shadowRect = RectF(rect.left, rect.top + base * 0.012f, rect.right, rect.bottom + base * 0.016f)
            canvas.drawRoundRect(shadowRect, radius, radius, shadow)

            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fill
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(rect, radius, radius, bg)

            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = stroke
                style = Paint.Style.STROKE
                strokeWidth = maxOf(1.2f, base * 0.017f)
            }
            canvas.drawRoundRect(rect, radius, radius, border)

            val tp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = textColor
                typeface = BADGE_TYPEFACE
                textAlign = Paint.Align.CENTER
                textSize = badgeH * if (singleChar) 0.66f else 0.51f
            }
            val fm = tp.fontMetrics
            val baseline = rect.centerY() - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(text, rect.centerX(), baseline, tp)
            return out
        }

        // Existing Kotlin callers can use the result directly when the source is non-null.
        @JvmName("applyNonNull")
        @JvmSynthetic
        fun apply(source: Bitmap, badge: String?): Bitmap = apply(source as Bitmap?, badge) ?: source

        /** Returns fill, stroke and text colors harmonized with the icon's dominant brand hue. */
        private fun samplePalette(source: Bitmap): IntArray {
            val w = source.width
            val h = source.height
            val step = maxOf(1, minOf(w, h) / 24)
            var sumSin = 0.0
            var sumCos = 0.0
            var sumSat = 0.0
            var sumVal = 0.0
            var chromatic = 0
            var opaque = 0
            val hsv = FloatArray(3)
            for (y in 0 until h step step) {
                for (x in 0 until w step step) {
                    val color = source.getPixel(x, y)
                    if (Color.alpha(color) < 180) continue
                    opaque++
                    Color.colorToHSV(color, hsv)
                    sumVal += hsv[2]
                    if (hsv[1] >= 0.22f && hsv[2] >= 0.18f && hsv[2] <= 0.96f) {
                        val rad = Math.toRadians(hsv[0].toDouble())
                        sumSin += Math.sin(rad) * hsv[1]
                        sumCos += Math.cos(rad) * hsv[1]
                        sumSat += hsv[1]
                        chromatic++
                    }
                }
            }
            val avgVal = if (opaque > 0) (sumVal / opaque).toFloat() else 0.5f
            if (chromatic >= 6 && (sumSin * sumSin + sumCos * sumCos) > 0.01) {
                var angle = Math.toDegrees(Math.atan2(sumSin, sumCos))
                if (angle < 0) angle += 360.0
                val avgSat = (sumSat / chromatic).toFloat()
                val fillHsv = floatArrayOf(angle.toFloat(), clamp(avgSat * 0.85f, 0.36f, 0.72f), 0.30f)
                val fill = Color.HSVToColor(0xF5, fillHsv)
                val strokeHsv = floatArrayOf(angle.toFloat(), fillHsv[1] * 0.45f, 0.88f)
                val stroke = Color.HSVToColor(0x82, strokeHsv)
                return intArrayOf(fill, stroke, 0xFFFAFAFA.toInt())
            }
            // Dark/achromatic icon: use soft frosted light pill with deep slate text for calm legibility.
            if (avgVal < 0.42f) {
                return intArrayOf(0xF2EEF2F7.toInt(), 0x80334155.toInt(), 0xFF1E293B.toInt())
            }
            return intArrayOf(0xF21E293B.toInt(), 0x82FFFFFF.toInt(), 0xFFFAFAFA.toInt())
        }

        private fun clamp(value: Float, lo: Float, hi: Float): Float = maxOf(lo, minOf(hi, value))
    }
}
