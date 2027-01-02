package com.alice.tusi.packer

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.alice.toast.ToastAppearanceBridge
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.studio.IconCanvasNormalizer
import com.alice.tusi.studio.IconTransformEngine
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.StudioRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Exports either a single high-res transparent PNG icon or a ZIP bundle of transparent PNGs
 * matching the current MixRecipe and installed apps.
 */
object PngBundleExporter {
    private val SAFE_ENTRY_BASE_RE = Regex("^[A-Za-z0-9._-]+$")
    private const val MAX_CACHE_ENTRIES = 32
    private const val MAX_CACHE_BYTES = 4L * 1024L * 1024L

    internal fun isSafeEntryBase(name: String): Boolean =
        name.isNotEmpty() && !name.contains("..") && SAFE_ENTRY_BASE_RE.matches(name)

    private class BoundedByteLru(
        private val maxEntries: Int = MAX_CACHE_ENTRIES,
        private val maxBytes: Long = MAX_CACHE_BYTES,
    ) {
        private val map = LinkedHashMap<String, ByteArray>(maxEntries, 0.75f, true)
        private var currentBytes = 0L

        fun get(key: String): ByteArray? = map[key]

        fun putIfAbsent(key: String, value: ByteArray) {
            if (map.containsKey(key) || value.size.toLong() > maxBytes) return
            map[key] = value
            currentBytes += value.size.toLong()
            val it = map.entries.iterator()
            while (it.hasNext() && (map.size > maxEntries || currentBytes > maxBytes)) {
                val eldest = it.next()
                currentBytes -= eldest.value.size.toLong()
                it.remove()
            }
        }
    }

