package com.alice.toast

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
private val IconDecodeDispatcher = Dispatchers.IO.limitedParallelism(4)

@OptIn(ExperimentalCoroutinesApi::class)
private val BackdropRenderDispatcher = Dispatchers.Default.limitedParallelism(2)

private fun quantizeIconPx(rawPx: Int): Int = when {
    rawPx <= 128 -> 128
    rawPx <= 192 -> 192
    else -> 256
}

/** Convert IconTone parameters into the exact same Compose ColorFilter as IconTone.java. */
private fun toastColorFilter(tone: IconTone?): ColorFilter? {
    if (tone == null || tone.isColorDefault) return null
    return ColorFilter.colorMatrix(ColorMatrix(tone.matrixArray()))
}

@Composable
internal fun ToastIconImage(
    loader: IconLoader,
    key: String?,
    tone: IconTone?,
    size: Dp,
    modifier: Modifier = Modifier,
    fullRes: Boolean = false,
    backdrop: IconBackdrop? = null,
) {
    if (key == null) {
        Box(
            modifier = modifier
                .size(size)
                .clip(G2RoundedCornerShape(UiRadius.Card))
                .background(OrangeTheme.colors.buttonGrayFill),
            contentAlignment = Alignment.Center,
        ) {
            ToastAppsIcon(size = size * 0.48f, tint = OrangeTheme.colors.textTertiary)
        }
        return
    }
    val regionSpec = remember(key) {
        if (key.startsWith("r/")) RegionSeries.parseSynthetic(key.substring(2)) else null
    }
    val targetPx = quantizeIconPx(with(LocalDensity.current) { size.roundToPx() })
    val cachedInitial = remember(loader, key, targetPx, fullRes) {
        if (fullRes) loader.getCachedBaseFull(key) ?: loader.getCachedBaseThumbnail(key, targetPx)
        else loader.getCachedBaseThumbnail(key, targetPx)
    }
    val bitmap by produceState<Bitmap?>(initialValue = cachedInitial, loader, key, targetPx, fullRes) {
        val exact = if (fullRes) loader.getCachedBaseFull(key) else loader.getCachedBaseThumbnail(key, targetPx)
        if (exact != null) {
            value = exact
        } else {
            value = cachedInitial
            value = withContext(IconDecodeDispatcher) {
                if (fullRes) loader.loadBaseFullSync(key) else loader.loadBaseThumbnailSync(key, targetPx)
            }
        }
    }
    val current = bitmap?.takeUnless { it.isRecycled }
    val needsBitmap = (backdrop != null && backdrop.isEnabled) || (tone != null && tone.hasPixelEffect()) || regionSpec != null
    if (needsBitmap) {
        BackdropIconImage(loader, key, current, targetPx, tone, backdrop ?: IconBackdrop.NONE, regionSpec, modifier.size(size))
    } else if (current != null) {
        val imageBitmap = remember(current) { current.asImageBitmap() }
        val filter = remember(tone?.brightness, tone?.warmth, tone?.saturation, tone?.contrast) {
            toastColorFilter(tone)
        }
        val rawScale = tone?.scaleFactor() ?: 1f
        val opaqueBounds = remember(current, rawScale > 1f) {
            if (rawScale > 1f) IconTone.measureOpaqueBounds(current) else null
        }
        val scale = if (rawScale > 1f) {
            IconTone.clampScaleFactorForBounds(current.width, current.height, opaqueBounds, targetPx, targetPx, rawScale)
        } else {
            rawScale
        }
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = filter,
            modifier = modifier
                .size(size)
                .then(if (scale > 1f) Modifier.clipToBounds() else Modifier)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )
    } else {
        Box(modifier = modifier.size(size))
    }
}

internal val GlassShowcaseBrush = Brush.linearGradient(
    listOf(Color(0xFF0E2356), Color(0xFF144C72), Color(0xFF156E7F), Color(0xFF0E224F)),
)

internal val GlassLightShowcaseBrush = Brush.linearGradient(
    listOf(Color(0xFFF3F6FC), Color(0xFFE5EDF8), Color(0xFFEDF2FA)),
)

internal val GlassWallpaperLabelStyle = TextStyle(
    shadow = Shadow(
        color = Color(0xB8000000),
        offset = Offset(0f, 1.5f),
        blurRadius = 5f,
    ),
)

internal fun useDarkShowcase(backdrop: IconBackdrop?, tone: IconTone?): Boolean =
    IconBackdrop.needsDarkPreview(backdrop, tone)

