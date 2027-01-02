package com.alice.tusi.catalog

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.time.Instant
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

enum class IconAssetKind(val pathSegment: String) {
    MAIN("main"),
    SERIES("series"),
    ORIGINAL("originals"),
}

data class IconAssetKey(
    val styleId: String,
    val kind: IconAssetKind,
    val iconId: String,
) {
    val normalizedStyle: String get() = normalizeStyleId(styleId)
    val cacheKey: String get() = "$normalizedStyle/${kind.pathSegment}/$iconId"
}

/**
 * Hybrid local-first + CDN on-demand icon asset loader.
 * Lookup order:
 * 1. Installed official Toast icon pack APK (0 network traffic, instant)
 * 2. Local versioned disk cache (cacheDir/icon-cache-v2/, LRU trimmed to 256 MiB)
 * 3. tusi.cc CDN (/img/<styleId>/<main|series>/<iconId>.png?v=<rev>)
 */
class HybridIconAssetStore(
    context: Context,
    private val imageBaseUrl: String = RemoteCatalogRepository.DEFAULT_IMAGE_BASE_URL,
    private val mirrorPrefixes: List<String> = DEFAULT_MIRROR_PREFIXES,
    private val localOnly: Boolean = false,
) {
    private val appContext = context.applicationContext
    private val diskCacheDir = File(appContext.cacheDir, DISK_CACHE_DIR_NAME).apply { mkdirs() }
    private val legacyDiskCacheDir = File(appContext.cacheDir, LEGACY_DISK_CACHE_DIR_NAME)
    private val legacyCleanupDone = AtomicBoolean(false)
    private val networkSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private val apkPathCache = ConcurrentHashMap<String, String>()
    @Volatile
    private var minApkVersionCodeByPkg: Map<String, Long> = emptyMap()
    @Volatile
    private var itemRevisionById: Map<String, Long> = emptyMap()
    @Volatile
    private var catalogRevisionSec: Long = 0L
    private val bitmapMemCache = object : LruCache<String, Bitmap>(MEM_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    companion object {
        private const val DISK_CACHE_DIR_NAME = "icon-cache-v2"
        private const val LEGACY_DISK_CACHE_DIR_NAME = "icon-cache"
        private const val MAX_CONCURRENT_DOWNLOADS = 8
        private const val MAX_DISK_CACHE_BYTES = 256L * 1024L * 1024L
        private const val MEM_CACHE_BYTES = 18 * 1024 * 1024
        private const val CONNECT_TIMEOUT_MS = 6_000
        private const val READ_TIMEOUT_MS = 12_000
        private const val MAX_REMOTE_IMAGE_BYTES = 2 * 1024 * 1024
        private const val MAX_DECODE_EDGE = 4096
        private const val MAX_DECODED_PIXELS = 4_096L * 4_096L
        private val SAFE_ID_RE = Regex("^[a-z0-9_]+$")
        val DEFAULT_MIRROR_PREFIXES = listOf(
            "https://gh-proxy.com/",
            "https://gh-proxy.org/",
            "https://cdn.gh-proxy.org/",
            "https://edgeone.gh-proxy.org/",
        )

        internal fun isSafeAssetKey(key: IconAssetKey): Boolean =
            SAFE_ID_RE.matches(key.normalizedStyle) && SAFE_ID_RE.matches(key.iconId)

        internal fun parseIsoEpochSeconds(raw: String?): Long {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return 0L
            return runCatching { Instant.parse(trimmed).epochSecond }.getOrDefault(0L)
        }

        internal fun resolveRevision(
            iconId: String,
            itemRevisions: Map<String, Long>,
            @Suppress("UNUSED_PARAMETER") catalogFallbackRev: Long = 0L,
        ): Long = itemRevisions[iconId]?.takeIf { it > 0L } ?: 0L

        internal fun buildCdnUrl(
            imageBaseUrl: String,
            key: IconAssetKey,
            revisionSec: Long,
        ): String {
            require(isSafeAssetKey(key)) { "Invalid icon asset key" }
            val base = imageBaseUrl.trim().trimEnd('/')
            require(SecurityIo.isTrustedHttpsUrl(base, SecurityIo::isTrustedTusiHost)) {
                "Untrusted image base URL"
            }
            val path = "$base/${key.normalizedStyle}/${key.kind.pathSegment}/${key.iconId}.png"
            return if (revisionSec > 0L) "$path?v=$revisionSec" else path
        }

        internal fun diskCacheFileName(iconId: String, revisionSec: Long): String =
            if (revisionSec > 0L) "${iconId}_v${revisionSec}.png" else "$iconId.png"

        internal fun isSiblingVersionFile(fileName: String, iconId: String, currentFileName: String): Boolean {
            if (fileName == currentFileName) return false
            return fileName == "$iconId.png" ||
                (fileName.startsWith("${iconId}_v") && fileName.endsWith(".png"))
        }

        internal fun isInstalledApkFresh(installedVersionCode: Long, requiredVersionCode: Long): Boolean =
            requiredVersionCode <= 0L || installedVersionCode >= requiredVersionCode

        internal fun looksLikeImageBytes(bytes: ByteArray): Boolean =
            SecurityIo.looksLikePngOrWebp(bytes)
    }

    fun syncCatalogRevisions(catalog: CatalogData?) {
        val nextCatalogRev = parseIsoEpochSeconds(catalog?.updatedAt)
        val nextMap = if (catalog == null) {
            emptyMap()
        } else {
            HashMap<String, Long>(catalog.items.size * 2).also { map ->
                for (item in catalog.items) {
                    val rev = item.updatedAtSec
                    if (rev <= 0L) continue
                    val prevMain = map[item.id] ?: 0L
                    if (rev > prevMain) map[item.id] = rev
                    val stem = item.series?.stem
                    if (!stem.isNullOrEmpty()) {
                        val prevSer = map[stem] ?: 0L
                        if (rev > prevSer) map[stem] = rev
                    }
                }
            }
        }
        val prevMap = itemRevisionById
        val existingChanged = prevMap.isNotEmpty() && prevMap.any { (id, rev) -> nextMap[id] != rev }
        catalogRevisionSec = nextCatalogRev
        itemRevisionById = nextMap
        if (existingChanged) {
            bitmapMemCache.evictAll()
        }
    }

    internal fun revisionFor(key: IconAssetKey): Long =
        resolveRevision(key.iconId, itemRevisionById, catalogRevisionSec)

    internal fun buildCdnUrl(key: IconAssetKey, revisionSec: Long = revisionFor(key)): String =
        Companion.buildCdnUrl(imageBaseUrl, key, revisionSec)

    private fun cleanupLegacyCacheIfNeeded() {
        if (!legacyCleanupDone.compareAndSet(false, true)) return
        if (legacyDiskCacheDir.exists()) {
            runCatching { legacyDiskCacheDir.deleteRecursively() }
        }
    }

    fun syncOfficialPackVersions(index: RemoteIndex?) {
        val nextMap = if (index == null) {
            emptyMap()
        } else {
            HashMap<String, Long>(index.packs.size * 2).also { map ->
                for (p in index.packs) {
                    if (p.packageName.isNotEmpty() && p.versionCode > 0L) {
                        val prev = map[p.packageName] ?: 0L
                        if (p.versionCode > prev) map[p.packageName] = p.versionCode
                    }
                }
            }
        }
        if (nextMap != minApkVersionCodeByPkg) {
            minApkVersionCodeByPkg = nextMap
            apkPathCache.clear()
            bitmapMemCache.evictAll()
        }
    }

    fun invalidateInstalledApkCache() {
        apkPathCache.clear()
    }

    fun diskCacheSizeBytes(): Long {
        cleanupLegacyCacheIfNeeded()
        return computeDirSize(diskCacheDir)
    }

    fun clearDiskCache(): Long {
        cleanupLegacyCacheIfNeeded()
        val before = computeDirSize(diskCacheDir)
        bitmapMemCache.evictAll()
        diskCacheDir.deleteRecursively()
        diskCacheDir.mkdirs()
        return before
    }

    fun clearMemoryCache() {
        bitmapMemCache.evictAll()
    }

    suspend fun loadBytes(key: IconAssetKey): ByteArray? = withContext(Dispatchers.IO) {
        if (!isSafeAssetKey(key)) return@withContext null
        if (localOnly) return@withContext readFromOwnApk(key)
        cleanupLegacyCacheIfNeeded()

        // 1. Installed official APK (zero network).
        readFromInstalledApk(key)?.let { return@withContext it }

        // 2. Local versioned disk cache.
        val rev = revisionFor(key)
        val cachedFile = runCatching { diskFileFor(key, rev) }.getOrNull() ?: return@withContext null
        if (cachedFile.isFile && cachedFile.length() in 16L..MAX_REMOTE_IMAGE_BYTES.toLong()) {
            runCatching { cachedFile.readBytes() }
                .getOrNull()
                ?.takeIf { looksLikeImageBytes(it) }
                ?.let {
                    cachedFile.setLastModified(System.currentTimeMillis())
                    return@withContext it
                }
        }

        // 3. Remote CDN fetch with single retry.
        networkSemaphore.withPermit {
            val remote = fetchFromCdn(key, rev) ?: fetchFromCdn(key, rev) ?: return@withPermit null
            runCatching {
                SecurityIo.writeAtomicBytes(cachedFile, remote)
                cachedFile.parentFile?.listFiles()?.forEach { sibling ->
                    if (sibling.isFile && isSiblingVersionFile(sibling.name, key.iconId, cachedFile.name)) {
                        sibling.delete()
                    }
                }
            }
            remote
        }
    }

    suspend fun loadBitmap(key: IconAssetKey, maxPx: Int = 160): Bitmap? {
        val rev = revisionFor(key)
        val memKey = "${key.cacheKey}@$maxPx@v$rev"
        bitmapMemCache.get(memKey)?.takeIf { !it.isRecycled }?.let { return it }

        val bytes = loadBytes(key) ?: return null
        val bmp = withContext(Dispatchers.Default) {
            decodeSampled(bytes, maxPx)
        } ?: return null
        bitmapMemCache.put(memKey, bmp)
        return bmp
    }

    suspend fun prefetch(
        keys: List<IconAssetKey>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<IconAssetKey, ByteArray> = coroutineScope {
        val distinct = keys.distinct()
        val total = distinct.size
        if (total == 0) return@coroutineScope emptyMap()
        val doneCounter = java.util.concurrent.atomic.AtomicInteger(0)
        val pairs = distinct.map { k ->
            async(Dispatchers.IO) {
                val data = loadBytes(k)
                val done = doneCounter.incrementAndGet()
                if (done % 4 == 0 || done == total) {
                    onProgress(done, total)
                }
                if (data != null) k to data else null
            }
        }.awaitAll().filterNotNull()
        trimDiskCacheIfNeeded()
        pairs.toMap()
    }

    fun trimDiskCacheIfNeeded() {
        val total = diskCacheSizeBytes()
        if (total <= MAX_DISK_CACHE_BYTES) return
        val files = diskCacheDir.walkTopDown()
            .filter { it.isFile }
            .sortedBy { it.lastModified() }
            .toList()
        var current = total
        val target = (MAX_DISK_CACHE_BYTES * 0.80).toLong()
        for (f in files) {
            if (current <= target) break
            val len = f.length()
            if (f.delete()) {
                current -= len
            }
        }
    }

    val isLocalOnly: Boolean get() = localOnly

    private val seriesAssetNames: Set<String> by lazy {
        runCatching { appContext.assets.list("series")?.toHashSet().orEmpty() }.getOrDefault(emptySet())
    }
    private val originalAssetNames: Set<String> by lazy {
        runCatching { appContext.assets.list("smartisan")?.toHashSet().orEmpty() }.getOrDefault(emptySet())
    }
    private val ownApkEntries: Set<String> by lazy {
        val sourceDir = appContext.applicationInfo?.sourceDir ?: return@lazy emptySet()
        val apkFile = File(sourceDir)
        if (!apkFile.isFile || !apkFile.canRead()) return@lazy emptySet()
        runCatching {
            ZipFile(apkFile).use { zip ->
                val out = HashSet<String>(16_384)
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    out.add(entries.nextElement().name)
                }
                out
            }
        }.getOrDefault(emptySet())
    }

    internal fun hasLocalAsset(key: IconAssetKey): Boolean {
        if (!isSafeAssetKey(key)) return false
        return when (key.kind) {
            IconAssetKind.SERIES ->
                "${key.iconId}.webp" in seriesAssetNames || "${key.iconId}.png" in seriesAssetNames
            IconAssetKind.ORIGINAL ->
                "${key.iconId}.webp" in originalAssetNames || "${key.iconId}.png" in originalAssetNames
            IconAssetKind.MAIN -> {
                val entries = ownApkEntries
                if (key.iconId == "toast_self") {
                    "res/mipmap-xxhdpi-v4/ic_launcher.png" in entries ||
                        "res/mipmap-xxhdpi/ic_launcher.png" in entries ||
                        "res/mipmap-xxxhdpi-v4/ic_launcher.png" in entries
                } else if (entries.isNotEmpty()) {
                    "res/drawable-nodpi-v4/${key.iconId}.webp" in entries ||
                        "res/drawable-nodpi-v4/${key.iconId}.png" in entries ||
                        "res/drawable-nodpi/${key.iconId}.webp" in entries ||
                        "res/drawable-nodpi/${key.iconId}.png" in entries
                } else {
                    appContext.resources.getIdentifier(key.iconId, "drawable", appContext.packageName) != 0
                }
            }
        }
    }

    internal fun loadLocalBytesBlocking(key: IconAssetKey): ByteArray? {
        if (!isSafeAssetKey(key)) return null
        return readFromOwnApk(key)
    }

    private fun readFromOwnApk(key: IconAssetKey): ByteArray? {
        when (key.kind) {
            IconAssetKind.SERIES -> {
                for (path in listOf("series/${key.iconId}.webp", "series/${key.iconId}.png")) {
                    val bytes = runCatching { appContext.assets.open(path).use { it.readBytes() } }.getOrNull()
                    if (bytes != null && looksLikeImageBytes(bytes)) return bytes
                }
                return null
            }
            IconAssetKind.ORIGINAL -> {
                for (path in listOf("smartisan/${key.iconId}.webp", "smartisan/${key.iconId}.png")) {
                    val bytes = runCatching { appContext.assets.open(path).use { it.readBytes() } }.getOrNull()
                    if (bytes != null && looksLikeImageBytes(bytes)) return bytes
                }
                return null
            }
            IconAssetKind.MAIN -> {
                // Only reached when localOnly = true (offline builds disable isShrinkResources).
                if (key.iconId != "toast_self") {
                    val resId = appContext.resources.getIdentifier(key.iconId, "drawable", appContext.packageName)
                    if (resId != 0) {
                        val bytes = runCatching { appContext.resources.openRawResource(resId).use { it.readBytes() } }.getOrNull()
                        if (bytes != null && looksLikeImageBytes(bytes)) return bytes
                    }
                }
                val sourceDir = appContext.applicationInfo?.sourceDir ?: return null
                val apkFile = File(sourceDir)
                if (!apkFile.isFile || !apkFile.canRead()) return null
                val candidates = if (key.iconId == "toast_self") {
                    listOf(
                        "res/mipmap-xxhdpi-v4/ic_launcher.png",
                        "res/mipmap-xxhdpi/ic_launcher.png",
                        "res/mipmap-xxxhdpi-v4/ic_launcher.png",
                    )
                } else {
                    listOf(
                        "res/drawable-nodpi-v4/${key.iconId}.webp",
                        "res/drawable-nodpi-v4/${key.iconId}.png",
                        "res/drawable-nodpi/${key.iconId}.webp",
                        "res/drawable-nodpi/${key.iconId}.png",
                    )
                }
                return runCatching {
                    ZipFile(apkFile).use { zip ->
                        for (path in candidates) {
                            val entry = zip.getEntry(path) ?: continue
                            val bytes = zip.getInputStream(entry).use { it.readBytes() }
                            if (looksLikeImageBytes(bytes)) return@use bytes
                        }
                        null
                    }
                }.getOrNull()
            }
        }
    }

    private fun readFromInstalledApk(key: IconAssetKey): ByteArray? {
        if (key.kind == IconAssetKind.ORIGINAL) {
            val poolKey = OriginalsCatalogStore.originalsPoolKeyForStyle(key.normalizedStyle) ?: return null
            val candidatePkgs = when (poolKey) {
                "toast" -> listOf("com.alice.toast", "com.alice.toast.light")
                "crystal" -> listOf("com.alice.toast.ios6")
                else -> emptyList()
            }
            val origPaths = listOf(
                "assets/smartisan/${key.iconId}.webp",
                "assets/smartisan/${key.iconId}.png",
            )
            for (pkg in candidatePkgs) {
                val sourceDir = resolveInstalledApkPath(pkg) ?: continue
                val apkFile = File(sourceDir)
                if (!apkFile.isFile || !apkFile.canRead()) continue
                val found = runCatching {
                    ZipFile(apkFile).use { zip ->
                        for (path in origPaths) {
                            val entry = zip.getEntry(path) ?: continue
                            val bytes = zip.getInputStream(entry).use { it.readBytes() }
                            if (looksLikeImageBytes(bytes)) return@use bytes
                        }
                        null
                    }
                }.getOrNull()
                if (found != null) return found
            }
            return null
        }

        val pkg = officialPackageForStyle(key.normalizedStyle)
        val sourceDir = resolveInstalledApkPath(pkg) ?: return null
        val apkFile = File(sourceDir)
        if (!apkFile.isFile || !apkFile.canRead()) return null
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val candidates = when (key.kind) {
                    IconAssetKind.SERIES -> listOf(
                        "assets/series/${key.iconId}.webp",
                        "assets/series/${key.iconId}.png",
                    )
                    IconAssetKind.MAIN -> if (key.iconId == "toast_self") {
                        listOf("res/mipmap-xxhdpi-v4/ic_launcher.png", "res/mipmap-xxhdpi/ic_launcher.png")
                    } else {
                        listOf(
                            "res/drawable-nodpi-v4/${key.iconId}.webp",
                            "res/drawable-nodpi-v4/${key.iconId}.png",
                        )
                    }
                    IconAssetKind.ORIGINAL -> emptyList()
                }
                for (path in candidates) {
                    val entry = zip.getEntry(path) ?: continue
                    val bytes = zip.getInputStream(entry).use { it.readBytes() }
                    if (looksLikeImageBytes(bytes)) return@use bytes
                }
                null
            }
        }.getOrNull()
    }

    private fun resolveInstalledApkPath(packageName: String): String? {
        apkPathCache[packageName]?.let { return it.ifEmpty { null } }
        val minVer = minApkVersionCodeByPkg[packageName] ?: 0L
        val resolved = try {
            val pi = appContext.packageManager.getPackageInfo(packageName, 0)
            val installedVer = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                pi.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pi.versionCode.toLong()
            }
            if (!isInstalledApkFresh(installedVer, minVer)) {
                ""
            } else {
                pi.applicationInfo?.sourceDir.orEmpty()
            }
        } catch (_: Exception) {
            ""
        }
        apkPathCache[packageName] = resolved
        return resolved.ifEmpty { null }
    }

    private fun fetchFromCdn(key: IconAssetKey, revisionSec: Long = revisionFor(key)): ByteArray? {
        if (!isSafeAssetKey(key)) return null
        if (key.kind == IconAssetKind.ORIGINAL) {
            val branch = OriginalsCatalogStore.originalsBranchForStyle(key.normalizedStyle) ?: return null
            if (!SAFE_ID_RE.matches(branch)) return null
            val rawUrl = "https://raw.githubusercontent.com/Brhiza/tusi-icons/pack/$branch/assets/smartisan/${key.iconId}.png"
            val validMirrors = mirrorPrefixes.map { it.trim() }.filter { SecurityIo.isValidMirrorPrefix(it) }
            val mirrorHosts = validMirrors.mapNotNull { runCatching { SecurityIo.normalizeHost(URI.create(it).host) }.getOrNull() }.toSet()
            val mirrorAllow: (String) -> Boolean = { host ->
                SecurityIo.isTrustedGithubAssetHost(host) ||
                    mirrorHosts.any { SecurityIo.isHostOrSubdomain(host, it) }
            }
            for (prefix in validMirrors) {
                val bytes = fetchHttpsImage(prefix + rawUrl, mirrorAllow)
                if (bytes != null) return bytes
            }
            return fetchHttpsImage(rawUrl, SecurityIo::isTrustedGithubAssetHost)
        }

        val url = runCatching { buildCdnUrl(key, revisionSec) }.getOrNull() ?: return null
        return fetchHttpsImage(url, SecurityIo::isTrustedTusiHost)
    }

    private fun fetchHttpsImage(
        urlStr: String,
        allowedHost: (String) -> Boolean,
    ): ByteArray? = try {
        SecurityIo.openHttpsWithRedirects(
            startUrl = urlStr,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
            accept = "image/png,image/webp,*/*",
            userAgent = "ToastIconAssistant/1.0",
            allowedHost = allowedHost,
        ).use { resp ->
            if (resp.contentLength > MAX_REMOTE_IMAGE_BYTES.toLong()) return null
            val stream = resp.inputStream ?: return null
            val bytes = SecurityIo.readBytesLimited(stream, MAX_REMOTE_IMAGE_BYTES)
            if (looksLikeImageBytes(bytes)) bytes else null
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        null
    }

    internal fun diskFileFor(key: IconAssetKey, revisionSec: Long = revisionFor(key)): File {
        require(isSafeAssetKey(key)) { "Invalid icon asset key" }
        val dirStyle = if (key.kind == IconAssetKind.ORIGINAL) {
            OriginalsCatalogStore.originalsPoolKeyForStyle(key.normalizedStyle) ?: key.normalizedStyle
        } else {
            key.normalizedStyle
        }
        require(SAFE_ID_RE.matches(dirStyle)) { "Invalid style directory" }
        val target = File(File(diskCacheDir, "$dirStyle/${key.kind.pathSegment}"), diskCacheFileName(key.iconId, revisionSec))
        val rootCanonical = diskCacheDir.canonicalFile.path
        val targetCanonical = target.canonicalFile.path
        require(targetCanonical.startsWith(rootCanonical + File.separator)) {
            "Cache path escapes root directory"
        }
        return target
    }

    private fun decodeSampled(bytes: ByteArray, maxPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (
            bounds.outWidth <= 0 ||
            bounds.outHeight <= 0 ||
            bounds.outWidth > MAX_DECODE_EDGE ||
            bounds.outHeight > MAX_DECODE_EDGE
        ) {
            return null
        }
        val sample = SecurityIo.computeSampleSize(
            outWidth = bounds.outWidth,
            outHeight = bounds.outHeight,
            maxPx = maxPx,
            maxDecodedPixels = MAX_DECODED_PIXELS,
        )
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
    }

    private fun computeDirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
