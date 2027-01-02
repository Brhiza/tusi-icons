package com.alice.tusi.studio

import android.graphics.Bitmap
import com.alice.toast.ToastAppearanceBridge

/**
 * Facade delegating all DIY studio rendering, optical overlays, region badges,
 * and unadapted-app masking directly to the migrated original `com.alice.toast` engine.
 */
object IconTransformEngine {
    const val DEFAULT_OUTPUT_SIZE = 288

    fun needsTransform(
        appearanceCode: String?,
        regionBadge: String? = null,
    ): Boolean = ToastAppearanceBridge.needsTransform(appearanceCode, regionBadge)

    fun transformPngBytes(
        srcBytes: ByteArray,
        appearanceCode: String?,
        styleId: String? = null,
        iconId: String? = null,
        brandHex: String? = null,
        regionBadge: String? = null,
        outputSize: Int = DEFAULT_OUTPUT_SIZE,
    ): ByteArray = ToastAppearanceBridge.transformPngBytes(
        srcBytes = srcBytes,
        appearanceCode = appearanceCode,
        styleId = styleId,
        iconId = iconId,
        brandHex = brandHex,
        regionBadge = regionBadge,
        outputSize = outputSize,
    )

    fun renderBitmap(
        src: Bitmap,
        appearanceCode: String?,
        styleId: String? = null,
        iconId: String? = null,
        brandHex: String? = null,
        regionBadge: String? = null,
        outputSize: Int = DEFAULT_OUTPUT_SIZE,
    ): Bitmap = ToastAppearanceBridge.renderBitmap(
        src = src,
        appearanceCode = appearanceCode,
        styleId = styleId,
        iconId = iconId,
        brandHex = brandHex,
        regionBadge = regionBadge,
        outputSize = outputSize,
    )

    fun renderMaskedAppBitmap(
        src: Bitmap,
        primaryStyleId: String,
        appearanceCode: String?,
        outputSize: Int = DEFAULT_OUTPUT_SIZE,
    ): Bitmap = ToastAppearanceBridge.renderMaskedAppBitmap(
        src = src,
        primaryStyleId = primaryStyleId,
        appearanceCode = appearanceCode,
        outputSize = outputSize,
    )

    fun renderStaticLauncherMask(
        primaryStyleId: String,
        appearanceCode: String?,
        size: Int = DEFAULT_OUTPUT_SIZE,
    ) = ToastAppearanceBridge.renderStaticLauncherMask(
        primaryStyleId = primaryStyleId,
        appearanceCode = appearanceCode,
        size = size,
    )

    fun renderVendorMaskSlot(
        slot: String,
        size: Int,
        primaryStyleId: String,
        appearanceCode: String?,
        vivoOuterMask: Boolean = false,
    ): ByteArray? = ToastAppearanceBridge.renderVendorMaskSlot(
        slot = slot,
        size = size,
        primaryStyleId = primaryStyleId,
        appearanceCode = appearanceCode,
        vivoOuterMask = vivoOuterMask,
    )

    fun renderMaskPreviewSamples(
        primaryStyleId: String,
        appearanceCode: String?,
        size: Int = 72,
    ): List<Bitmap> = ToastAppearanceBridge.renderMaskPreviewSamples(
        primaryStyleId = primaryStyleId,
        appearanceCode = appearanceCode,
        size = size,
    )
}
