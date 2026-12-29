package com.alice.tusi.packer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.studio.IconTransformEngine
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.StudioRepository
import iconkit.ThemeArchive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

data class OnlineItzResult(
    val outputFile: File,
    val iconCount: Int,
    val outputBytes: Long,
)

/**
 * Synthesizes a compact vivo .itz theme shell directly from any cloud style or MixRecipe,
 * reusing shared iconkit.ThemeArchive without installing any 200 MB full icon pack APK.
 */
object OnlineVivoItzExporter {
    private const val CANVAS_SIZE = 320
    private const val INSET = 34

    suspend fun exportItz(
        context: Context,
        outputFile: File,
        recipe: MixRecipe,
        installedApps: List<InstalledAppEntry>,
        catalog: CatalogData,
        mapping: MappingBundle,
        assetStore: HybridIconAssetStore,
        studioRepo: StudioRepository,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String, Int) -> Unit = { _, _ -> },
    ): Result<OnlineItzResult> = withContext(Dispatchers.IO) {
        runCatching {
            val remoteNeeded = mutableListOf<IconAssetKey>()
            val resolvedMap = LinkedHashMap<String, ResolvedIconSource>()
            for (app in installedApps) {
                val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                if (src is ResolvedIconSource.RemoteAsset) {
                    remoteNeeded.add(src.key)
                    resolvedMap[app.packageName] = src
                } else if (src is ResolvedIconSource.LocalFile) {
                    resolvedMap[app.packageName] = src
                }
            }
            onProgress("正在拉取主题图标…", 15)
            val fetched = assetStore.prefetch(remoteNeeded) { done, total ->
                val pct = 15 + ((done * 55f) / total.coerceAtLeast(1)).toInt()
                onProgress("正在准备图标 $done / $total", pct)
            }

            val iconBytesByPkg = LinkedHashMap<String, ByteArray>()
            val iconKeys = LinkedHashMap<String, String>()
            for ((pkg, src) in resolvedMap) {
                val raw = when (src) {
                    is ResolvedIconSource.RemoteAsset -> fetched[src.key]
                    is ResolvedIconSource.LocalFile -> studioRepo.localIconBytes(src.fileName)
                    else -> null
                } ?: continue
                val brandHex = when (src) {
                    is ResolvedIconSource.RemoteAsset -> src.brandHex
                    is ResolvedIconSource.LocalFile -> src.brandHex
                    else -> null
                }
                val badge = when (src) {
                    is ResolvedIconSource.RemoteAsset -> src.regionBadge
                    is ResolvedIconSource.LocalFile -> src.regionBadge
                    else -> null
                }
                val finalBytes = if (IconTransformEngine.needsTransform(recipe.tone, recipe.backdrop, badge)) {
                    IconTransformEngine.transformPngBytes(raw, recipe.tone, recipe.backdrop, brandHex, badge, CANVAS_SIZE)
                } else {
                    raw
                }
                iconBytesByPkg[pkg] = finalBytes
                iconKeys[pkg] = pkg
            }

            if (iconKeys.isEmpty()) {
                throw IllegalStateException("未匹配到可导出的图标，请检查网络或切换主风格")
            }

            val packMeta = catalog.packById[recipe.primaryStyleId]
            val title = "${packMeta?.name ?: "吐司混搭"} · ${recipe.name}"
            val orderedKeys = iconKeys.keys.toList()
            val renderer = object : ThemeArchive.Renderer {
                override fun icon(key: String, out: OutputStream) {
                    val bytes = iconBytesByPkg[key] ?: return
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                    val canvasBmp = Bitmap.createBitmap(CANVAS_SIZE, CANVAS_SIZE, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(canvasBmp)
                        val inner = (CANVAS_SIZE - INSET * 2).toFloat()
                        val ratio = minOf(inner / bmp.width.coerceAtLeast(1), inner / bmp.height.coerceAtLeast(1))
                        val w = bmp.width * ratio
                        val h = bmp.height * ratio
                        val left = (CANVAS_SIZE - w) / 2f
                        val top = (CANVAS_SIZE - h) / 2f
                        canvas.drawBitmap(
                            bmp,
                            null,
                            RectF(left, top, left + w, top + h),
                            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
                        )
                        canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } finally {
                        canvasBmp.recycle()
                        bmp.recycle()
                    }
                }

                override fun preview(offset: Int, cols: Int, rows: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                    val previewBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(previewBmp)
                        canvas.drawColor(0xFFF6F2EC.toInt())
                        val padX = w * 0.08f
                        val padY = h * 0.14f
                        val cellW = (w - padX * 2) / cols.coerceAtLeast(1)
                        val cellH = (h - padY * 2) / rows.coerceAtLeast(1)
                        val iconSize = minOf(cellW, cellH) * 0.68f
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        val maxCount = cols * rows
                        for (i in 0 until maxCount) {
                            val keyIdx = offset + i
                            if (keyIdx >= orderedKeys.size) break
                            val raw = iconBytesByPkg[orderedKeys[keyIdx]] ?: continue
                            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: continue
                            val c = i % cols
                            val r = i / cols
                            val cx = padX + c * cellW + cellW / 2f
                            val cy = padY + r * cellH + cellH / 2f
                            canvas.drawBitmap(
                                bmp,
                                null,
                                RectF(cx - iconSize / 2f, cy - iconSize / 2f, cx + iconSize / 2f, cy + iconSize / 2f),
                                paint,
                            )
                            bmp.recycle()
                        }
                        val fmt = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                        val quality = if (png) 100 else 88
                        previewBmp.compress(fmt, quality, out)
                    } finally {
                        previewBmp.recycle()
                    }
                }
            }

            onProgress("正在生成 vivo .itz 主题包…", 80)
            outputFile.parentFile?.mkdirs()
            val tmp = File(outputFile.parentFile, "${outputFile.name}.tmp")
            val archiveDir = File(context.cacheDir, "itz-export-tmp").apply { mkdirs() }
            try {
                val res = FileOutputStream(tmp).use { fos ->
                    ThemeArchive.write(
                        fos,
                        ThemeArchive.Format.ITZ,
                        title,
                        "toast-mix-${recipe.primaryStyleId}",
                        "Toast Icon Assistant",
                        packMeta?.version ?: "1.0.0",
                        ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
                        iconKeys,
                        renderer,
                        archiveDir,
                        { cancelled.get() },
                        false,
                        false,
                    )
                }
                if (!tmp.renameTo(outputFile)) {
                    tmp.copyTo(outputFile, overwrite = true)
                    tmp.delete()
                }
                onProgress("生成完成", 100)
                OnlineItzResult(
                    outputFile = outputFile,
                    iconCount = res.written,
                    outputBytes = outputFile.length(),
                )
            } finally {
                if (tmp.exists()) tmp.delete()
                archiveDir.deleteRecursively()
            }
        }
    }
}
