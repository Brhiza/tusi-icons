package com.alice.toast

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp

/**
 * Thin adapter delegating Step 3 DIY controls in `tusi-app` to the canonical
 * single-source `DiyStudioContent` synced from `tusi-icons`.
 */
@Composable
fun OriginalDiyStudioContent(
    styleId: String,
    appearanceCode: String,
    unadaptedMask: Boolean,
    sampleBitmap: Bitmap?,
    sampleIconId: String?,
    sampleBrandHex: String?,
    customPlateVersion: Int,
    startPad: Dp,
    endPad: Dp,
    onAppearanceCodeChange: (String) -> Unit,
    onUnadaptedMaskChange: (Boolean) -> Unit,
    onPickCustomPlate: () -> Unit,
    onDeleteCustomPlate: (String) -> Unit,
    modifier: Modifier = Modifier,
    hasBackdrop: Boolean = ToastAppearanceBridge.supportsBackdrop(styleId),
) {
    val context = LocalContext.current
    Product.setActiveStyle(styleId)
    LaunchedEffect(styleId) { Product.setActiveStyle(styleId) }

    val (backdrop, tone) = remember(appearanceCode) {
        ToastAppearanceBridge.decodePair(appearanceCode)
    }
    val customPlates = remember(customPlateVersion) {
        BackdropImageStore.listCustomPlates(context)
    }
    val renderer = remember(sampleBitmap, styleId, sampleIconId, sampleBrandHex) {
        val src = sampleBitmap
        DiySampleRenderer(
            cacheScopeKey = if (src == null || src.isRecycled) "" else "${System.identityHashCode(src)}|$styleId|$sampleIconId|$sampleBrandHex",
            fallbackBitmap = src,
            render = { bd, tn, outputSize ->
                val bmp = src
                if (bmp == null || bmp.isRecycled) null
                else ToastAppearanceBridge.renderInternal(
                    src = bmp,
                    backdrop = bd,
                    tone = tn,
                    styleId = styleId,
                    iconId = sampleIconId,
                    brandHex = sampleBrandHex,
                    outputSize = outputSize,
                )
            },
        )
    }

    DiyStudioContent(
        styleId = styleId,
        hasBackdrop = hasBackdrop,
        backdrop = backdrop,
        tone = tone,
        renderer = renderer,
        customPlates = customPlates,
        startPad = startPad,
        endPad = endPad,
        onEmit = { nextBd, nextTone ->
            Product.setActiveStyle(styleId)
            onAppearanceCodeChange(ToastAppearanceBridge.encodePair(nextBd, nextTone))
        },
        unadaptedMask = unadaptedMask,
        onUnadaptedMaskChange = onUnadaptedMaskChange,
        onPickCustomPlate = onPickCustomPlate,
        onDeleteCustomPlate = onDeleteCustomPlate,
        modifier = modifier,
    )
}
