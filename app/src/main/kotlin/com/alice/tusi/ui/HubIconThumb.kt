package com.alice.tusi.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.util.LruCache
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.CommunityCatalogRepository
import com.alice.tusi.catalog.CommunityIconEntry
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.studio.IconTransformEngine
import com.alice.tusi.studio.StudioAssetsStore
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioRepository
import com.alice.tusi.studio.StudioToneConfig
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

    val bmp = bitmap
    val loaded = bmp != null && !bmp.isRecycled
    val shape = RoundedCornerShape(size * 0.24f)
    val bgColor = when {
        darkPlate -> Color(0xFF1E2228)
        !loaded -> colors.buttonGrayFill.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    Box(
        modifier = modifier
            .size(size)
            .then(if (darkPlate || !loaded) Modifier.clip(shape).background(bgColor) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (loaded) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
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
 * Live DIY preview icon: applies StudioToneConfig, StudioBackdropConfig, and optional region badge
 * on a background dispatcher with zero grey box behind transparent icons.
 */
@Composable
internal fun TransformedPreviewIcon(
    assetStore: HybridIconAssetStore,
    studioRepo: StudioRepository,
    styleId: String?,
    iconId: String?,
    kind: IconAssetKind = IconAssetKind.MAIN,
    localFileName: String? = null,
    tone: StudioToneConfig,
    backdrop: StudioBackdropConfig,
    brandHex: String? = null,
    regionBadge: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    outputSize: Int = 144,
    fallbackText: String = "",
    darkPlate: Boolean = false,
) {
    val colors = OrangeTheme.colors
    var rawBitmap by remember(styleId, kind, iconId, localFileName, assetStore) { mutableStateOf<Bitmap?>(null) }
    var processedBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(styleId, kind, iconId, localFileName, assetStore) {
        rawBitmap = withContext(Dispatchers.IO) {
            when {
                !localFileName.isNullOrBlank() -> studioRepo.localIconFile(localFileName)?.let { f ->
                    runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                }
                !styleId.isNullOrBlank() && !iconId.isNullOrBlank() -> {
                    assetStore.loadBitmap(IconAssetKey(styleId, kind, iconId), maxPx = 160)
                }
                else -> null
            }
        }
    }

    LaunchedEffect(rawBitmap, tone, backdrop, brandHex, regionBadge) {
        val src = rawBitmap
        if (src == null || src.isRecycled) {
            processedBitmap = null
            return@LaunchedEffect
        }
        if (!IconTransformEngine.needsTransform(tone, backdrop, regionBadge)) {
            processedBitmap = src
            return@LaunchedEffect
        }
        processedBitmap = withContext(Dispatchers.Default) {
            runCatching {
                IconTransformEngine.renderBitmap(
                    src = src,
                    tone = tone,
                    backdrop = backdrop,
                    brandHex = brandHex,
                    regionBadge = regionBadge,
                    outputSize = outputSize,
                )
            }.getOrDefault(src)
        }
    }

    val bmp = processedBitmap ?: rawBitmap
    val loaded = bmp != null && !bmp.isRecycled
    val shape = RoundedCornerShape(size * 0.24f)
    val bgColor = when {
        darkPlate -> Color(0xFF1E2228)
        !loaded -> colors.buttonGrayFill.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    Box(
        modifier = modifier
            .size(size)
            .then(if (darkPlate || !loaded) Modifier.clip(shape).background(bgColor) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (loaded) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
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

    val bmp = bitmap
    val loaded = bmp != null && !bmp.isRecycled
    Box(
        modifier = if (loaded) modifier else modifier.background(colors.buttonGrayFill.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        if (loaded) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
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

/**
 * Renders a real stylized masked preview of an installed unadapted app icon (for PendingAppMaskRow).
 */
@Composable
internal fun MaskedAppPreviewImage(
    packageName: String,
    primaryStyleId: String,
    tone: StudioToneConfig,
    backdrop: StudioBackdropConfig,
    size: Dp = 24.dp,
) {
    val ctx = LocalContext.current
    var bitmap by remember(packageName, primaryStyleId, tone, backdrop) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(packageName, primaryStyleId, tone, backdrop) {
        bitmap = withContext(Dispatchers.Default) {
            runCatching {
                val d: Drawable = ctx.packageManager.getApplicationIcon(packageName)
                val px = 96
                val raw = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                val c = android.graphics.Canvas(raw)
                d.setBounds(0, 0, px, px)
                d.draw(c)
                val styled = IconTransformEngine.renderMaskedAppBitmap(
                    src = raw,
                    primaryStyleId = primaryStyleId,
                    tone = tone,
                    backdrop = backdrop,
                    outputSize = px,
                )
                if (styled !== raw && !raw.isRecycled) raw.recycle()
                styled
            }.getOrNull()
        }
    }
    val bmp = bitmap
    val loaded = bmp != null && !bmp.isRecycled
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (loaded) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
                contentDescription = packageName,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/**
 * Loads a community icon bitmap via CommunityCatalogRepository with zero grey box once loaded.
 */
@Composable
internal fun CommunityIconImage(
    repo: CommunityCatalogRepository,
    entry: CommunityIconEntry,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    darkPlate: Boolean = false,
) {
    val colors = OrangeTheme.colors
    var bitmap by remember(entry.iconPath, repo) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(entry.iconPath, repo) {
        bitmap = repo.loadIconBitmap(entry, maxPx = 160)
    }
    val bmp = bitmap
    val loaded = bmp != null && !bmp.isRecycled
    val shape = RoundedCornerShape(size * 0.24f)
    val bgColor = when {
        darkPlate -> Color(0xFF1E2228)
        !loaded -> colors.buttonGrayFill.copy(alpha = 0.18f)
        else -> Color.Transparent
    }
    Box(
        modifier = modifier
            .size(size)
            .then(if (darkPlate || !loaded) Modifier.clip(shape).background(bgColor) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (loaded) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
                contentDescription = entry.appName,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Fit,
            )
        } else if (entry.appName.isNotEmpty()) {
            OrangeText(
                text = entry.appName.take(1),
                fontSize = (size.value * 0.34f).sp,
                color = colors.textTertiary,
            )
        }
    }
}

/**
 * Displays a thumbnail for any migrated real-texture WebP backplate or custom uploaded plate.
 */
@Composable
internal fun BuiltinPlateThumbImage(
    plateAssetId: String,
    contentDescription: String,
    size: Dp = 46.dp,
) {
    var bitmap by remember(plateAssetId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(plateAssetId) {
        bitmap = withContext(Dispatchers.IO) {
            StudioAssetsStore.loadBackdrop(plateAssetId)?.bitmap
        }
    }
    val bmp = bitmap
    if (bmp != null && !bmp.isRecycled) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = Modifier.size(size),
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(modifier = Modifier.size(size))
    }
}
