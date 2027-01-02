package com.alice.toast

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.util.Pair
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Dual-track unadapted icon harmonizer:
 * - Track 1 (static): mask / back / upon layers for launchers and OEM themes.
 * - Track 2 (local): on-device real-time stylization of installed unadapted apps.
 */
class UnadaptedIconMask private constructor() {
    enum class Mode(@JvmField val key: String, @JvmField val label: String) {
        OFF("off", "关闭"),
        BOTH("both", "融合"),
        LOCAL_ONLY("local", "仅本机精修"),
        STATIC_ONLY("static", "仅桌面遮罩");

        fun includesLocal(): Boolean {
            return this === BOTH || this === LOCAL_ONLY
        }

        fun includesStatic(): Boolean {
            return this === BOTH || this === STATIC_ONLY
        }

        companion object {
            @JvmStatic
            fun fromKey(key: String?): Mode {
                if (key == null) return BOTH
                val k = key.trim { it <= ' ' }.lowercase(Locale.ROOT)
                for (m in values()) {
                    if (m.key.equals(k)) return m
                }
                return BOTH
            }
        }
    }

    class StaticLayers(
        @JvmField val backPng: ByteArray?,
        @JvmField val maskPng: ByteArray?,
        @JvmField val uponPng: ByteArray?,
        @JvmField val scaleFactor: Float,
    ) {
        fun scaleFactorString(): String {
            return String.format(Locale.ROOT, "%.2f", scaleFactor)
        }
    }

    private class StyleSpec(
        @JvmField val key: String,
        @JvmField val hasBackPlate: Boolean,
        @JvmField val hasUponOverlay: Boolean,
        @JvmField val scaleFactor: Float,
        @JvmField val platePadPct: Int, // Percent of full canvas per side for static/local plate.
    )

    private class BundledMask(
        @JvmField val backPng: ByteArray?,
        @JvmField val cutPng: ByteArray?,
        @JvmField val uponPng: ByteArray?,
        @JvmField val scale: Float,
        @JvmField val innerPad: Float,
    )

    companion object {
        private val SAFE_STYLE_KEY_RE = Regex("^[a-z0-9_]+$")
        private val sBundledCache = ConcurrentHashMap<String, BundledMask>()
        private val sMissingBundled = ConcurrentHashMap.newKeySet<String>()
        private val sPreviewCache = LruCache<String, Bitmap>(48)

        @JvmStatic
        fun clearPreviewCache() {
            sPreviewCache.evictAll()
        }

        /**
         * Inverts alpha values in-place to convert a positive mask (interior=255, exterior=0)
         * into a standard launcher DST_OUT mask (interior=0 transparent, exterior=255 opaque black).
         */
        @JvmStatic
        fun invertMaskAlphaPixels(pixels: IntArray) {
            for (i in pixels.indices) {
                val a = (pixels[i] ushr 24) and 0xFF
                pixels[i] = (255 - a) shl 24
            }
        }

        private fun invertMaskAlphaForLauncher(positiveMaskPng: ByteArray?): ByteArray? {
            if (positiveMaskPng == null || positiveMaskPng.isEmpty()) return null
            val src = BitmapFactory.decodeByteArray(positiveMaskPng, 0, positiveMaskPng.size) ?: return null
            val w = src.width
            val h = src.height
            var out: Bitmap? = null
            return try {
                val pixels = IntArray(w * h)
                src.getPixels(pixels, 0, w, 0, 0, w, h)
                invertMaskAlphaPixels(pixels)
                out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                out.setPixels(pixels, 0, w, 0, 0, w, h)
                encodePng(out)
            } finally {
                if (out != null && !out.isRecycled) out.recycle()
                if (!src.isRecycled) src.recycle()
            }
        }

        private fun extractSolidSilhouette(src: Bitmap, targetSize: Int): ByteArray? {
            val scaled = if (src.width == targetSize && src.height == targetSize) {
                src
            } else {
                Bitmap.createScaledBitmap(src, targetSize, targetSize, true)
            }
            var out: Bitmap? = null
            return try {
                val w = scaled.width
                val h = scaled.height
                val pixels = IntArray(w * h)
                scaled.getPixels(pixels, 0, w, 0, 0, w, h)
                for (i in pixels.indices) {
                    val a = (pixels[i] ushr 24) and 0xFF
                    pixels[i] = a shl 24
                }
                out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                out.setPixels(pixels, 0, w, 0, 0, w, h)
                encodePng(out)
            } finally {
                if (out != null && !out.isRecycled) out.recycle()
                if (scaled !== src && !scaled.isRecycled) scaled.recycle()
            }
        }

        @JvmStatic
        fun loadOrRenderPreview(
            ctx: Context?, flatComponent: String?, style: String?,
            globalBg: IconBackdrop?, px: Int,
        ): Bitmap? {
            if (ctx == null || flatComponent == null || flatComponent.isEmpty() || px <= 0) return null
            val bgKey = if (globalBg == null) "" else globalBg.cacheKey()
            val cacheKey = style + "|" + bgKey + "|" + px + "|" + flatComponent
            val cached = sPreviewCache.get(cacheKey)
            if (cached != null && !cached.isRecycled()) return cached
            val cn = ComponentName.unflattenFromString(flatComponent)
            if (cn == null) return null
            val raw = loadAppIconBitmap(ctx.getPackageManager(), cn, px)
            if (raw == null) return null
            var styled: Bitmap? = null
            try {
                styled = stylizeAppIcon(ctx, raw, px, 0, style, globalBg, null, 0)
                if (styled != null) sPreviewCache.put(cacheKey, styled)
                return styled
            } finally {
                if (styled !== raw && !raw.isRecycled()) raw.recycle()
            }
        }

        private fun readAssetOrNull(ctx: Context?, path: String): ByteArray? {
            if (ctx == null) return null
            try {
                ctx.getAssets().open(path).use { input ->
                    val out = ByteArrayOutputStream(16384)
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                    }
                    return if (out.size() > 0) out.toByteArray() else null
                }
            } catch (ignored: IOException) {
                return null
            }
        }