@Composable
internal fun GlassShowcaseSurface(
    state: ToastAppState,
    allowLiveWindow: Boolean,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val customBmp = state.customWallpaperBitmap?.takeUnless { it.isRecycled }
    val mode = state.previewBackdropMode
    val liveScrim = remember(state.wallpaperPaletteColors) {
        val valid = state.wallpaperPaletteColors.filter { it != 0 }
        val avgLum = if (valid.isEmpty()) 0.35 else valid.sumOf { IconBackdrop.relativeLuminance(it) } / valid.size
        if (avgLum > 0.55) Color(0x660B1426) else Color(0x380B1426)
    }
    val bgModifier = when {
        mode == PreviewBackdropMode.CUSTOM && customBmp != null -> Modifier
        mode == PreviewBackdropMode.SYSTEM && allowLiveWindow -> Modifier.background(liveScrim)
        mode == PreviewBackdropMode.SYSTEM -> Modifier.background(state.systemWallpaperBrush)
        mode == PreviewBackdropMode.LIGHT -> Modifier.background(GlassLightShowcaseBrush)
        else -> Modifier.background(GlassShowcaseBrush)
    }
    Box(
        modifier = modifier.then(bgModifier),
        contentAlignment = contentAlignment,
    ) {
        if (mode == PreviewBackdropMode.CUSTOM && customBmp != null) {
            val customImage = remember(customBmp) { customBmp.asImageBitmap() }
            Image(
                bitmap = customImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        content()
    }
}

/** Shared icon container that renders dark-glass showcase backing only when needed, unifying all tiles across the app. */
@Composable
internal fun ToastIconShowcaseBox(
    state: ToastAppState,
    key: String?,
    size: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = UiRadius.Inner,
    tone: IconTone? = state.effectiveToneFor(key),
    backdrop: IconBackdrop? = state.effectiveBackdropFor(key),
    fullRes: Boolean = false,
    plainBackground: Color? = OrangeTheme.colors.buttonGrayFill,
    fallbackComponent: String? = null,
) {
    val dark = key != null && useDarkShowcase(backdrop, tone)
    val shape = remember(cornerRadius) { G2RoundedCornerShape(cornerRadius) }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(
                if (!dark && plainBackground != null) Modifier.background(plainBackground)
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            key == null && fallbackComponent != null -> LauncherDrawableImage(
                component = fallbackComponent,
                size = iconSize,
                loader = state.iconLoader,
            )
            dark -> GlassShowcaseSurface(
                state = state,
                allowLiveWindow = false,
                modifier = Modifier.matchParentSize(),
                contentAlignment = Alignment.Center,
            ) {
                ToastIconImage(
                    loader = state.iconLoader,
                    key = key,
                    tone = tone,
                    size = iconSize,
                    fullRes = fullRes,
                    backdrop = backdrop,
                )
            }
            else -> ToastIconImage(
                loader = state.iconLoader,
                key = key,
                tone = tone,
                size = iconSize,
                fullRes = fullRes,
                backdrop = backdrop,
            )
        }
    }
}

/** Shared 4-tile quick action source button used in AppDetailPanel and CommunitySubmitPage. */
@Composable
internal fun ActionSourceTile(
    label: String,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    OrangeCard(
        modifier = modifier,
        cornerRadius = UiRadius.Card,
        containerColor = colors.buttonGrayFill,
        contentPadding = PaddingValues(vertical = 10.dp),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            icon()
            Spacer(Modifier.height(4.dp))
            OrangeText(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BackdropIconImage(
    loader: IconLoader,
    key: String,
    current: Bitmap?,
    targetPx: Int,
    tone: IconTone?,
    backdrop: IconBackdrop,
    regionSpec: RegionSeries.Spec?,
    modifier: Modifier,
) {
    val toneKey = tone?.cacheKey()
    val backdropKey = backdrop.cacheKey()
    val cacheKey = remember(key, targetPx, toneKey, backdropKey, regionSpec?.badge) {
        "bp:$targetPx:$key|${toneKey.orEmpty()}|$backdropKey|${regionSpec?.badge.orEmpty()}"
    }
    var lastRenderedKey by remember { mutableStateOf<String?>(null) }
    val composite by produceState<Bitmap?>(loader.getBackdropPreview(cacheKey), current, cacheKey, key) {
        val hit = loader.getBackdropPreview(cacheKey)
        if (hit != null) {
            lastRenderedKey = key
            value = hit
            return@produceState
        }
        val sameIcon = lastRenderedKey == key
        if (!sameIcon) {
            value = null
        }
        if (current == null || current.isRecycled) {
            value = null
            return@produceState
        }
        if (sameIcon && value != null) {
            delay(32L)
        }
        val cancelFlag = AtomicBoolean(false)
        val job = coroutineContext[kotlinx.coroutines.Job]
        val handle = job?.invokeOnCompletion { cancelFlag.set(true) }
        try {
            val rendered = withContext(BackdropRenderDispatcher) {
                if (!isActive || cancelFlag.get()) null
                else renderBackdropPreview(current, targetPx, tone, backdrop, regionSpec, cancelFlag)
            }
            if (rendered != null && isActive && !cancelFlag.get()) {
                loader.putBackdropPreview(cacheKey, rendered)
                lastRenderedKey = key
                value = rendered
            } else if (rendered != null && rendered !== value) {
                rendered.recycle()
            }
        } finally {
            handle?.dispose()
        }
    }
    val rendered = composite
    if (rendered != null && !rendered.isRecycled) {
        val imageBitmap = remember(rendered) { rendered.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier)
    }
}

private fun renderBackdropPreview(
    source: Bitmap,
    targetPx: Int,
    tone: IconTone?,
    backdrop: IconBackdrop,
    regionSpec: RegionSeries.Spec?,
    cancelled: AtomicBoolean,
): Bitmap? {
    if (source.isRecycled || cancelled.get()) return null
    val result = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
    try {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val hasEffect = backdrop.isEnabled || (tone != null && tone.hasPixelEffect())
        if (hasEffect) {
            IconBackdrop.drawForegroundOnBackdrop(
                AndroidCanvas(result), RectF(0f, 0f, targetPx.toFloat(), targetPx.toFloat()),
                source, tone, backdrop, paint, { cancelled.get() },
            )
        } else {
            paint.colorFilter = tone?.filter
            val canvas = AndroidCanvas(result)
            val f = IconTone.clampScaleFactor(source, targetPx, targetPx, tone?.scaleFactor() ?: 1f)
            val fit = minOf(targetPx.toFloat() / source.width, targetPx.toFloat() / source.height) * f
            val hw = source.width * fit / 2f
            val hh = source.height * fit / 2f
            val cx = targetPx / 2f
            canvas.drawBitmap(source, null, RectF(cx - hw, cx - hh, cx + hw, cx + hh), paint)
        }
        if (cancelled.get()) {
            result.recycle()
            return null
        }
        if (regionSpec != null) {
            val badged = RegionBadge.apply(result, regionSpec.badge)
            if (badged !== result) {
                result.recycle()
                return badged
            }
        }
    } catch (e: RuntimeException) {
        result.recycle()
        if (source.isRecycled) return null
        throw e
    }
    if (source.isRecycled || cancelled.get()) {
        result.recycle()
        return null
    }
    return result
}

@Composable
internal fun PackPreviewImage(
    loader: IconLoader,
    pack: IconSources.PackIcons,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val targetPx = with(LocalDensity.current) { size.roundToPx().coerceIn(96, 192) }
    val bitmap by produceState<Bitmap?>(initialValue = null, pack.pkg, name, targetPx) {
        value = null
        value = withContext(IconDecodeDispatcher) { loader.loadPackPreviewSync(pack, name, targetPx) }
    }
    val current = bitmap
    if (current != null) {
        val imageBitmap = remember(current) { current.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(G2RoundedCornerShape(UiRadius.Inner))
                .background(OrangeTheme.colors.buttonGrayFill),
        )
    }
}

@Composable
internal fun LauncherDrawableImage(
    component: String,
    size: Dp,
    modifier: Modifier = Modifier,
    loader: IconLoader? = null,
) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx().coerceIn(96, 256) }
    val cachedInitial = remember(component, px, loader) {
        loader?.getCachedLauncherIcon(component, px)
    }
    val bitmap by produceState<Bitmap?>(initialValue = cachedInitial, component, px, loader) {
        val cached = loader?.getCachedLauncherIcon(component, px)
        if (cached != null) {
            value = cached
        } else {
            value = null
            value = withContext(IconDecodeDispatcher) {
                if (loader != null) {
                    loader.loadLauncherIconSync(component, px)
                } else {
                    val drawable = RedrawStore.loadLauncherDrawable(ctx, component)
                    drawable?.let { LocalIcons.render(it, px) }
                }
            }
        }
    }
    val current = bitmap
    if (current != null) {
        val imageBitmap = remember(current) { current.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(G2RoundedCornerShape(UiRadius.Card))
                .background(OrangeTheme.colors.buttonGrayFill),
            contentAlignment = Alignment.Center,
        ) {
            ToastAppsIcon(size = size * 0.48f, tint = OrangeTheme.colors.textTertiary)
        }
    }
}

@Composable
internal fun MaskedAppPreviewImage(
    component: String,
    state: ToastAppState,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val px = with(density) { size.roundToPx() }.coerceIn(48, 128)
    val backdrop = if (state.hasBackdropStudio) state.effectiveBackdrop() else null
    val backdropKey = backdrop?.cacheKey().orEmpty()
    val bitmap by produceState<Bitmap?>(
        initialValue = null,
        component,
        Product.STYLE,
        backdropKey,
        px,
    ) {
        value = withContext(IconDecodeDispatcher) {
            UnadaptedIconMask.loadOrRenderPreview(ctx, component, Product.STYLE, backdrop, px)
        }
    }
    val current = bitmap
    if (current != null && !current.isRecycled) {
        val imageBitmap = remember(current) { current.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(G2RoundedCornerShape(UiRadius.Compact))
                .background(OrangeTheme.colors.buttonGrayFill),
        )
    }
}
