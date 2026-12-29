package com.alice.tusi.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Full 2D icon studio pipeline:
 * - 4 plate shapes + 12 backdrop plate materials
 * - 10 color harmony grading looks + brightness / contrast / saturation / warmth / hue shift
 * - 8 foreground craft effects (mono / duotone metallic / ink outline / sticker white edge)
 * - drop shadow, neon glow, subtle bevel emboss, opacity
 * - 7 optical overlay finishes (gloss arc, glass rim, droplet, prism, sun window, chrome, gold frame)
 * - regional compact badge + style-harmonized unadapted icon mask
 */
object IconTransformEngine {
    const val DEFAULT_OUTPUT_SIZE = 288

    fun needsTransform(
        tone: StudioToneConfig,
        backdrop: StudioBackdropConfig,
        regionBadge: String?,
        forcePlateForUnadapted: Boolean = false,
    ): Boolean = !tone.isIdentity || backdrop.hasVisualEffect || !regionBadge.isNullOrBlank() || forcePlateForUnadapted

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

    /**
     * Renders an unadapted app launcher icon onto a style-harmonized squircle plate.
     */
    fun renderMaskedAppBitmap(
        src: Bitmap,
        primaryStyleId: String,
        tone: StudioToneConfig,
        backdrop: StudioBackdropConfig,
        outputSize: Int = DEFAULT_OUTPUT_SIZE,
    ): Bitmap {
        // Use the migrated real 3-layer per-style mask when no custom DIY plate overrides it.
        if (!backdrop.isEnabled) {
            val maskBundle = StudioAssetsStore.loadStyleMask(primaryStyleId)
            if (maskBundle != null) {
                val result = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(result)
                val full = RectF(0f, 0f, outputSize.toFloat(), outputSize.toFloat())
                val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(maskBundle.back, null, full, p)

                val layer = canvas.saveLayer(full, null)
                val pad = outputSize * maskBundle.innerPad
                val drawRect = RectF(pad, pad, outputSize - pad, outputSize - pad)
                val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                buildColorMatrix(tone)?.let { fgPaint.colorFilter = ColorMatrixColorFilter(it) }
                val ratio = maxOf(drawRect.width() / src.width.coerceAtLeast(1), drawRect.height() / src.height.coerceAtLeast(1))
                val rw = src.width * ratio
                val rh = src.height * ratio
                canvas.drawBitmap(src, null, RectF(drawRect.centerX() - rw / 2f, drawRect.centerY() - rh / 2f, drawRect.centerX() + rw / 2f, drawRect.centerY() + rh / 2f), fgPaint)
                if (maskBundle.cut != null && !maskBundle.cut.isRecycled) {
                    val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                    }
                    canvas.drawBitmap(maskBundle.cut, null, full, maskPaint)
                }
                canvas.restoreToCount(layer)
                if (maskBundle.upon != null && !maskBundle.upon.isRecycled) {
                    canvas.drawBitmap(maskBundle.upon, null, full, p)
                }
                return result
            }
        }

        val effectiveBackdrop = if (backdrop.isEnabled) {
            backdrop
        } else {
            val fallbackPreset = when (primaryStyleId.lowercase()) {
                "glass", "crystal", "ios6", "liuli" -> StudioBackdropPreset.LIQUID_GLASS
                "sugar", "voxel" -> StudioBackdropPreset.CERAMIC_WHITE
                else -> StudioBackdropPreset.WARM_CREAM
            }
            backdrop.copy(
                preset = fallbackPreset,
                foregroundScalePercent = 76,
                shape = StudioPlateShape.SQUIRCLE,
            )
        }
        val result = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val pad = outputSize * 0.075f
        val platePath = buildPlatePath(outputSize.toFloat(), pad, effectiveBackdrop.shape, effectiveBackdrop.cornerPercent)

        drawBackdropPlate(canvas, outputSize.toFloat(), pad, platePath, effectiveBackdrop, null)