    private fun hasExistingDocumentContent(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use false
            val col = c.getColumnIndex(OpenableColumns.SIZE)
            if (col < 0 || c.isNull(col)) false else c.getLong(col) > 0L
        } ?: false
    }.getOrDefault(false)

    suspend fun exportSingleIcon(
        context: Context,
        destUri: Uri,
        styleId: String,
        iconId: String,
        kind: IconAssetKind,
        assetStore: HybridIconAssetStore,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = assetStore.loadBytes(IconAssetKey(styleId, kind, iconId))
                ?: throw IOException("无法读取或下载该图标，请检查网络")
            context.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                out.write(bytes)
            } ?: throw IOException("无法写入保存位置")
            Unit
        }
    }

    suspend fun exportRecipeZip(
        context: Context,
        destUri: Uri,
        recipe: MixRecipe,
        installedApps: List<InstalledAppEntry>,
        catalog: CatalogData,
        mapping: MappingBundle,
        assetStore: HybridIconAssetStore,
        studioRepo: StudioRepository,
        includeCoreApps: Boolean = true,
        includeFullCatalog: Boolean = false,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String, Int) -> Unit = { _, _ -> },
    ): Result<Int> = withContext(Dispatchers.IO) {
        val tmpZip = File.createTempFile("png_export_", ".zip", context.cacheDir)
        var openedDest = false
        var hadExistingContent = false
        try {
            ToastAppearanceBridge.init(context)
            val maskEnabled = recipe.unadaptedMaskFor(recipe.primaryStyleId)
            val effAppearance = recipe.appearanceCodeFor(recipe.primaryStyleId)
            val resolved = ArrayList<Pair<InstalledAppEntry, ResolvedIconSource>>()
            val installedPkgSet = HashSet<String>(installedApps.size)
            val keepOriginalPkgs = LinkedHashSet<String>()
            val seenAppPkgsLower = HashSet<String>(installedApps.size)
            for (app in installedApps) {
                installedPkgSet.add(app.packageName)
                if (!isSafeEntryBase(app.packageName)) continue
                if (!seenAppPkgsLower.add(app.packageName.lowercase(Locale.ROOT))) continue
                val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                if (src is ResolvedIconSource.KeepOriginal) {
                    keepOriginalPkgs.add(app.packageName)
                }
                resolved.add(app to src)
            }
            val keepOriginalExpanded = if (keepOriginalPkgs.isEmpty()) {
                emptySet()
            } else {
                iconkit.ThemeVendorRules.expandInstalledPackages(keepOriginalPkgs)
            }
            val coreExtras = if (includeCoreApps) {
                CustomApkPacker.resolveCoreExtras(
                    recipe = recipe,
                    catalog = catalog,
                    mapping = mapping,
                    excludedComponents = emptySet(),
                    excludedPackages = installedPkgSet + keepOriginalExpanded,
                    includeFullCatalog = includeFullCatalog,
                )
            } else {
                emptyList()
            }

            onProgress("正在准备透明 PNG 资源…", 10)
            var count = 0
            val seenNamesLower = HashSet<String>()
            val renderCache = BoundedByteLru()
            val totalSteps = (resolved.size + coreExtras.size).coerceAtLeast(1)
            var processedSteps = 0

            try {
                BufferedOutputStream(FileOutputStream(tmpZip), 32 * 1024).use { buffered ->
                    ZipOutputStream(buffered).use { zos ->
                        // PNGs are already compressed; store directly to skip redundant Deflate CPU cost.
                        zos.setLevel(0)
                        for (batch in resolved.chunked(CustomApkPacker.ASSET_BATCH_SIZE)) {
                            coroutineContext.ensureActive()
                            if (cancelled.get()) throw IOException("已取消导出")
                            val batchKeys = LinkedHashSet<IconAssetKey>()
                            for ((_, src) in batch) {
                                if (src is ResolvedIconSource.RemoteAsset) {
                                    val cacheKey = "r|${src.key.cacheKey}|${src.brandHex}|${src.regionBadge}"
                                    if (renderCache.get(cacheKey) == null) batchKeys.add(src.key)
                                }
                            }
                            val fetched = CustomApkPacker.loadAssetBatch(assetStore, batchKeys.toList(), cancelled)
                            for ((app, src) in batch) {
                                coroutineContext.ensureActive()
                                if (cancelled.get()) throw IOException("已取消导出")
                                processedSteps++
                                if (processedSteps == 1 || processedSteps % 10 == 0 || processedSteps == totalSteps) {
                                    val pct = 10 + (processedSteps * 82 / totalSteps)
                                    onProgress("正在导出 $processedSteps / $totalSteps", pct)
                                }
                                val entryName = "${app.packageName}.png"
                                val entryKey = entryName.lowercase(Locale.ROOT)
                                if (entryKey in seenNamesLower) continue
                                val cacheKey = when (src) {
                                    is ResolvedIconSource.RemoteAsset -> "r|${src.key.cacheKey}|${src.brandHex}|${src.regionBadge}"
                                    is ResolvedIconSource.LocalFile -> "l|${src.fileName}|${src.brandHex}|${src.regionBadge}"
                                    else -> null
                                }
                                val bytes = cacheKey?.let { renderCache.get(it) } ?: when (src) {
                                    is ResolvedIconSource.RemoteAsset -> fetched[src.key]?.let { b ->
                                        val normalized = IconCanvasNormalizer.normalizePngBytesTo288(b)
                                        if (IconTransformEngine.needsTransform(effAppearance, src.regionBadge)) {
                                            IconTransformEngine.transformPngBytes(
                                                normalized,
                                                effAppearance,
                                                src.key.styleId,
                                                src.key.iconId,
                                                src.brandHex,
                                                src.regionBadge,
                                            )
                                        } else {
                                            normalized
                                        }
                                    }
                                    is ResolvedIconSource.LocalFile -> studioRepo.localIconBytes(src.fileName)?.let { b ->
                                        val normalized = IconCanvasNormalizer.normalizePngBytesTo288(b)
                                        if (IconTransformEngine.needsTransform(effAppearance, src.regionBadge)) {
                                            IconTransformEngine.transformPngBytes(
                                                normalized,
                                                effAppearance,
                                                recipe.primaryStyleId,
                                                null,
                                                src.brandHex,
                                                src.regionBadge,
                                            )
                                        } else {
                                            normalized
                                        }
                                    }
                                    is ResolvedIconSource.MaskedOriginal -> OnlineThemeExporter.renderMaskedPackageBytes(
                                        context,
                                        app.packageName,
                                        recipe,
                                        IconTransformEngine.DEFAULT_OUTPUT_SIZE,
                                    )
                                    ResolvedIconSource.Unadapted -> if (maskEnabled) {
                                        OnlineThemeExporter.renderMaskedPackageBytes(
                                            context,
                                            app.packageName,
                                            recipe,
                                            IconTransformEngine.DEFAULT_OUTPUT_SIZE,
                                        )
                                    } else {
                                        null
                                    }
                                    ResolvedIconSource.KeepOriginal -> null
                                } ?: continue
                                if (cacheKey != null) renderCache.putIfAbsent(cacheKey, bytes)
                                seenNamesLower.add(entryKey)
                                zos.putNextEntry(ZipEntry(entryName))
                                zos.write(bytes)
                                zos.closeEntry()
                                count++
                            }
                        }

                        val extraPool = if (coreExtras.isNotEmpty()) {
                            Executors.newFixedThreadPool(
                                minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2)),
                            ) { r ->
                                Thread(r, "tusi-png-extra").apply { isDaemon = true }
                            }
                        } else {
                            null
                        }
                        try {
                            var consecutiveEmptyExtraBatches = 0
                            for (batch in coreExtras.chunked(64)) {
                                coroutineContext.ensureActive()
                                if (cancelled.get()) throw IOException("已取消导出")
                                val batchKeys = LinkedHashSet<IconAssetKey>()
                                val candidates = ArrayList<Pair<CoreExtraEntry, String>>(batch.size)
                                for (entry in batch) {
                                    val primaryPkg = entry.packages.firstOrNull {
                                        isSafeEntryBase(it) && "$it.png".lowercase(Locale.ROOT) !in seenNamesLower
                                    }
                                    if (primaryPkg == null) {
                                        processedSteps++
                                        continue
                                    }
                                    candidates.add(entry to primaryPkg)
                                    val cacheKey = "r|${entry.key.cacheKey}|${entry.brandHex}|null"
                                    if (renderCache.get(cacheKey) == null) batchKeys.add(entry.key)
                                }
                                val fetched = if (batchKeys.isNotEmpty()) {
                                    CustomApkPacker.loadAssetBatch(
                                        assetStore = assetStore,
                                        keys = batchKeys.toList(),
                                        cancelled = cancelled,
                                        allowWorkerFallback = false,
                                    )
                                } else {
                                    emptyMap()
                                }
                                if (batchKeys.isNotEmpty()) {
                                    if (fetched.isEmpty()) {
                                        consecutiveEmptyExtraBatches++
                                        if (consecutiveEmptyExtraBatches >= 2) break
                                    } else {
                                        consecutiveEmptyExtraBatches = 0
                                    }
                                }
                                val renderedByKey = HashMap<String, ByteArray>(candidates.size)
                                if (extraPool != null && candidates.size > 1) {
                                    val futures = LinkedHashMap<String, Future<ByteArray?>>(candidates.size)
                                    for ((entry, _) in candidates) {
                                        val cacheKey = "r|${entry.key.cacheKey}|${entry.brandHex}|null"
                                        if (renderCache.get(cacheKey) != null || cacheKey in futures) continue
                                        val raw = fetched[entry.key] ?: continue
                                        futures[cacheKey] = extraPool.submit<ByteArray?> {
                                            if (cancelled.get()) return@submit null
                                            val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                                            if (IconTransformEngine.needsTransform(effAppearance, null)) {
                                                IconTransformEngine.transformPngBytes(
                                                    normalized,
                                                    effAppearance,
                                                    entry.key.styleId,
                                                    entry.key.iconId,
                                                    entry.brandHex,
                                                    null,
                                                )
                                            } else {
                                                normalized
                                            }
                                        }
                                    }
                                    try {
                                        for ((cacheKey, future) in futures) {
                                            coroutineContext.ensureActive()
                                            if (cancelled.get()) throw IOException("已取消导出")
                                            val bytes = future.get()
                                            if (bytes != null) renderedByKey[cacheKey] = bytes
                                        }
                                    } catch (e: Throwable) {
                                        for (f in futures.values) f.cancel(true)
                                        throw e
                                    }
                                }
                                for ((entry, primaryPkg) in candidates) {
                                    coroutineContext.ensureActive()
                                    if (cancelled.get()) throw IOException("已取消导出")
                                    processedSteps++
                                    if (processedSteps % 16 == 0 || processedSteps == totalSteps) {
                                        val pct = 10 + (processedSteps * 82 / totalSteps)
                                        onProgress("正在导出 $processedSteps / $totalSteps", pct)
                                    }
                                    val entryName = "$primaryPkg.png"
                                    val entryKey = entryName.lowercase(Locale.ROOT)
                                    if (entryKey in seenNamesLower) continue
                                    val cacheKey = "r|${entry.key.cacheKey}|${entry.brandHex}|null"
                                    val bytes = renderCache.get(cacheKey) ?: renderedByKey[cacheKey] ?: fetched[entry.key]?.let { raw ->
                                        val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                                        if (IconTransformEngine.needsTransform(effAppearance, null)) {
                                            IconTransformEngine.transformPngBytes(
                                                normalized,
                                                effAppearance,
                                                entry.key.styleId,
                                                entry.key.iconId,
                                                entry.brandHex,
                                                null,
                                            )
                                        } else {
                                            normalized
                                        }
                                    } ?: continue
                                    renderCache.putIfAbsent(cacheKey, bytes)
                                    if (!seenNamesLower.add(entryKey)) continue
                                    zos.putNextEntry(ZipEntry(entryName))
                                    zos.write(bytes)
                                    zos.closeEntry()
                                    count++
                                }
                            }
                        } finally {
                            extraPool?.shutdownNow()
                        }
                    }
                }
            } finally {
                runCatching { assetStore.trimDiskCacheIfNeeded() }
            }

            if (count == 0) throw IOException("没有可导出的图标")
            onProgress("正在保存压缩包…", 95)
            hadExistingContent = hasExistingDocumentContent(context, destUri)
            val out = context.contentResolver.openOutputStream(destUri, "wt")
                ?: throw IOException("无法写入保存位置")
            openedDest = true
            out.use { dest ->
                FileInputStream(tmpZip).buffered(32 * 1024).use { src ->
                    src.copyTo(dest, 32 * 1024)
                }
            }
            onProgress("导出完成", 100)
            Result.success(count)
        } catch (e: CancellationException) {
            if (openedDest && !hadExistingContent) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, destUri) }
            }
            throw e
        } catch (e: Throwable) {
            if (openedDest && !hadExistingContent) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, destUri) }
            }
            Result.failure(e)
        } finally {
            tmpZip.delete()
        }
    }
}