        private fun loadBundledMaskFromDir(ctx: Context, dirPrefix: String): BundledMask? {
            val back = readAssetOrNull(ctx, "$dirPrefix/back.png") ?: return null
            val cut = readAssetOrNull(ctx, "$dirPrefix/cut.png")
            val upon = readAssetOrNull(ctx, "$dirPrefix/upon.png")
            var scale = 0.70f
            var innerPad = 0.15f
            val metaBytes = readAssetOrNull(ctx, "$dirPrefix/meta.json")
            if (metaBytes != null) {
                try {
                    val obj = JSONObject(String(metaBytes, StandardCharsets.UTF_8))
                    scale = obj.optDouble("scale", scale.toDouble()).toFloat().coerceIn(0.45f, 0.98f)
                    innerPad = obj.optDouble("innerPad", innerPad.toDouble()).toFloat().coerceIn(0.01f, 0.30f)
                } catch (ignored: Throwable) {
                }
            }
            return BundledMask(back, cut, upon, scale, innerPad)
        }

        private fun loadBundledMask(ctx: Context?, style: String?): BundledMask? {
            if (ctx == null) return null
            val key = normStyle(style)
            if (!SAFE_STYLE_KEY_RE.matches(key)) return null
            sBundledCache[key]?.let { return it }
            if (key in sMissingBundled) return null
            val loaded = loadBundledMaskFromDir(ctx, "masks/$key")
                ?: if (key == normStyle(Product.STYLE)) loadBundledMaskFromDir(ctx, "mask") else null
            if (loaded != null) {
                sBundledCache[key] = loaded
                return loaded
            }
            sMissingBundled.add(key)
            return null
        }

        @Throws(IOException::class)
        private fun scalePngBytes(raw: ByteArray?, targetSize: Int): ByteArray? {
            if (raw == null || targetSize <= 0) return null
            val src = BitmapFactory.decodeByteArray(raw, 0, raw.size)
            if (src == null) return null
            if (src.getWidth() == targetSize && src.getHeight() == targetSize) {
                src.recycle()
                return raw
            }
            val dst = Bitmap.createScaledBitmap(src, targetSize, targetSize, true)
            try {
                return encodePng(dst)
            } finally {
                if (dst !== src && !dst.isRecycled()) dst.recycle()
                if (!src.isRecycled()) src.recycle()
            }
        }

        private fun normStyle(style: String?): String {
            if (style == null || style.trim { it <= ' ' }.isEmpty()) return "toast"
            val s = style.trim { it <= ' ' }.lowercase(Locale.ROOT)
            return if (s == "crystal") "ios6" else s
        }

        private fun specFor(rawStyle: String?, globalBg: IconBackdrop?): StyleSpec {
            val s = normStyle(rawStyle)
            val hasUserPlate = globalBg != null && globalBg.hasPlate()
            if (hasUserPlate) {
                return StyleSpec(s, true, false, 0.80f, 4)
            }
            return when (s) {
                "ios6" -> StyleSpec(s, false, true, 0.96f, 4)
                "liuli" -> StyleSpec(s, false, true, 0.96f, 4)
                "spatial" -> StyleSpec(s, false, true, 0.96f, 4)
                "kcute" -> StyleSpec(s, false, true, 0.94f, 4)
                "fangwu" -> StyleSpec(s, false, true, 0.96f, 4)
                "minimal" -> StyleSpec(s, false, true, 0.96f, 4)
                "blackgold" -> StyleSpec(s, true, true, 0.80f, 4)
                "glass", "line", "clearvoxel" -> StyleSpec(s, true, true, 0.80f, 4)
                "clear" -> StyleSpec(s, true, true, 0.82f, 4)
                "braun", "doodle", "layer", "nook" -> StyleSpec(s, true, true, 0.82f, 4)
                "irasutoya" -> StyleSpec(s, true, true, 0.84f, 4)
                "crossstitch", "perler", "push", "stainedglass" -> StyleSpec(s, true, true, 0.80f, 4)
                "sticker" -> StyleSpec(s, true, false, 0.82f, 4)
                "dotmatrix", "win95", "mac84" -> StyleSpec(s, false, true, 0.86f, 4)
                else -> StyleSpec(s, true, true, 0.84f, 4)
            }
        }

