package com.alice.tusi.packer

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.OriginalsCatalogStore
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.provider.ApkInstallProvider
import com.alice.tusi.studio.IconCanvasNormalizer
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.IconTransformEngine
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.StudioRepository
import iconkit.ApkV2Signer
import iconkit.PackMapping
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.util.Calendar
import java.util.Date
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.security.auth.x500.X500Principal

data class CustomPackBuildResult(
    val ok: Boolean,
    val outputFile: File,
    val iconCount: Int,
    val skippedCount: Int,
    val outputBytes: Long,
    val message: String,
    val overflowCount: Int = 0,
    val pendingSnapshot: CustomPackSnapshot? = null,
    val targetPackageName: String = "",
)

data class CustomPackSnapshot(
    val recipeId: String,
    val recipeFingerprint: String,
    val catalogUpdatedAt: String,
    val packedComponents: Set<String>,
    val iconCount: Int,
    val builtAtMs: Long,
    val overflowComponents: Set<String> = emptySet(),
)

data class CoreExtraEntry(
    val itemId: String,
    val key: IconAssetKey,
    val brandHex: String?,
    val components: List<String>,
    val packages: List<String>,
)

/**
 * Resolves the effective icon asset for a single installed app under a MixRecipe.
 */
sealed class ResolvedIconSource {
    data class RemoteAsset(val key: IconAssetKey, val brandHex: String?, val regionBadge: String?) : ResolvedIconSource()
    data class LocalFile(val fileName: String, val brandHex: String?, val regionBadge: String?) : ResolvedIconSource()
    data class MaskedOriginal(val brandHex: String?, val regionBadge: String?) : ResolvedIconSource()
    data object KeepOriginal : ResolvedIconSource()
    data object Unadapted : ResolvedIconSource()
}

/**
 * Synthesizes and APK-v2-signs a lightweight custom icon pack APK (com.alice.tusi.custom)
 * directly from the bundled TPL1 skeleton template (custom_tusi.dat, 1,024 slots).
 */
