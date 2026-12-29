package com.alice.tusi.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.studio.StudioRepository
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private val urlThumbCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

/**
 * Loads an icon via HybridIconAssetStore (installed APK -> disk cache -> tusi.cc CDN).
 */
@Composable
internal fun HybridIconImage(
    assetStore: HybridIconAssetStore,
    styleId: String,
    iconId: String,
    kind: IconAssetKind = IconAssetKind.MAIN,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    fallbackText: String = "",
    darkPlate: Boolean = false,
) {
    val colors = OrangeTheme.colors
    var bitmap by remember(styleId, kind, iconId, assetStore) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(styleId, kind, iconId, assetStore) {
        bitmap = assetStore.loadBitmap(IconAssetKey(styleId, kind, iconId), maxPx = 160)
    }

    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(if (darkPlate) Color(0xFF1E2228) else colors.buttonGrayFill.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = fallbackText,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Fit,
            )
        } else if (fallbackText.isNotEmpty()) {
            OrangeText(
                text = fallbackText.take(1),
                fontSize = (size.value * 0.34f).sp,
                color = colors.textTertiary,
            )
        }
    }
}

/**
 * Loads a remote webp/png thumbnail (such as pack cover icon or showcase poster).
 */
@Composable
internal fun RemoteUrlImage(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String = "",
    contentScale: ContentScale = ContentScale.Crop,
    maxPx: Int = 256,
) {
    val colors = OrangeTheme.colors
    var bitmap by remember(url) { mutableStateOf(urlThumbCache.get("$url@$maxPx")) }

    LaunchedEffect(url) {
        if (url.isBlank() || bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val u = URL(url)
                if (u.protocol != "https") return@runCatching null
                val conn = (u.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 10_000
                    setRequestProperty("User-Agent", "ToastIconAssistant/1.0")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) {
                        sample *= 2
                    }
                    BitmapFactory.decodeByteArray(
                        bytes,
                        0,
                        bytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sample },
                    )
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
        if (loaded != null) {
            urlThumbCache.put("$url@$maxPx", loaded)
            bitmap = loaded
        }
    }

    Box(
        modifier = modifier.background(colors.buttonGrayFill.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                modifier = Modifier.matchParentSize(),
                contentScale = contentScale,
            )
        }
    }
}

/**
 * Loads a locally imported custom icon PNG from StudioRepository.
 */
@Composable
internal fun LocalCustomIconImage(
    studioRepo: StudioRepository,
    fileName: String,
    size: Dp = 44.dp,
) {
    var bitmap by remember(fileName) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(fileName) {
        bitmap = withContext(Dispatchers.IO) {
            studioRepo.localIconFile(fileName)?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
            }
        }
    }
    val bmp = bitmap
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f)),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = fileName,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/**
 * Renders the installed system app icon (for unadapted apps or side-by-side comparison).
 */
@Composable
internal fun SystemAppIconImage(
    packageName: String,
    size: Dp = 44.dp,
) {
    val ctx = LocalContext.current
    var bitmap by remember(packageName) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(packageName) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val d: Drawable = ctx.packageManager.getApplicationIcon(packageName)
                val px = 96
                val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(bmp)
                d.setBounds(0, 0, px, px)
                d.draw(c)
                bmp
            }.getOrNull()
        }
    }
    val bmp = bitmap
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f)),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = packageName,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

// --- Clean vector tab icons ---

@Composable
internal fun NavGridIcon(tint: Color, selected: Boolean, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val gap = w * 0.12f
        val cell = (w - gap * 3f) / 2f
        val r = CornerRadius(cell * 0.28f, cell * 0.28f)
        val stroke = if (selected) null else Stroke(width = w * 0.085f)
        listOf(
            Offset(gap, gap),
            Offset(gap * 2 + cell, gap),
            Offset(gap, gap * 2 + cell),
            Offset(gap * 2 + cell, gap * 2 + cell),
        ).forEach { topLeft ->
            if (stroke == null) drawRoundRect(tint, topLeft, Size(cell, cell), r)
            else drawRoundRect(tint, topLeft, Size(cell, cell), r, style = stroke)
        }
    }
}

@Composable
internal fun NavMixIcon(tint: Color, selected: Boolean, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.16f, w * 0.30f), Offset(w * 0.84f, w * 0.30f), strokeWidth = s.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.16f, w * 0.70f), Offset(w * 0.84f, w * 0.70f), strokeWidth = s.width, cap = StrokeCap.Round)
        if (selected) {
            drawCircle(tint, radius = w * 0.13f, center = Offset(w * 0.36f, w * 0.30f))
            drawCircle(tint, radius = w * 0.13f, center = Offset(w * 0.66f, w * 0.70f))
        } else {
            drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.36f, w * 0.30f), style = s)
            drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.66f, w * 0.70f), style = s)
        }
    }
}

@Composable
internal fun NavDeployIcon(tint: Color, selected: Boolean, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val boxPath = Path().apply {
            moveTo(w * 0.5f, w * 0.14f)
            lineTo(w * 0.84f, w * 0.32f)
            lineTo(w * 0.84f, w * 0.68f)
            lineTo(w * 0.5f, w * 0.86f)
            lineTo(w * 0.16f, w * 0.68f)
            lineTo(w * 0.16f, w * 0.32f)
            close()
        }
        if (selected) {
            drawPath(boxPath, tint.copy(alpha = 0.25f))
        }
        drawPath(boxPath, tint, style = s)
        drawLine(tint, Offset(w * 0.16f, w * 0.32f), Offset(w * 0.5f, w * 0.50f), strokeWidth = s.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.84f, w * 0.32f), Offset(w * 0.5f, w * 0.50f), strokeWidth = s.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.5f, w * 0.50f), Offset(w * 0.5f, w * 0.86f), strokeWidth = s.width, cap = StrokeCap.Round)
    }
}

@Composable
internal fun NavProfileIcon(tint: Color, selected: Boolean, size: Dp = 20.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val s = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (selected) {
            drawCircle(tint, radius = w * 0.17f, center = Offset(w * 0.5f, w * 0.32f))
        } else {
            drawCircle(tint, radius = w * 0.16f, center = Offset(w * 0.5f, w * 0.32f), style = s)
        }
        val body = Path().apply {
            moveTo(w * 0.20f, w * 0.84f)
            cubicTo(w * 0.20f, w * 0.58f, w * 0.80f, w * 0.58f, w * 0.80f, w * 0.84f)
        }
        if (selected) {
            drawPath(body, tint)
        } else {
            drawPath(body, tint, style = s)
        }
    }
}