        // Clip launcher icon gently into inner rounded mask so sharp corners stay clean.
        val innerPad = outputSize * (0.5f - (effectiveBackdrop.foregroundScalePercent / 100f) * 0.43f)
        val innerPath = buildPlatePath(outputSize.toFloat(), innerPad, StudioPlateShape.SQUIRCLE, effectiveBackdrop.cornerPercent)
        val save = canvas.save()
        canvas.clipPath(innerPath)
        val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        buildColorMatrix(tone)?.let { fgPaint.colorFilter = ColorMatrixColorFilter(it) }
        val drawRect = RectF(innerPad, innerPad, outputSize - innerPad, outputSize - innerPad)
        val ratio = maxOf(drawRect.width() / src.width.coerceAtLeast(1), drawRect.height() / src.height.coerceAtLeast(1))
        val rw = src.width * ratio
        val rh = src.height * ratio
        val rLeft = drawRect.centerX() - rw / 2f
        val rTop = drawRect.centerY() - rh / 2f
        canvas.drawBitmap(src, null, RectF(rLeft, rTop, rLeft + rw, rTop + rh), fgPaint)
        canvas.restoreToCount(save)

        if (effectiveBackdrop.overlay != StudioPlateOverlay.NONE) {
            drawOverlayFinish(canvas, outputSize.toFloat(), platePath, effectiveBackdrop.overlay, effectiveBackdrop.overlayStrength)
        } else {
            drawOverlayFinish(canvas, outputSize.toFloat(), platePath, StudioPlateOverlay.GLASS_RIM, 42)
        }
        return result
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
        val sizeF = outputSize.toFloat()
        val useBackdrop = backdrop.isEnabled || forcePlate
        val pad = sizeF * 0.08f
        val platePath = buildPlatePath(sizeF, pad, backdrop.shape, backdrop.cornerPercent)

        if (useBackdrop) {
            val effectiveBg = if (backdrop.isEnabled) backdrop else backdrop.copy(preset = StudioBackdropPreset.WARM_CREAM)
            drawBackdropPlate(canvas, sizeF, pad, platePath, effectiveBg, brandHex)
        }

        val scaleFactor = (tone.scalePercent / 100f) *
            if (useBackdrop) (backdrop.foregroundScalePercent / 100f) else 1f
        val drawW = sizeF * scaleFactor
        val drawH = sizeF * scaleFactor
        val left = (sizeF - drawW) / 2f
        val top = (sizeF - drawH) / 2f
        val ratio = minOf(drawW / src.width.coerceAtLeast(1), drawH / src.height.coerceAtLeast(1))
        val rw = src.width * ratio
        val rh = src.height * ratio
        val rLeft = left + (drawW - rw) / 2f
        val rTop = top + (drawH - rh) / 2f
        val dstRect = RectF(rLeft, rTop, rLeft + rw, rTop + rh)

        // Foreground alpha silhouette for shadow / glow / sticker / ink outline
        val needsAlphaSil = tone.shadow > 0 || tone.glow > 0 ||
            tone.fgEffect == StudioFgEffect.STICKER || tone.fgEffect == StudioFgEffect.INK_OUTLINE
        val alphaBmp = if (needsAlphaSil) src.extractAlpha() else null

