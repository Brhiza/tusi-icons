package com.alice.toast

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import iconkit.ThemeArchive
import iconkit.ThemeVendorRules
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.function.BooleanSupplier
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Single-source Style Studio adapter shared by ThemeExport (ITZ/MTZ/HWT/HNT/THEME/Magisk)
 * and PackWriter/IconTone.Profile (personalized APK dynamic icons).
 */
class DynamicIconStyle private constructor() {
    enum class Role {
        NONE,
        BASE_CALENDAR,
        BASE_CLOCK,
        OVERLAY_CLOCK,
        OVERLAY_CALENDAR_DIGIT,
        BASE_WEATHER
    }

    companion object {
        private const val DEFAULT_KEY_CALENDAR = "t/dynamic_calendar"
        private const val DEFAULT_KEY_CLOCK = "t/dynamic_clock"
        private const val DEFAULT_KEY_WEATHER = "t/dynamic_weather"

        @JvmStatic
        fun classifyThemeAsset(relPath: String?, hasClockBg: Boolean): Role {
            if (relPath == null || relPath.isEmpty()) return Role.NONE
            if (relPath.startsWith("dynamic/calendar_bg") && relPath.endsWith(".png")) {
                return Role.BASE_CALENDAR
            }
            if ("dynamic/clock_bg.png".equals(relPath)) {
                return Role.BASE_CLOCK
            }
            if ("dynamic/clock_dial.png".equals(relPath)) {
                return if (hasClockBg) Role.OVERLAY_CLOCK else Role.BASE_CLOCK
            }
            if ("dynamic/clock_hour.png".equals(relPath) ||
                    "dynamic/clock_minute.png".equals(relPath) ||
                    "dynamic/clock_second.png".equals(relPath)) {
                return Role.OVERLAY_CLOCK
            }
            if (relPath.startsWith("dynamic/calendar_digit_") && relPath.endsWith(".png")) {
                return Role.OVERLAY_CALENDAR_DIGIT
            }
            if (relPath.startsWith("dynamic/weather_") && relPath.endsWith(".png")) {
                return Role.BASE_WEATHER
            }
            return Role.NONE
        }

        @JvmStatic
        fun classifyApkDrawable(entryName: String?): Role {
            if (entryName == null || entryName.isEmpty()) return Role.NONE
            var base: String = entryName
            val slash = base.lastIndexOf('/')
            if (slash >= 0) base = base.substring(slash + 1)
            val dot = base.lastIndexOf('.')
            if (dot > 0) base = base.substring(0, dot)
            if ("ic_dynamic_calendar".equals(base)) return Role.BASE_CALENDAR
            if ("ic_dynamic_clock_background".equals(base)) return Role.BASE_CLOCK
            if ("ic_dynamic_clock_hour_hand".equals(base) ||
                    "ic_dynamic_clock_minute_hand".equals(base) ||
                    "ic_dynamic_clock_second_hand".equals(base)) {
                return Role.OVERLAY_CLOCK
            }
            if (base.startsWith("ic_dynamic_weather_")) return Role.BASE_WEATHER
            return Role.NONE
        }

        @JvmStatic
        fun kindKey(role: Role, calendarSelKey: String?, clockSelKey: String?, weatherSelKey: String?): String? {
            return when (role) {
                Role.BASE_CALENDAR, Role.OVERLAY_CALENDAR_DIGIT ->
                    if (calendarSelKey.isNullOrEmpty()) DEFAULT_KEY_CALENDAR else calendarSelKey
                Role.BASE_CLOCK, Role.OVERLAY_CLOCK ->
                    if (clockSelKey.isNullOrEmpty()) DEFAULT_KEY_CLOCK else clockSelKey
                Role.BASE_WEATHER ->
                    if (weatherSelKey.isNullOrEmpty()) DEFAULT_KEY_WEATHER else weatherSelKey
                else -> null
            }
        }

        @JvmStatic
        fun handSafeFgStyle(fgStyle: Int, isDarkPlate: Boolean, isLightPlate: Boolean): Int {
            return when (fgStyle) {
                IconTone.FG_OUTLINE_WHITE -> IconTone.FG_MONO_WHITE
                IconTone.FG_OUTLINE_CUSTOM -> IconTone.FG_MONO_CUSTOM
                IconTone.FG_OUTLINE_BRAND -> IconTone.FG_TINTED_GLASS
                IconTone.FG_PHOSPHOR -> if (isLightPlate) IconTone.FG_MONO_CHARCOAL else IconTone.FG_PHOSPHOR
                IconTone.FG_INK_OUTLINE,
                IconTone.FG_LINE_NEON,
                IconTone.FG_DOT_MATRIX,
                IconTone.FG_HALFTONE_DITHER,
                IconTone.FG_RISOGRAPH,
                IconTone.FG_STICKER_BORDER,
                IconTone.FG_EXTRUDE_3D,
                IconTone.FG_VOXEL_Y2K -> {
                    if (isDarkPlate) IconTone.FG_MONO_WHITE
                    else if (isLightPlate) IconTone.FG_MONO_CHARCOAL
                    else IconTone.FG_ORIGINAL
                }
                IconTone.FG_METAL_RELIEF,
                IconTone.FG_DEBOSSED,
                IconTone.FG_DUOTONE_REMAP,
                IconTone.FG_METAL_REMAP,
                IconTone.FG_ACCENT_REMAP,
                IconTone.FG_MINIMAL_IOS18,
                IconTone.FG_SDF_RELIGHT,
                IconTone.FG_CEL_GOUACHE,
                IconTone.FG_GRADIENT_MAP -> {
                    if (isDarkPlate) IconTone.FG_MONO_WHITE
                    else if (isLightPlate) IconTone.FG_MONO_CHARCOAL
                    else fgStyle
                }
                else -> fgStyle
            }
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
        fun measureOpaqueFill(raw: Bitmap?): Float {
            if (raw == null || raw.isRecycled()) return 1f
            val w = raw.getWidth()
            val h = raw.getHeight()
            val step = Math.max(1, Math.min(w, h) / 72)
            var minX = w
            var minY = h
            var maxX = -1
            var maxY = -1
            for (y in (0 until h) step step) {
                for (x in (0 until w) step step) {
                    if (((raw.getPixel(x, y) ushr 24) and 0xFF) > 12) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX < minX || maxY < minY) return 1f
            return Math.max((maxX - minX + 1f) / w, (maxY - minY + 1f) / h)
        }

        @JvmStatic
        fun compositeWeatherPill(
            c: Canvas, pillArea: RectF, targetSize: Int,
            m: ThemeArchive.DynamicMeta, cyRatio: Float,
        ) {
            val side = Math.min(pillArea.width(), pillArea.height())
            val cx = pillArea.centerX()
            val cy = pillArea.top + pillArea.height() * cyRatio
            val pillW = Math.max(side * 0.56f, targetSize * 0.44f)
            val pillH = Math.max(side * 0.23f, targetSize * 0.19f)
            val x0 = cx - pillW / 2f
            val y0 = cy - pillH / 2f
            val x1 = cx + pillW / 2f
            val y1 = cy + pillH / 2f
            val radius = Math.min(pillH / 2f, Math.max(0f, m.weatherPillRadius * (side / 182f)))

            val fillRaw = parseColorSafe(m.weatherPillFill, 0xDC1E293B.toInt())
            val lum = 0.2126 * Color.red(fillRaw) + 0.7152 * Color.green(fillRaw) + 0.0722 * Color.blue(fillRaw)
            var pillFill: Int
            var pillBorder: Int
            if (lum > 115.0) {
                val txtCol = parseColorSafe(m.weatherTextColor, 0xFF2C2623.toInt())
                pillFill = Color.argb(232, Color.red(txtCol), Color.green(txtCol), Color.blue(txtCol))
                pillBorder = Color.argb(204, Color.red(fillRaw), Color.green(fillRaw), Color.blue(fillRaw))
            } else {
                pillFill = Color.argb(Math.max(220, Color.alpha(fillRaw)),
                        Color.red(fillRaw), Color.green(fillRaw), Color.blue(fillRaw))
                pillBorder = parseColorSafe(m.weatherPillBorder, 0)
            }

            val dy = Math.max(2f, Math.round(side * 0.01f).toFloat())
            val pp = Paint(Paint.ANTI_ALIAS_FLAG)
            pp.setStyle(Paint.Style.FILL)
            pp.setColor(Color.argb(72, 0, 0, 0))
            c.drawRoundRect(RectF(x0, y0 + dy, x1, y1 + dy), radius, radius, pp)

            pp.setColor(pillFill)
            c.drawRoundRect(RectF(x0, y0, x1, y1), radius, radius, pp)

            if (Color.alpha(pillBorder) > 0) {
                val strokeW = Math.max(1.5f, m.weatherPillBorderWidth * (side / 182f))
                val halfStroke = strokeW / 2f
                val strokeRad = Math.max(0f, radius - halfStroke)
                pp.setStyle(Paint.Style.STROKE)
                pp.setStrokeWidth(strokeW)
                pp.setColor(pillBorder)
                c.drawRoundRect(RectF(x0 + halfStroke, y0 + halfStroke, x1 - halfStroke, y1 - halfStroke),
                        strokeRad, strokeRad, pp)
            }
        }

        @JvmStatic
        fun dynamicPlateRect(format: ThemeArchive.Format?, targetSize: Int, targetInset: Int): RectF {
            if (format == null) {
                return RectF(0f, 0f, targetSize.toFloat(), targetSize.toFloat())
            }
            val baseCanvas = Math.max(1, format.canvas())
            var pi = Math.round(ThemeVendorRules.plateInset(format) * (targetSize / baseCanvas.toFloat()))
            if (pi == 0 && targetInset > 0) pi = targetInset
            pi = Math.max(0, Math.min(pi, targetSize / 4))
            return RectF(pi.toFloat(), pi.toFloat(), (targetSize - pi).toFloat(), (targetSize - pi).toFloat())
        }

        @JvmStatic
        fun drawBaseLayer(
            canvas: Canvas, targetSize: Int, targetInset: Int, format: ThemeArchive.Format?,
            raw: Bitmap, unplatedDst: RectF, active: IconTone?, bg: IconBackdrop?,
            paint: Paint, lockCenter: Boolean, cancelled: BooleanSupplier?,
        ) {
            if (bg != null && bg.hasPlate()) {
                val plateArea = dynamicPlateRect(format, targetSize, targetInset)
                BackdropRenderer.drawForegroundOnBackdrop(canvas, plateArea, raw, active, bg, paint, cancelled, lockCenter)
            } else if ((bg != null && bg.hasOverlay()) || (active != null && (active.hasPixelEffect() || active.hasPreGrade()))) {
                val noScale = if (active == null) null else active.withoutScale()
                BackdropRenderer.drawForegroundOnBackdrop(canvas, unplatedDst, raw, noScale, bg, paint, cancelled, lockCenter)
            } else {
                paint.setColorFilter(if (active == null) null else active.filter)
                canvas.drawBitmap(raw, null, unplatedDst, paint)
                paint.setColorFilter(null)
            }
        }

        @JvmStatic
        fun drawOverlayLayer(
            canvas: Canvas, targetSize: Int, targetInset: Int, format: ThemeArchive.Format?,
            layerRaw: Bitmap, refBase: Bitmap?, unplatedDst: RectF, active: IconTone?,
            bg: IconBackdrop?, paint: Paint, lockCenter: Boolean, cancelled: BooleanSupplier?,
        ) {
            drawOverlayLayer(canvas, targetSize, targetInset, format, layerRaw, refBase, unplatedDst,
                    active, bg, paint, lockCenter, Float.NaN, cancelled)
        }

        @JvmStatic
        fun drawOverlayLayer(
            canvas: Canvas, targetSize: Int, targetInset: Int, format: ThemeArchive.Format?,
            layerRaw: Bitmap, refBase: Bitmap?, unplatedDst: RectF, active: IconTone?,
            bg: IconBackdrop?, paint: Paint, lockCenter: Boolean, surfaceLumHint: Float,
            cancelled: BooleanSupplier?,
        ) {
            if (bg != null && bg.hasPlate()) {
                val plateArea = dynamicPlateRect(format, targetSize, targetInset)
                BackdropRenderer.drawOverlayLayerForBackdrop(
                        canvas, plateArea, layerRaw, refBase, active, bg, paint, lockCenter, surfaceLumHint, cancelled)
            } else if (active != null && (active.hasPixelEffect() || active.hasPreGrade())) {
                val noScale = active.withoutScale()
                BackdropRenderer.drawOverlayLayerForBackdrop(
                        canvas, unplatedDst, layerRaw, refBase, noScale, null, paint, lockCenter, surfaceLumHint, cancelled)
            } else {
                paint.setColorFilter(if (active == null) null else active.filter)
                canvas.drawBitmap(layerRaw, null, unplatedDst, paint)
                paint.setColorFilter(null)
            }
        }

        @JvmStatic
        fun measureBlendedLuminance(bmp: Bitmap?, region: RectF?, fallbackLum: Float): Float {
            if (bmp == null || bmp.isRecycled()) return fallbackLum
            val w = bmp.getWidth()
            val h = bmp.getHeight()
            val x0 = if (region == null) 0 else Math.max(0, Math.min(w - 1, Math.round(region.left)))
            val y0 = if (region == null) 0 else Math.max(0, Math.min(h - 1, Math.round(region.top)))
            val x1 = if (region == null) w else Math.max(x0 + 1, Math.min(w, Math.round(region.right)))
            val y1 = if (region == null) h else Math.max(y0 + 1, Math.min(h, Math.round(region.bottom)))
            val rw = x1 - x0
            val rh = y1 - y0
            val step = Math.max(1, Math.min(rw, rh) / 24)
            var sum = 0.0
            var count = 0
            for (y in (y0 until y1) step step) {
                for (x in (x0 until x1) step step) {
                    val px = bmp.getPixel(x, y)
                    val a = ((px ushr 24) and 0xFF) / 255f
                    sum += a * pureLuminance(px) + (1f - a) * fallbackLum
                    count++
                }
            }
            return if (count == 0) fallbackLum else (sum / count).toFloat()
        }

        @JvmStatic
        fun measureOpaqueLuminance(bmp: Bitmap?, region: RectF?, fallbackLum: Float): Float {
            if (bmp == null || bmp.isRecycled()) return fallbackLum
            val w = bmp.getWidth()
            val h = bmp.getHeight()
            val x0 = if (region == null) 0 else Math.max(0, Math.min(w - 1, Math.round(region.left)))
            val y0 = if (region == null) 0 else Math.max(0, Math.min(h - 1, Math.round(region.top)))
            val x1 = if (region == null) w else Math.max(x0 + 1, Math.min(w, Math.round(region.right)))
            val y1 = if (region == null) h else Math.max(y0 + 1, Math.min(h, Math.round(region.bottom)))
            val rw = x1 - x0
            val rh = y1 - y0
            val step = Math.max(1, Math.min(rw, rh) / 24)
            var sum = 0.0
            var count = 0
            for (y in (y0 until y1) step step) {
                for (x in (x0 until x1) step step) {
                    val px = bmp.getPixel(x, y)
                    if (((px ushr 24) and 0xFF) < 96) continue
                    sum += pureLuminance(px)
                    count++
                }
            }
            return if (count < 6) fallbackLum else (sum / count).toFloat()
        }

        @JvmStatic
        fun measureDiskLuminance(bmp: Bitmap?, cx: Float, cy: Float, innerR: Float, outerR: Float, fallbackLum: Float): Float {
            if (bmp == null || bmp.isRecycled()) return fallbackLum
            val w = bmp.getWidth()
            val h = bmp.getHeight()
            val x0 = Math.max(0, Math.round(cx - outerR))
            val y0 = Math.max(0, Math.round(cy - outerR))
            val x1 = Math.min(w, Math.round(cx + outerR))
            val y1 = Math.min(h, Math.round(cy + outerR))
            val r0sq = innerR * innerR
            val r1sq = outerR * outerR
            val step = Math.max(1, Math.round(outerR / 14f))
            var sum = 0.0
            var count = 0
            for (y in (y0 until y1) step step) {
                val dy = y - cy
                for (x in (x0 until x1) step step) {
                    val dx = x - cx
                    val dsq = dx * dx + dy * dy
                    if (dsq < r0sq || dsq > r1sq) continue
                    val px = bmp.getPixel(x, y)
                    if (((px ushr 24) and 0xFF) < 96) continue
                    sum += pureLuminance(px)
                    count++
                }
            }
            return if (count < 8) fallbackLum else (sum / count).toFloat()
        }

        @JvmStatic
        fun measureRenderedClockLum(
            targetSize: Int, targetInset: Int, format: ThemeArchive.Format?,
            dialBase: Bitmap?, unplatedDst: RectF, active: IconTone?, bg: IconBackdrop?,
            cancelled: BooleanSupplier?,
        ): Float {
            if (dialBase == null || dialBase.isRecycled()) {
                return if (isDarkPlateSafe(bg, active)) 0.14f else 0.86f
            }
            val tmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(tmp)
                val p = Paint((Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                drawBaseLayer(c, targetSize, targetInset, format, dialBase, unplatedDst, active, bg, p, true, cancelled)
                val side = if (bg != null && bg.hasPlate())
                        Math.min(weatherPillContentBounds(format, targetSize, targetInset, unplatedDst, bg).width(),
                                weatherPillContentBounds(format, targetSize, targetInset, unplatedDst, bg).height())
                        else Math.min(unplatedDst.width(), unplatedDst.height())
                val fallback = if (isDarkPlateSafe(bg, active)) 0.14f else 0.86f
                return measureDiskLuminance(tmp, targetSize / 2f, targetSize / 2f, side * 0.08f, side * 0.34f, fallback)
            } finally {
                tmp.recycle()
            }
        }

        @JvmStatic
        fun resolveRenderedCardRect(rendered: Bitmap?, searchBounds: RectF, fallback: RectF): RectF {
            if (rendered == null || rendered.isRecycled()) return fallback
            val w = rendered.getWidth()
            val h = rendered.getHeight()
            val x0 = Math.max(0, Math.round(searchBounds.left))
            val y0 = Math.max(0, Math.round(searchBounds.top))
            val x1 = Math.min(w, Math.round(searchBounds.right))
            val y1 = Math.min(h, Math.round(searchBounds.bottom))
            var minX = x1
            var minY = y1
            var maxX = -1
            var maxY = -1
            for (y in y0 until y1) {
                for (x in x0 until x1) {
                    if (((rendered.getPixel(x, y) ushr 24) and 0xFF) > 120) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX < minX || maxY < minY) return fallback
            return RectF(minX.toFloat(), minY.toFloat(), (maxX + 1).toFloat(), (maxY + 1).toFloat())
        }

        private fun parseColorSafe(argbHex: String?, fallback: Int): Int {
            if (argbHex == null || argbHex.isEmpty()) return fallback
            try {
                return Color.parseColor(argbHex)
            } catch (ignored: IllegalArgumentException) {
                return fallback
            }
        }

        /**
         * Renders a styled calendar day in two clean stages:
         * 1) Run the clean `calendar_bg.png` through Style Studio (never baking text before FG_MONO_WHITE / glass).
         * 2) Draw the day digits on top, measuring actual post-processed surface luminance when Style Studio is active
         *    so white-on-white and dark-on-dark digits cannot occur under any preset.
         */
        @JvmStatic
        fun drawCalendarDayStyled(
            canvas: Canvas, targetSize: Int, targetInset: Int, format: ThemeArchive.Format?,
            bg: Bitmap, day: Int, tf: Typeface?, meta: ThemeArchive.DynamicMeta,
            unplatedDst: RectF, active: IconTone?, bd: IconBackdrop?,
            cancelled: BooleanSupplier?,
        ) {
            val hasStyleOverride = (bd != null && bd.hasPlate()) ||
                    (active != null && (active.hasPixelEffect() || Math.abs(active.brightness) >= 18 || active.contrast >= 25))
            val flags = if (meta.calendarAntiAlias) (Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) else 0
            val imgPaint = Paint(flags)

            val baseLayer = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            try {
                val bc = Canvas(baseLayer)
                drawBaseLayer(bc, targetSize, targetInset, format, bg, unplatedDst, active, bd, imgPaint, false, cancelled)
                canvas.drawBitmap(baseLayer, 0f, 0f, imgPaint)

                var contentArea: RectF
                if (bd != null && bd.hasPlate()) {
                    val slot = weatherPillContentBounds(format, targetSize, targetInset, unplatedDst, bd)
                    val fgScale = Math.min(1f, bd.iconScaleFactor() * (if (active == null) 1f else active.scaleFactor()))
                    val hw = slot.width() * fgScale / 2f
                    val hh = slot.height() * fgScale / 2f
                    contentArea = RectF(slot.centerX() - hw, slot.centerY() - hh,
                            slot.centerX() + hw, slot.centerY() + hh)
                } else {
                    contentArea = resolveRenderedCardRect(baseLayer, unplatedDst, unplatedDst)
                }
                var side = Math.min(contentArea.width(), contentArea.height())
                if (bd != null && bd.hasPlate()) {
                    // Keep digits scaled consistently relative to the actual rendered calendar face inside the plate.
                    side = Math.min(contentArea.width(), contentArea.height())
                } else {
                    side = unplatedDst.width()
                }
                val cx = if (bd != null && bd.hasPlate())
                        contentArea.left + contentArea.width() * meta.calendarDateX
                        else unplatedDst.left + unplatedDst.width() * meta.calendarDateX
                val cy = if (bd != null && bd.hasPlate())
                        contentArea.top + contentArea.height() * meta.calendarDateY
                        else unplatedDst.top + unplatedDst.height() * meta.calendarDateY
                val textPx = Math.max(8f, side * meta.calendarDateSize)

                var textColor = parseColorSafe(meta.calendarDateColor, 0xFF222222.toInt())
                var shadowColor = parseColorSafe(meta.calendarDateShadowColor, 0)
                var strokeColor = parseColorSafe(meta.calendarDateStrokeColor, 0)
                if (hasStyleOverride) {
                    val samplePatch = RectF(cx - side * 0.22f, cy - side * 0.16f,
                            cx + side * 0.22f, cy + side * 0.16f)
                    val fallback = if (bd != null && bd.hasPlate())
                            (if (isDarkPlateSafe(bd, active)) 0.14f else 0.86f)
                            else (if (IconBackdrop.needsDarkPreview(bd, active)) 0.12f else 0.88f)
                    val patchLum = measureBlendedLuminance(baseLayer, samplePatch, fallback)
                    val autoContrast = if (patchLum > 0.48f) 0xFF1E293B.toInt() else 0xFFFFFFFF.toInt()
                    if (active != null && active.fgStyle == IconTone.FG_MONO_CUSTOM &&
                            Math.abs(pureLuminance(active.fgCustomColor) - patchLum) >= 0.25) {
                        textColor = active.fgCustomColor
                    } else {
                        textColor = autoContrast
                    }
                    shadowColor = if (textColor == 0xFFFFFFFF.toInt()) 0x48000000 else 0x26FFFFFF
                    strokeColor = 0
                }

                val text = Integer.toString(day)
                val tp = Paint(if (meta.calendarAntiAlias) (Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG) else 0)
                if (tf != null) tp.setTypeface(tf)
                tp.setTextSize(textPx)
                tp.setTextAlign(Paint.Align.LEFT)
                val bounds = Rect()
                tp.getTextBounds(text, 0, text.length, bounds)
                val tx = cx - bounds.exactCenterX()
                val ty = cy - bounds.exactCenterY()

                canvas.save()
                if (Math.abs(meta.calendarDateRotate) > 0.05f) {
                    canvas.rotate(-meta.calendarDateRotate, cx, cy)
                }
                if (Color.alpha(shadowColor) > 0 && (hasStyleOverride || Math.abs(meta.calendarDateShadowDy) > 0.001f)) {
                    val dy = if (hasStyleOverride) Math.max(1.2f, side * 0.012f) else side * meta.calendarDateShadowDy
                    tp.setStyle(Paint.Style.FILL)
                    tp.setColor(shadowColor)
                    canvas.drawText(text, tx, ty + dy, tp)
                }
                val strokeW = side * meta.calendarDateStrokeWidth
                if (Color.alpha(strokeColor) > 0 && strokeW > 0.2f) {
                    tp.setStyle(Paint.Style.STROKE)
                    tp.setStrokeWidth(strokeW * 2f)
                    tp.setStrokeJoin(Paint.Join.ROUND)
                    tp.setColor(strokeColor)
                    canvas.drawText(text, tx, ty, tp)
                }
                tp.setStyle(Paint.Style.FILL)
                tp.setColor(textColor)
                canvas.drawText(text, tx, ty, tp)
                canvas.restore()
            } finally {
                baseLayer.recycle()
            }
        }

        @JvmStatic
        fun weatherPillContentBounds(
            format: ThemeArchive.Format?, targetSize: Int, targetInset: Int,
            unplatedDst: RectF, bg: IconBackdrop?,
        ): RectF {
            if (bg != null && bg.hasPlate()) {
                return BackdropRenderer.foregroundContentRect(dynamicPlateRect(format, targetSize, targetInset), bg)
            }
            return unplatedDst
        }

        private fun hexArgb(color: Int): String {
            return String.format(Locale.ROOT, "#%08X", color)
        }

        private fun pureLuminance(argb: Int): Double {
            val r = linearCh(((argb ushr 16) and 0xFF) / 255.0)
            val g = linearCh(((argb ushr 8) and 0xFF) / 255.0)
            val b = linearCh((argb and 0xFF) / 255.0)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        private fun linearCh(s: Double): Double {
            return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }

        private fun isDarkPlateSafe(bg: IconBackdrop?, tone: IconTone?): Boolean {
            if (bg == null || !bg.hasPlate()) return false
            if (bg.style == IconBackdrop.STYLE_DARK || bg.isOutline()) return true
            if (bg.isGlass()) return !(bg.glassTint == IconBackdrop.GLASS_TINT_FROST && bg.fillOpacity >= 45)
            if (bg.style == IconBackdrop.STYLE_KEYCAP) return bg.plateVariant == 0 || bg.plateVariant == 3
            if (bg.style == IconBackdrop.STYLE_BEZEL || bg.style == IconBackdrop.STYLE_ACRYLIC ||
                    bg.style == IconBackdrop.STYLE_CARTRIDGE || bg.style == IconBackdrop.STYLE_CRT ||
                    bg.style == IconBackdrop.STYLE_PRISM) {
                return true
            }
            if (bg.style == IconBackdrop.STYLE_SCULPT) return bg.plateVariant == 1
            if (bg.style == IconBackdrop.STYLE_FRAME || bg.style == IconBackdrop.STYLE_STAMP) return bg.plateVariant == 2
            if (bg.style == IconBackdrop.STYLE_BRAND && bg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM) {
                val lum = if (bg.dualColorPlate)
                        0.5 * (pureLuminance(bg.customColor) + pureLuminance(bg.secondaryColor))
                        else pureLuminance(bg.customColor)
                return lum <= 0.36
            }
            return false
        }

        @JvmStatic
        fun resolveAdaptedTextColor(bg: IconBackdrop?, tone: IconTone?): Int? {
            if (tone != null) {
                if (tone.fgStyle == IconTone.FG_MONO_CUSTOM || tone.fgStyle == IconTone.FG_OUTLINE_CUSTOM) {
                    return tone.fgCustomColor
                }
                if (tone.fgStyle == IconTone.FG_MONO_WHITE || tone.fgStyle == IconTone.FG_FROSTED_WHITE ||
                        tone.fgStyle == IconTone.FG_OUTLINE_WHITE) {
                    return 0xFFFFFFFF.toInt()
                }
                if (tone.fgStyle == IconTone.FG_MONO_CHARCOAL) return 0xFF1E293B.toInt()
                if (tone.fgStyle == IconTone.FG_PHOSPHOR) {
                    return if (tone.hasFgCustomColor) tone.fgCustomColor else 0xFF6EE7B7.toInt()
                }
                if (tone.fgStyle == IconTone.FG_LINE_NEON || tone.fgStyle == IconTone.FG_DUOTONE ||
                        tone.fgStyle == IconTone.FG_DUOTONE_REMAP || tone.fgStyle == IconTone.FG_METAL_REMAP ||
                        tone.fgStyle == IconTone.FG_ACCENT_REMAP || tone.fgStyle == IconTone.FG_GRADIENT_MAP) {
                    if (tone.hasFgCustomColor) return tone.fgCustomColor
                    if (bg != null && bg.hasPlate() && !isDarkPlateSafe(bg, tone)) return 0xFF1E293B.toInt()
                    return 0xFFFFFFFF.toInt()
                }
                if (tone.fgStyle == IconTone.FG_DOT_MATRIX && tone.hasFgCustomColor) {
                    return tone.fgCustomColor
                }
                if (tone.fgStyle == IconTone.FG_MINIMAL_IOS18 || tone.fgStyle == IconTone.FG_RISOGRAPH ||
                        tone.fgStyle == IconTone.FG_HALFTONE_DITHER || tone.fgStyle == IconTone.FG_SDF_RELIGHT ||
                        tone.fgStyle == IconTone.FG_CEL_GOUACHE) {
                    if (bg != null && bg.hasPlate()) {
                        return if (isDarkPlateSafe(bg, tone)) 0xFFFFFFFF.toInt() else 0xFF1E293B.toInt()
                    }
                    return 0xFFFFFFFF.toInt()
                }
            }
            if (bg != null && bg.hasPlate()) {
                return if (isDarkPlateSafe(bg, tone)) 0xFFFFFFFF.toInt() else 0xFF1E293B.toInt()
            }
            return null
        }

        private fun replaceJsonString(json: String, key: String, value: String): String {
            val p = Pattern.compile("(\"" + Pattern.quote(key) + "\"\\s*:\\s*\")[^\"]*(\")")
            val m = p.matcher(json)
            if (m.find()) {
                return m.replaceFirst(Matcher.quoteReplacement("${m.group(1)}$value${m.group(2)}"))
            }
            val close = json.lastIndexOf('}')
            if (close < 0) return json
            val before = json.substring(0, close).trim { it <= ' ' }
            val sep = if (before.endsWith("{")) "" else ","
            return before + sep + "\"" + key + "\":\"" + value + "\"" + json.substring(close)
        }

        @JvmStatic
        fun adaptDynamicMetaJson(
            rawJson: ByteArray?, calBg: IconBackdrop?, calTone: IconTone?,
            weatherBg: IconBackdrop?, weatherTone: IconTone?,
        ): ByteArray? {
            if (rawJson == null || rawJson.size == 0) return rawJson
            val calText = resolveAdaptedTextColor(calBg, calTone)
            val adaptWeather = (weatherBg != null && weatherBg.hasPlate()) ||
                    (weatherTone != null && (weatherTone.fgStyle == IconTone.FG_MONO_WHITE ||
                    weatherTone.fgStyle == IconTone.FG_FROSTED_WHITE ||
                    weatherTone.fgStyle == IconTone.FG_MONO_CHARCOAL ||
                    weatherTone.fgStyle == IconTone.FG_MONO_CUSTOM ||
                    weatherTone.fgStyle == IconTone.FG_OUTLINE_WHITE ||
                    weatherTone.fgStyle == IconTone.FG_OUTLINE_CUSTOM ||
                    weatherTone.fgStyle == IconTone.FG_PHOSPHOR ||
                    weatherTone.fgStyle == IconTone.FG_LINE_NEON ||
                    weatherTone.fgStyle == IconTone.FG_DUOTONE ||
                    weatherTone.fgStyle == IconTone.FG_DUOTONE_REMAP ||
                    weatherTone.fgStyle == IconTone.FG_METAL_REMAP ||
                    weatherTone.fgStyle == IconTone.FG_ACCENT_REMAP ||
                    weatherTone.fgStyle == IconTone.FG_MINIMAL_IOS18 ||
                    weatherTone.fgStyle == IconTone.FG_SDF_RELIGHT ||
                    weatherTone.fgStyle == IconTone.FG_CEL_GOUACHE ||
                    weatherTone.fgStyle == IconTone.FG_RISOGRAPH ||
                    weatherTone.fgStyle == IconTone.FG_HALFTONE_DITHER ||
                    weatherTone.fgStyle == IconTone.FG_GRADIENT_MAP ||
                    (weatherTone.fgStyle == IconTone.FG_DOT_MATRIX && weatherTone.hasFgCustomColor)))
            if (calText == null && !adaptWeather) return rawJson

            var json = String(rawJson, StandardCharsets.UTF_8)
            if (calText != null) {
                val lightText = pureLuminance(calText) > 0.45
                json = replaceJsonString(json, "calendarDateColor", hexArgb(calText))
                json = replaceJsonString(json, "calendarWeekdayColor", if (lightText) "#FFFF8A7A" else "#FFD93829")
                if (lightText) {
                    json = replaceJsonString(json, "calendarDateShadowColor", "#40000000")
                }
            }
            if (adaptWeather) {
                val darkPlate = isDarkPlateSafe(weatherBg, weatherTone)
                json = replaceJsonString(json, "weatherTextColor", "#FFFFFFFF")
                json = replaceJsonString(json, "weatherPillFill", if (darkPlate) "#E6111827" else "#DC1E293B")
                json = replaceJsonString(json, "weatherPillBorder", if (darkPlate) "#88FFFFFF" else "#66FFFFFF")
            }
            return json.toByteArray(StandardCharsets.UTF_8)
        }

        @JvmStatic
        fun forceXmlTextColor(xmlBytes: ByteArray?, color: Int): ByteArray? {
            if (xmlBytes == null || xmlBytes.size == 0) return xmlBytes
            val xml = String(xmlBytes, StandardCharsets.UTF_8)
            val targetHex = hexArgb(color)
            val p = Pattern.compile("(<item\\b[^>]*type=\"text\"[^>]*color=\")#[0-9A-Fa-f]{6,8}(\")")
            val m = p.matcher(xml)
            if (!m.find()) return xmlBytes
            return m.replaceAll(Matcher.quoteReplacement("${m.group(1)}$targetHex${m.group(2)}")).toByteArray(StandardCharsets.UTF_8)
        }

        @JvmStatic
        fun adaptColorOsDynamicXml(rawXmlName: String?, xmlBytes: ByteArray?, bg: IconBackdrop?, tone: IconTone?): ByteArray? {
            if (xmlBytes == null || xmlBytes.size == 0 || rawXmlName == null) return xmlBytes
            val isCal = rawXmlName.endsWith("calendar.xml")
            val isWeather = rawXmlName.endsWith("weather.xml")
            if (!isCal && !isWeather) return xmlBytes
            val textCol = resolveAdaptedTextColor(bg, tone)
            if (textCol == null) return xmlBytes
            return forceXmlTextColor(xmlBytes, textCol)
        }

        @Throws(IOException::class)
        private fun encodePng(bmp: Bitmap): ByteArray {
            val out = ByteArrayOutputStream(16384)
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("底板图片编码失败")
            }
            return out.toByteArray()
        }

        @JvmStatic
        @Throws(IOException::class)
        fun renderWrapperMask(
            w: Int, h: Int, format: ThemeArchive.Format?,
            bg: IconBackdrop?, tone: IconTone?,
        ): ByteArray? {
            if (bg == null || !bg.hasPlate()) return null
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(bmp)
                BackdropRenderer.drawPlateMask(c, dynamicPlateRect(format, Math.min(w, h), 0), bg)
                return encodePng(bmp)
            } finally {
                bmp.recycle()
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        fun renderWrapperPlate(
            w: Int, h: Int, format: ThemeArchive.Format?, bg: IconBackdrop?,
            tone: IconTone?, accentColor: Int, frostVariant: Boolean,
        ): ByteArray? {
            if (bg == null || !bg.hasPlate()) return null
            val plate = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(plate)
                BackdropRenderer.drawEmptyPlate(c, dynamicPlateRect(format, Math.min(w, h), 0), bg, tone, accentColor)
                if (frostVariant && !bg.isGlass() && !bg.isOutline()) {
                    val soft = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        val sc = Canvas(soft)
                        val p = Paint((Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                        p.setAlpha(224)
                        sc.drawBitmap(plate, 0f, 0f, p)
                        return encodePng(soft)
                    } finally {
                        soft.recycle()
                    }
                }
                return encodePng(plate)
            } finally {
                plate.recycle()
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        fun renderFolderPlate(
            w: Int, h: Int, bg: IconBackdrop?, tone: IconTone?,
            accentColor: Int, darkVariant: Boolean,
        ): ByteArray? {
            if (bg == null || !bg.hasPlate()) return null
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(bmp)
                val pad = Math.max(4, Math.round(Math.min(w, h) * 0.04f))
                val rect = RectF(pad.toFloat(), pad.toFloat(), (w - pad).toFloat(), (h - pad).toFloat())
                val path = BackdropRenderer.buildPlatePath(rect, bg.corner, bg.squircle)
                val useDark = darkVariant || isDarkPlateSafe(bg, tone)
                var topCol: Int
                var botCol: Int
                var rimCol: Int
                if (bg.isGlass()) {
                    topCol = if (useDark) 0xB8283447.toInt() else 0xB8F8FBFF.toInt()
                    botCol = if (useDark) 0x99161F2E.toInt() else 0x99DCE8F8.toInt()
                    rimCol = if (useDark) 0x80FFFFFF.toInt() else 0xB0FFFFFF.toInt()
                } else if (useDark) {
                    val tint = if (bg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM) bg.customColor else 0xFF1F2735.toInt()
                    topCol = mixRgbWithAlpha(tint, 0xFFFFFFFF.toInt(), 0.08f, 200)
                    botCol = mixRgbWithAlpha(tint, 0xFF0A0F1A.toInt(), 0.36f, 204)
                    rimCol = 0x4DFFFFFF
                } else {
                    val base: Int = if (bg.brandMode == IconBackdrop.BRAND_MODE_CUSTOM) bg.customColor else 0xFFF7F4EF.toInt()
                    topCol = mixRgbWithAlpha(base, 0xFFFFFFFF.toInt(), 0.25f, 208)
                    botCol = mixRgbWithAlpha(base, 0xFFE2E8F0.toInt(), 0.28f, 198)
                    rimCol = 0x99FFFFFF.toInt()
                }
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                if (bg.brandMode != IconBackdrop.BRAND_MODE_CUSTOM && accentColor != 0 &&
                        tone != null && tone.colorHarmony > IconTone.HARMONY_NONE && tone.colorHarmonyStrength > 0) {
                    val mixAmt = Math.min(0.24f, tone.colorHarmonyStrength * 0.0024f)
                    topCol = mixRgbWithAlpha(topCol, accentColor, mixAmt, Color.alpha(topCol))
                    botCol = mixRgbWithAlpha(botCol, accentColor, mixAmt * 0.7f, Color.alpha(botCol))
                }
                p.setStyle(Paint.Style.FILL)
                BackdropRenderer.setOpaqueShader(
                        p, LinearGradient(0f, rect.top, 0f, rect.bottom, topCol, botCol, Shader.TileMode.CLAMP))
                c.drawPath(path, p)
                if (bg.hasOverlay()) {
                    StylizedPlateRenderer.drawTopOverlayEffect(
                            c, RectF(0f, 0f, w.toFloat(), h.toFloat()), rect, path, Paint(Paint.ANTI_ALIAS_FLAG), bg)
                }
                p.setShader(null)
                p.setStyle(Paint.Style.STROKE)
                p.setStrokeWidth(Math.max(1.5f, Math.min(w, h) * 0.012f))
                p.setColor(rimCol)
                c.drawPath(path, p)
                return encodePng(bmp)
            } finally {
                bmp.recycle()
            }
        }

        private fun mixRgbWithAlpha(a: Int, b: Int, t: Float, alpha: Int): Int {
            val inv = 1f - t
            val r = Math.min(255, Math.max(0, Math.round(Color.red(a) * inv + Color.red(b) * t)))
            val g = Math.min(255, Math.max(0, Math.round(Color.green(a) * inv + Color.green(b) * t)))
            val bl = Math.min(255, Math.max(0, Math.round(Color.blue(a) * inv + Color.blue(b) * t)))
            return Color.argb(alpha, r, g, bl)
        }
    }
}