        @JvmStatic
        fun scaleFactorFor(style: String?, globalBg: IconBackdrop?): Float {
            return specFor(style, globalBg).scaleFactor
        }

        private fun buildSuperellipsePath(rect: RectF, exponent: Double): Path {
            val p = Path()
            val cx = rect.centerX()
            val cy = rect.centerY()
            val rx = rect.width() / 2f
            val ry = rect.height() / 2f
            val inv = 2.0 / exponent
            val steps = 96
            for (i in 0 until steps) {
                val theta = (Math.PI * 2.0 * i) / steps
                val ct = Math.cos(theta)
                val st = Math.sin(theta)
                val x = cx + (Math.signum(ct) * Math.pow(Math.abs(ct), inv) * rx).toFloat()
                val y = cy + (Math.signum(st) * Math.pow(Math.abs(st), inv) * ry).toFloat()
                if (i == 0) p.moveTo(x, y)
                else p.lineTo(x, y)
            }
            p.close()
            return p
        }

        private fun buildShapePath(rect: RectF, style: String?, globalBg: IconBackdrop?): Path {
            if (globalBg != null && globalBg.hasPlate()) {
                return BackdropRenderer.buildPlatePath(rect, globalBg.corner, globalBg.squircle)
            }
            val s = normStyle(style)
            val side = Math.min(rect.width(), rect.height())
            val p = Path()
            when (s) {
                "ios6" -> {
                    val r = side * 0.175f
                    p.addRoundRect(rect, r, r, Path.Direction.CW)
                    return p
                }
                "liuli", "minimal" -> return buildSuperellipsePath(rect, 4.2)
                "spatial" -> {
                    p.addOval(rect, Path.Direction.CW)
                    return p
                }
                "kcute" -> return buildSuperellipsePath(rect, 3.4)
                "fangwu" -> return buildSuperellipsePath(rect, 4.8)
                "dotmatrix", "win95", "mac84" -> {
                    val r = side * 0.12f
                    p.addRoundRect(rect, r, r, Path.Direction.CW)
                    return p
                }
                "stainedglass" -> {
                    val r = side * 0.018f
                    p.addRoundRect(rect, r, r, Path.Direction.CW)
                    return p
                }
                else -> return buildSuperellipsePath(rect, 4.2)
            }
        }

        private fun plateRect(size: Int, padPct: Int): RectF {
            val pad = size * (padPct / 100f)
            return RectF(pad, pad, size - pad, size - pad)
        }