        if (tone.shadow > 0 && alphaBmp != null) {
            val sAlpha = (tone.shadow * 1.45f).toInt().coerceIn(0, 175)
            val blurR = (sizeF * (0.015f + tone.shadow * 0.00055f)).coerceAtLeast(1f)
            val offsetY = sizeF * (0.012f + tone.shadow * 0.0003f)
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = Color.argb(sAlpha, 8, 12, 20)
                maskFilter = BlurMaskFilter(blurR, BlurMaskFilter.Blur.NORMAL)
            }
            val sr = RectF(dstRect).apply { offset(0f, offsetY) }
            canvas.drawBitmap(alphaBmp, null, sr, shadowPaint)
        }

        if (tone.glow > 0 && alphaBmp != null) {
            val glowColor = if (tone.fgEffect == StudioFgEffect.DUOTONE_GOLD) 0xFFFFD166.toInt()
            else if (tone.fgEffect == StudioFgEffect.MONO_CUSTOM) tone.fgAccentArgb
            else if (!brandHex.isNullOrBlank()) runCatching { Color.parseColor(brandHex) }.getOrDefault(tone.fgAccentArgb)
            else tone.fgAccentArgb
            val gAlpha = (tone.glow * 1.65f).toInt().coerceIn(0, 195)
            val blurR = (sizeF * (0.025f + tone.glow * 0.0007f)).coerceAtLeast(1.5f)
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = Color.argb(gAlpha, Color.red(glowColor), Color.green(glowColor), Color.blue(glowColor))
                maskFilter = BlurMaskFilter(blurR, BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawBitmap(alphaBmp, null, dstRect, glowPaint)
        }

        if (tone.fgEffect == StudioFgEffect.STICKER && alphaBmp != null) {
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = Color.WHITE
            }
            val step = sizeF * 0.026f
            val offsets = arrayOf(
                -step to 0f, step to 0f, 0f to -step, 0f to step,
                -step * 0.72f to -step * 0.72f, step * 0.72f to -step * 0.72f,
                -step * 0.72f to step * 0.72f, step * 0.72f to step * 0.72f,
            )
            offsets.forEach { (dx, dy) ->
                val r = RectF(dstRect).apply { offset(dx, dy) }
                canvas.drawBitmap(alphaBmp, null, r, ringPaint)
            }
        }

        if (tone.fgEffect == StudioFgEffect.INK_OUTLINE && alphaBmp != null) {
            val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = Color.rgb(24, 26, 32)
            }
            val step = sizeF * 0.015f
            val offsets = arrayOf(
                -step to 0f, step to 0f, 0f to -step, 0f to step,
                -step * 0.7f to -step * 0.7f, step * 0.7f to -step * 0.7f,
                -step * 0.7f to step * 0.7f, step * 0.7f to step * 0.7f,
            )
            offsets.forEach { (dx, dy) ->
                val r = RectF(dstRect).apply { offset(dx, dy) }
                canvas.drawBitmap(alphaBmp, null, r, inkPaint)
            }
        }

        // Main foreground layer with color adjustments & craft effect
        val fgAlpha = (tone.opacityPercent * 255 / 100).coerceIn(100, 255)
        val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = fgAlpha
        }
        val colorFilter = buildForegroundColorFilter(tone)
        if (colorFilter != null) fgPaint.colorFilter = colorFilter

        if (tone.fgEffect == StudioFgEffect.DUOTONE_GOLD || tone.fgEffect == StudioFgEffect.DUOTONE_CHROME) {
            val layer = canvas.saveLayer(dstRect, null)
            canvas.drawBitmap(src, null, dstRect, fgPaint)
            val gradColors = if (tone.fgEffect == StudioFgEffect.DUOTONE_GOLD) {
                intArrayOf(0xFFFFF1BD.toInt(), 0xFFD9A648.toInt(), 0xFF8A5D1F.toInt())
            } else {
                intArrayOf(0xFFF8FAFC.toInt(), 0xFF94A3B8.toInt(), 0xFF334155.toInt())
            }
            val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(dstRect.left, dstRect.top, dstRect.right, dstRect.bottom, gradColors, floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            }
            canvas.drawRect(dstRect, metalPaint)
            canvas.restoreToCount(layer)
        } else {
            canvas.drawBitmap(src, null, dstRect, fgPaint)
        }

        // Subtle bevel emboss highlight along top-left edge of foreground
        if (tone.emboss > 0 && alphaBmp != null) {
            val layer = canvas.saveLayer(dstRect, null)
            val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                color = Color.argb((tone.emboss * 1.15f).toInt().coerceIn(0, 120), 255, 255, 255)
                maskFilter = BlurMaskFilter(sizeF * 0.014f, BlurMaskFilter.Blur.NORMAL)
            }
            val hr = RectF(dstRect).apply { offset(-sizeF * 0.01f, -sizeF * 0.012f) }
            canvas.drawBitmap(alphaBmp, null, hr, highlightPaint)
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            canvas.drawBitmap(alphaBmp, null, dstRect, maskPaint)
            canvas.restoreToCount(layer)
        }

        alphaBmp?.recycle()

        if (backdrop.overlay != StudioPlateOverlay.NONE) {
            val clipPath = if (useBackdrop) platePath else buildPlatePath(sizeF, sizeF * 0.06f, backdrop.shape, backdrop.cornerPercent)
            drawOverlayFinish(canvas, sizeF, clipPath, backdrop.overlay, backdrop.overlayStrength)
        }

        if (!regionBadge.isNullOrBlank()) {
            drawRegionBadge(canvas, sizeF, regionBadge.take(2), brandHex)
        }
        return result
    }

    private fun drawBackdropPlate(
        canvas: Canvas,
        size: Float,
        pad: Float,
        path: Path,
        backdrop: StudioBackdropConfig,
        brandHex: String?,
    ) {
        val brandColor = if (!brandHex.isNullOrBlank()) {
            runCatching { Color.parseColor(brandHex) }.getOrDefault(0xFF475569.toInt())
        } else {
            0xFF475569.toInt()
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.014f
        }

        when (backdrop.preset) {
            StudioBackdropPreset.NONE -> return
            StudioBackdropPreset.IMAGE_PLATE -> {
                val loaded = StudioAssetsStore.loadBackdrop(backdrop.plateAssetId) ?: return
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                if (loaded.hasNativeAlpha) {
                    canvas.drawBitmap(loaded.bitmap, null, RectF(0f, 0f, size, size), imgPaint)
                } else {
                    val save = canvas.save()
                    canvas.clipPath(path)
                    val rect = RectF(pad, pad, size - pad, size - pad)
                    canvas.drawBitmap(loaded.bitmap, null, rect, imgPaint)
                    canvas.restoreToCount(save)
                }
            }
            StudioBackdropPreset.LIQUID_GLASS -> {
                fillPaint.shader = LinearGradient(
                    pad, pad, size - pad, size - pad,
                    intArrayOf(0x90FFFFFF.toInt(), 0x42E8F1FF, 0x62CBD5E1),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawPath(path, fillPaint)
                strokePaint.shader = LinearGradient(
                    pad, pad, size - pad, size - pad,
                    intArrayOf(0xD9FFFFFF.toInt(), 0x33FFFFFF, 0x80FFFFFF.toInt()),
                    null,
                    Shader.TileMode.CLAMP,
                )
                strokePaint.strokeWidth = size * 0.02f
                canvas.drawPath(path, strokePaint)
            }
            StudioBackdropPreset.OBSIDIAN_GOLD -> {
                fillPaint.shader = LinearGradient(
                    pad, pad, size - pad, size - pad,
                    intArrayOf(0xFF282A30.toInt(), 0xFF15161A.toInt()),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawPath(path, fillPaint)
                strokePaint.shader = LinearGradient(
                    pad, pad, size - pad, size - pad,
                    intArrayOf(0xFFF3D48B.toInt(), 0xFF9A6F2E.toInt(), 0xFFE6C275.toInt()),
                    null,
                    Shader.TileMode.CLAMP,
                )
                strokePaint.strokeWidth = size * 0.022f
                canvas.drawPath(path, strokePaint)
            }
            StudioBackdropPreset.GRADIENT_AURORA -> {
                fillPaint.shader = LinearGradient(
                    pad, pad, size - pad, size - pad,
                    intArrayOf(0xCC38BDF8.toInt(), 0xCC818CF8.toInt(), 0xCCF472B6.toInt()),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawPath(path, fillPaint)
                strokePaint.color = 0x7AFFFFFF
                strokePaint.strokeWidth = size * 0.018f
                canvas.drawPath(path, strokePaint)
            }
            StudioBackdropPreset.KEYCAP -> {
                fillPaint.shader = LinearGradient(
                    pad, pad, pad, size - pad,
                    intArrayOf(0xFF3E4452.toInt(), 0xFF1E222A.toInt()),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawPath(path, fillPaint)
                val innerPad = pad + size * 0.055f
                val innerPath = buildPlatePath(size, innerPad, backdrop.shape, (backdrop.cornerPercent - 4).coerceAtLeast(8))
                val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        innerPad, innerPad, innerPad, size - innerPad,
                        intArrayOf(0xFF4B5263.toInt(), 0xFF2B303B.toInt()),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawPath(innerPath, capPaint)
                strokePaint.color = 0x45FFFFFF
                strokePaint.strokeWidth = size * 0.01f
                canvas.drawPath(innerPath, strokePaint)
            }
            StudioBackdropPreset.OUTLINE_NEON -> {
                fillPaint.color = 0x260F172A
                canvas.drawPath(path, fillPaint)
                val glowStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = size * 0.036f
                    color = 0x8038BDF8.toInt()
                    maskFilter = BlurMaskFilter(size * 0.025f, BlurMaskFilter.Blur.NORMAL)
                }
                canvas.drawPath(path, glowStroke)
                strokePaint.shader = LinearGradient(
                    pad, pad, size - pad, size - pad,
                    intArrayOf(0xFF67E8F9.toInt(), 0xFF818CF8.toInt(), 0xFFF472B6.toInt()),
                    null,
                    Shader.TileMode.CLAMP,
                )
                strokePaint.strokeWidth = size * 0.022f
                canvas.drawPath(path, strokePaint)
            }
            StudioBackdropPreset.BRAND_TINT -> {
                fillPaint.color = brandColor
                canvas.drawPath(path, fillPaint)
                strokePaint.color = 0x33FFFFFF
                canvas.drawPath(path, strokePaint)
            }
            StudioBackdropPreset.CUSTOM_COLOR -> {
                val c = backdrop.customColorArgb or 0xFF000000.toInt()
                fillPaint.color = c
                canvas.drawPath(path, fillPaint)
                strokePaint.color = 0x33FFFFFF
                canvas.drawPath(path, strokePaint)
            }
            else -> {
                fillPaint.color = backdrop.preset.fillArgb
                canvas.drawPath(path, fillPaint)
                if (backdrop.preset.borderArgb ushr 24 > 0) {
                    strokePaint.color = backdrop.preset.borderArgb
                    canvas.drawPath(path, strokePaint)
                }
            }
        }
    }

    private fun drawOverlayFinish(
        canvas: Canvas,
        size: Float,
        clipPath: Path,
        overlay: StudioPlateOverlay,
        strength: Int,
    ) {
        if (overlay == StudioPlateOverlay.NONE || strength <= 0) return
        val k = (strength / 100f).coerceIn(0f, 1f)
        val save = canvas.save()
        canvas.clipPath(clipPath)
        val realOverlay = StudioAssetsStore.loadOverlay(overlay)
        if (realOverlay != null && !realOverlay.isRecycled) {
            val ovPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (255 * k).toInt().coerceIn(0, 255)
            }
            canvas.drawBitmap(realOverlay, null, RectF(0f, 0f, size, size), ovPaint)
            canvas.restoreToCount(save)
            return
        }
        when (overlay) {
            StudioPlateOverlay.NONE,
            StudioPlateOverlay.RAINDROPS,
            StudioPlateOverlay.GOLD_FLAKES,
            StudioPlateOverlay.FROST_RIM,
            StudioPlateOverlay.VINTAGE_FILM,
            StudioPlateOverlay.OPAL_PEARL,
            StudioPlateOverlay.AMBER_CAUSTIC,
            -> Unit
            StudioPlateOverlay.GLOSS_ARC -> {
                val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, size * 0.52f,
                        intArrayOf(Color.argb((120 * k).toInt(), 255, 255, 255), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawOval(RectF(-size * 0.2f, -size * 0.16f, size * 1.2f, size * 0.56f), arcPaint)
            }
            StudioPlateOverlay.GLASS_RIM -> {
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = size * 0.026f
                    shader = LinearGradient(
                        0f, 0f, size, size,
                        intArrayOf(
                            Color.argb((185 * k).toInt(), 255, 255, 255),
                            Color.argb((30 * k).toInt(), 255, 255, 255),
                            Color.argb((130 * k).toInt(), 255, 255, 255),
                        ),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawPath(clipPath, rimPaint)
            }
            StudioPlateOverlay.WATER_DROPLET -> {
                val p1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        size * 0.30f, size * 0.24f, size * 0.42f,
                        intArrayOf(Color.argb((150 * k).toInt(), 255, 255, 255), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(size * 0.30f, size * 0.24f, size * 0.42f, p1)
                val p2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((140 * k).toInt(), 255, 255, 255)
                }
                canvas.drawCircle(size * 0.72f, size * 0.74f, size * 0.04f, p2)
            }
            StudioPlateOverlay.PRISM -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = size * 0.045f
                    shader = LinearGradient(
                        0f, 0f, size, size,
                        intArrayOf(
                            Color.argb((150 * k).toInt(), 56, 189, 248),
                            Color.argb((130 * k).toInt(), 192, 132, 252),
                            Color.argb((150 * k).toInt(), 251, 146, 60),
                        ),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawPath(clipPath, p)
            }
            StudioPlateOverlay.SUN_WINDOW -> {
                val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        size * 0.1f, 0f, size * 0.9f, size,
                        intArrayOf(
                            Color.argb((125 * k).toInt(), 255, 236, 184),
                            Color.TRANSPARENT,
                            Color.argb((65 * k).toInt(), 255, 198, 128),
                        ),
                        floatArrayOf(0f, 0.48f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, size, size, sun)
            }
            StudioPlateOverlay.LIQUID_CHROME -> {
                val chrome = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = size * 0.044f
                    shader = LinearGradient(
                        0f, 0f, size, size,
                        intArrayOf(
                            Color.argb((220 * k).toInt(), 248, 250, 252),
                            Color.argb((160 * k).toInt(), 100, 116, 139),
                            Color.argb((215 * k).toInt(), 226, 232, 240),
                        ),
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawPath(clipPath, chrome)
            }
        }
        canvas.restoreToCount(save)
    }

    private fun buildForegroundColorFilter(tone: StudioToneConfig): android.graphics.ColorFilter? {
        return when (tone.fgEffect) {
            StudioFgEffect.MONO_WHITE -> PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            StudioFgEffect.MONO_CHARCOAL -> PorterDuffColorFilter(Color.rgb(34, 38, 46), PorterDuff.Mode.SRC_IN)
            StudioFgEffect.MONO_CUSTOM -> PorterDuffColorFilter(tone.fgAccentArgb or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN)
            else -> buildColorMatrix(tone)?.let { ColorMatrixColorFilter(it) }
        }
    }

    private fun buildColorMatrix(tone: StudioToneConfig): ColorMatrix? {
        val hasBase = tone.brightness != 0 || tone.contrast != 0 || tone.saturation != 100 || tone.warmth != 0 || tone.hueShift != 0
        val hasHarmony = tone.harmony != StudioColorHarmony.NONE && tone.harmonyStrength > 0
        val hasInkBoost = tone.fgEffect == StudioFgEffect.INK_OUTLINE
        if (!hasBase && !hasHarmony && !hasInkBoost) return null

        val cm = ColorMatrix()
        if (hasHarmony) {
            cm.postConcat(buildHarmonyMatrix(tone.harmony, tone.harmonyStrength / 100f))
        }
        val effectiveSat = if (hasInkBoost) (tone.saturation * 1.15f) else tone.saturation.toFloat()
        if (effectiveSat != 100f) {
            val sat = ColorMatrix()
            sat.setSaturation((effectiveSat / 100f).coerceIn(0f, 2f))
            cm.postConcat(sat)
        }
        if (tone.hueShift != 0) {
            cm.postConcat(buildHueMatrix(tone.hueShift.toFloat()))
        }
        val effContrast = tone.contrast + if (hasInkBoost) 12 else 0
        val scale = (1f + effContrast / 100f).coerceIn(0.6f, 1.5f)
        val translate = (-0.5f * scale + 0.5f) * 255f
        val b = tone.brightness * 1.4f
        val w = tone.warmth * 0.7f
        if (scale != 1f || b != 0f || w != 0f) {
            val shift = ColorMatrix(
                floatArrayOf(
                    scale, 0f, 0f, 0f, translate + b + w,
                    0f, scale, 0f, 0f, translate + b + w * 0.15f,
                    0f, 0f, scale, 0f, translate + b - w,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            cm.postConcat(shift)
        }
        return cm
    }

    private fun buildHueMatrix(degrees: Float): ColorMatrix {
        val rad = Math.toRadians(degrees.toDouble())
        val cosV = cos(rad).toFloat()
        val sinV = sin(rad).toFloat()
        val lumR = 0.213f
        val lumG = 0.715f
        val lumB = 0.072f
        return ColorMatrix(
            floatArrayOf(
                lumR + cosV * (1 - lumR) + sinV * (-lumR), lumG + cosV * (-lumG) + sinV * (-lumG), lumB + cosV * (-lumB) + sinV * (1 - lumB), 0f, 0f,
                lumR + cosV * (-lumR) + sinV * 0.143f, lumG + cosV * (1 - lumG) + sinV * 0.140f, lumB + cosV * (-lumB) + sinV * (-0.283f), 0f, 0f,
                lumR + cosV * (-lumR) + sinV * (-(1 - lumR)), lumG + cosV * (-lumG) + sinV * lumG, lumB + cosV * (1 - lumB) + sinV * lumB, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }

    private fun buildHarmonyMatrix(harmony: StudioColorHarmony, k: Float): ColorMatrix {
        val target = when (harmony) {
            StudioColorHarmony.NONE -> return ColorMatrix()
            StudioColorHarmony.FILM -> floatArrayOf(
                1.08f, 0.04f, 0f, 0f, 10f,
                0.02f, 1.01f, 0f, 0f, 4f,
                0f, 0f, 0.86f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.MORANDI -> floatArrayOf(
                0.76f, 0.18f, 0.06f, 0f, 18f,
                0.12f, 0.78f, 0.10f, 0f, 16f,
                0.10f, 0.16f, 0.74f, 0f, 20f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.FUJI -> floatArrayOf(
                0.95f, 0.08f, 0f, 0f, -6f,
                0f, 1.04f, 0.02f, 0f, 4f,
                0.02f, 0.06f, 0.96f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.KODAK -> floatArrayOf(
                1.14f, 0.04f, 0f, 0f, 14f,
                0.04f, 1.02f, 0f, 0f, 6f,
                0f, 0f, 0.78f, 0f, -12f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.CYBER -> floatArrayOf(
                0.80f, 0f, 0.16f, 0f, -12f,
                0.04f, 1.02f, 0.12f, 0f, 6f,
                0.08f, 0.18f, 1.18f, 0f, 18f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.MATCHA -> floatArrayOf(
                0.90f, 0.10f, 0.04f, 0f, 12f,
                0.06f, 1.06f, 0.04f, 0f, 14f,
                0.04f, 0.08f, 0.84f, 0f, 4f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.NOIR -> floatArrayOf(
                0.33f, 0.59f, 0.08f, 0f, -4f,
                0.33f, 0.59f, 0.08f, 0f, -4f,
                0.33f, 0.59f, 0.08f, 0f, 4f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.VAPOR -> floatArrayOf(
                1.12f, 0f, 0.22f, 0f, 10f,
                0f, 0.86f, 0.14f, 0f, -6f,
                0.24f, 0.12f, 1.16f, 0f, 20f,
                0f, 0f, 0f, 1f, 0f,
            )
            StudioColorHarmony.NOTHING_RED -> floatArrayOf(
                1.28f, 0.12f, 0.08f, 0f, 6f,
                0.18f, 0.22f, 0.18f, 0f, -8f,
                0.18f, 0.18f, 0.22f, 0f, -8f,
                0f, 0f, 0f, 1f, 0f,
            )
        }
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        val blended = FloatArray(20) { i -> identity[i] + (target[i] - identity[i]) * k }
        return ColorMatrix(blended)
    }

    private fun buildPlatePath(size: Float, pad: Float, shape: StudioPlateShape, cornerPercent: Int): Path {
        val path = Path()
        val rect = RectF(pad, pad, size - pad, size - pad)
        val side = rect.width()
        return when (shape) {
            StudioPlateShape.CIRCLE -> {
                path.addOval(rect, Path.Direction.CW)
                path
            }
            StudioPlateShape.ROUNDED -> {
                val r = side * (cornerPercent.coerceIn(8, 50) / 100f)
                path.addRoundRect(rect, r, r, Path.Direction.CW)
                path
            }
            StudioPlateShape.TEARDROP -> {
                val bigR = side * 0.50f
                val smallR = side * 0.14f
                path.addRoundRect(
                    rect,
                    floatArrayOf(bigR, bigR, bigR, bigR, smallR, smallR, bigR, bigR),
                    Path.Direction.CW,
                )
                path
            }
            StudioPlateShape.SQUIRCLE -> {
                val exp = (6.2 - (cornerPercent.coerceIn(8, 50) / 50.0) * 2.6).coerceIn(2.6, 6.2)
                val half = side / 2f
                val cx = size / 2f
                val cy = size / 2f
                val steps = 72
                for (i in 0..steps) {
                    val angle = (2.0 * Math.PI * i) / steps
                    val cosA = cos(angle)
                    val sinA = sin(angle)
                    val x = cx + Math.signum(cosA) * abs(cosA).pow(2.0 / exp) * half
                    val y = cy + Math.signum(sinA) * abs(sinA).pow(2.0 / exp) * half
                    if (i == 0) path.moveTo(x.toFloat(), y.toFloat())
                    else path.lineTo(x.toFloat(), y.toFloat())
                }
                path.close()
                path
            }
        }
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
