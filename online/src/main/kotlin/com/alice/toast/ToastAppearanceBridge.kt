package com.alice.toast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import com.alice.tusi.studio.StudioAssetsStore
import java.io.ByteArrayOutputStream

/**
 * Public facade exposing the migrated original Toast appearance engine (`com.alice.toast`)
 * to `com.alice.tusi` using compact CRC-8 TR1-... recipe codes.
 */
object ToastAppearanceBridge {
    @Volatile
    private var glassTuning: GlassIconTuning = GlassIconTuning.EMPTY

    @Volatile
    private var brandColors: BrandColorTable = BrandColorTable.EMPTY

    @Volatile
    private var initialized = false

    // Serializes reads/writes against mutable legacy Product.STYLE globals so background
    // export threads and foreground preview composition can never clobber each other's style.
    private val styleLock = Any()

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        BackdropImageStore.init(app)
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    glassTuning = runCatching {
                        app.assets.open(GlassIconTuning.ASSET_NAME).use { GlassIconTuning.parse(it) }
                    }.getOrDefault(GlassIconTuning.EMPTY)
                    brandColors = runCatching {
                        app.assets.open(BrandColorTable.ASSET_NAME).use { BrandColorTable.parse(it) }
                    }.getOrDefault(BrandColorTable.EMPTY)
                    initialized = true
                }
            }
        }
    }

    fun setActiveStyle(styleId: String) {
        synchronized(styleLock) {
            Product.setActiveStyle(styleId)
        }
    }

    fun supportsBackdrop(styleId: String): Boolean = when (com.alice.tusi.catalog.normalizeStyleId(styleId)) {
        "glass", "clear", "line", "dotmatrix", "sketch", "sticker",
        "mac84", "clearvoxel", "win95", "plush", "origami", -> true
        else -> false
    }

    internal fun decodePair(appearanceCode: String?): Pair<IconBackdrop, IconTone> {
        if (appearanceCode.isNullOrBlank()) return IconBackdrop.NONE to IconTone.DEFAULT
        return runCatching {
            val entry = AppearanceRecipe.decode(appearanceCode.trim(), false, false, false, false)
            (entry?.backdrop ?: IconBackdrop.NONE) to (entry?.tone ?: IconTone.DEFAULT)
        }.getOrDefault(IconBackdrop.NONE to IconTone.DEFAULT)
    }

    internal fun encodePair(backdrop: IconBackdrop, tone: IconTone): String {
        if (!backdrop.isEnabled && tone.isDefault) return ""
        return AppearanceRecipe.encode(backdrop, tone)
    }

    fun isDefaultAppearance(appearanceCode: String?): Boolean {
        if (appearanceCode.isNullOrBlank()) return true
        val (bd, tn) = decodePair(appearanceCode)
        return !bd.isEnabled && tn.isDefault
    }

    fun hasPlate(appearanceCode: String?): Boolean {
        if (appearanceCode.isNullOrBlank()) return false
        return decodePair(appearanceCode).first.hasPlate()
    }

    fun needsTransform(
        appearanceCode: String?,
        regionBadge: String? = null,
    ): Boolean {
        if (!regionBadge.isNullOrBlank()) return true
        return !isDefaultAppearance(appearanceCode)
    }

    fun summaryFor(appearanceCode: String?, styleId: String): String = synchronized(styleLock) {
        Product.setActiveStyle(styleId)
        val (bd, tn) = decodePair(appearanceCode)
        shortAppearanceSummary(bd, tn, hasBackdropStudio = supportsBackdrop(styleId))
    }

    fun backdropPresetCountForStyle(styleId: String): Int = synchronized(styleLock) {
        Product.setActiveStyle(styleId)
        activeBackdropPresets().size
    }

    fun tonePresetCountForStyle(styleId: String): Int = synchronized(styleLock) {
        Product.setActiveStyle(styleId)
        activeUniversalTonePresets().size
    }

    fun normalizeCodeForRoundTrip(appearanceCode: String?): String {
        val (bd, tn) = decodePair(appearanceCode)
        return encodePair(bd, tn)
    }

    fun exportRecipeCode(appearanceCode: String?): String {
        val (bd, tn) = decodePair(appearanceCode)
        return AppearanceRecipe.encode(bd, tn)
    }

    fun tryParseRecipeCode(raw: String): String? {
        if (raw.isBlank()) return null
        val entry = runCatching {
            AppearanceRecipe.decode(raw.trim(), false, false, false, false)
        }.getOrNull() ?: return null
        return encodePair(entry.backdrop, entry.tone)
    }

    fun rollRandomCode(styleId: String, currentCode: String?): String = synchronized(styleLock) {
        Product.setActiveStyle(styleId)
        val (curBd, curTn) = decodePair(currentCode)
        val res = remixThreeLayerBackdrop(
            curBackdrop = curBd,
            curTone = curTn,
            lockBackdrop = false,
            lockBody = false,
            lockOverlay = false,
        )
        encodePair(res.backdrop, res.tone)
    }

    fun importCustomPlate(context: Context, uri: Uri): String? {
        val info = BackdropImageStore.importCustomPlate(context, uri) ?: return null
        return info.key
    }

    fun listCustomPlateKeys(context: Context): List<Pair<String, String>> =
        BackdropImageStore.listCustomPlates(context).map { it.key to it.label }

    fun deleteCustomPlate(context: Context, key: String): Boolean {
        val id = if (key.startsWith(BackdropImageStore.CUSTOM_KEY_PREFIX)) {
            key.substring(BackdropImageStore.CUSTOM_KEY_PREFIX.length)
        } else {
            key
        }
        return BackdropImageStore.deleteCustomPlate(context, id)
    }

    fun loadBuiltinPlatePreview(variant: Int): Bitmap? =
        BackdropImageStore.loadBuiltinPreview(variant)

    fun loadOverlayPreview(overlayId: Int): Bitmap? =
        BackdropImageStore.loadOverlay(overlayId)

    internal fun renderInternal(
        src: Bitmap,
        backdrop: IconBackdrop,
        tone: IconTone,
        styleId: String? = null,
        iconId: String? = null,
        brandHex: String? = null,
        regionBadge: String? = null,
        outputSize: Int = 288,
    ): Bitmap = synchronized(styleLock) {
        if (!styleId.isNullOrBlank()) Product.setActiveStyle(styleId)
        val key = if (!iconId.isNullOrBlank()) "t/$iconId" else null
        var effBd = if (key != null && !glassTuning.isEmpty) {
            glassTuning.applyBackdrop(key, backdrop)
        } else {
            backdrop
        }
        if (effBd.hasPlate() && effBd.tintOverride == 0) {
            val parsedHex = parseBrandHex(brandHex)
            val tableColor = if (parsedHex != 0) parsedHex else if (key != null) brandColors.colorForKey(key) else 0
            if (tableColor != 0) {
                effBd = effBd.withTintOverride(tableColor)
            }
        }
        val effTone = if (key != null && !glassTuning.isEmpty) {
            glassTuning.applyTone(key, tone, effBd) ?: tone
        } else {
            tone
        }
        val rendered = IconTone.applyBitmap(src, effTone, effBd, outputSize)
        if (!regionBadge.isNullOrBlank()) {
            val badged = RegionBadge.apply(rendered, regionBadge)
            if (badged !== rendered && !rendered.isRecycled) rendered.recycle()
            badged
        } else {
            rendered
        }
    }

    fun renderBitmap(
        src: Bitmap,
        appearanceCode: String?,
        styleId: String? = null,
        iconId: String? = null,
        brandHex: String? = null,
        regionBadge: String? = null,
        outputSize: Int = 288,
    ): Bitmap {
        val (bd, tn) = decodePair(appearanceCode)
        return renderInternal(
            src = src,
            backdrop = bd,
            tone = tn,
            styleId = styleId,
            iconId = iconId,
            brandHex = brandHex,
            regionBadge = regionBadge,
            outputSize = outputSize,
        )
    }

    fun transformPngBytes(
        srcBytes: ByteArray,
        appearanceCode: String?,
        styleId: String? = null,
        iconId: String? = null,
        brandHex: String? = null,
        regionBadge: String? = null,
        outputSize: Int = 288,
    ): ByteArray {
        val raw = BitmapFactory.decodeByteArray(srcBytes, 0, srcBytes.size) ?: return srcBytes
        val rendered = renderBitmap(
            src = raw,
            appearanceCode = appearanceCode,
            styleId = styleId,
            iconId = iconId,
            brandHex = brandHex,
            regionBadge = regionBadge,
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

    fun renderMaskedAppBitmap(
        src: Bitmap,
        primaryStyleId: String,
        appearanceCode: String?,
        outputSize: Int = 288,
    ): Bitmap = synchronized(styleLock) {
        Product.setActiveStyle(primaryStyleId)
        val (bd, tn) = decodePair(appearanceCode)

        // When user has not enabled a custom plate, use the migrated real 3-layer per-style mask.
        if (!bd.isEnabled) {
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
                val ratio = maxOf(
                    drawRect.width() / src.width.coerceAtLeast(1),
                    drawRect.height() / src.height.coerceAtLeast(1),
                )
                val rw = src.width * ratio
                val rh = src.height * ratio
                val dstRect = RectF(
                    drawRect.centerX() - rw / 2f,
                    drawRect.centerY() - rh / 2f,
                    drawRect.centerX() + rw / 2f,
                    drawRect.centerY() + rh / 2f,
                )
                canvas.drawBitmap(src, null, dstRect, p)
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
                return@synchronized if (!tn.isDefault || bd.hasOverlay()) {
                    val graded = renderInternal(result, bd, tn, primaryStyleId, outputSize = outputSize)
                    if (graded !== result && !result.isRecycled) result.recycle()
                    graded
                } else {
                    result
                }
            }
        }

        val fallbackBd = if (bd.isEnabled) {
            bd
        } else {
            when (primaryStyleId.lowercase()) {
                "glass", "crystal", "ios6", "liuli" -> IconBackdrop.HYPER_GLASS
                "sugar", "voxel" -> IconBackdrop.CERAMIC_SQUIRCLE
                else -> IconBackdrop.PASTEL_SQUIRCLE
            }
        }
        renderInternal(
            src = src,
            backdrop = fallbackBd,
            tone = tn,
            styleId = primaryStyleId,
            outputSize = outputSize,
        )
    }

    private fun parseBrandHex(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        val clean = raw.trim().removePrefix("#")
        if (clean.length != 6) return 0
        return runCatching { (0xFF000000.toInt()) or clean.toInt(16) }.getOrDefault(0)
    }
}

fun applyCustomImagePlateKey(currentCode: String?, plateKey: String): String {
    val (bd, tn) = ToastAppearanceBridge.decodePair(currentCode)
    val nextBd = if (bd.style == IconBackdrop.STYLE_IMAGE_PLATE) {
        bd.copy(plateImageKey = plateKey)
    } else {
        IconBackdrop.defaultPresetFor(IconBackdrop.STYLE_IMAGE_PLATE)
            .withOverlay(bd.plateOverlay, bd.plateOverlayStrength)
            .copy(plateImageKey = plateKey)
    }
    return ToastAppearanceBridge.encodePair(nextBd, tn)
}
