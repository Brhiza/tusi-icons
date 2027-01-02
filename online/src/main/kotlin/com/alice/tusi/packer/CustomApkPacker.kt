package com.alice.tusi.packer

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.alice.toast.ToastAppearanceBridge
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
import iconkit.ThemeVendorRules
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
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
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Future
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
 * directly from the bundled TPL1 skeleton template (custom_tusi.dat, 12,288 slots).
 */
class CustomApkPacker(
    private val context: Context? = null,
) {
    private val hubDir: File? = context?.applicationContext?.let {
        File(it.filesDir, "hub").apply { mkdirs() }
    }

    private fun snapshotFileFor(targetKey: String?): File? {
        val dir = hubDir ?: return null
        val key = targetKey?.trim().orEmpty()
        if (key.isEmpty() || key == TEMPLATE_PACKAGE_NAME) {
            return File(dir, "custom_pack_snapshot.json")
        }
        if (key.startsWith("$TEMPLATE_PACKAGE_NAME.")) {
            val seg = key.removePrefix("$TEMPLATE_PACKAGE_NAME.")
            if (seg.isNotEmpty() && '.' !in seg && safeStyleSegment(seg) == seg) {
                return File(dir, "custom_pack_snapshot_$seg.json")
            }
            return File(dir, "custom_pack_snapshot_pkg_${sha256Hex(key.toByteArray(StandardCharsets.UTF_8)).take(16)}.json")
        }
        if ('.' !in key) {
            val seg = safeStyleSegment(key)
            return if (seg.isEmpty()) {
                File(dir, "custom_pack_snapshot.json")
            } else {
                File(dir, "custom_pack_snapshot_$seg.json")
            }
        }
        return File(dir, "custom_pack_snapshot_pkg_${sha256Hex(key.toByteArray(StandardCharsets.UTF_8)).take(16)}.json")
    }

    data class StaticMaskAssets(
        val backPng: ByteArray? = null,
        val maskPng: ByteArray? = null,
        val uponPng: ByteArray? = null,
        val scaleFactor: String = "1.0",
    ) {
        val hasAnyLayer: Boolean
            get() = (backPng != null && backPng.isNotEmpty()) ||
                (maskPng != null && maskPng.isNotEmpty()) ||
                (uponPng != null && uponPng.isNotEmpty())
    }

    companion object {
        const val TEMPLATE_ASSET = "custom_tusi.dat"
        const val TEMPLATE_PACKAGE_NAME = "com.alice.tusi.custom"
        const val TEMPLATE_APP_LABEL = "吐司自选"
        internal const val ASSET_BATCH_SIZE = 12
        internal const val DEFAULT_COMMON_EXTRA_LIMIT = 4000
        private val DAILY_COMMON_CATEGORIES = setOf(
            "系统", "AI助手", "社交", "购物", "金融", "出行", "生活服务",
            "娱乐", "阅读", "新闻阅读", "生活", "支付", "外卖", "地图", "影音",
        )
        private val SYSTEM_PACKAGE_PREFIXES = arrayOf(
            "com.android.", "com.vivo.", "com.bbk.", "com.iqoo.",
            "com.miui.", "com.xiaomi.", "com.huawei.", "com.hihonor.", "com.honor.",
            "com.coloros.", "com.oplus.", "com.heytap.", "com.oppo.", "com.oneplus.",
            "com.samsung.", "com.sec.android.", "com.google.android.", "com.meizu.", "com.flyme.",
        )
        private const val KEYSTORE_ALIAS = "tusi-custom-v1"
        private const val DRAWABLE_PREFIX = "res/drawable-nodpi-v4/"
        private const val STALE_TEMP_MS = 60L * 60L * 1000L
        private const val MAX_STYLE_SEG_LEN = 32
        private const val MAX_STRING_POOL_COUNT = 1_000_000
        private val PACKAGE_NAME_RE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
        private val TEMPLATE_MAGIC = byteArrayOf('T'.code.toByte(), 'P'.code.toByte(), 'L'.code.toByte(), '1'.code.toByte())
        private val JAVA_KEYWORDS = setOf(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
            "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "true", "false", "null",
        )

        private fun isPngBytes(bytes: ByteArray): Boolean =
            bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()

        private fun processExtraIconBytes(
            raw: ByteArray,
            effAppearance: String,
            styleId: String,
            iconId: String,
            brandHex: String?,
            compressLargePng: Boolean,
        ): ByteArray {
            val needTransform = IconTransformEngine.needsTransform(effAppearance, null)
            if (compressLargePng && !needTransform) {
                val pair = IconCanvasNormalizer.normalizeToBitmap288(raw) ?: return raw
                val (bmp, alreadyNormalized) = pair
                return try {
                    if (alreadyNormalized && isPngBytes(raw) && raw.size <= 14_000) {
                        return raw
                    }
                    val w = bmp.width
                    val h = bmp.height
                    val pixels = IntArray(w * h)
                    bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                    ThemePngEncoder.encodeAdaptivePng(pixels, w, h, true) {
                        if (alreadyNormalized && isPngBytes(raw)) {
                            raw
                        } else {
                            val out = ByteArrayOutputStream(24 * 1024)
                            if (bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else raw
                        }
                    }
                } catch (_: Throwable) {
                    if (alreadyNormalized && isPngBytes(raw)) raw else IconCanvasNormalizer.normalizePngBytesTo288(raw)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
            val transformed = if (needTransform) {
                IconTransformEngine.transformPngBytes(
                    normalized,
                    effAppearance,
                    styleId,
                    iconId,
                    brandHex,
                    null,
                )
            } else {
                normalized
            }
            if (!compressLargePng || transformed.size <= 14_000 || !isPngBytes(transformed)) {
                return transformed
            }
            val bmp = BitmapFactory.decodeByteArray(transformed, 0, transformed.size) ?: return transformed
            return try {
                val w = bmp.width
                val h = bmp.height
                val pixels = IntArray(w * h)
                bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                ThemePngEncoder.encodeAdaptivePng(pixels, w, h, true) { transformed }
            } catch (_: Throwable) {
                transformed
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }

        internal fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                hex.append("0123456789abcdef"[v ushr 4])
                hex.append("0123456789abcdef"[v and 0x0F])
            }
            return hex.toString()
        }

        internal fun truncateUtf16Safe(value: String, maxChars: Int): String {
            if (value.length <= maxChars) return value
            if (maxChars <= 0) return ""
            var end = maxChars
            if (Character.isHighSurrogate(value[end - 1])) {
                end--
            }
            return value.substring(0, end)
        }

        internal fun validateCustomPackageName(packageName: String): String {
            val clean = packageName.trim()
            if (clean.isEmpty() || clean.length > 127 || !PACKAGE_NAME_RE.matches(clean)) {
                throw IOException("自选包名格式或长度无效：$clean")
            }
            return clean
        }

        fun safeStyleSegment(styleId: String): String {
            val normalized = normalizeStyleId(styleId).lowercase(Locale.ROOT)
            val hyphenNorm = normalized.replace('-', '_')
            val filtered = hyphenNorm.replace(Regex("[^a-z0-9_]"), "")
            val strippedInvalid = filtered != hyphenNorm
            val cleaned = filtered.trim('_')
            if (cleaned.isEmpty()) return ""
            val needsPrefix = cleaned[0] !in 'a'..'z' || cleaned in JAVA_KEYWORDS
            val collidesWithPrefixed = cleaned.startsWith("s_") && run {
                val rest = cleaned.removePrefix("s_")
                rest.isNotEmpty() && (rest[0] !in 'a'..'z' || rest in JAVA_KEYWORDS)
            }
            val candidate = if (needsPrefix) "s_$cleaned" else cleaned
            if (candidate.length <= MAX_STYLE_SEG_LEN && !collidesWithPrefixed && !strippedInvalid) {
                return candidate
            }
            val suffix = "_" + sha256Hex(normalized.toByteArray(StandardCharsets.UTF_8)).take(6)
            val head = candidate.take(MAX_STYLE_SEG_LEN - suffix.length).trimEnd('_')
            return "$head$suffix"
        }

        internal suspend fun loadAssetBatch(
            assetStore: HybridIconAssetStore,
            keys: List<IconAssetKey>,
            cancelled: AtomicBoolean,
            allowWorkerFallback: Boolean = true,
        ): Map<IconAssetKey, ByteArray> =
            loadAssetBatchWithLoader(keys, cancelled) { key -> assetStore.loadBytes(key, allowWorkerFallback) }

        internal suspend fun loadAssetBatchWithLoader(
            keys: List<IconAssetKey>,
            cancelled: AtomicBoolean,
            loader: suspend (IconAssetKey) -> ByteArray?,
        ): Map<IconAssetKey, ByteArray> = coroutineScope {
            if (keys.isEmpty()) return@coroutineScope emptyMap()
            if (cancelled.get()) throw IOException("已取消操作")
            val distinct = keys.distinct()
            distinct.map { key ->
                async(Dispatchers.IO) {
                    coroutineContext.ensureActive()
                    if (cancelled.get()) throw IOException("已取消操作")
                    val bytes = loader(key)
                    if (bytes != null) key to bytes else null
                }
            }.awaitAll().filterNotNull().toMap()
        }

        fun cleanupStaleTempFiles(context: Context, nowMs: Long = System.currentTimeMillis()) {
            runCatching {
                context.cacheDir.listFiles()?.forEach { file ->
                    val name = file.name
                    val stale = nowMs - file.lastModified() > STALE_TEMP_MS
                    if (!stale) return@forEach
                    if (file.isDirectory && name.startsWith("apk-slots-")) {
                        file.deleteRecursively()
                    } else if (file.isFile && name.startsWith("custom_unsigned_") && name.endsWith(".apk")) {
                        file.delete()
                    }
                }
                ApkInstallProvider.directory(context).listFiles()?.forEach { file ->
                    if (file.isFile && file.name.endsWith(".signing") && nowMs - file.lastModified() > STALE_TEMP_MS) {
                        file.delete()
                    }
                }
            }
        }

        fun customPackageNameForStyle(styleId: String): String {
            val seg = safeStyleSegment(styleId)
            return if (seg.isEmpty()) TEMPLATE_PACKAGE_NAME else "$TEMPLATE_PACKAGE_NAME.$seg"
        }

        fun validateExportPackageError(raw: String, hostPackage: String? = null): String? {
            val clean = raw.trim()
            if (clean.isEmpty()) return null
            if (clean.length > 127) return "包名长度不能超过 127 个字符"
            if (!PACKAGE_NAME_RE.matches(clean)) {
                return "包名需为多段英文标识（如 com.demo.icons），仅含字母、数字和下划线"
            }
            if (clean.split('.').any { it in JAVA_KEYWORDS }) {
                return "包名各段不能使用 Java 关键字"
            }
            val lower = clean.lowercase(Locale.ROOT)
            if (!hostPackage.isNullOrBlank() && lower == hostPackage.trim().lowercase(Locale.ROOT)) {
                return "包名不能与当前应用相同"
            }
            if (lower == "android" || lower.startsWith("com.android.")) {
                return "包名不能使用系统保留前缀"
            }
            if (lower == "com.alice.tusi" ||
                lower == "com.alice.toast" ||
                lower == "com.alice.toast.assistant" ||
                lower == "com.alice.toast.launcher" ||
                (lower.startsWith("com.alice.toast.") && !lower.endsWith(".custom"))
            ) {
                return "包名不能与吐司官方应用包名冲突"
            }
            return null
        }

        fun resolveTargetPackageName(recipe: MixRecipe, hostPackage: String? = null): String {
            val raw = recipe.exportPackageName.trim()
            if (raw.isEmpty()) return customPackageNameForStyle(recipe.primaryStyleId)
            validateExportPackageError(raw, hostPackage)?.let { throw IOException(it) }
            return raw
        }

        fun previewTargetPackageName(recipe: MixRecipe, hostPackage: String? = null): String {
            val raw = recipe.exportPackageName.trim()
            return if (raw.isNotEmpty() && validateExportPackageError(raw, hostPackage) == null) {
                raw
            } else {
                customPackageNameForStyle(recipe.primaryStyleId)
            }
        }

        fun suggestCoexistPackageName(recipe: MixRecipe, existingPackages: Set<String>): String {
            val seg = safeStyleSegment(recipe.primaryStyleId).ifEmpty { "pack" }
            val base = "$TEMPLATE_PACKAGE_NAME.$seg"
            val existingLower = existingPackages.mapTo(HashSet()) { it.trim().lowercase(Locale.ROOT) }
            if (base.lowercase(Locale.ROOT) !in existingLower && validateExportPackageError(base) == null) {
                return base
            }
            for (i in 2..999) {
                val cand = "${base}_$i"
                if (cand.length <= 127 &&
                    cand.lowercase(Locale.ROOT) !in existingLower &&
                    validateExportPackageError(cand) == null
                ) {
                    return cand
                }
            }
            val suffix = java.util.UUID.randomUUID().toString().replace("-", "").take(6)
            return "${base}_$suffix"
        }

        fun safeApkFileSegment(targetPackage: String, styleId: String): String {
            if (targetPackage == customPackageNameForStyle(styleId)) {
                return safeStyleSegment(styleId)
            }
            return "p_" + sha256Hex(targetPackage.toByteArray(StandardCharsets.UTF_8)).take(16)
        }

        fun isCustomPackPackage(packageName: String): Boolean =
            packageName == TEMPLATE_PACKAGE_NAME || packageName.startsWith("$TEMPLATE_PACKAGE_NAME.")

        fun resolveCustomAppLabel(recipe: MixRecipe, catalog: CatalogData): String {
            val custom = recipe.exportAppLabel.trim()
            if (custom.isNotEmpty()) return truncateUtf16Safe(custom, 40)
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
            if (spOff + 28 > axml.size) throw IOException("清单字符串池头越界")
            val spType = buf.getShort(spOff).toInt() and 0xFFFF
            val spHeaderSize = buf.getShort(spOff + 2).toInt() and 0xFFFF
            val spSize = buf.getInt(spOff + 4)
            val stringCount = buf.getInt(spOff + 8)
            val stylesCount = buf.getInt(spOff + 12)
            val flags = buf.getInt(spOff + 16)
            val stringsStart = buf.getInt(spOff + 20)
            val spEnd = spOff.toLong() + spSize.toLong()
            if (spType != 0x0001 || stylesCount != 0 || (flags and 0x100) != 0 ||
                stringCount <= 0 || stringCount > MAX_STRING_POOL_COUNT ||
                spHeaderSize < 28 || spSize < spHeaderSize || spEnd > axml.size.toLong()
            ) {
                throw IOException("清单字符串池格式不支持动态改写")
            }
            val offsetsEnd = spOff.toLong() + spHeaderSize.toLong() + stringCount.toLong() * 4L
            val poolStart = spOff.toLong() + stringsStart.toLong()
            if (stringsStart < spHeaderSize || offsetsEnd > poolStart || poolStart > spEnd) {
                throw IOException("清单字符串池偏移异常")
            }

            val strings = ArrayList<String>(stringCount)
            var replaced = false
            for (i in 0 until stringCount) {
                val off = buf.getInt(spOff + spHeaderSize + i * 4)
                val pLong = poolStart + off.toLong()
                if (off < 0 || pLong + 2L > spEnd) {
                    throw IOException("清单字符串偏移越界")
                }
                val p = pLong.toInt()
                val charLen = buf.getShort(p).toInt() and 0xFFFF
                if ((charLen and 0x8000) != 0 || charLen >= 0x8000) throw IOException("清单字符串长度超限")
                val strEnd = pLong + 2L + charLen.toLong() * 2L
                if (strEnd > spEnd) throw IOException("清单字符串内容越界")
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
                if (charLen >= 0x8000) throw IOException("清单字符串长度超限")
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
            val tailOff = spEnd.toInt()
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
        ): ByteArray = patchManifestStrings(axml, mapOf(oldLabel to truncateUtf16Safe(newLabel.trim(), 64)))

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

        internal data class KeepOriginalExclusions(
            val packagesLower: Set<String>,
            val activitiesLower: Set<String>,
        ) {
            val hasKeepOriginal: Boolean get() = packagesLower.isNotEmpty()
        }

        internal fun collectKeepOriginalExclusions(
            resolvedEntries: List<Pair<InstalledAppEntry, ResolvedIconSource>>,
        ): KeepOriginalExclusions {
            val rawPkgs = LinkedHashSet<String>()
            val rawActs = LinkedHashSet<String>()
            for ((app, src) in resolvedEntries) {
                if (src !is ResolvedIconSource.KeepOriginal) continue
                val pkg = app.packageName.trim()
                if (pkg.isNotEmpty()) rawPkgs.add(pkg)
                val act = app.activityName.trim()
                if (act.isNotEmpty()) {
                    val fullCls = if (act.startsWith(".")) "$pkg$act" else act
                    rawActs.add(fullCls.lowercase(Locale.ROOT))
                }
            }
            if (rawPkgs.isEmpty()) {
                return KeepOriginalExclusions(emptySet(), emptySet())
            }
            val expandedPkgs = LinkedHashSet<String>()
            for (pkg in rawPkgs) expandedPkgs.add(pkg.lowercase(Locale.ROOT))
            for (pkg in ThemeVendorRules.expandInstalledPackages(rawPkgs)) {
                if (pkg.isNotBlank()) expandedPkgs.add(pkg.lowercase(Locale.ROOT))
            }
            return KeepOriginalExclusions(expandedPkgs, rawActs)
        }

        internal fun shouldEmitGlobalApkMask(maskEnabled: Boolean, hasKeepOriginal: Boolean): Boolean =
            maskEnabled && !hasKeepOriginal

        /**
         * Resolves uninstalled common apps (T1/T2/T3, system/OEM incl. component-only, 14-series,
         * multi-channel, curated aliases, and daily high-frequency categories) up to
         * `commonExtraLimit` when `includeFullCatalog` is false, or the full catalog when true.
         */
        fun resolveCoreExtras(
            recipe: MixRecipe,
            catalog: CatalogData,
            mapping: MappingBundle,
            excludedComponents: Set<String>,
            excludedPackages: Set<String>,
            includeFullCatalog: Boolean = false,
            commonExtraLimit: Int = DEFAULT_COMMON_EXTRA_LIMIT,
            excludedActivities: Set<String> = emptySet(),
        ): List<CoreExtraEntry> {
            val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
            val bitIdx = catalog.packBitIndex(primaryStyle)
            val enabledSeries = recipe.enabledSeriesFor(primaryStyle)
            val preferOriginals = recipe.preferOriginalsFor(primaryStyle)
            val excludedCompLower = excludedComponents.mapTo(HashSet(excludedComponents.size)) { it.lowercase(Locale.ROOT) }
            val excludedPkgLower = excludedPackages.mapTo(HashSet(excludedPackages.size)) { it.lowercase(Locale.ROOT) }
            val excludedActLower = excludedActivities.mapTo(HashSet(excludedActivities.size)) { it.lowercase(Locale.ROOT) }

            fun isCompExcluded(comp: String): Boolean {
                if (comp.lowercase(Locale.ROOT) in excludedCompLower) return true
                val slash = comp.indexOf('/')
                if (slash <= 0 || slash >= comp.length - 1) return false
                val pkg = comp.substring(0, slash)
                if (pkg.lowercase(Locale.ROOT) in excludedPkgLower) return true
                if (excludedActLower.isNotEmpty()) {
                    val rawCls = comp.substring(slash + 1)
                    val fullCls = if (rawCls.startsWith(".")) "$pkg$rawCls" else rawCls
                    if (fullCls.lowercase(Locale.ROOT) in excludedActLower) return true
                }
                return false
            }

            fun filterAllowedPackages(pkgs: Iterable<String>): List<String> =
                pkgs.filter { it.lowercase(Locale.ROOT) !in excludedPkgLower }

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

            fun resolveAssetKeyForItem(item: com.alice.tusi.catalog.CatalogItem): IconAssetKey? = when {
                item.series != null && item.series.groupId in enabledSeries && item.hasSeriesIn(bitIdx) ->
                    IconAssetKey(primaryStyle, IconAssetKind.SERIES, item.series.stem)
                preferOriginals -> {
                    val origRef = OriginalsCatalogStore.resolveDefaultOriginalRef(primaryStyle, item.id, item.id)
                    when {
                        origRef != null -> IconAssetKey(primaryStyle, IconAssetKind.ORIGINAL, origRef)
                        item.hasMainIn(bitIdx) -> IconAssetKey(primaryStyle, IconAssetKind.MAIN, item.id)
                        else -> null
                    }
                }
                item.hasMainIn(bitIdx) -> IconAssetKey(primaryStyle, IconAssetKind.MAIN, item.id)
                else -> null
            }

            if (includeFullCatalog) {
                val sorted = catalog.items.sortedBy {
                    when (it.tier) {
                        "T1" -> 0
                        "T2" -> 1
                        "T3" -> 2
                        else -> 3
                    }
                }
                val result = ArrayList<CoreExtraEntry>(sorted.size)
                for (item in sorted) {
                    val key = resolveAssetKeyForItem(item) ?: continue
                    val comps = compByBase[item.id]
                        .orEmpty()
                        .filter { !isCompExcluded(it) }
                        .distinct()
                    val pkgs = filterAllowedPackages(
                        LinkedHashSet<String>().apply {
                            addAll(item.packages)
                            addAll(pkgByBase[item.id].orEmpty())
                        },
                    )
                    if (comps.isNotEmpty() || pkgs.isNotEmpty()) {
                        result.add(CoreExtraEntry(item.id, key, mapping.brandColors[item.id], comps, pkgs))
                    }
                }
                return result
            }

            if (commonExtraLimit <= 0) return emptyList()
            data class RankedExtra(
                val rank: Int,
                val rawCompCount: Int,
                val pkgCount: Int,
                val updatedAtSec: Long,
                val originalIndex: Int,
                val entry: CoreExtraEntry,
            )
            val ranked = ArrayList<RankedExtra>()
            for ((idx, item) in catalog.items.withIndex()) {
                if (item.isGeneric) continue
                val key = resolveAssetKeyForItem(item) ?: continue
                val rawComps = compByBase[item.id].orEmpty()
                val rawCompCount = rawComps.size
                val allPkgs = LinkedHashSet<String>().apply {
                    addAll(item.packages)
                    addAll(pkgByBase[item.id].orEmpty())
                    for (comp in rawComps) {
                        val compPkg = comp.substringBefore('/', "")
                        if (compPkg.isNotEmpty()) add(compPkg)
                    }
                }
                val isSys = allPkgs.any { pkg -> SYSTEM_PACKAGE_PREFIXES.any { pkg.startsWith(it) } }
                val comps = rawComps.filter { !isCompExcluded(it) }.distinct()
                val pkgs = filterAllowedPackages(allPkgs)
                if (comps.isEmpty() && pkgs.isEmpty()) continue
                val rank = when {
                    item.tier == "T1" -> 0
                    item.tier == "T2" -> 1
                    item.tier == "T3" -> 2
                    isSys || item.category == "系统" -> 3
                    item.series != null && rawCompCount >= 2 -> 4
                    rawCompCount >= 3 -> 5
                    item.series != null -> 6
                    rawCompCount >= 2 -> 7
                    item.aliases.isNotEmpty() -> 8
                    item.category in DAILY_COMMON_CATEGORIES -> 9
                    else -> continue
                }
                ranked.add(
                    RankedExtra(
                        rank = rank,
                        rawCompCount = rawCompCount,
                        pkgCount = allPkgs.size,
                        updatedAtSec = item.updatedAtSec,
                        originalIndex = idx,
                        entry = CoreExtraEntry(item.id, key, mapping.brandColors[item.id], comps, pkgs),
                    ),
                )
            }
            ranked.sortWith(
                compareBy(
                    { it.rank },
                    { -it.rawCompCount },
                    { -it.pkgCount },
                    { -it.updatedAtSec },
                    { it.originalIndex },
                ),
            )
            return ranked.take(commonExtraLimit).map { it.entry }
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

        private fun writeUnsignedApkCore(
            bundle: TemplateBundle,
            unsignedOut: File,
            launcherIconPng: ByteArray?,
            slotCount: Int,
            readSlotBytes: (Int) -> ByteArray,
            componentToSlotIndex: Map<String, Int>,
            scaleFactor: String = "1.0",
            appLabel: String? = null,
            packageName: String? = null,
            cancelled: AtomicBoolean = AtomicBoolean(false),
            staticMask: StaticMaskAssets? = null,
        ): Int {
            val maxSlots = bundle.placeholderCount
            val usableSlots = minOf(slotCount, maxSlots)
            val slotNames = ArrayList<String>(usableSlots)
            for (i in 0 until usableSlots) {
                slotNames.add("toast_local_$i")
            }

            val mappedEntries = componentToSlotIndex.entries
                .filter { it.value in 0 until usableSlots }
                .map { it.key to "toast_local_${it.value}" }

            val hasMask = staticMask?.hasAnyLayer == true
            val backPng = if (hasMask) staticMask?.backPng?.takeIf { it.isNotEmpty() } else null
            val cutPng = if (hasMask) staticMask?.maskPng?.takeIf { it.isNotEmpty() } else null
            val uponPng = if (hasMask) staticMask?.uponPng?.takeIf { it.isNotEmpty() } else null
            val backTag = if (backPng != null) "toast_mask_back" else null
            val cutTag = if (cutPng != null) "toast_mask_cut" else null
            val uponTag = if (uponPng != null) "toast_mask_upon" else null
            val effScale = if (hasMask) staticMask?.scaleFactor?.takeIf { it.isNotBlank() } ?: scaleFactor else scaleFactor

            val appfilterText = buildAppFilterText(effScale, mappedEntries, backTag, cutTag, uponTag)
            val drawableText = buildDrawableText(slotNames)
            val appfilterBin = PackMapping(
                ByteArrayInputStream(appfilterText),
                emptyMap(),
                emptyMap(),
                emptySet(),
            ).binaryXml()
            val drawableBin = PackMapping.drawableBinaryXml(slotNames)

            val cleanPackage = if (!packageName.isNullOrBlank()) validateCustomPackageName(packageName) else null
            val manifestReplacements = LinkedHashMap<String, String>()
            if (cleanPackage != null && cleanPackage != TEMPLATE_PACKAGE_NAME) {
                manifestReplacements[TEMPLATE_PACKAGE_NAME] = cleanPackage
            }
            if (!appLabel.isNullOrBlank()) {
                manifestReplacements[TEMPLATE_APP_LABEL] = truncateUtf16Safe(appLabel.trim(), 64)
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
                        "resources.arsc" -> if (cleanPackage != null && cleanPackage != TEMPLATE_PACKAGE_NAME) {
                            patchResourcesPackageName(bytes, TEMPLATE_PACKAGE_NAME, cleanPackage)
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
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_back.png", backPng ?: bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_cut.png", cutPng ?: bundle.placeholderPng)
                putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_mask_upon.png", uponPng ?: bundle.placeholderPng)
                for (i in 0 until maxSlots) {
                    if (cancelled.get()) throw IOException("已取消打包")
                    val bytes = if (i < usableSlots) readSlotBytes(i) else bundle.placeholderPng
                    putBytes(zos, counter, "${DRAWABLE_PREFIX}toast_local_$i.png", bytes)
                }
            }
            return usableSlots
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
            staticMask: StaticMaskAssets? = null,
        ): Int = writeUnsignedApkCore(
            bundle = bundle,
            unsignedOut = unsignedOut,
            launcherIconPng = launcherIconPng,
            slotCount = slotFiles.size,
            readSlotBytes = { idx -> slotFiles[idx].readBytes() },
            componentToSlotIndex = componentToSlotIndex,
            scaleFactor = scaleFactor,
            appLabel = appLabel,
            packageName = packageName,
            cancelled = cancelled,
            staticMask = staticMask,
        )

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
            staticMask: StaticMaskAssets? = null,
        ): Int = writeUnsignedApkCore(
            bundle = bundle,
            unsignedOut = unsignedOut,
            launcherIconPng = launcherIconPng,
            slotCount = slotPngs.size,
            readSlotBytes = { idx -> slotPngs[idx] },
            componentToSlotIndex = componentToSlotIndex,
            scaleFactor = scaleFactor,
            appLabel = appLabel,
            packageName = packageName,
            cancelled = cancelled,
            staticMask = staticMask,
        )

        fun writeUnsignedApk(
            bundle: TemplateBundle,
            unsignedOut: File,
            launcherIconPng: ByteArray?,
            componentToPng: Map<String, ByteArray>,
            scaleFactor: String = "1.0",
            appLabel: String? = null,
            packageName: String? = null,
            cancelled: AtomicBoolean = AtomicBoolean(false),
            staticMask: StaticMaskAssets? = null,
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
                staticMask = staticMask,
            )
        }

        fun signApk(
            unsignedApk: File,
            signedOut: File,
            privateKey: PrivateKey,
            x509Cert: ByteArray,
            cancelled: AtomicBoolean = AtomicBoolean(false),
        ) {
            val parent = signedOut.parentFile ?: throw IOException("无效的输出路径")
            parent.mkdirs()
            val tmp = File.createTempFile("${signedOut.name}.", ".signing", parent)
            try {
                FileOutputStream(tmp).use { fos ->
                    ApkV2Signer.sign(unsignedApk, fos, privateKey, x509Cert) { cancelled.get() }
                    fos.fd.sync()
                }
                if (!tmp.renameTo(signedOut)) {
                    throw IOException("无法写入签名安装包，请检查存储空间后重试")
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

        private fun buildAppFilterText(
            scale: String,
            items: List<Pair<String, String>>,
            iconBack: String? = null,
            iconMask: String? = null,
            iconUpon: String? = null,
        ): ByteArray {
            val sb = StringBuilder(items.size * 96 + 220)
            sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n")
            if (!iconBack.isNullOrBlank()) {
                sb.append("    <iconback img1=\"").append(escapeXml(iconBack)).append("\" />\n")
            }
            if (!iconMask.isNullOrBlank()) {
                sb.append("    <iconmask img1=\"").append(escapeXml(iconMask)).append("\" />\n")
            }
            if (!iconUpon.isNullOrBlank()) {
                sb.append("    <iconupon img1=\"").append(escapeXml(iconUpon)).append("\" />\n")
            }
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
        val parent = f.parentFile ?: return
        parent.mkdirs()
        val tmp = File.createTempFile("${f.name}.", ".tmp", parent)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(json.toByteArray(StandardCharsets.UTF_8))
                fos.fd.sync()
            }
            if (!tmp.renameTo(f)) {
                throw IOException("无法保存打包快照")
            }
        } finally {
            if (tmp.exists()) tmp.delete()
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
        val snap = loadSnapshot(previewTargetPackageName(recipe, context?.packageName)) ?: return 0
        val maskEnabled = recipe.unadaptedMaskFor(recipe.primaryStyleId)
        var delta = 0
        for (app in installedApps) {
            if (app.flatComponent in snap.packedComponents || app.flatComponent in snap.overflowComponents) continue
            val src = resolveSourceForApp(app, recipe, catalog, mapping)
            if (src is ResolvedIconSource.RemoteAsset ||
                src is ResolvedIconSource.LocalFile ||
                src is ResolvedIconSource.MaskedOriginal ||
                (src is ResolvedIconSource.Unadapted && maskEnabled)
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

    suspend fun buildAndSignCustomApk(
        installedApps: List<InstalledAppEntry>,
        recipe: MixRecipe,
        catalog: CatalogData,
        mapping: MappingBundle,
        assetStore: HybridIconAssetStore,
        studioRepo: StudioRepository,
        includeCoreApps: Boolean = true,
        includeFullCatalog: Boolean = false,
        commitSnapshot: Boolean = true,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String, Int) -> Unit = { _, _ -> },
    ): Result<CustomPackBuildResult> = withContext(Dispatchers.IO) {
        val ctx = context?.applicationContext
            ?: return@withContext Result.failure(IllegalStateException("应用环境不可用，请重试"))
        ToastAppearanceBridge.init(ctx)
        val maskEnabled = recipe.unadaptedMaskFor(recipe.primaryStyleId)
        val effAppearance = recipe.appearanceCodeFor(recipe.primaryStyleId)
        cleanupStaleTempFiles(ctx)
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

            val uniqueApps = installedApps.distinctBy { it.flatComponent }
            val installedCompSet = HashSet<String>(uniqueApps.size)
            val resolvedEntries = ArrayList<Pair<InstalledAppEntry, ResolvedIconSource>>(uniqueApps.size)
            for (app in uniqueApps) {
                installedCompSet.add(app.flatComponent)
                val src = resolveSourceForApp(app, recipe, catalog, mapping)
                resolvedEntries.add(app to src)
            }
            val keepExcl = collectKeepOriginalExclusions(resolvedEntries)
            val coreExtras = if (includeCoreApps) {
                resolveCoreExtras(
                    recipe = recipe,
                    catalog = catalog,
                    mapping = mapping,
                    excludedComponents = installedCompSet,
                    excludedPackages = keepExcl.packagesLower,
                    includeFullCatalog = includeFullCatalog,
                    excludedActivities = keepExcl.activitiesLower,
                ).filter { it.components.isNotEmpty() }
            } else {
                emptyList()
            }

            val slotFiles = ArrayList<File>()
            val componentToSlot = LinkedHashMap<String, Int>()
            val slotByRenderKey = HashMap<String, Int>()
            val overflowComponents = LinkedHashSet<String>()
            var skipped = 0
            val totalApps = resolvedEntries.size.coerceAtLeast(1)

            fun addInstalledSlot(component: String, png: ByteArray, renderKey: String? = null) {
                if (renderKey != null) {
                    val existing = slotByRenderKey[renderKey]
                    if (existing != null) {
                        componentToSlot[component] = existing
                        return
                    }
                }
                if (slotFiles.size >= bundle.placeholderCount) {
                    overflowComponents.add(component)
                    return
                }
                val slotIdx = slotFiles.size
                val file = File(slotTempDir, "slot_$slotIdx.png")
                file.writeBytes(png)
                slotFiles.add(file)
                componentToSlot[component] = slotIdx
                if (renderKey != null) {
                    slotByRenderKey[renderKey] = slotIdx
                }
            }

            fun renderKeyFor(src: ResolvedIconSource): String? = when (src) {
                is ResolvedIconSource.RemoteAsset -> "r|${src.key.cacheKey}|${src.brandHex.orEmpty()}|${src.regionBadge.orEmpty()}"
                is ResolvedIconSource.LocalFile -> "l|${src.fileName}|${src.brandHex.orEmpty()}|${src.regionBadge.orEmpty()}"
                else -> null
            }

            onProgress("正在准备图标资源…", 15)
            var processedApps = 0
            for (batch in resolvedEntries.chunked(ASSET_BATCH_SIZE)) {
                coroutineContext.ensureActive()
                if (cancelled.get()) throw IOException("已取消打包")
                val batchKeys = LinkedHashSet<IconAssetKey>()
                for ((_, src) in batch) {
                    if (src is ResolvedIconSource.RemoteAsset) {
                        val rk = renderKeyFor(src)
                        if (rk !in slotByRenderKey && slotFiles.size < bundle.placeholderCount) {
                            batchKeys.add(src.key)
                        }
                    }
                }
                val fetched = if (batchKeys.isNotEmpty()) {
                    loadAssetBatch(assetStore, batchKeys.toList(), cancelled)
                } else {
                    emptyMap()
                }
                for ((app, src) in batch) {
                    coroutineContext.ensureActive()
                    if (cancelled.get()) throw IOException("已取消打包")
                    if (processedApps % 12 == 0) {
                        val pct = 15 + ((processedApps * 68f) / totalApps).toInt()
                        onProgress("正在合成图标 ${processedApps + 1} / ${resolvedEntries.size}", pct)
                    }
                    processedApps++
                    val rKey = renderKeyFor(src)
                    val existingSlot = rKey?.let { slotByRenderKey[it] }
                    if (existingSlot != null) {
                        componentToSlot[app.flatComponent] = existingSlot
                        continue
                    }
                    if (slotFiles.size >= bundle.placeholderCount) {
                        if (src is ResolvedIconSource.RemoteAsset ||
                            src is ResolvedIconSource.LocalFile ||
                            src is ResolvedIconSource.MaskedOriginal ||
                            (src is ResolvedIconSource.Unadapted && maskEnabled)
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
                                val processed = if (IconTransformEngine.needsTransform(effAppearance, src.regionBadge)) {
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
                                addInstalledSlot(app.flatComponent, processed, rKey)
                            } else {
                                skipped++
                            }
                        }
                        is ResolvedIconSource.RemoteAsset -> {
                            val raw = fetched[src.key]
                            if (raw != null) {
                                val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                                val processed = if (IconTransformEngine.needsTransform(effAppearance, src.regionBadge)) {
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
                                addInstalledSlot(app.flatComponent, processed, rKey)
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
                            if (maskEnabled) {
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
            }

            var coreAddedSlots = 0
            val compressExtras = coreExtras.size > 600
            val extraBatchSize = if (compressExtras) 64 else ASSET_BATCH_SIZE
            val extraPool = if (compressExtras) {
                Executors.newFixedThreadPool(
                    minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2)),
                ) { r ->
                    Thread(r, "tusi-apk-extra").apply { isDaemon = true }
                }
            } else {
                null
            }
            try {
                if (coreExtras.isNotEmpty()) {
                    val totalCore = coreExtras.size.coerceAtLeast(1)
                    val extraPhasePrefix = if (includeFullCatalog) "正在附加全量图标" else "正在附加常用图标"
                    var processedCore = 0
                    var consecutiveEmptyExtraBatches = 0
                    for (batch in coreExtras.chunked(extraBatchSize)) {
                        coroutineContext.ensureActive()
                        if (cancelled.get()) throw IOException("已取消打包")
                        val remainingSlots = (bundle.placeholderCount - slotFiles.size).coerceAtLeast(0)
                        if (remainingSlots <= 0) {
                            for (entry in batch) {
                                val rk = "r|${entry.key.cacheKey}|${entry.brandHex.orEmpty()}|"
                                val existingSlot = slotByRenderKey[rk] ?: continue
                                for (comp in entry.components) {
                                    componentToSlot.putIfAbsent(comp, existingSlot)
                                }
                            }
                            processedCore += batch.size
                            continue
                        }
                        val batchKeys = LinkedHashSet<IconAssetKey>()
                        val queuedRks = LinkedHashSet<String>()
                        for (entry in batch) {
                            val rk = "r|${entry.key.cacheKey}|${entry.brandHex.orEmpty()}|"
                            if (rk !in slotByRenderKey && rk !in queuedRks && entry.components.any { it !in componentToSlot }) {
                                if (queuedRks.size >= remainingSlots) break
                                queuedRks.add(rk)
                                batchKeys.add(entry.key)
                            }
                        }
                        val fetched = if (batchKeys.isNotEmpty()) {
                            loadAssetBatch(assetStore, batchKeys.toList(), cancelled, allowWorkerFallback = false)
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
                        val renderedByRk = HashMap<String, ByteArray>(queuedRks.size)
                        if (extraPool != null && queuedRks.size > 1) {
                            val futures = LinkedHashMap<String, Future<ByteArray?>>(queuedRks.size)
                            val submitted = HashSet<String>(queuedRks.size)
                            for (entry in batch) {
                                val rk = "r|${entry.key.cacheKey}|${entry.brandHex.orEmpty()}|"
                                if (rk !in queuedRks || !submitted.add(rk)) continue
                                val raw = fetched[entry.key] ?: continue
                                futures[rk] = extraPool.submit<ByteArray?> {
                                    if (cancelled.get()) return@submit null
                                    processExtraIconBytes(
                                        raw = raw,
                                        effAppearance = effAppearance,
                                        styleId = entry.key.styleId,
                                        iconId = entry.key.iconId,
                                        brandHex = entry.brandHex,
                                        compressLargePng = compressExtras,
                                    )
                                }
                            }
                            try {
                                for ((rk, future) in futures) {
                                    coroutineContext.ensureActive()
                                    if (cancelled.get()) throw IOException("已取消打包")
                                    val bytes = future.get()
                                    if (bytes != null) renderedByRk[rk] = bytes
                                }
                            } catch (e: Throwable) {
                                for (f in futures.values) f.cancel(true)
                                throw e
                            }
                        }
                        for (entry in batch) {
                            coroutineContext.ensureActive()
                            if (cancelled.get()) throw IOException("已取消打包")
                            if (processedCore % 16 == 0) {
                                val pct = 83 + ((processedCore * 8f) / totalCore).toInt()
                                onProgress("$extraPhasePrefix ${processedCore + 1} / ${coreExtras.size}", pct)
                            }
                            processedCore++
                            val rk = "r|${entry.key.cacheKey}|${entry.brandHex.orEmpty()}|"
                            val existingSlot = slotByRenderKey[rk]
                            if (existingSlot != null) {
                                for (comp in entry.components) {
                                    componentToSlot.putIfAbsent(comp, existingSlot)
                                }
                                continue
                            }
                            if (slotFiles.size >= bundle.placeholderCount) continue
                            if (entry.components.none { it !in componentToSlot }) continue
                            val processed = renderedByRk.remove(rk) ?: run {
                                val raw = fetched[entry.key] ?: return@run null
                                processExtraIconBytes(
                                    raw = raw,
                                    effAppearance = effAppearance,
                                    styleId = entry.key.styleId,
                                    iconId = entry.key.iconId,
                                    brandHex = entry.brandHex,
                                    compressLargePng = compressExtras,
                                )
                            } ?: continue
                            val slotIdx = slotFiles.size
                            var linked = 0
                            for (comp in entry.components) {
                                if (componentToSlot.putIfAbsent(comp, slotIdx) == null) linked++
                            }
                            if (linked > 0) {
                                val file = File(slotTempDir, "slot_$slotIdx.png")
                                file.writeBytes(processed)
                                slotFiles.add(file)
                                slotByRenderKey[rk] = slotIdx
                                coreAddedSlots++
                            }
                        }
                    }
                }
            } finally {
                extraPool?.shutdownNow()
            }
            runCatching { assetStore.trimDiskCacheIfNeeded() }

            if (slotFiles.isEmpty()) {
                throw IOException("当前没有可写入的匹配图标，请先检查网络或切换主风格")
            }

            val launcherPng = assetStore.loadBytes(IconAssetKey(recipe.primaryStyleId, IconAssetKind.MAIN, "toast_self"))
                ?.takeIf { HybridIconAssetStore.looksLikeImageBytes(it) }
                ?: renderHostLauncherPng(ctx)

            onProgress("正在封装并签名图标包 APK…", 92)
            val customLabel = resolveCustomAppLabel(recipe, catalog)
            val targetPackage = resolveTargetPackageName(recipe, ctx.packageName)
            val apkSeg = safeApkFileSegment(targetPackage, recipe.primaryStyleId)
            val staticMask = if (shouldEmitGlobalApkMask(maskEnabled, keepExcl.hasKeepOriginal)) {
                runCatching {
                    val layers = IconTransformEngine.renderStaticLauncherMask(
                        primaryStyleId = recipe.primaryStyleId,
                        appearanceCode = effAppearance,
                        size = IconTransformEngine.DEFAULT_OUTPUT_SIZE,
                    )
                    StaticMaskAssets(
                        backPng = layers.backPng,
                        maskPng = layers.maskPng,
                        uponPng = layers.uponPng,
                        scaleFactor = layers.scaleFactorString(),
                    ).takeIf { it.hasAnyLayer }
                }.getOrNull()
            } else {
                null
            }
            val tmpUnsigned = File.createTempFile("custom_unsigned_", ".apk", ctx.cacheDir)
            val outputFile = ApkInstallProvider.customApkFile(ctx, apkSeg)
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
                    staticMask = staticMask,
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
                    saveSnapshot(targetPackage, snapshot)
                }
                onProgress("打包完成", 100)
                val sizeMb = String.format("%.1f", outputFile.length() / 1048576.0)
                val corePart = if (coreAddedSlots > 0) {
                    if (includeFullCatalog) "含图库 $coreAddedSlots 枚，" else "含常用 $coreAddedSlots 枚，"
                } else {
                    ""
                }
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

    private fun renderHostLauncherPng(ctx: Context): ByteArray? = runCatching {
        val drawable: Drawable = ctx.packageManager.getApplicationIcon(ctx.packageName)
        val size = IconTransformEngine.DEFAULT_OUTPUT_SIZE
        val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(raw)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            val out = ByteArrayOutputStream(24 * 1024)
            if (raw.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
        } finally {
            if (!raw.isRecycled) raw.recycle()
        }
    }.getOrNull()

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
            appearanceCode = recipe.appearanceCodeFor(recipe.primaryStyleId),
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
