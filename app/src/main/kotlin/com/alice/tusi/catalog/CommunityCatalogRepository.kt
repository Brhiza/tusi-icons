package com.alice.tusi.catalog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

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
 * (with download.tusi.cc and GitHub raw fallback). Strict relative-path sanitization.
 */
class CommunityCatalogRepository(
    context: Context? = null,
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

    fun loadCachedCatalog(): CommunityCatalog {
        val f = indexFile ?: return CommunityCatalog.EMPTY
        if (!f.isFile || f.length() > MAX_INDEX_BYTES) return CommunityCatalog.EMPTY
        val parsed = runCatching {
            parseCatalogJson(f.readText(StandardCharsets.UTF_8))
        }.getOrNull()
        if (parsed != null) {
            activeBaseUrl = parsed.assetBaseUrl
            return parsed
        }
        return CommunityCatalog.EMPTY
    }

    suspend fun fetchCatalog(forceRefresh: Boolean = true): Result<CommunityCatalog> = withContext(Dispatchers.IO) {
        val cached = loadCachedCatalog()
        if (!forceRefresh && cached.icons.isNotEmpty()) return@withContext Result.success(cached)

        var lastErr: Throwable? = null
        for (url in INDEX_URLS) {
            val res = runCatching {
                val body = httpGetBytes(url, MAX_INDEX_BYTES)
                val parsed = parseCatalogJson(String(body, StandardCharsets.UTF_8))
                indexFile?.let { file ->
                    val tmp = File(file.parentFile, "${file.name}.tmp")
                    tmp.writeBytes(body)
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                }
                activeBaseUrl = parsed.assetBaseUrl
                parsed
            }
            if (res.isSuccess) return@withContext res
            lastErr = res.exceptionOrNull()
        }
        if (cached.icons.isNotEmpty()) Result.success(cached)
        else Result.failure(lastErr ?: IllegalStateException("社区图库暂不可用"))
    }

    suspend fun loadIconBytes(entry: CommunityIconEntry): ByteArray? = withContext(Dispatchers.IO) {
        if (!isSafeRelativePath(entry.iconPath)) return@withContext null
        val cacheFile = iconCacheFile(entry.iconPath)
        if (cacheFile != null && cacheFile.isFile && cacheFile.length() in 32..MAX_ICON_BYTES) {
            return@withContext runCatching { cacheFile.readBytes() }.getOrNull()
        }
        val candidates = buildAssetUrls(entry.iconPath)
        for (url in candidates) {
            val bytes = runCatching { httpGetBytes(url, MAX_ICON_BYTES) }.getOrNull() ?: continue
            if (entry.sha256.isNotEmpty() && !sha256Hex(bytes).equals(entry.sha256, ignoreCase = true)) {
                continue
            }
            cacheFile?.let { f ->
                runCatching {
                    f.parentFile?.mkdirs()
                    f.writeBytes(bytes)
                }
            }
            return@withContext bytes
        }
        null
    }

    suspend fun loadIconBitmap(entry: CommunityIconEntry, maxPx: Int = 160): Bitmap? = withContext(Dispatchers.IO) {
        val memKey = "${entry.iconPath}@$maxPx"
        memoryCache.get(memKey)?.let { if (!it.isRecycled) return@withContext it }
        val bytes = loadIconBytes(entry) ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) {
            sample *= 2
        }
        val bmp = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return@withContext null
        memoryCache.put(memKey, bmp)
        bmp
    }

    private fun iconCacheFile(relPath: String): File? {
        val dir = iconCacheDir ?: return null
        val key = sha256Hex(relPath.toByteArray(StandardCharsets.UTF_8)).take(24)
        return File(dir, "$key.img")
    }

    private fun buildAssetUrls(relPath: String): List<String> {
        val clean = relPath.trimStart('/')
        return listOf(
            "${activeBaseUrl.trimEnd('/')}/$clean",
            "${DEFAULT_ASSET_BASE_URL.trimEnd('/')}/$clean",
            "https://download.tusi.cc/community/$clean",
            "https://raw.githubusercontent.com/Brhiza/tusi-community/main/$clean",
        ).distinct()
    }

    private fun httpGetBytes(urlStr: String, maxBytes: Int): ByteArray {
        val url = URL(urlStr)
        require(url.protocol == "https") { "仅支持 HTTPS" }
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "TusiApp/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val ct = conn.contentType.orEmpty().lowercase()
            if ("text/html" in ct) throw IllegalStateException("返回异常页面")
            conn.inputStream.use { ins ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    if (out.size() + n > maxBytes) throw IllegalStateException("文件过大")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val DEFAULT_ASSET_BASE_URL = "https://tusi.cc/community/"
        private const val MAX_INDEX_BYTES = 2 * 1024 * 1024
        private const val MAX_ICON_BYTES = 1024 * 1024
        private val INDEX_URLS = listOf(
            "https://tusi.cc/community/index.json",
            "https://download.tusi.cc/community/index.json",
            "https://raw.githubusercontent.com/Brhiza/tusi-community/main/index.json",
        )

        fun isSafeRelativePath(path: String): Boolean {
            if (path.isBlank()) return false
            if (path.startsWith("/") || path.startsWith("\\")) return false
            if (path.contains("..") || path.contains("\\") || path.contains(":")) return false
            return true
        }

        private fun isValidSha256(hex: String): Boolean =
            hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = "0123456789abcdef".toCharArray()
            val out = CharArray(digest.size * 2)
            for (i in digest.indices) {
                val v = digest[i].toInt() and 0xFF
                out[i * 2] = hex[v ushr 4]
                out[i * 2 + 1] = hex[v and 0x0F]
            }
            return String(out)
        }

        fun parseCatalogJson(jsonText: String): CommunityCatalog {
            val doc = JSONObject(jsonText)
            val updatedAt = doc.optString("updatedAt", "").trim().take(40)
            val rawAssetBase = doc.optString("assetBaseUrl", DEFAULT_ASSET_BASE_URL).trim()
            val assetBase = if (rawAssetBase.startsWith("https://")) rawAssetBase else DEFAULT_ASSET_BASE_URL

            val styles = LinkedHashMap<String, String>()
            val stylesObj = doc.optJSONObject("styles")
            if (stylesObj != null) {
                val keys = stylesObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next().trim()
                    if (k.isNotEmpty()) styles[k] = stylesObj.optString(k, k).trim().ifEmpty { k }
                }
            }

            val authors = LinkedHashMap<String, CommunityAuthor>()
            val authorsArr = doc.optJSONArray("authors")
            if (authorsArr != null) {
                for (i in 0 until authorsArr.length()) {
                    val o = authorsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    val avatar = o.optString("avatar", "").trim()
                    authors[id] = CommunityAuthor(
                        id = id,
                        name = o.optString("name", id).trim().ifEmpty { id },
                        avatarPath = if (isSafeRelativePath(avatar)) avatar else "",
                        bio = o.optString("bio", "").trim().take(120),
                    )
                }
            }

            val icons = ArrayList<CommunityIconEntry>()
            val iconsArr = doc.optJSONArray("icons")
            if (iconsArr != null) {
                for (i in 0 until iconsArr.length()) {
                    val o = iconsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    val style = o.optString("style", "").trim()
                    val iconPath = o.optString("iconPath", "").trim()
                    if (id.isEmpty() || style.isEmpty() || !isSafeRelativePath(iconPath)) continue
                    val authorId = o.optString("authorId", "").trim()
                    val author = authors[authorId]
                    val pkg = o.optString("packageName", "").trim()
                    val sha = o.optString("sha256", "").trim().lowercase()
                    icons.add(
                        CommunityIconEntry(
                            id = id,
                            style = style,
                            styleLabel = styles[style] ?: o.optString("styleLabel", style).trim().ifEmpty { style },
                            authorId = authorId,
                            authorName = o.optString("authorName", author?.name ?: authorId).trim().ifEmpty { "创作者" },
                            authorAvatar = author?.avatarPath.orEmpty(),
                            appName = o.optString("appName", pkg).trim().ifEmpty { pkg },
                            packageName = pkg,
                            component = o.optString("component", "").trim(),
                            iconPath = iconPath,
                            approvedAt = o.optString("approvedAt", "").trim().take(32),
                            popularity = o.optInt("popularity", 0).coerceAtLeast(0),
                            featured = o.optBoolean("featured", false),
                            note = o.optString("note", "").trim().take(160),
                            sha256 = if (isValidSha256(sha)) sha else "",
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