class CustomApkPacker(
    private val context: Context? = null,
) {
    private val hubDir: File? = context?.applicationContext?.let {
        File(it.filesDir, "hub").apply { mkdirs() }
    }

    private fun snapshotFileFor(styleId: String?): File? {
        val dir = hubDir ?: return null
        val seg = styleId?.let { safeStyleSegment(it) }.orEmpty()
        return if (seg.isEmpty()) {
            File(dir, "custom_pack_snapshot.json")
        } else {
            File(dir, "custom_pack_snapshot_$seg.json")
        }
    }

    companion object {
        const val TEMPLATE_ASSET = "custom_tusi.dat"
        const val TEMPLATE_PACKAGE_NAME = "com.alice.tusi.custom"
        const val TEMPLATE_APP_LABEL = "吐司自选"
        private const val KEYSTORE_ALIAS = "tusi-custom-v1"
        private const val DRAWABLE_PREFIX = "res/drawable-nodpi-v4/"
        private val TEMPLATE_MAGIC = byteArrayOf('T'.code.toByte(), 'P'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte())
        private val JAVA_KEYWORDS = setOf(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
            "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "true", "false", "null",
        )

        fun safeStyleSegment(styleId: String): String {
            val cleaned = normalizeStyleId(styleId)
                .lowercase()
                .replace('-', '_')
                .replace(Regex("[^a-z0-9_]"), "")
                .trim('_')
                .take(32)
            if (cleaned.isEmpty()) return ""
            return if (cleaned[0] !in 'a'..'z' || cleaned in JAVA_KEYWORDS) {
                "s_$cleaned".take(32)
            } else {
                cleaned
            }
        }

        fun customPackageNameForStyle(styleId: String): String {
            val seg = safeStyleSegment(styleId)
            return if (seg.isEmpty()) TEMPLATE_PACKAGE_NAME else "$TEMPLATE_PACKAGE_NAME.$seg"
        }

        fun isCustomPackPackage(packageName: String): Boolean =
            packageName == TEMPLATE_PACKAGE_NAME || packageName.startsWith("$TEMPLATE_PACKAGE_NAME.")

        fun resolveCustomAppLabel(recipe: MixRecipe, catalog: CatalogData): String {
            val baseName = (catalog.packById[normalizeStyleId(recipe.primaryStyleId)]?.name ?: "吐司图标")
                .removeSuffix("图标包")
                .trim()
                .ifBlank { "吐司图标" }
            return "$baseName · 自选"
        }

        /**
         * Rewrites exact UTF-16LE entries inside a compiled binary AndroidManifest.xml StringPool
         * (e.g., package name and application label), preserving 4-byte chunk alignment.
         */
        fun patchManifestStrings(
            axml: ByteArray,
            replacements: Map<String, String>,
        ): ByteArray {
            val effective = replacements.filter { (k, v) -> k.isNotEmpty() && v.isNotBlank() && k != v }
            if (effective.isEmpty() || axml.size < 36) return axml
            val buf = ByteBuffer.wrap(axml).order(ByteOrder.LITTLE_ENDIAN)
            val fileType = buf.getShort(0).toInt() and 0xFFFF
            val fileHeaderSize = buf.getShort(2).toInt() and 0xFFFF
            val fileSize = buf.getInt(4)
            if (fileType != 0x0003 || fileSize != axml.size || fileHeaderSize + 28 > axml.size) {
                throw IOException("清单格式异常，无法更新自选包信息")
            }

            val spOff = fileHeaderSize
            val spType = buf.getShort(spOff).toInt() and 0xFFFF
            val spHeaderSize = buf.getShort(spOff + 2).toInt() and 0xFFFF
            val spSize = buf.getInt(spOff + 4)
            val stringCount = buf.getInt(spOff + 8)
            val stylesCount = buf.getInt(spOff + 12)
            val flags = buf.getInt(spOff + 16)
            val stringsStart = buf.getInt(spOff + 20)
            if (spType != 0x0001 || stylesCount != 0 || (flags and 0x100) != 0 || stringCount <= 0 || spOff + spSize > axml.size) {
                throw IOException("清单字符串池格式不支持动态改写")
            }

            val strings = ArrayList<String>(stringCount)
            var replaced = false
            for (i in 0 until stringCount) {
                val off = buf.getInt(spOff + spHeaderSize + i * 4)
                val p = spOff + stringsStart + off
                val charLen = buf.getShort(p).toInt() and 0xFFFF
                if ((charLen and 0x8000) != 0) throw IOException("清单字符串长度超限")
                val str = String(axml, p + 2, charLen * 2, Charsets.UTF_16LE)
                val replacement = effective[str]
                if (replacement != null) {
                    strings.add(replacement)
                    replaced = true
                } else {
                    strings.add(str)
                }
            }
            if (!replaced) return axml

            val payload = ByteArrayOutputStream(spSize)
            val newOffsets = IntArray(stringCount)
            for (i in 0 until stringCount) {
                newOffsets[i] = payload.size()
                val bytes = strings[i].toByteArray(Charsets.UTF_16LE)
                val charLen = bytes.size / 2
                payload.write(charLen and 0xFF)
                payload.write((charLen ushr 8) and 0xFF)
                payload.write(bytes)
                payload.write(0)
                payload.write(0)
            }
            val padLen = (4 - (payload.size() % 4)) % 4
            repeat(padLen) { payload.write(0) }

            val newStringsStart = spHeaderSize + stringCount * 4
            val newSpSize = newStringsStart + payload.size()
            val tailOff = spOff + spSize
            val tailLen = axml.size - tailOff
            val newFileSize = spOff + newSpSize + tailLen

            val out = ByteBuffer.allocate(newFileSize).order(ByteOrder.LITTLE_ENDIAN)
            out.put(axml, 0, fileHeaderSize)
            out.putInt(4, newFileSize)
            out.put(axml, spOff, spHeaderSize)
            out.putInt(spOff + 4, newSpSize)
            out.putInt(spOff + 20, newStringsStart)
            out.putInt(spOff + 24, 0)
            out.position(spOff + spHeaderSize)
            for (off in newOffsets) out.putInt(off)
            out.put(payload.toByteArray())
            out.put(axml, tailOff, tailLen)
            return out.array()
        }

        fun patchManifestLabel(
            axml: ByteArray,
            oldLabel: String = TEMPLATE_APP_LABEL,
            newLabel: String,
        ): ByteArray = patchManifestStrings(axml, mapOf(oldLabel to newLabel.trim().take(64)))

        /**
         * Rewrites the fixed 256-byte UTF-16LE package name inside resources.arsc's
         * RES_TABLE_PACKAGE_TYPE header without changing the chunk or file size.
         */
        fun patchResourcesPackageName(
            arsc: ByteArray,
            oldPackage: String = TEMPLATE_PACKAGE_NAME,
            newPackage: String,
        ): ByteArray {
            val cleanNew = newPackage.trim()
            if (cleanNew.isEmpty() || cleanNew.length > 127) {
                throw IOException("自选包名长度无效：$cleanNew")
            }
            if (cleanNew == oldPackage) return arsc
            val out = arsc.copyOf()
            val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
            if (out.size < 12) throw IOException("资源表体积异常")
            val tableType = buf.getShort(0).toInt() and 0xFFFF
            val tableHeaderSize = buf.getShort(2).toInt() and 0xFFFF
            val tableSize = buf.getInt(4)
            if (tableType != 0x0002 || tableSize != out.size || tableHeaderSize > out.size) {
                throw IOException("资源表头格式异常，无法生成独立自选包")
            }
            var pos = tableHeaderSize
            var replaced = false
            while (pos + 8 <= out.size) {
                val chunkType = buf.getShort(pos).toInt() and 0xFFFF
                val chunkHeaderSize = buf.getShort(pos + 2).toInt() and 0xFFFF
                val chunkSize = buf.getInt(pos + 4)
                if (chunkSize < 8 || pos + chunkSize > out.size) {
                    throw IOException("资源表区块长度异常")
                }
                if (chunkType == 0x0200 && chunkHeaderSize >= 268) {
                    val nameOff = pos + 12
                    val rawName = String(out, nameOff, 256, Charsets.UTF_16LE)
                    val curPkg = rawName.substringBefore('\u0000')
                    if (curPkg == oldPackage) {
                        java.util.Arrays.fill(out, nameOff, nameOff + 256, 0.toByte())
                        val encoded = cleanNew.toByteArray(Charsets.UTF_16LE)
                        System.arraycopy(encoded, 0, out, nameOff, encoded.size)
                        replaced = true
                    }
                }
                pos += chunkSize
            }
            if (!replaced) {
                throw IOException("资源表包名格式异常，无法生成独立自选包")
            }
            return out
        }

        fun resolveSourceForApp(
            app: InstalledAppEntry,
            recipe: MixRecipe,
            catalog: CatalogData,
            mapping: MappingBundle,
        ): ResolvedIconSource {
            val brandDrawable = mapping.resolveDrawable(app.flatComponent, app.packageName)
            val brandHex = brandDrawable?.let { mapping.brandColors[it] }
            val regionRule = if (recipe.isRegionBadgeEnabledFor(app.packageName)) mapping.regionByPackage[app.packageName] else null
            val badge = regionRule?.badge

            val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
            val styleOverrides = recipe.overridesFor(primaryStyle)
            val styleSeries = recipe.enabledSeriesFor(primaryStyle)

            when (val override = styleOverrides[app.flatComponent]) {
                IconOverride.KeepOriginal -> return ResolvedIconSource.KeepOriginal
                IconOverride.MaskedOriginal -> return ResolvedIconSource.MaskedOriginal(brandHex, badge)
                is IconOverride.LocalImage -> return ResolvedIconSource.LocalFile(override.fileName, brandHex, badge)
                is IconOverride.GenericIcon -> return ResolvedIconSource.RemoteAsset(
                    IconAssetKey(override.styleId, IconAssetKind.MAIN, override.genericId),
                    brandHex,
                    badge,
                )
                is IconOverride.OriginalIcon -> {
                    val targetStyle = normalizeStyleId(override.styleId)
                    if (OriginalsCatalogStore.originalsPoolKeyForStyle(targetStyle) != null) {
                        return ResolvedIconSource.RemoteAsset(
                            IconAssetKey(targetStyle, IconAssetKind.ORIGINAL, override.originalRef),
                            brandHex,
                            badge,
                        )
                    }
                }
                is IconOverride.StyleIcon -> {
                    val item = catalog.itemById[override.iconId]
                    val targetStyle = normalizeStyleId(override.styleId)
                    val bitIdx = catalog.packBitIndex(targetStyle)
                    if (override.useSeries && item?.series != null && item.hasSeriesIn(bitIdx)) {
                        return ResolvedIconSource.RemoteAsset(
                            IconAssetKey(targetStyle, IconAssetKind.SERIES, item.series.stem),
                            brandHex,
                            badge,
                        )
                    }
                    return ResolvedIconSource.RemoteAsset(
                        IconAssetKey(targetStyle, IconAssetKind.MAIN, override.iconId),
                        brandHex,
                        badge,
                    )
                }
                null -> Unit
            }

            if (brandDrawable == null) return ResolvedIconSource.Unadapted
            val primaryBit = catalog.packBitIndex(primaryStyle)
            val item = catalog.itemById[brandDrawable] ?: catalog.itemById[mapping.resolveBaseDrawable(brandDrawable)]
            if (item == null) {
                if (recipe.preferOriginalsFor(primaryStyle)) {
                    val origRef = OriginalsCatalogStore.resolveDefaultOriginalRef(primaryStyle, brandDrawable, null)
                    if (origRef != null) {
                        return ResolvedIconSource.RemoteAsset(
                            IconAssetKey(primaryStyle, IconAssetKind.ORIGINAL, origRef),
                            brandHex,
                            badge,
                        )
                    }
                }
                return ResolvedIconSource.RemoteAsset(
                    IconAssetKey(primaryStyle, IconAssetKind.MAIN, brandDrawable),
                    brandHex,
                    badge,
                )
            }
            // Region rule prefers base icon + compact corner badge.
            if (regionRule != null && (item.hasMainIn(primaryBit) || primaryBit < 0)) {
                return ResolvedIconSource.RemoteAsset(
                    IconAssetKey(primaryStyle, IconAssetKind.MAIN, regionRule.baseDrawableId),
                    brandHex,
                    badge,
                )
            }
            // 14-group brand series when toggled on for this style.
            val series = item.series
            if (series != null && series.groupId in styleSeries && item.hasSeriesIn(primaryBit)) {
                return ResolvedIconSource.RemoteAsset(
                    IconAssetKey(primaryStyle, IconAssetKind.SERIES, series.stem),
                    brandHex,
                    badge,
                )
            }
            // Official classic originals (Smartisan for toast/light, iOS 6 for crystal/ios6) when preferred.
            if (recipe.preferOriginalsFor(primaryStyle)) {
                val origRef = OriginalsCatalogStore.resolveDefaultOriginalRef(
                    primaryStyle,
                    brandDrawable,
                    item.id,
                )
                if (origRef != null) {
                    return ResolvedIconSource.RemoteAsset(
                        IconAssetKey(primaryStyle, IconAssetKind.ORIGINAL, origRef),
                        brandHex,
                        badge,
                    )
                }
            }
            if (item.hasMainIn(primaryBit)) {
                return ResolvedIconSource.RemoteAsset(
                    IconAssetKey(primaryStyle, IconAssetKind.MAIN, item.id),
                    brandHex,
                    badge,
                )
            }
            // Fallback to another pack only if primary on-demand pack does not have this icon.
            return ResolvedIconSource.Unadapted
        }

        /**
         * Resolves uninstalled T1/T2 popular apps (T1 first, then T2) so exported packs stay
         * useful as users install common apps later.
         */
        fun resolveCoreExtras(
            recipe: MixRecipe,
            catalog: CatalogData,
            mapping: MappingBundle,
            excludedComponents: Set<String>,
            excludedPackages: Set<String>,
        ): List<CoreExtraEntry> {
            val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
            val bitIdx = catalog.packBitIndex(primaryStyle)
            val enabledSeries = recipe.enabledSeriesFor(primaryStyle)
            val preferOriginals = recipe.preferOriginalsFor(primaryStyle)

            val compByBase = HashMap<String, MutableList<String>>()
            for ((comp, raw) in mapping.componentToDrawable) {
                val base = mapping.resolveBaseDrawable(raw)
                compByBase.getOrPut(base) { ArrayList() }.add(comp)
            }
            val pkgByBase = HashMap<String, LinkedHashSet<String>>()
            for ((pkg, raw) in mapping.packageToDrawable) {
                val base = mapping.resolveBaseDrawable(raw)
                pkgByBase.getOrPut(base) { LinkedHashSet() }.add(pkg)
            }

            val coreItems = catalog.items
                .filter { it.tier == "T1" || it.tier == "T2" }
                .sortedBy { if (it.tier == "T1") 0 else 1 }

            val result = ArrayList<CoreExtraEntry>(coreItems.size)
            for (item in coreItems) {
                val key: IconAssetKey = when {
                    item.series != null && item.series.groupId in enabledSeries && item.hasSeriesIn(bitIdx) ->
                        IconAssetKey(primaryStyle, IconAssetKind.SERIES, item.series.stem)
                    preferOriginals -> {
                        val origRef = OriginalsCatalogStore.resolveDefaultOriginalRef(primaryStyle, item.id, item.id)
                        when {
                            origRef != null -> IconAssetKey(primaryStyle, IconAssetKind.ORIGINAL, origRef)
                            item.hasMainIn(bitIdx) -> IconAssetKey(primaryStyle, IconAssetKind.MAIN, item.id)
                            else -> continue
                        }
                    }
                    item.hasMainIn(bitIdx) -> IconAssetKey(primaryStyle, IconAssetKind.MAIN, item.id)
                    else -> continue
                }

                val comps = compByBase[item.id]
                    .orEmpty()
                    .filter { it !in excludedComponents }
                    .distinct()
                val pkgs = LinkedHashSet<String>().apply {
                    addAll(item.packages)
                    addAll(pkgByBase[item.id].orEmpty())
                    removeAll(excludedPackages)
                }.toList()

                if (comps.isNotEmpty() || pkgs.isNotEmpty()) {
                    result.add(CoreExtraEntry(item.id, key, mapping.brandColors[item.id], comps, pkgs))
                }
            }
            return result
        }

        /**
         * Pure JVM builder: assembles an unsigned custom icon pack APK from a TPL1 template stream.
         * Returns the number of mapped icon slots written.
         */
        fun writeUnsignedApkFromTemplate(
            templateStream: InputStream,
            unsignedOut: File,
            launcherIconPng: ByteArray?,
            componentToPng: Map<String, ByteArray>,
            cancelled: AtomicBoolean = AtomicBoolean(false),
        ): Int {
            val magic = ByteArray(4)
            DataInputStream(templateStream).use { header ->
                header.readFully(magic)
                if (!magic.contentEquals(TEMPLATE_MAGIC)) {
                    throw IOException("自选包模板格式无效")
                }
            }
            // Re-open is not possible on arbitrary InputStream; callers should use readTemplateBundle().
            throw UnsupportedOperationException("Use writeUnsignedApk(bundle, ...)")
        }

        data class TemplateBundle(
            val entries: List<Pair<String, ByteArray>>,
            val placeholderCount: Int,
            val placeholderPng: ByteArray,
        )

        fun readTemplateBundle(stream: InputStream): TemplateBundle {
            val magic = ByteArray(4)
            val buffered = stream.buffered()
            var read = 0
            while (read < 4) {
                val n = buffered.read(magic, read, 4 - read)
                if (n <= 0) throw IOException("自选包模板已损坏")
                read += n
            }
            if (!magic.contentEquals(TEMPLATE_MAGIC)) {
                throw IOException("自选包模板标识无效")
            }
            val inflater = Inflater(true)
            return try {
                DataInputStream(InflaterInputStream(buffered, inflater)).use { dis ->
                    val count = dis.readInt()
                    if (count <= 0 || count > 32) throw IOException("模板条目数量异常")
                    val entries = ArrayList<Pair<String, ByteArray>>(count)
                    for (i in 0 until count) {
                        val nameLen = dis.readUnsignedShort()
                        val nameBytes = ByteArray(nameLen)
                        dis.readFully(nameBytes)
                        val dataLen = dis.readInt()
                        if (dataLen < 0 || dataLen > 32 * 1024 * 1024) throw IOException("模板条目体积异常")
                        val data = ByteArray(dataLen)
                        dis.readFully(data)
                        entries.add(String(nameBytes, StandardCharsets.UTF_8) to data)
                    }
                    val placeholderCount = dis.readInt()
                    val placeholderLen = dis.readInt()
                    if (placeholderCount <= 0 || placeholderLen <= 0 || placeholderLen > 65536) {
                        throw IOException("模板占位槽位异常")
                    }
                    val placeholder = ByteArray(placeholderLen)
                    dis.readFully(placeholder)
                    TemplateBundle(entries, placeholderCount, placeholder)
                }
            } finally {
                inflater.end()
            }
        }

        fun writeUnsignedApkMappedFiles(
            bundle: TemplateBundle,
            unsignedOut: File,
            launcherIconPng: ByteArray?,
            slotFiles: List<File>,
            componentToSlotIndex: Map<String, Int>,
            scaleFactor: String = "1.0",
            appLabel: String? = null,
            packageName: String? = null,
            cancelled: AtomicBoolean = AtomicBoolean(false),
        ): Int {
            val maxSlots = bundle.placeholderCount
            val usableSlots = minOf(slotFiles.size, maxSlots)
            val slotNames = ArrayList<String>(usableSlots)
            for (i in 0 until usableSlots) {
                slotNames.add("toast_local_$i")
            }

            val mappedEntries = componentToSlotIndex.entries
                .filter { it.value in 0 until usableSlots }
                .map { it.key to "toast_local_${it.value}" }

            val appfilterText = buildAppFilterText(scaleFactor, mappedEntries)
            val drawableText = buildDrawableText(slotNames)
            val appfilterBin = PackMapping(
                ByteArrayInputStream(appfilterText),
                emptyMap(),
                emptyMap(),
                emptySet(),
            ).binaryXml()
            val drawableBin = PackMapping.drawableBinaryXml(slotNames)

            val manifestReplacements = LinkedHashMap<String, String>()
            if (!packageName.isNullOrBlank() && packageName != TEMPLATE_PACKAGE_NAME) {
                manifestReplacements[TEMPLATE_PACKAGE_NAME] = packageName.trim()
            }
            if (!appLabel.isNullOrBlank()) {
                manifestReplacements[TEMPLATE_APP_LABEL] = appLabel.trim().take(64)
            }

            unsignedOut.parentFile?.mkdirs()
            val counter = CountingOutputStream(BufferedOutputStream(FileOutputStream(unsignedOut), 65536))
            ZipOutputStream(counter).use { zos ->
                zos.setLevel(Deflater.DEFAULT_COMPRESSION)
                for ((name, bytes) in bundle.entries) {
                    if (cancelled.get()) throw IOException("已取消打包")
                    val finalBytes = when (name) {
                        "AndroidManifest.xml" -> if (manifestReplacements.isNotEmpty()) {
                            patchManifestStrings(bytes, manifestReplacements)
                        } else {
                            bytes
                        }
                        "resources.arsc" -> if (!packageName.isNullOrBlank() && packageName != TEMPLATE_PACKAGE_NAME) {
                            patchResourcesPackageName(bytes, TEMPLATE_PACKAGE_NAME, packageName)
                        } else {
                            bytes
                        }
                        else -> bytes
                    }
                    putBytes(zos, counter, name, finalBytes)
                }
                putBytes(zos, counter, "assets/appfilter.xml", appfilterText)
                putBytes(zos, counter, "res/xml/appfilter.xml", appfilterBin)
                putBytes(zos, counter, "assets/drawable.xml", drawableText)
                putBytes(zos, counter, "res/xml/drawable.xml", drawableBin)

                zos.setLevel(0)
                putBytes(zos, counter, "res/mipmap-xxhdpi-v4/ic_launcher.png", launcherIconPng ?: bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_back.png", bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_cut.png", bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_upon.png", bundle.placeholderPng)
                for (i in 0 until maxSlots) {
                    if (cancelled.get()) throw IOException("已取消打包")
                    val bytes = if (i < usableSlots) slotFiles[i].readBytes() else bundle.placeholderPng
                    putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_local_$i.png", bytes)
                }
            }
            return usableSlots
        }

        fun writeUnsignedApkMapped(
            bundle: TemplateBundle,
            unsignedOut: File,
            launcherIconPng: ByteArray?,
            slotPngs: List<ByteArray>,
            componentToSlotIndex: Map<String, Int>,
            scaleFactor: String = "1.0",
            appLabel: String? = null,
            packageName: String? = null,
            cancelled: AtomicBoolean = AtomicBoolean(false),
        ): Int {
            val maxSlots = bundle.placeholderCount
            val usableSlots = minOf(slotPngs.size, maxSlots)
            val slotNames = ArrayList<String>(usableSlots)
            for (i in 0 until usableSlots) {
                slotNames.add("toast_local_$i")
            }

            val mappedEntries = componentToSlotIndex.entries
                .filter { it.value in 0 until usableSlots }
                .map { it.key to "toast_local_${it.value}" }

            val appfilterText = buildAppFilterText(scaleFactor, mappedEntries)
            val drawableText = buildDrawableText(slotNames)
            val appfilterBin = PackMapping(
                ByteArrayInputStream(appfilterText),
                emptyMap(),
                emptyMap(),
                emptySet(),
            ).binaryXml()
            val drawableBin = PackMapping.drawableBinaryXml(slotNames)

            val manifestReplacements = LinkedHashMap<String, String>()
            if (!packageName.isNullOrBlank() && packageName != TEMPLATE_PACKAGE_NAME) {
                manifestReplacements[TEMPLATE_PACKAGE_NAME] = packageName.trim()
            }
            if (!appLabel.isNullOrBlank()) {
                manifestReplacements[TEMPLATE_APP_LABEL] = appLabel.trim().take(64)
            }

            unsignedOut.parentFile?.mkdirs()
            val counter = CountingOutputStream(BufferedOutputStream(FileOutputStream(unsignedOut), 65536))
            ZipOutputStream(counter).use { zos ->
                zos.setLevel(Deflater.DEFAULT_COMPRESSION)
                for ((name, bytes) in bundle.entries) {
                    if (cancelled.get()) throw IOException("已取消打包")
                    val finalBytes = when (name) {
                        "AndroidManifest.xml" -> if (manifestReplacements.isNotEmpty()) {
                            patchManifestStrings(bytes, manifestReplacements)
                        } else {
                            bytes
                        }
                        "resources.arsc" -> if (!packageName.isNullOrBlank() && packageName != TEMPLATE_PACKAGE_NAME) {
                            patchResourcesPackageName(bytes, TEMPLATE_PACKAGE_NAME, packageName)
                        } else {
                            bytes
                        }
                        else -> bytes
                    }
                    putBytes(zos, counter, name, finalBytes)
                }
                putBytes(zos, counter, "assets/appfilter.xml", appfilterText)
                putBytes(zos, counter, "res/xml/appfilter.xml", appfilterBin)
                putBytes(zos, counter, "assets/drawable.xml", drawableText)
                putBytes(zos, counter, "res/xml/drawable.xml", drawableBin)

                // Store already-compressed images without re-deflating.
                zos.setLevel(0)
                putBytes(zos, counter, "res/mipmap-xxhdpi-v4/ic_launcher.png", launcherIconPng ?: bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_back.png", bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_cut.png", bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_upon.png", bundle.placeholderPng)
                for (i in 0 until maxSlots) {
                    if (cancelled.get()) throw IOException("已取消打包")
                    val bytes = if (i < usableSlots) slotPngs[i] else bundle.placeholderPng
                    putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_local_$i.png", bytes)
                }
            }
            return usableSlots
        }

        fun writeUnsignedApk(
            bundle: TemplateBundle,
            unsignedOut: File,
            launcherIconPng: ByteArray?,
            componentToPng: Map<String, ByteArray>,
            scaleFactor: String = "1.0",
            appLabel: String? = null,
            packageName: String? = null,
            cancelled: AtomicBoolean = AtomicBoolean(false),
        ): Int {
            val entries = componentToPng.entries.take(bundle.placeholderCount)
            val slotPngs = ArrayList<ByteArray>(entries.size)
            val compToSlot = LinkedHashMap<String, Int>(entries.size)
            entries.forEachIndexed { idx, (comp, png) ->
                slotPngs.add(png)
                compToSlot[comp] = idx
            }
            return writeUnsignedApkMapped(
                bundle = bundle,
                unsignedOut = unsignedOut,
                launcherIconPng = launcherIconPng,
                slotPngs = slotPngs,
                componentToSlotIndex = compToSlot,
                scaleFactor = scaleFactor,
                appLabel = appLabel,
                packageName = packageName,
                cancelled = cancelled,
            )
        }

        fun signApk(
            unsignedApk: File,
            signedOut: File,
            privateKey: PrivateKey,
            x509Cert: ByteArray,
            cancelled: AtomicBoolean = AtomicBoolean(false),
        ) {
            val tmp = File(signedOut.parentFile, "${signedOut.name}.signing")
            try {
                FileOutputStream(tmp).use { fos ->
                    ApkV2Signer.sign(unsignedApk, fos, privateKey, x509Cert) { cancelled.get() }
                    fos.fd.sync()
                }
                if (!tmp.renameTo(signedOut)) {
                    tmp.copyTo(signedOut, overwrite = true)
                    tmp.delete()
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }

        private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
            var count: Long = 0L
                private set

            override fun write(b: Int) {
                out.write(b)
                count += 1L
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                out.write(b, off, len)
                count += len.toLong()
            }
        }

        private fun putBytes(zos: ZipOutputStream, counter: CountingOutputStream, name: String, data: ByteArray) {
            val entry = ZipEntry(name)
            if (name == "resources.arsc") {
                // Android 11+ (targetSdk 30+) requires resources.arsc to be STORED and 4-byte aligned.
                val crc = CRC32()
                crc.update(data)
                entry.method = ZipEntry.STORED
                entry.size = data.size.toLong()
                entry.compressedSize = data.size.toLong()
                entry.crc = crc.value
                val nameBytes = name.toByteArray(StandardCharsets.UTF_8).size.toLong()
                val headerSize = 30L + nameBytes
                val rem = ((counter.count + headerSize) % 4L).toInt()
                if (rem != 0) {
                    val dataLen = 4 - rem
                    val extra = ByteArray(4 + dataLen)
                    extra[0] = 0x35
                    extra[1] = 0xD9.toByte()
                    extra[2] = (dataLen and 0xFF).toByte()
                    extra[3] = ((dataLen ushr 8) and 0xFF).toByte()
                    entry.extra = extra
                }
            }
            zos.putNextEntry(entry)
            zos.write(data)
            zos.closeEntry()
        }

        private fun escapeXml(raw: String): String = buildString(raw.length) {
            for (c in raw) {
                when (c) {
                    '&' -> append("&amp;")
                    '"' -> append("&quot;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    else -> if (c.code >= 0x20) append(c)
                }
            }
        }

        private fun buildAppFilterText(scale: String, items: List<Pair<String, String>>): ByteArray {
            val sb = StringBuilder(items.size * 96 + 96)
            sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n")
            sb.append("    <scale factor=\"").append(escapeXml(scale)).append("\" />\n")
            for ((comp, slot) in items) {
                sb.append("    <item component=\"ComponentInfo{").append(escapeXml(comp))
                    .append("}\" drawable=\"").append(escapeXml(slot)).append("\" />\n")
            }
            sb.append("</resources>\n")
            return sb.toString().toByteArray(StandardCharsets.UTF_8)
        }

        private fun buildDrawableText(slots: List<String>): ByteArray {
            val sb = StringBuilder(slots.size * 42 + 64)
            sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n")
            for (slot in slots) {
                sb.append("    <item drawable=\"").append(escapeXml(slot)).append("\" />\n")
            }
            sb.append("</resources>\n")
            return sb.toString().toByteArray(StandardCharsets.UTF_8)
        }
    }

    fun loadSnapshot(styleId: String? = null): CustomPackSnapshot? {
        val f = snapshotFileFor(styleId) ?: return null
        if (!f.isFile) return null
        return runCatching {
            val obj = JSONObject(f.readText(StandardCharsets.UTF_8))
            val comps = LinkedHashSet<String>()
            val arr = obj.optJSONArray("packedComponents")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotEmpty()) comps.add(v)
                }
            }
            val overflow = LinkedHashSet<String>()
            val ovArr = obj.optJSONArray("overflowComponents")
            if (ovArr != null) {
                for (i in 0 until ovArr.length()) {
                    val v = ovArr.optString(i).trim()
                    if (v.isNotEmpty()) overflow.add(v)
                }
            }
            CustomPackSnapshot(
                recipeId = obj.optString("recipeId"),
                recipeFingerprint = obj.optString("recipeFingerprint"),
                catalogUpdatedAt = obj.optString("catalogUpdatedAt"),
                packedComponents = comps,
                iconCount = obj.optInt("iconCount", 0),
                builtAtMs = obj.optLong("builtAtMs", 0L),
                overflowComponents = overflow,
            )
        }.getOrNull()
    }

    fun saveSnapshot(styleId: String, snap: CustomPackSnapshot) {
        val f = snapshotFileFor(styleId) ?: return
        val arr = JSONArray()
        snap.packedComponents.forEach { arr.put(it) }
        val ovArr = JSONArray()
        snap.overflowComponents.forEach { ovArr.put(it) }
        val json = JSONObject()
            .put("recipeId", snap.recipeId)
            .put("recipeFingerprint", snap.recipeFingerprint)
            .put("catalogUpdatedAt", snap.catalogUpdatedAt)
            .put("packedComponents", arr)
            .put("overflowComponents", ovArr)
            .put("iconCount", snap.iconCount)
            .put("builtAtMs", snap.builtAtMs)
            .toString()
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(json, StandardCharsets.UTF_8)
        if (!tmp.renameTo(f)) {
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * Counts how many newly installed or newly adapted apps could be added by rebuilding the custom APK.
     */
    fun countPendingRefreshApps(
        installedApps: List<InstalledAppEntry>,
        recipe: MixRecipe,
        catalog: CatalogData,
        mapping: MappingBundle,
    ): Int {
        val snap = loadSnapshot(recipe.primaryStyleId) ?: return 0
        var delta = 0
        for (app in installedApps) {
            if (app.flatComponent in snap.packedComponents || app.flatComponent in snap.overflowComponents) continue
            val src = resolveSourceForApp(app, recipe, catalog, mapping)
            if (src is ResolvedIconSource.RemoteAsset ||
                src is ResolvedIconSource.LocalFile ||
                src is ResolvedIconSource.MaskedOriginal
            ) {
                delta++
            }
        }
        return delta
    }

    fun currentSigningCertSha256(): String? = runCatching {
        val store = obtainSigningKeyStore()
        val cert = store.getCertificate(KEYSTORE_ALIAS) ?: return null
        sha256Hex(cert.encoded)
    }.getOrNull()

    @Suppress("DEPRECATION")
    fun checkInstalledCertMismatch(packageName: String): Boolean {
        val ctx = context?.applicationContext ?: return false
        val expectedSha = currentSigningCertSha256() ?: return false
        val info = runCatching {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            ctx.packageManager.getPackageInfo(packageName, flags)
        }.getOrNull() ?: return false
        val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.map { sha256Hex(it.toByteArray()) }.orEmpty()
        } else {
            info.signatures?.map { sha256Hex(it.toByteArray()) }.orEmpty()
        }
        return certs.isNotEmpty() && expectedSha !in certs
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            hex.append("0123456789abcdef"[v ushr 4])
            hex.append("0123456789abcdef"[v and 0x0F])
        }
        return hex.toString()
    }

    suspend fun buildAndSignCustomApk(
        installedApps: List<InstalledAppEntry>,
        recipe: MixRecipe,
        catalog: CatalogData,
        mapping: MappingBundle,
        assetStore: HybridIconAssetStore,
        studioRepo: StudioRepository,
        includeCoreApps: Boolean = false,
        commitSnapshot: Boolean = true,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String, Int) -> Unit = { _, _ -> },
    ): Result<CustomPackBuildResult> = withContext(Dispatchers.IO) {
        val ctx = context?.applicationContext
            ?: return@withContext Result.failure(IllegalStateException("应用环境不可用，请重试"))
        val slotTempDir = Files.createTempDirectory(ctx.cacheDir.toPath(), "apk-slots-").toFile()
        try {
            onProgress("正在准备打包环境…", 5)
            val bundle = try {
                ctx.assets.open(TEMPLATE_ASSET).use { readTemplateBundle(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                throw IOException("打包组件缺失或已损坏，请更新应用后重试")
            }

            val remoteNeeded = LinkedHashSet<IconAssetKey>()
            val resolvedEntries = ArrayList<Pair<InstalledAppEntry, ResolvedIconSource>>(installedApps.size)
            val installedCompSet = HashSet<String>(installedApps.size)
            for (app in installedApps) {
                installedCompSet.add(app.flatComponent)
                val src = resolveSourceForApp(app, recipe, catalog, mapping)
                resolvedEntries.add(app to src)
                if (src is ResolvedIconSource.RemoteAsset) {
                    remoteNeeded.add(src.key)
                }
            }
            val coreExtras = if (includeCoreApps) {
                resolveCoreExtras(
                    recipe = recipe,
                    catalog = catalog,
                    mapping = mapping,
                    excludedComponents = installedCompSet,
                    excludedPackages = emptySet(),
                ).also { extras ->
                    for (entry in extras) {
                        if (entry.components.isNotEmpty()) remoteNeeded.add(entry.key)
                    }
                }
            } else {
                emptyList()
            }

            onProgress("正在准备图标资源…", 15)
            val fetchedAssets = assetStore.prefetch(remoteNeeded.toList()) { done, total ->
                val pct = 15 + ((done * 50f) / total.coerceAtLeast(1)).toInt()
                onProgress("正在准备图标 $done / $total", pct)
            }

            val slotFiles = ArrayList<File>()
            val componentToSlot = LinkedHashMap<String, Int>()
            val overflowComponents = LinkedHashSet<String>()
            var skipped = 0
            val totalApps = resolvedEntries.size.coerceAtLeast(1)

            fun addInstalledSlot(component: String, png: ByteArray) {
                if (slotFiles.size >= bundle.placeholderCount) {
                    overflowComponents.add(component)
                    return
                }
                val slotIdx = slotFiles.size
                val file = File(slotTempDir, "slot_$slotIdx.png")
                file.writeBytes(png)
                slotFiles.add(file)
                componentToSlot[component] = slotIdx
            }

            for ((idx, pair) in resolvedEntries.withIndex()) {
                if (cancelled.get()) throw IOException("已取消打包")
                val (app, src) = pair
                if (idx % 12 == 0) {
                    val pct = 65 + ((idx * 18f) / totalApps).toInt()
                    onProgress("正在合成图标 ${idx + 1} / ${resolvedEntries.size}", pct)
                }
                if (slotFiles.size >= bundle.placeholderCount) {
                    if (src is ResolvedIconSource.RemoteAsset ||
                        src is ResolvedIconSource.LocalFile ||
                        src is ResolvedIconSource.MaskedOriginal ||
                        (src is ResolvedIconSource.Unadapted && recipe.unadaptedMask)
                    ) {
                        overflowComponents.add(app.flatComponent)
                    } else {
                        skipped++
                    }
                    continue
                }
                when (src) {
                    ResolvedIconSource.KeepOriginal -> skipped++
                    is ResolvedIconSource.LocalFile -> {
                        val raw = studioRepo.localIconBytes(src.fileName)
                        if (raw != null) {
                            val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                            val processed = if (IconTransformEngine.needsTransform(recipe.appearanceCode, src.regionBadge)) {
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
                            addInstalledSlot(app.flatComponent, processed)
                        } else {
                            skipped++
                        }
                    }
                    is ResolvedIconSource.RemoteAsset -> {
                        val raw = fetchedAssets[src.key]
                        if (raw != null) {
                            val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                            val processed = if (IconTransformEngine.needsTransform(recipe.appearanceCode, src.regionBadge)) {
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
                            addInstalledSlot(app.flatComponent, processed)
                        } else {
                            skipped++
                        }
                    }
                    is ResolvedIconSource.MaskedOriginal -> {
                        val masked = renderUnadaptedAppIcon(ctx.packageManager, app, recipe)
                        if (masked != null) {
                            addInstalledSlot(app.flatComponent, masked)
                        } else {
                            skipped++
                        }
                    }
                    ResolvedIconSource.Unadapted -> {
                        if (recipe.unadaptedMask) {
                            val masked = renderUnadaptedAppIcon(ctx.packageManager, app, recipe)
                            if (masked != null) {
                                addInstalledSlot(app.flatComponent, masked)
                            } else {
                                skipped++
                            }
                        } else {
                            skipped++
                        }
                    }
                }
            }

            var coreAddedSlots = 0
            if (coreExtras.isNotEmpty() && slotFiles.size < bundle.placeholderCount) {
                val totalCore = coreExtras.size.coerceAtLeast(1)
                for ((idx, entry) in coreExtras.withIndex()) {
                    if (cancelled.get()) throw IOException("已取消打包")
                    if (slotFiles.size >= bundle.placeholderCount) break
                    if (entry.components.isEmpty()) continue
                    if (idx % 16 == 0) {
                        val pct = 83 + ((idx * 8f) / totalCore).toInt()
                        onProgress("正在附加常用图标 ${idx + 1} / ${coreExtras.size}", pct)
                    }
                    val raw = fetchedAssets[entry.key] ?: continue
                    val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                    val processed = if (IconTransformEngine.needsTransform(recipe.appearanceCode, null)) {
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
                    val slotIdx = slotFiles.size
                    var linked = 0
                    for (comp in entry.components) {
                        if (componentToSlot.putIfAbsent(comp, slotIdx) == null) linked++
                    }
                    if (linked > 0) {
                        val file = File(slotTempDir, "slot_$slotIdx.png")
                        file.writeBytes(processed)
                        slotFiles.add(file)
                        coreAddedSlots++
                    }
                }
            }

            if (slotFiles.isEmpty()) {
                throw IOException("当前没有可写入的匹配图标，请先检查网络或切换主风格")
            }

            val launcherPng = assetStore.loadBytes(IconAssetKey(recipe.primaryStyleId, IconAssetKind.MAIN, "toast_self"))
                ?.takeIf { HybridIconAssetStore.looksLikeImageBytes(it) }

            onProgress("正在封装并签名图标包 APK…", 92)
            val customLabel = resolveCustomAppLabel(recipe, catalog)
            val targetPackage = customPackageNameForStyle(recipe.primaryStyleId)
            val tmpUnsigned = File.createTempFile("custom_unsigned_", ".apk", ctx.cacheDir)
            val outputFile = ApkInstallProvider.customApkFile(ctx)
            try {
                val written = writeUnsignedApkMappedFiles(
                    bundle = bundle,
                    unsignedOut = tmpUnsigned,
                    launcherIconPng = launcherPng,
                    slotFiles = slotFiles,
                    componentToSlotIndex = componentToSlot,
                    appLabel = customLabel,
                    packageName = targetPackage,
                    cancelled = cancelled,
                )
                val store = obtainSigningKeyStore()
                val priv = store.getKey(KEYSTORE_ALIAS, null) as PrivateKey
                val cert = store.getCertificate(KEYSTORE_ALIAS).encoded
                signApk(tmpUnsigned, outputFile, priv, cert, cancelled)
                val snapshot = CustomPackSnapshot(
                    recipeId = recipe.id,
                    recipeFingerprint = recipe.fingerprint(),
                    catalogUpdatedAt = catalog.updatedAt,
                    packedComponents = componentToSlot.keys.toSet(),
                    iconCount = written,
                    builtAtMs = System.currentTimeMillis(),
                    overflowComponents = overflowComponents.toSet(),
                )
                if (commitSnapshot) {
                    saveSnapshot(recipe.primaryStyleId, snapshot)
                }
                onProgress("打包完成", 100)
                val sizeMb = String.format("%.1f", outputFile.length() / 1048576.0)
                val corePart = if (coreAddedSlots > 0) "含常用 $coreAddedSlots 枚，" else ""
                val overflowPart = if (overflowComponents.isNotEmpty()) "，超出上限 ${overflowComponents.size} 款未写入" else ""
                val msg = "已打包 $written 枚图标（${corePart}$sizeMb MB$overflowPart）"
                Result.success(
                    CustomPackBuildResult(
                        ok = true,
                        outputFile = outputFile,
                        iconCount = written,
                        skippedCount = skipped,
                        outputBytes = outputFile.length(),
                        message = msg,
                        overflowCount = overflowComponents.size,
                        pendingSnapshot = snapshot,
                        targetPackageName = targetPackage,
                    ),
                )
            } finally {
                tmpUnsigned.delete()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            slotTempDir.deleteRecursively()
        }
    }

    private fun renderUnadaptedAppIcon(
        pm: PackageManager,
        app: InstalledAppEntry,
        recipe: MixRecipe,
    ): ByteArray? = runCatching {
        val drawable: Drawable = pm.getApplicationIcon(app.packageName)
        val size = IconTransformEngine.DEFAULT_OUTPUT_SIZE
        val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(raw)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        val styled = IconTransformEngine.renderMaskedAppBitmap(
            src = raw,
            primaryStyleId = recipe.primaryStyleId,
            appearanceCode = recipe.appearanceCode,
            outputSize = size,
        )
        try {
            val out = ByteArrayOutputStream(24 * 1024)
            styled.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } finally {
            if (styled !== raw && !styled.isRecycled) styled.recycle()
            if (!raw.isRecycled) raw.recycle()
        }
    }.getOrNull()

    private fun obtainSigningKeyStore(): KeyStore {
        val store = KeyStore.getInstance("AndroidKeyStore")
        store.load(null)
        if (!store.containsAlias(KEYSTORE_ALIAS)) {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -1)
            val notBefore: Date = cal.time
            cal.add(Calendar.YEAR, 31)
            val notAfter: Date = cal.time
            val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            gen.initialize(
                KeyGenParameterSpec.Builder(KEYSTORE_ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setCertificateSubject(X500Principal("CN=toast-assistant-custom, O=Toast Icon Pack"))
                    .setCertificateSerialNumber(BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE))
                    .setCertificateNotBefore(notBefore)
                    .setCertificateNotAfter(notAfter)
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setKeySize(2048)
                    .build(),
            )
            gen.generateKeyPair()
        }
        val key = store.getKey(KEYSTORE_ALIAS, null)
        val cert: Certificate? = store.getCertificate(KEYSTORE_ALIAS)
        if (key !is PrivateKey || cert == null) {
            throw IOException("本机图标包签名密钥不可用，请在系统设置清除应用数据后重试")
        }
        return store
    }
}
