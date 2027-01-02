package com.alice.tusi.catalog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

data class CommunityAuthor(
    val id: String,
    val name: String,
    val avatarPath: String,
    val bio: String,
)

data class CommunityIconEntry(
    val id: String,
    val style: String,
    val styleLabel: String,
    val authorId: String,
    val authorName: String,
    val authorAvatar: String,
    val appName: String,
    val packageName: String,
    val component: String,
    val iconPath: String,
    val approvedAt: String,
    val popularity: Int,
    val featured: Boolean,
    val note: String,
    val sha256: String,
) {
    fun searchBlob(): String =
        "$appName $packageName $component $authorName $styleLabel $note".lowercase()
}

data class CommunityCatalog(
    val updatedAt: String,
    val assetBaseUrl: String,
    val styles: Map<String, String>,
    val authors: Map<String, CommunityAuthor>,
    val icons: List<CommunityIconEntry>,
) {
    companion object {
        val EMPTY = CommunityCatalog(
            updatedAt = "",
            assetBaseUrl = CommunityCatalogRepository.DEFAULT_ASSET_BASE_URL,
            styles = emptyMap(),
            authors = emptyMap(),
            icons = emptyList(),
        )
    }
}

/**
 * Lightweight online community icon catalog reader backed by tusi.cc/community/
 * (with download.tusi.cc and GitHub raw fallback). Enforces CommunityPolicy path,
 * package, author, text sanitization, SHA-256 verification, and LRU disk cache limits.
 */