        @Throws(IOException::class)
        private fun encodePng(bmp: Bitmap): ByteArray {
            val out = ByteArrayOutputStream(16384)
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("遮罩图片编码失败")
            }
            return out.toByteArray()
        }

        private fun renderMaskBitmap(size: Int, style: String?, globalBg: IconBackdrop?, padPct: Int): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val rect = plateRect(size, padPct)
            val s = normStyle(style)
            if (globalBg != null && globalBg.hasPlate()) {
                BackdropRenderer.drawPlateMask(c, rect, globalBg)
                return bmp
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.setColor(Color.BLACK)
            p.setStyle(Paint.Style.FILL)
            c.drawPath(buildShapePath(rect, s, globalBg), p)
            return bmp
        }

        private fun drawBackPlate(
            c: Canvas, rect: RectF, style: String?, globalBg: IconBackdrop?,
            globalTone: IconTone?, accentColor: Int,
        ) {
            val s = normStyle(style)
            if (globalBg != null && globalBg.hasPlate()) {
                BackdropRenderer.drawEmptyPlate(c, rect, globalBg, globalTone, accentColor)
                return
            }
            val path = buildShapePath(rect, s, globalBg)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.setStyle(Paint.Style.FILL)
            when (s) {
                "blackgold" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFF202328.toInt(), 0xFF141518.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "stainedglass" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFF1E222B.toInt(), 0xFF14171F.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "clear" -> {
                    p.setColor(0x3DFFFFFF)
                    c.drawPath(path, p)
                }
                "clearvoxel" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xD8FFFFFF.toInt(), 0xCCF1F5F9.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "glass" -> {
                    p.setShader(LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                            0x57F8FBFF, 0x48E6EFFB, Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "line" -> {
                    p.setColor(0x7012161E)
                    c.drawPath(path, p)
                }
                "braun" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFECE9E2.toInt(), 0xFFDDD8CE.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "crossstitch" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFF8F4EA.toInt(), 0xFFEDE6D6.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "doodle" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFFFFDF7.toInt(), 0xFFF5EFE2.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "irasutoya" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFFFFDF8.toInt(), 0xFFF7F1E5.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "layer" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFFFFFFF.toInt(), 0xFFF1F5F9.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "nook" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFFAF4E8.toInt(), 0xFFEFE5D2.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "perler" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFFAF8F3.toInt(), 0xFFEDE9DF.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "push" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFFFFDF8.toInt(), 0xFFEDE4D6.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "sticker" -> {
                    p.setColor(0xFFFFFEFA.toInt())
                    c.drawPath(path, p)
                }
                "sugar", "plush" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFFDFBF6.toInt(), 0xFFF4EDE2.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                "voxel", "sketch", "origami" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFF6F8FA.toInt(), 0xFFEAEFF5.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
                else -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xFFF8F4EC.toInt(), 0xFFEEE6D8.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(path, p)
                }
            }
        }

        private fun drawUponOverlay(c: Canvas, rect: RectF, style: String?, globalBg: IconBackdrop?) {
            val s = normStyle(style)
            val w = rect.width()
            val h = rect.height()
            val px = Math.max(1f, Math.min(w, h) / 192f)
            val shape = buildShapePath(rect, s, globalBg)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)

            c.save()
            c.clipPath(shape)
            when (s) {
                "ios6" -> {
                    // Classic crescent crystal gloss dome + top inner bevel + 1px dark rim.
                    val oval = RectF(
                            rect.left - w * 0.24f,
                            rect.top - h * 0.56f,
                            rect.right + w * 0.24f,
                            rect.top + h * 0.52f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.top + h * 0.52f,
                            intArrayOf(0x7AFFFFFF, 0x3DFFFFFF, 0x0CFFFFFF),
                            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP))
                    c.drawOval(oval, p)
                    p.setShader(null)
                    // Top soft inner bevel.
                    val bevelRect = RectF(rect)
                    bevelRect.inset(px * 1.2f, px * 1.2f)
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.0f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            intArrayOf(0x80FFFFFF.toInt(), 0x00FFFFFF, 0x33000000),
                            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(buildShapePath(bevelRect, s, globalBg), p)
                    // 1px outer anti-melt dark rim.
                    p.setShader(null)
                    p.setStrokeWidth(px * 1.2f)
                    p.setColor(0x40000000)
                    c.drawPath(shape, p)
                }
                "liuli" -> {
                    // Subtle top frosted sheen + 1.5px glass refraction rim.
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.top + h * 0.38f,
                            0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP))
                    c.drawRect(rect.left, rect.top, rect.right, rect.top + h * 0.38f, p)
                    p.setShader(null)
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.2f)
                    p.setShader(LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                            intArrayOf(0xCCFFFFFF.toInt(), 0x40FFFFFF, 0x80E2E8F0.toInt()),
                            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "spatial" -> {
                    // Subtle radial edge depth + crisp 1.5px optical ring.
                    p.setShader(RadialGradient(
                            rect.centerX(), rect.centerY(), w * 0.52f,
                            intArrayOf(0x00000000, 0x00000000, 0x26000000),
                            floatArrayOf(0f, 0.80f, 1f), Shader.TileMode.CLAMP))
                    c.drawRect(rect, p)
                    p.setShader(null)
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.2f)
                    p.setShader(LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                            intArrayOf(0xD9FFFFFF.toInt(), 0x55FFFFFF, 0x99CFD8E8.toInt()),
                            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "kcute" -> {
                    // Faint cream glaze + 1.5px warm cocoa hairline.
                    p.setColor(0x1FFFF7EA)
                    c.drawRect(rect, p)
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.6f)
                    p.setColor(0xCC6B4E3D.toInt())
                    c.drawPath(shape, p)
                }
                "fangwu", "minimal" -> {
                    // Subtle anti-melt micro bevel rim.
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.6f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            intArrayOf(0x55FFFFFF, 0x2294A3B8, 0x38000000),
                            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "blackgold" -> {
                    // Outer brushed dark bevel + inset 8% champagne gold hairline frame.
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.8f)
                    p.setColor(0x66F5DF9E)
                    c.drawPath(shape, p)
                    val innerFrame = RectF(rect)
                    val inset = Math.min(w, h) * 0.08f
                    innerFrame.inset(inset, inset)
                    p.setStrokeWidth(px * 1.8f)
                    p.setShader(LinearGradient(innerFrame.left, innerFrame.top, innerFrame.right, innerFrame.bottom,
                            intArrayOf(0xFFF5DF9E.toInt(), 0xFFD6B46C.toInt(), 0xFF8C6B2E.toInt(), 0xFFD6B46C.toInt()),
                            null, Shader.TileMode.CLAMP))
                    c.drawPath(buildShapePath(innerFrame, s, globalBg), p)
                }
                "glass" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.2f)
                    p.setShader(LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                            intArrayOf(0xE6FFFFFF.toInt(), 0x6679B8FF, 0x99A8D4FF.toInt()),
                            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "line" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.8f)
                    p.setColor(0xFFFFFFFF.toInt())
                    c.drawPath(shape, p)
                }
                "clear" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.0f)
                    p.setColor(0x94FFFFFF.toInt())
                    c.drawPath(shape, p)
                }
                "clearvoxel" -> {
                    val inner = RectF(rect)
                    inner.inset(Math.min(w, h) * 0.045f, Math.min(w, h) * 0.045f)
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.5f)
                    p.setColor(0x66FFFFFF)
                    c.drawPath(buildShapePath(inner, s, globalBg), p)
                    p.setStrokeWidth(px * 2.0f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xD4FFFFFF.toInt(), 0x667DA2CE.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "braun" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.6f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            intArrayOf(0xCCFDFBF7.toInt(), 0x66B6B0A4, 0x88847E73.toInt()),
                            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "crossstitch" -> {
                    val inner = RectF(rect)
                    inner.inset(Math.min(w, h) * 0.055f, Math.min(w, h) * 0.055f)
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.8f)
                    p.setColor(0xB39E8264.toInt())
                    p.setPathEffect(DashPathEffect(floatArrayOf(px * 6f, px * 4.5f), 0f))
                    c.drawPath(buildShapePath(inner, s, globalBg), p)
                    p.setPathEffect(null)
                    p.setStrokeWidth(px * 1.2f)
                    p.setColor(0x448C7258)
                    c.drawPath(shape, p)
                }
                "doodle" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.6f)
                    p.setColor(0xD93B3630.toInt())
                    c.drawPath(shape, p)
                }
                "irasutoya" -> {}
                "layer" -> {
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.top + h * 0.24f,
                            0x4DFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP))
                    c.drawRect(rect.left, rect.top, rect.right, rect.top + h * 0.24f, p)
                    p.setShader(null)
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.8f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            intArrayOf(0xFFFFFFFF.toInt(), 0x55CBD5E1, 0x8094A3B8.toInt()),
                            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "nook" -> {}
                "perler" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.8f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            0xCCFFFFFF.toInt(), 0x66B4AA99.toInt(), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
                "push" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 3.4f)
                    p.setColor(0xFF201E22.toInt())
                    c.drawPath(shape, p)
                }
                "stainedglass" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 3.0f)
                    p.setColor(0xFF0E1016.toInt())
                    c.drawPath(shape, p)
                    val inner = RectF(rect)
                    inner.inset(Math.min(w, h) * 0.045f, Math.min(w, h) * 0.045f)
                    p.setStrokeWidth(px * 1.6f)
                    p.setShader(LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                            intArrayOf(0x99F8FAFC.toInt(), 0x5594A3B8, 0x80E2E8F0.toInt()),
                            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(buildShapePath(inner, s, globalBg), p)
                }
                "dotmatrix", "win95" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.4f)
                    p.setColor(0xE6252328.toInt())
                    c.drawPath(shape, p)
                }
                "mac84" -> {
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 2.6f)
                    p.setColor(0xFF000000.toInt())
                    c.drawPath(shape, p)
                }
                "sticker" -> {}
                else -> {
                    // Restrained 1px inner bevel for freeform backing plates.
                    p.setStyle(Paint.Style.STROKE)
                    p.setStrokeWidth(px * 1.5f)
                    p.setShader(LinearGradient(0f, rect.top, 0f, rect.bottom,
                            intArrayOf(0x99FFFFFF.toInt(), 0x268C7D6B, 0x33000000),
                            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP))
                    c.drawPath(shape, p)
                }
            }
            c.restore()
        }

        @JvmStatic
        @Throws(IOException::class)
        fun renderVendorSlot(
            slot: String?, size: Int, style: String?,
            globalBg: IconBackdrop?, globalTone: IconTone?, accentColor: Int,
        ): ByteArray? {
            return renderVendorSlot(null, slot, size, style, globalBg, globalTone, accentColor)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun renderVendorSlot(
            ctx: Context?, slot: String?, size: Int, style: String?,
            globalBg: IconBackdrop?, globalTone: IconTone?, accentColor: Int,
        ): ByteArray? {
            if (slot == null || size <= 0) return null
            val hasUserPlate = globalBg != null && globalBg.hasPlate()
            if (!hasUserPlate) {
                val bundled = loadBundledMask(ctx, style)
                if (bundled != null) {
                    if ("back".equals(slot)) return scalePngBytes(bundled.backPng, size)
                    if ("mask".equals(slot)) return scalePngBytes(if (bundled.cutPng != null) bundled.cutPng else bundled.backPng, size)
                    if ("upon".equals(slot)) return scalePngBytes(bundled.uponPng, size)
                }
            }
            val spec = specFor(style, globalBg)
            val rect = plateRect(size, spec.platePadPct)
            when (slot) {
                "mask" -> {
                    val bmp = renderMaskBitmap(size, spec.key, globalBg, spec.platePadPct)
                    try {
                        return encodePng(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
                "back" -> {
                    if (!spec.hasBackPlate) return null
                    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                    try {
                        val c = Canvas(bmp)
                        drawBackPlate(c, rect, spec.key, globalBg, globalTone, accentColor)
                        return encodePng(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
                "upon" -> {
                    if (!spec.hasUponOverlay) return null
                    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                    try {
                        val c = Canvas(bmp)
                        drawUponOverlay(c, rect, spec.key, globalBg)
                        return encodePng(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
                else -> return null
            }
        }

        /**
         * Renders the full outer silhouette mask (~91–92% fill) for OriginOS launcher/icon_mask.png
         * so stock/adapted icons are never cropped down to a narrow inner cutout window.
         */
        @JvmStatic
        @Throws(IOException::class)
        fun renderVivoOuterMask(
            ctx: Context?, size: Int, style: String?, globalBg: IconBackdrop?,
        ): ByteArray? {
            if (size <= 0) return null
            val hasUserPlate = globalBg != null && globalBg.hasPlate()
            if (!hasUserPlate) {
                val bundled = loadBundledMask(ctx, style)
                if (bundled?.backPng != null) {
                    val backBmp = BitmapFactory.decodeByteArray(bundled.backPng, 0, bundled.backPng.size)
                    if (backBmp != null) {
                        return try {
                            extractSolidSilhouette(backBmp, size)
                        } finally {
                            if (!backBmp.isRecycled) backBmp.recycle()
                        }
                    }
                }
            }
            val spec = specFor(style, globalBg)
            val bmp = renderMaskBitmap(size, spec.key, globalBg, spec.platePadPct)
            return try {
                encodePng(bmp)
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        fun renderStaticLayers(
            size: Int, style: String?, globalBg: IconBackdrop?,
            globalTone: IconTone?, accentColor: Int,
        ): StaticLayers {
            return renderStaticLayers(null, size, style, globalBg, globalTone, accentColor)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun renderStaticLayers(
            ctx: Context?, size: Int, style: String?, globalBg: IconBackdrop?,
            globalTone: IconTone?, accentColor: Int,
        ): StaticLayers {
            val hasUserPlate = globalBg != null && globalBg.hasPlate()
            val bundled = if (hasUserPlate) null else loadBundledMask(ctx, style)
            val spec = specFor(style, globalBg)
            val back = renderVendorSlot(ctx, "back", size, spec.key, globalBg, globalTone, accentColor)
            val positiveMask = renderVendorSlot(ctx, "mask", size, spec.key, globalBg, globalTone, accentColor)
            val launcherMask = invertMaskAlphaForLauncher(positiveMask)
            val upon = renderVendorSlot(ctx, "upon", size, spec.key, globalBg, globalTone, accentColor)
            val scale = when {
                hasUserPlate -> 0.80f
                bundled != null -> bundled.scale
                else -> spec.scaleFactor
            }
            return StaticLayers(back, launcherMask, upon, scale)
        }

        @JvmStatic
        fun loadAppIconBitmap(pm: PackageManager?, cn: ComponentName?, renderSize: Int): Bitmap? {
            if (pm == null || cn == null || renderSize <= 0) return null
            var d: Drawable? = null
            try {
                d = pm.getActivityIcon(cn)
            } catch (ignored: Throwable) {
            }
            if (d == null) {
                try {
                    d = pm.getApplicationIcon(cn.getPackageName())
                } catch (ignored: Throwable) {
                }
            }
            if (d == null) return null
            val bmp = Bitmap.createBitmap(renderSize, renderSize, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(bmp)
                c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                val mutable = if (d.getConstantState() != null) d.getConstantState()!!.newDrawable().mutate() else d
                mutable.setBounds(0, 0, renderSize, renderSize)
                mutable.draw(c)
                return bmp
            } catch (ignored: Throwable) {
                bmp.recycle()
                return null
            }
        }

        @JvmStatic
        fun stylizeAppIcon(
            rawApp: Bitmap?, targetSize: Int, inset: Int, style: String?,
            globalBg: IconBackdrop?, globalTone: IconTone?, accentColor: Int,
        ): Bitmap? {
            return stylizeAppIcon(null, rawApp, targetSize, inset, style, globalBg, globalTone, accentColor)
        }

        private fun stylizeForegroundForStyle(rawApp: Bitmap, s: String): Bitmap? =
            MaskStyleEffects.stylizeForeground(rawApp, s)

        private fun centerCropRect(srcW: Int, srcH: Int, box: RectF): RectF {
            val sw = srcW.coerceAtLeast(1).toFloat()
            val sh = srcH.coerceAtLeast(1).toFloat()
            val ratio = maxOf(box.width() / sw, box.height() / sh)
            val rw = sw * ratio
            val rh = sh * ratio
            val cx = box.centerX()
            val cy = box.centerY()
            return RectF(cx - rw / 2f, cy - rh / 2f, cx + rw / 2f, cy + rh / 2f)
        }

        @JvmStatic
        fun stylizeAppIcon(
            ctx: Context?, rawApp: Bitmap?, targetSize: Int, inset: Int, style: String?,
            globalBg: IconBackdrop?, globalTone: IconTone?, accentColor: Int,
        ): Bitmap? {
            if (rawApp == null || rawApp.isRecycled() || targetSize <= 0) return null
            val hasUserPlate = globalBg != null && globalBg.hasPlate()
            val spec = specFor(style, globalBg)
            val bundled = if (hasUserPlate) null else loadBundledMask(ctx, style)
            val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val outCanvas = Canvas(out)
            val innerSize = Math.max(1, targetSize - 2 * inset)
            val targetRect = RectF(inset.toFloat(), inset.toFloat(), (inset + innerSize).toFloat(), (inset + innerSize).toFloat())

            var processed: Bitmap? = null
            var backBmp: Bitmap? = null
            var cutBmp: Bitmap? = null
            var uponBmp: Bitmap? = null
            var maskedFg: Bitmap? = null
            try {
                val s = spec.key
                processed = stylizeForegroundForStyle(rawApp, s)
                val drawSrc = processed ?: rawApp

                if (hasUserPlate) {
                    val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    BackdropRenderer.drawForegroundOnBackdrop(outCanvas, targetRect, drawSrc, globalTone, globalBg, fgPaint, null)
                    return out
                }

                val canGradeTone = globalTone != null && !globalTone.isDefault && !MaskStyleEffects.preservesOwnPalette(s)
                val hasOverlay = globalBg != null && globalBg.hasOverlay()
                val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

                // Plateless packs (clear, line, glass): draw stylized foreground directly onto transparent canvas
                // so unadapted apps match the real adapted icons 1:1 without a fake frame.
                if (MaskStyleEffects.isPlatelessLocal(s)) {
                    if (canGradeTone) {
                        p.setColorFilter(globalTone!!.filter)
                    }
                    val fgRatio = if (s == "glass") 0.94f else 0.90f
                    val side = innerSize * fgRatio
                    val cx = targetRect.centerX()
                    val cy = targetRect.centerY()
                    val box = RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
                    val dst = centerCropRect(drawSrc.width, drawSrc.height, box)
                    outCanvas.drawBitmap(drawSrc, null, dst, p)
                    if (hasOverlay) {
                        val overlaid = IconTone.applyBitmap(out, null, globalBg, targetSize)
                        if (overlaid !== out && !out.isRecycled) out.recycle()
                        return overlaid
                    }
                    return out
                }

                if (canGradeTone && bundled == null) {
                    p.setColorFilter(globalTone!!.filter)
                }

                if (bundled != null && bundled.backPng != null) {
                    backBmp = BitmapFactory.decodeByteArray(bundled.backPng, 0, bundled.backPng.size)
                    if (backBmp != null) {
                        val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        outCanvas.drawBitmap(backBmp, null, targetRect, bp)

                        maskedFg = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
                        val fgCanvas = Canvas(maskedFg)
                        val side = innerSize * bundled.scale
                        val cx = targetRect.centerX()
                        val cy = targetRect.centerY()
                        val box = RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
                        val dst = centerCropRect(drawSrc.width, drawSrc.height, box)
                        if (bundled.cutPng != null) {
                            cutBmp = BitmapFactory.decodeByteArray(bundled.cutPng, 0, bundled.cutPng.size)
                        }
                        if (cutBmp != null) {
                            val cp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                            fgCanvas.drawBitmap(cutBmp, null, targetRect, cp)
                            val srcIn = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                            srcIn.setXfermode(PorterDuffXfermode(PorterDuff.Mode.SRC_IN))
                            fgCanvas.drawBitmap(drawSrc, null, dst, srcIn)
                        } else {
                            val innerClip = Path()
                            val r = side * 0.22f
                            innerClip.addRoundRect(box, r, r, Path.Direction.CW)
                            fgCanvas.save()
                            fgCanvas.clipPath(innerClip)
                            fgCanvas.drawBitmap(drawSrc, null, dst, p)
                            fgCanvas.restore()
                        }
                        val compP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        outCanvas.drawBitmap(maskedFg, 0f, 0f, compP)

                        if (bundled.uponPng != null) {
                            uponBmp = BitmapFactory.decodeByteArray(bundled.uponPng, 0, bundled.uponPng.size)
                            if (uponBmp != null) {
                                outCanvas.drawBitmap(uponBmp, null, targetRect, compP)
                            }
                        }
                        if (canGradeTone || hasOverlay) {
                            val graded = IconTone.applyBitmap(
                                out,
                                if (canGradeTone) globalTone else null,
                                if (hasOverlay) globalBg else null,
                                targetSize,
                            )
                            if (graded !== out && !out.isRecycled) out.recycle()
                            return graded
                        }
                        return out
                    }
                }

                // Align closed edge-to-edge masks with normalized 280/288 (~94.6% target content ratio 212/224) adapted icons.
                var shapeRect = targetRect
                if (!spec.hasBackPlate && inset == 0) {
                    val pad = innerSize * 0.027f
                    shapeRect = RectF(targetRect.left + pad, targetRect.top + pad,
                            targetRect.right - pad, targetRect.bottom - pad)
                }
                val clipPath = buildShapePath(shapeRect, s, globalBg)
                outCanvas.save()
                outCanvas.clipPath(clipPath)
                if (spec.hasBackPlate) {
                    drawBackPlate(outCanvas, shapeRect, s, globalBg, globalTone, accentColor)
                    val side = shapeRect.width() * spec.scaleFactor
                    val cx = shapeRect.centerX()
                    val cy = shapeRect.centerY()
                    val box = RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
                    val dst = centerCropRect(drawSrc.width, drawSrc.height, box)
                    outCanvas.drawBitmap(drawSrc, null, dst, p)
                } else {
                    // Edge-to-edge fill inside the unified contour (scale gently slightly above 1.0 to hide rounded corners of raw icons).
                    val padOut = shapeRect.width() * 0.04f
                    val box = RectF(shapeRect.left - padOut, shapeRect.top - padOut,
                            shapeRect.right + padOut, shapeRect.bottom + padOut)
                    val dst = centerCropRect(drawSrc.width, drawSrc.height, box)
                    outCanvas.drawBitmap(drawSrc, null, dst, p)
                }
                outCanvas.restore()

                if (spec.hasUponOverlay) {
                    drawUponOverlay(outCanvas, shapeRect, s, globalBg)
                }
                if (hasOverlay) {
                    val overlaid = IconTone.applyBitmap(out, null, globalBg, targetSize)
                    if (overlaid !== out && !out.isRecycled) out.recycle()
                    return overlaid
                }
                return out
            } finally {
                if (processed != null && processed !== rawApp && !processed.isRecycled()) processed.recycle()
                if (backBmp != null && !backBmp.isRecycled()) backBmp.recycle()
                if (cutBmp != null && !cutBmp.isRecycled()) cutBmp.recycle()
                if (uponBmp != null && !uponBmp.isRecycled()) uponBmp.recycle()
                if (maskedFg != null && !maskedFg.isRecycled()) maskedFg.recycle()
            }
        }

        private fun makeSampleIcon(px: Int, index: Int): Bitmap {
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val r = px * 0.22f
            val body = RectF(px * 0.05f, px * 0.05f, px * 0.95f, px * 0.95f)
            if (index == 0) {
                p.setShader(LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), 0xFF2B7FFF.toInt(), 0xFF14C2FF.toInt(), Shader.TileMode.CLAMP))
                c.drawRoundRect(body, r, r, p)
                p.setShader(null)
                p.setColor(Color.WHITE)
                c.drawCircle(px * 0.5f, px * 0.44f, px * 0.19f, p)
                c.drawRoundRect(RectF(px * 0.26f, px * 0.66f, px * 0.74f, px * 0.78f),
                        px * 0.06f, px * 0.06f, p)
            } else if (index == 1) {
                p.setShader(LinearGradient(0f, 0f, 0f, px.toFloat(), 0xFFFF6B5B.toInt(), 0xFFFF3366.toInt(), Shader.TileMode.CLAMP))
                c.drawRoundRect(body, r, r, p)
                p.setShader(null)
                p.setColor(Color.WHITE)
                val tri = Path()
                tri.moveTo(px * 0.40f, px * 0.30f)
                tri.lineTo(px * 0.72f, px * 0.50f)
                tri.lineTo(px * 0.40f, px * 0.70f)
                tri.close()
                c.drawPath(tri, p)
            } else {
                p.setShader(LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), 0xFF34C759.toInt(), 0xFF0A8F4A.toInt(), Shader.TileMode.CLAMP))
                c.drawRoundRect(body, r, r, p)
                p.setShader(null)
                p.setColor(Color.WHITE)
                p.setStyle(Paint.Style.STROKE)
                p.setStrokeWidth(px * 0.09f)
                p.setStrokeCap(Paint.Cap.ROUND)
                c.drawCircle(px * 0.5f, px * 0.5f, px * 0.22f, p)
                p.setStyle(Paint.Style.FILL)
                c.drawCircle(px * 0.5f, px * 0.5f, px * 0.08f, p)
            }
            return bmp
        }

        @JvmStatic
        fun renderPreviewSamples(
            ctx: Context, style: String?,
            globalBg: IconBackdrop?, globalTone: IconTone?,
            accentColor: Int, px: Int,
        ): List<Pair<Bitmap, Bitmap>> {
            val out = ArrayList<android.util.Pair<Bitmap, Bitmap>>(3)
            val size = Math.max(48, px)
            for (i in 0 until 3) {
                val raw = makeSampleIcon(size, i)
                val styled = stylizeAppIcon(ctx, raw, size, 0, style, globalBg, globalTone, accentColor)
                out.add(Pair(raw, styled ?: raw))
            }
            return out
        }
    }
}
