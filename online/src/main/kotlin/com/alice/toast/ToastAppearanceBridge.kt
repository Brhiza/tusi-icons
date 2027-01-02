package com.alice.toast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import com.alice.tusi.studio.IconCanvasNormalizer
import iconkit.ThemeArchive
import java.io.ByteArrayOutputStream
import java.util.function.BooleanSupplier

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
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    // Serializes reads/writes against mutable legacy Product.STYLE globals so background
    // export threads and foreground preview composition can never clobber each other's style.
    private val styleLock = Any()

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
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
        val raw = IconCanvasNormalizer.decodeBoundedBitmap(
            srcBytes,
            targetMaxPx = maxOf(outputSize * 2, IconCanvasNormalizer.STANDARD_CANVAS * 2),
        ) ?: return srcBytes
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
        UnadaptedIconMask.stylizeAppIcon(
            ctx = appContext,
            rawApp = src,
            targetSize = outputSize,
            inset = 0,
            style = primaryStyleId,
            globalBg = if (bd.isEnabled) bd else null,
            globalTone = if (!tn.isDefault) tn else null,
            accentColor = 0,
        ) ?: src
    }

    fun renderStaticLauncherMask(
        primaryStyleId: String,
        appearanceCode: String?,
        size: Int = 288,
    ): UnadaptedIconMask.StaticLayers = synchronized(styleLock) {
        Product.setActiveStyle(primaryStyleId)
        val (bd, tn) = decodePair(appearanceCode)
        UnadaptedIconMask.renderStaticLayers(
            ctx = appContext,
            size = size,
            style = primaryStyleId,
            globalBg = if (bd.isEnabled) bd else null,
            globalTone = if (!tn.isDefault) tn else null,
            accentColor = 0,
        )
    }

    fun renderVendorMaskSlot(
        slot: String,
        size: Int,
        primaryStyleId: String,
        appearanceCode: String?,
        vivoOuterMask: Boolean = false,
    ): ByteArray? = synchronized(styleLock) {
        Product.setActiveStyle(primaryStyleId)
        val (bd, tn) = decodePair(appearanceCode)
        val effBg = if (bd.isEnabled) bd else null
        if (vivoOuterMask && slot == "mask") {
            UnadaptedIconMask.renderVivoOuterMask(
                ctx = appContext,
                size = size,
                style = primaryStyleId,
                globalBg = effBg,
            )
        } else {
            UnadaptedIconMask.renderVendorSlot(
                ctx = appContext,
                slot = slot,
                size = size,
                style = primaryStyleId,
                globalBg = effBg,
                globalTone = if (!tn.isDefault) tn else null,
                accentColor = 0,
            )
        }
    }

    fun renderMaskPreviewSamples(
        primaryStyleId: String,
        appearanceCode: String?,
        size: Int = 72,
    ): List<Bitmap> = synchronized(styleLock) {
        val ctx = appContext ?: return emptyList()
        Product.setActiveStyle(primaryStyleId)
        val (bd, tn) = decodePair(appearanceCode)
        UnadaptedIconMask.renderPreviewSamples(
            ctx = ctx,
            style = primaryStyleId,
            globalBg = if (bd.isEnabled) bd else null,
            globalTone = if (!tn.isDefault) tn else null,
            accentColor = 0,
            px = size,
        ).mapNotNull { pair ->
            val raw = pair.first
            val styled = pair.second
            if (styled !== raw && !raw.isRecycled) raw.recycle()
            styled?.takeIf { !it.isRecycled }
        }
    }

    private fun scaledDynamicDst(
        raw: Bitmap?,
        targetSize: Int,
        targetInset: Int,
        active: IconTone?,
    ): RectF {
        val baseSide = (targetSize - targetInset * 2).coerceAtLeast(16).toFloat()
        val userScale = active?.scaleFactor() ?: 1f
        val fill = if (raw != null) DynamicIconStyle.measureOpaqueFill(raw) else 0.9f
        val scaledSide = if (userScale <= 1f) {
            (baseSide * userScale).coerceAtLeast(1f)
        } else {
            DynamicIconStyle.clampScaledSide(targetSize, baseSide, fill, userScale)
        }
        val half = scaledSide / 2f
        val cx = targetSize / 2f
        val cy = targetSize / 2f
        return RectF(cx - half, cy - half, cx + half, cy + half)
    }

    fun adaptDynamicMeta(rawJson: ByteArray?, appearanceCode: String?): ByteArray? = synchronized(styleLock) {
        val (bd, tn) = decodePair(appearanceCode)
        val effBg = if (bd.isEnabled) bd else null
        val effTn = if (!tn.isDefault) tn else null
        DynamicIconStyle.adaptDynamicMetaJson(rawJson, effBg, effTn, effBg, effTn)
    }

    fun renderStyledCalendarDay(
        bgBytes: ByteArray,
        day: Int,
        typeface: Typeface,
        meta: ThemeArchive.DynamicMeta,
        format: ThemeArchive.Format,
        targetSize: Int,
        targetInset: Int,
        styleId: String,
        appearanceCode: String?,
        cancelled: BooleanSupplier? = null,
    ): ByteArray? = synchronized(styleLock) {
        Product.setActiveStyle(styleId)
        val bg = BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.size) ?: return null
        val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        try {
            val (bd, tn) = decodePair(appearanceCode)
            val effBg = if (bd.isEnabled) bd else null
            val effTn = if (!tn.isDefault) tn else null
            val dst = scaledDynamicDst(bg, targetSize, targetInset, effTn)
            val c = Canvas(canvasBmp)
            DynamicIconStyle.drawCalendarDayStyled(
                canvas = c,
                targetSize = targetSize,
                targetInset = targetInset,
                format = format,
                bg = bg,
                day = day,
                tf = typeface,
                meta = meta,
                unplatedDst = dst,
                active = effTn,
                bd = effBg,
                cancelled = cancelled,
            )
            val out = ByteArrayOutputStream(16 * 1024)
            if (canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
        } finally {
            if (!bg.isRecycled) bg.recycle()
            if (!canvasBmp.isRecycled) canvasBmp.recycle()
        }
    }

    fun renderVivoWeatherSprite(
        rawBytes: ByteArray,
        format: ThemeArchive.Format,
        targetSize: Int,
        targetInset: Int,
        styleId: String,
        appearanceCode: String?,
        cancelled: BooleanSupplier? = null,
    ): ByteArray? = synchronized(styleLock) {
        Product.setActiveStyle(styleId)
        val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        try {
            val (bd, tn) = decodePair(appearanceCode)
            val effBg = if (bd.isEnabled) bd else null
            val effTn = if (!tn.isDefault) tn else null
            val dst = scaledDynamicDst(raw, targetSize, targetInset, effTn)
            val c = Canvas(canvasBmp)
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            DynamicIconStyle.drawBaseLayer(c, targetSize, targetInset, format, raw, dst, effTn, effBg, p, false, cancelled)
            val out = ByteArrayOutputStream(16 * 1024)
            if (canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
        } finally {
            if (!raw.isRecycled) raw.recycle()
            if (!canvasBmp.isRecycled) canvasBmp.recycle()
        }
    }

    fun renderDynamicAsset(
        relPath: String,
        rawBytes: ByteArray,
        refBaseBytes: ByteArray?,
        hasClockBg: Boolean,
        format: ThemeArchive.Format,
        targetSize: Int,
        targetInset: Int,
        rotateDegrees: Int,
        styleId: String,
        appearanceCode: String?,
        cancelled: BooleanSupplier? = null,
    ): ByteArray? = synchronized(styleLock) {
        Product.setActiveStyle(styleId)
        val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        var refBase: Bitmap? = null
        val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        try {
            val (bd, tn) = decodePair(appearanceCode)
            val effBg = if (bd.isEnabled) bd else null
            val effTn = if (!tn.isDefault) tn else null
            val c = Canvas(canvasBmp)
            if (rotateDegrees != 0) {
                c.rotate(rotateDegrees.toFloat(), targetSize / 2f, targetSize / 2f)
            }
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val role = DynamicIconStyle.classifyThemeAsset(relPath, !format.vivo() && hasClockBg)
            val dst = scaledDynamicDst(raw, targetSize, targetInset, effTn)
            if (role == DynamicIconStyle.Role.OVERLAY_CLOCK || role == DynamicIconStyle.Role.OVERLAY_CALENDAR_DIGIT) {
                val isClock = role == DynamicIconStyle.Role.OVERLAY_CLOCK
                refBase = refBaseBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                var surfLum = Float.NaN
                if (isClock && refBase != null &&
                    ((effBg != null && effBg.hasPlate()) || (effTn != null && (effTn.hasPixelEffect() || effTn.hasPreGrade())))
                ) {
                    val dialDst = scaledDynamicDst(refBase, targetSize, targetInset, effTn)
                    surfLum = DynamicIconStyle.measureRenderedClockLum(
                        targetSize = targetSize,
                        targetInset = targetInset,
                        format = format,
                        dialBase = refBase,
                        unplatedDst = dialDst,
                        active = effTn,
                        bg = effBg,
                        cancelled = cancelled,
                    )
                }
                DynamicIconStyle.drawOverlayLayer(c, targetSize, targetInset, format, raw, refBase, dst, effTn, effBg, p, isClock, surfLum, cancelled)
            } else {
                val lockCenter = role == DynamicIconStyle.Role.BASE_CLOCK
                DynamicIconStyle.drawBaseLayer(c, targetSize, targetInset, format, raw, dst, effTn, effBg, p, lockCenter, cancelled)
            }
            val out = ByteArrayOutputStream(16 * 1024)
            if (canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
        } finally {
            refBase?.let { if (!it.isRecycled) it.recycle() }
            if (!raw.isRecycled) raw.recycle()
            if (!canvasBmp.isRecycled) canvasBmp.recycle()
        }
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