class CommunityCatalogRepository(
    context: Context? = null,
    private val mirrorRouter: MirrorRouter = MirrorRouter.shared,
) {
    private val appContext = context?.applicationContext
    private val indexFile: File? = appContext?.let {
        File(File(it.filesDir, "community").apply { mkdirs() }, "index.json")
    }
    private val iconCacheDir: File? = appContext?.let {
        File(it.cacheDir, "community_icons").apply { mkdirs() }
    }
    private val memoryCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    @Volatile
    private var activeBaseUrl: String = DEFAULT_ASSET_BASE_URL
    @Volatile
    private var mirrorPrefixes: List<String> = HybridIconAssetStore.DEFAULT_MIRROR_PREFIXES

    fun updateMirrors(mirrors: List<String>) {
        val valid = mirrors.map { it.trim() }.filter { SecurityIo.isValidMirrorPrefix(it) }.distinct()
        if (valid.isNotEmpty()) {
            mirrorPrefixes = valid
        }
    }

    fun loadCachedCatalog(): CommunityCatalog {
        val f = indexFile ?: return CommunityCatalog.EMPTY
        if (!f.isFile || f.length() > MAX_INDEX_BYTES) return CommunityCatalog.EMPTY
        val parsed = runCatching {
            parseCatalogJson(f.readText(StandardCharsets.UTF_8))
        }.getOrNull()
        if (parsed != null) {
            activeBaseUrl = if (isValidAssetBaseUrl(parsed.assetBaseUrl)) parsed.assetBaseUrl else DEFAULT_ASSET_BASE_URL
            return parsed
        }
        return CommunityCatalog.EMPTY
    }

    private data class CandidateTarget(
        val url: String,
        val mirrorPrefix: String?,
        val routeKey: String?,
    )

    private fun buildRuntimeTargets(relPath: String, allowJsDelivr: Boolean): List<CandidateTarget> {
        val rawUrl = "$GITHUB_RAW_BASE$relPath"
        val pool = ArrayList<CandidateTarget>(mirrorPrefixes.size + MirrorRouter.JSDELIVR_HOSTS.size)
        for (prefix in mirrorPrefixes.map { it.trim() }.filter { SecurityIo.isValidMirrorPrefix(it) }.distinct()) {
            pool.add(CandidateTarget(prefix + rawUrl, prefix, prefix))
        }
        if (allowJsDelivr) {
            for (host in MirrorRouter.JSDELIVR_HOSTS) {
                val cdnUrl = MirrorRouter.buildJsDelivrGithubUrl(host, "Brhiza", "tusi-community", "main", relPath)
                pool.add(CandidateTarget(cdnUrl, null, MirrorRouter.jsDelivrKey(host)))
            }
        }
        val selected = mirrorRouter.selectRoutes(pool, { it.routeKey.orEmpty() }, maxAttempts = 4)
        val out = ArrayList<CandidateTarget>(selected.size + 4)
        val seen = HashSet<String>()
        fun add(target: CandidateTarget) {
            if (seen.add(target.url)) out.add(target)
        }
        for (target in selected) add(target)
        if (!mirrorRouter.isCooledDown(MirrorRouter.DIRECT_RAW_KEY)) {
            add(CandidateTarget(rawUrl, null, MirrorRouter.DIRECT_RAW_KEY))
        }
        val base = if (isValidAssetBaseUrl(activeBaseUrl)) activeBaseUrl else DEFAULT_ASSET_BASE_URL
        add(CandidateTarget("$base$relPath", null, null))
        add(CandidateTarget("$DEFAULT_ASSET_BASE_URL$relPath", null, null))
        add(CandidateTarget("https://download.tusi.cc/community/$relPath", null, null))
        return out
    }

    private fun fetchCandidateBytes(relPath: String, maxBytes: Int, validate: (ByteArray) -> Boolean): ByteArray? {
        var lastErr: Throwable? = null
        for (target in buildRuntimeTargets(relPath, allowJsDelivr = true)) {
            val t0 = System.currentTimeMillis()
            val res = runCatching {
                val body = httpGetBytes(target.url, maxBytes, target.mirrorPrefix)
                if (!validate(body)) throw IOException("校验未通过")
                body
            }.onFailure { if (it is CancellationException) throw it }
            val elapsed = System.currentTimeMillis() - t0
            val bytes = res.getOrNull()
            if (bytes != null) {
                if (target.routeKey != null) {
                    mirrorRouter.recordSuccess(target.routeKey, elapsed)
                }
                return bytes
            }
            val err = res.exceptionOrNull()
            lastErr = err
            val msg = err?.message
            if (target.routeKey != null && msg != "HTTP 404") {
                mirrorRouter.recordFailure(target.routeKey, rateLimited = msg == "HTTP 429" || msg == "HTTP 403")
            }
        }
        if (lastErr != null) {
            throw lastErr
        }
        return null
    }

    suspend fun fetchCatalog(forceRefresh: Boolean = true): Result<CommunityCatalog> = withContext(Dispatchers.IO) {
        val cached = loadCachedCatalog()
        if (!forceRefresh && cached.icons.isNotEmpty()) return@withContext Result.success(cached)

        var lastErr: Throwable? = null
        var parsedResult: CommunityCatalog? = null
        for (target in buildRuntimeTargets("index.json", allowJsDelivr = false)) {
            val t0 = System.currentTimeMillis()
            val res = runCatching {
                val body = httpGetBytes(target.url, MAX_INDEX_BYTES, target.mirrorPrefix)
                val parsed = parseCatalogJson(String(body, StandardCharsets.UTF_8))
                indexFile?.let { file -> SecurityIo.writeAtomicBytes(file, body) }
                activeBaseUrl = if (isValidAssetBaseUrl(parsed.assetBaseUrl)) parsed.assetBaseUrl else DEFAULT_ASSET_BASE_URL
                parsed
            }.onFailure { if (it is CancellationException) throw it }
            val elapsed = System.currentTimeMillis() - t0
            val parsed = res.getOrNull()
            if (parsed != null) {
                if (target.routeKey != null) {
                    mirrorRouter.recordSuccess(target.routeKey, elapsed)
                }
                parsedResult = parsed
                break
            }
            val err = res.exceptionOrNull()
            lastErr = err
            val msg = err?.message
            if (target.routeKey != null && msg != "HTTP 404") {
                mirrorRouter.recordFailure(target.routeKey, rateLimited = msg == "HTTP 429" || msg == "HTTP 403")
            }
        }
        if (parsedResult != null) return@withContext Result.success(parsedResult)
        if (cached.icons.isNotEmpty()) Result.success(cached)
        else Result.failure(lastErr ?: IllegalStateException("社区图库暂不可用"))
    }

    suspend fun loadIconBytes(entry: CommunityIconEntry): ByteArray? = withContext(Dispatchers.IO) {
        val cleanSha = entry.sha256.trim().lowercase(Locale.ROOT)
        if (!isSafeRelativePath(entry.iconPath) || !isValidSha256(cleanSha)) return@withContext null
        val cacheFile = iconCacheFile(entry.iconPath, cleanSha)
        if (cacheFile != null && cacheFile.isFile && cacheFile.length() in 16..MAX_ICON_BYTES) {
            val cached = runCatching { cacheFile.readBytes() }.getOrNull()
            if (cached != null && SecurityIo.looksLikePngOrWebp(cached) && sha256Hex(cached) == cleanSha) {
                cacheFile.setLastModified(System.currentTimeMillis())
                return@withContext cached
            }
            cacheFile.delete()
        }
        val bytes = runCatching {
            fetchCandidateBytes(entry.iconPath, MAX_ICON_BYTES) { candidate ->
                SecurityIo.looksLikePngOrWebp(candidate) && sha256Hex(candidate) == cleanSha
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return@withContext null
        cacheFile?.let { f ->
            runCatching {
                SecurityIo.writeAtomicBytes(f, bytes)
                trimIconCacheIfNeeded()
            }
        }
        bytes
    }

    suspend fun loadIconBitmap(entry: CommunityIconEntry, maxPx: Int = 160): Bitmap? = withContext(Dispatchers.IO) {
        val cleanSha = entry.sha256.trim().lowercase(Locale.ROOT)
        if (!isSafeRelativePath(entry.iconPath) || !isValidSha256(cleanSha)) return@withContext null
        val memKey = "${entry.iconPath}@$cleanSha@$maxPx"
        memoryCache.get(memKey)?.let { if (!it.isRecycled) return@withContext it }
        val bytes = loadIconBytes(entry) ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (
            bounds.outWidth <= 0 ||
            bounds.outHeight <= 0 ||
            bounds.outWidth > MAX_DECODE_EDGE ||
            bounds.outHeight > MAX_DECODE_EDGE
        ) {
            return@withContext null
        }
        val sample = SecurityIo.computeSampleSize(
            outWidth = bounds.outWidth,
            outHeight = bounds.outHeight,
            maxPx = maxPx,
            maxDecodedPixels = MAX_DECODED_PIXELS,
        )
        val bmp = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return@withContext null
        memoryCache.put(memKey, bmp)
        bmp
    }

    private fun iconCacheFile(relPath: String, sha256: String): File? {
        val dir = iconCacheDir ?: return null
        val key = sha256Hex("$relPath|$sha256".toByteArray(StandardCharsets.UTF_8)).take(24)
        return File(dir, "$key.img")
    }

    private fun trimIconCacheIfNeeded() {
        val dir = iconCacheDir ?: return
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_ICON_CACHE_BYTES) return
        val target = (MAX_ICON_CACHE_BYTES * 0.80).toLong()
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= target) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun isAllowedCommunityHost(host: String, mirrorPrefix: String?): Boolean {
        if (
            SecurityIo.isTrustedTusiHost(host) ||
            SecurityIo.isTrustedGithubAssetHost(host) ||
            SecurityIo.isTrustedJsDelivrHost(host)
        ) {
            return true
        }
        val mirrorHost = mirrorPrefix?.let {
            runCatching { SecurityIo.normalizeHost(URI.create(it).host) }.getOrNull()
        }
        return mirrorHost != null && SecurityIo.isHostOrSubdomain(host, mirrorHost)
    }

    private fun httpGetBytes(urlStr: String, maxBytes: Int, mirrorPrefix: String? = null): ByteArray {
        SecurityIo.openHttpsWithRedirects(
            startUrl = urlStr,
            connectTimeoutMs = 4_000,
            readTimeoutMs = 6_000,
            accept = "*/*",
            userAgent = "TusiApp/1.0",
            allowedHost = { host -> isAllowedCommunityHost(host, mirrorPrefix) },
        ).use { resp ->
            val ct = resp.contentType.orEmpty().lowercase(Locale.ROOT)
            if ("text/html" in ct) throw IOException("返回异常页面")
            if (resp.contentLength > maxBytes.toLong()) throw IOException("文件过大")
            val stream = resp.inputStream ?: throw IOException("响应为空")
            return SecurityIo.readBytesLimited(stream, maxBytes)
        }
    }

    companion object {
        const val DEFAULT_ASSET_BASE_URL = "https://tusi.cc/community/"
        private const val GITHUB_RAW_BASE = "https://raw.githubusercontent.com/Brhiza/tusi-community/main/"
        private const val SUPPORTED_SCHEMA_VERSION = 1
        private const val MAX_INDEX_BYTES = 2 * 1024 * 1024
        private const val MAX_ICON_BYTES = 512 * 1024
        private const val MAX_ICON_CACHE_BYTES = 64L * 1024L * 1024L
        private const val MAX_DECODE_EDGE = 4096
        private const val MAX_DECODED_PIXELS = 4_096L * 4_096L
        private const val MAX_STYLES = 64
        private const val MAX_AUTHORS = 500
        private const val MAX_ICONS = 10_000
        private const val MAX_AUTHOR_NAME_LEN = 24
        private const val MAX_BIO_LEN = 60
        private const val MAX_NOTE_LEN = 80
        private const val MAX_APP_NAME_LEN = 40
        private val SAFE_ASSET_PATH_RE = Regex("^[a-z0-9][a-z0-9/_-]{0,120}\\.(webp|png)$")
        private val VALID_PACKAGE_RE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
        private val VALID_AUTHOR_ID_RE = Regex("^[a-z0-9][a-z0-9_-]{1,31}$")
        private val SHA256_LOWER_RE = Regex("^[a-f0-9]{64}$")
        internal fun buildCandidateUrls(
            relPath: String,
            mirrors: List<String>,
            fallbackAssetBaseUrl: String = DEFAULT_ASSET_BASE_URL,
        ): List<String> {
            val rawUrl = "$GITHUB_RAW_BASE$relPath"
            val validMirrors = mirrors.map { it.trim() }.filter { SecurityIo.isValidMirrorPrefix(it) }.distinct()
            val safeFallback = if (isValidAssetBaseUrl(fallbackAssetBaseUrl)) fallbackAssetBaseUrl else DEFAULT_ASSET_BASE_URL
            return buildList {
                for (prefix in validMirrors) add(prefix + rawUrl)
                add(rawUrl)
                add("$safeFallback$relPath")
                add("$DEFAULT_ASSET_BASE_URL$relPath")
                add("https://download.tusi.cc/community/$relPath")
            }.distinct()
        }

        fun isValidAssetBaseUrl(assetBaseUrl: String?): Boolean =
            assetBaseUrl == "https://tusi.cc/community/" ||
                assetBaseUrl == "https://download.tusi.cc/community/"

        fun isSafeRelativePath(path: String): Boolean {
            if (path.isEmpty() || path.length > 128) return false
            if (path.startsWith("/") || path.contains("..") || path.contains("//") || path.contains("\\")) {
                return false
            }
            if (path.any { SecurityIo.isForbiddenControlChar(it) }) return false
            return SAFE_ASSET_PATH_RE.matches(path)
        }

        private fun isValidPackageName(pkg: String): Boolean =
            pkg.length <= 128 && VALID_PACKAGE_RE.matches(pkg)

        private fun isValidAuthorId(id: String): Boolean =
            VALID_AUTHOR_ID_RE.matches(id)

        private fun isValidSha256(hex: String): Boolean =
            SHA256_LOWER_RE.matches(hex)

        private fun sha256Hex(bytes: ByteArray): String = SecurityIo.sha256Hex(bytes)

        fun parseCatalogJson(jsonText: String): CommunityCatalog {
            val doc = JSONObject(jsonText)
            val schemaVersion = doc.optInt("schemaVersion", SUPPORTED_SCHEMA_VERSION)
            if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                throw IllegalArgumentException("不支持的社区图库版本：$schemaVersion")
            }
            val updatedAt = SecurityIo.sanitizeDisplayText(doc.optString("updatedAt", ""), 40)
            val rawAssetBase = doc.optString("assetBaseUrl", DEFAULT_ASSET_BASE_URL).trim()
            val assetBase = if (isValidAssetBaseUrl(rawAssetBase)) rawAssetBase else DEFAULT_ASSET_BASE_URL

            val styles = LinkedHashMap<String, String>()
            val stylesObj = doc.optJSONObject("styles")
            if (stylesObj != null) {
                val keys = stylesObj.keys()
                while (keys.hasNext() && styles.size < MAX_STYLES) {
                    val k = keys.next().trim()
                    if (SecurityIo.isSafeComponentId(k)) {
                        val label = SecurityIo.sanitizeDisplayText(stylesObj.optString(k, k), 24).ifEmpty { k }
                        styles[k] = label
                    }
                }
            }

            val authors = LinkedHashMap<String, CommunityAuthor>()
            val authorsArr = doc.optJSONArray("authors")
            if (authorsArr != null) {
                val limit = minOf(authorsArr.length(), MAX_AUTHORS)
                for (i in 0 until limit) {
                    val o = authorsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (!isValidAuthorId(id)) continue
                    val avatar = o.optString("avatar", "").trim()
                    authors[id] = CommunityAuthor(
                        id = id,
                        name = SecurityIo.sanitizeDisplayText(o.optString("name", id), MAX_AUTHOR_NAME_LEN).ifEmpty { id },
                        avatarPath = if (isSafeRelativePath(avatar)) avatar else "",
                        bio = SecurityIo.sanitizeDisplayText(o.optString("bio", ""), MAX_BIO_LEN),
                    )
                }
            }

            val icons = ArrayList<CommunityIconEntry>()
            val iconsArr = doc.optJSONArray("icons")
            if (iconsArr != null) {
                val limit = minOf(iconsArr.length(), MAX_ICONS)
                for (i in 0 until limit) {
                    val o = iconsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    val style = o.optString("style", "").trim()
                    val iconPath = o.optString("iconPath", "").trim()
                    val authorId = o.optString("authorId", "").trim()
                    val pkg = o.optString("packageName", "").trim()
                    val sha = o.optString("sha256", "").trim().lowercase(Locale.ROOT)
                    if (
                        !SecurityIo.isSafeIdentifier(id) ||
                        !SecurityIo.isSafeComponentId(style) ||
                        !isSafeRelativePath(iconPath) ||
                        !isValidSha256(sha) ||
                        !isValidPackageName(pkg) ||
                        (authorId.isNotEmpty() && !isValidAuthorId(authorId))
                    ) {
                        continue
                    }
                    val author = authors[authorId]
                    val rawStyleLabel = styles[style] ?: SecurityIo.sanitizeDisplayText(o.optString("styleLabel", style), 24)
                    val appName = SecurityIo.sanitizeDisplayText(o.optString("appName", pkg), MAX_APP_NAME_LEN).ifEmpty { pkg }
                    val authorName = SecurityIo.sanitizeDisplayText(
                        o.optString("authorName", author?.name ?: authorId),
                        MAX_AUTHOR_NAME_LEN,
                    ).ifEmpty { "创作者" }
                    icons.add(
                        CommunityIconEntry(
                            id = id,
                            style = style,
                            styleLabel = rawStyleLabel.ifEmpty { style },
                            authorId = authorId,
                            authorName = authorName,
                            authorAvatar = author?.avatarPath.orEmpty(),
                            appName = appName,
                            packageName = pkg,
                            component = SecurityIo.sanitizeDisplayText(o.optString("component", ""), 160),
                            iconPath = iconPath,
                            approvedAt = SecurityIo.sanitizeDisplayText(o.optString("approvedAt", ""), 32),
                            popularity = o.optInt("popularity", 0).coerceAtLeast(0),
                            featured = o.optBoolean("featured", false),
                            note = SecurityIo.sanitizeDisplayText(o.optString("note", ""), MAX_NOTE_LEN),
                            sha256 = sha,
                        ),
                    )
                }
            }
            return CommunityCatalog(
                updatedAt = updatedAt,
                assetBaseUrl = assetBase,
                styles = styles,
                authors = authors,
                icons = icons,
            )
        }
    }
}
