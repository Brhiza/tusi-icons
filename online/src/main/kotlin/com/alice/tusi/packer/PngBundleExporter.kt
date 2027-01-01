package com.alice.tusi.packer

import android.content.Context
import android.net.Uri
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
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exports either a single high-res transparent PNG icon or a ZIP bundle of transparent PNGs
 * matching the current MixRecipe and installed apps.
 */
object PngBundleExporter {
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
        includeCoreApps: Boolean = false,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String, Int) -> Unit = { _, _ -> },
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val remoteNeeded = LinkedHashSet<IconAssetKey>()
            val resolved = ArrayList<Pair<InstalledAppEntry, ResolvedIconSource>>()
            val installedPkgSet = HashSet<String>(installedApps.size)
            for (app in installedApps) {
                installedPkgSet.add(app.packageName)
                val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                resolved.add(app to src)
                if (src is ResolvedIconSource.RemoteAsset) remoteNeeded.add(src.key)
            }
            val coreExtras = if (includeCoreApps) {
                CustomApkPacker.resolveCoreExtras(
                    recipe = recipe,
                    catalog = catalog,
                    mapping = mapping,
                    excludedComponents = emptySet(),
                    excludedPackages = installedPkgSet,
                ).also { extras ->
                    for (entry in extras) {
                        if (entry.packages.isNotEmpty()) remoteNeeded.add(entry.key)
                    }
                }
            } else {
                emptyList()
            }
            onProgress("正在准备透明 PNG 资源…", 10)
            val fetched = assetStore.prefetch(remoteNeeded.toList()) { done, total ->
                val pct = 10 + ((done * 60f) / total.coerceAtLeast(1)).toInt()
                onProgress("正在下载图标 $done / $total", pct)
            }
            var count = 0
            val seenNames = HashSet<String>()
            context.contentResolver.openOutputStream(destUri, "wt")?.use { rawOut ->
                ZipOutputStream(rawOut).use { zos ->
                    resolved.forEachIndexed { idx, (app, src) ->
                        if (cancelled.get()) throw IOException("已取消导出")
                        if (idx % 10 == 0) {
                            onProgress("正在压缩 ${idx + 1} / ${resolved.size}", 70 + (idx * 28 / resolved.size.coerceAtLeast(1)))
                        }
                        val bytes = when (src) {
                            is ResolvedIconSource.RemoteAsset -> fetched[src.key]?.let { b ->
                                val normalized = IconCanvasNormalizer.normalizePngBytesTo288(b)
                                if (IconTransformEngine.needsTransform(recipe.appearanceCode, src.regionBadge)) {
                                    IconTransformEngine.transformPngBytes(
                                        normalized,
                                        recipe.appearanceCode,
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
                                if (IconTransformEngine.needsTransform(recipe.appearanceCode, src.regionBadge)) {
                                    IconTransformEngine.transformPngBytes(
                                        normalized,
                                        recipe.appearanceCode,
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
                            ResolvedIconSource.Unadapted -> if (recipe.unadaptedMask) {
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
                        } ?: return@forEachIndexed
                        val entryName = "${app.packageName}.png"
                        if (!seenNames.add(entryName)) return@forEachIndexed
                        zos.putNextEntry(ZipEntry(entryName))
                        zos.write(bytes)
                        zos.closeEntry()
                        count++
                    }
                    for (entry in coreExtras) {
                        if (cancelled.get()) throw IOException("已取消导出")
                        val primaryPkg = entry.packages.firstOrNull { "${it}.png" !in seenNames } ?: continue
                        val raw = fetched[entry.key] ?: continue
                        val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                        val bytes = if (IconTransformEngine.needsTransform(recipe.appearanceCode, null)) {
                            IconTransformEngine.transformPngBytes(
                                normalized,
                                recipe.appearanceCode,
                                entry.key.styleId,
                                entry.key.iconId,
                                entry.brandHex,
                                null,
                            )
                        } else {
                            normalized
                        }
                        val entryName = "$primaryPkg.png"
                        if (!seenNames.add(entryName)) continue
                        zos.putNextEntry(ZipEntry(entryName))
                        zos.write(bytes)
                        zos.closeEntry()
                        count++
                    }
                }
            } ?: throw IOException("无法写入保存位置")
            if (count == 0) throw IOException("没有可导出的图标")
            onProgress("导出完成", 100)
            count
        }
    }
}
