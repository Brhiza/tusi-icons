package com.alice.toast

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONException
import org.json.JSONObject

/**
 * Loads, caches, and ranks approved community-submitted icons and creators.
 * Online-first via Brhiza/tusi-community with dynamic mirror acceleration and tusi.cc fallback.
 */
class CommunityStore private constructor() {
    class Author(
        @JvmField val id: String,
        @JvmField val name: String,
        @JvmField val avatarPath: String,
        @JvmField val bio: String,
        @JvmField val joinedAt: String,
        featuredCount: Int,
        popularityScore: Int,
        avatarSha256: String?,
    ) {
        @JvmField val featuredCount = maxOf(0, featuredCount)
        @JvmField val popularityScore = maxOf(0, popularityScore)
        @JvmField val avatarSha256 = avatarSha256.takeIf(CommunityPolicy::isValidSha256).orEmpty()
    }

    class IconEntry(
        @JvmField val id: String,
        @JvmField val style: String,
        @JvmField val styleLabel: String,
        @JvmField val authorId: String,
        @JvmField val authorName: String,
        @JvmField val authorAvatar: String,
        @JvmField val appName: String,
        @JvmField val packageName: String,
        @JvmField val component: String,
        @JvmField val iconPath: String,
        @JvmField val approvedAt: String,
        popularity: Int,
        @JvmField val featured: Boolean,
        @JvmField val note: String,
        sha256: String?,
    ) {
        @JvmField val popularity = maxOf(0, popularity)
        @JvmField val sha256 = sha256.takeIf(CommunityPolicy::isValidSha256).orEmpty()

        fun searchBlob(): String =
            "$appName $packageName $component $authorName $styleLabel $note".lowercase(Locale.ROOT)
    }

    class Catalog(
        @JvmField val schemaVersion: Int,
        updatedAt: String?,
        rawBaseUrl: String?,
        assetBaseUrl: String?,
        mirrors: List<UpdatePolicy.Source>,
        styles: Map<String, String>,
        authors: Map<String, Author>,
        icons: List<IconEntry>,
        @JvmField val fromRemote: Boolean,
    ) {
        @JvmField val updatedAt = updatedAt.orEmpty()
        @JvmField val rawBaseUrl = rawBaseUrl.takeIf(CommunityPolicy::isValidRawBaseUrl)
            ?: CommunityPolicy.DEFAULT_RAW_BASE_URL
        @JvmField val assetBaseUrl = assetBaseUrl.takeIf(CommunityPolicy::isValidAssetBaseUrl)
            ?: CommunityPolicy.ASSET_BASE_URL
        @JvmField val mirrors: List<UpdatePolicy.Source> = Collections.unmodifiableList(ArrayList(mirrors))
        @JvmField val styles: Map<String, String> = Collections.unmodifiableMap(LinkedHashMap(styles))
        @JvmField val authors: Map<String, Author> = Collections.unmodifiableMap(LinkedHashMap(authors))
        @JvmField val icons: List<IconEntry> = Collections.unmodifiableList(ArrayList(icons))
        @JvmField val assetShaByPath: Map<String, String>

        init {
            val shaMap = LinkedHashMap<String, String>()
            for (author in authors.values) {
                if (author.avatarPath.isNotEmpty() && author.avatarSha256.isNotEmpty()) {
                    shaMap[author.avatarPath] = author.avatarSha256
                }
            }
            for (icon in icons) {
                if (icon.iconPath.isNotEmpty() && icon.sha256.isNotEmpty()) {
                    shaMap[icon.iconPath] = icon.sha256
                }
            }
            assetShaByPath = Collections.unmodifiableMap(shaMap)
        }

        companion object {
            @JvmField
            val EMPTY = Catalog(
                CommunityPolicy.SCHEMA_VERSION,
                "",
                CommunityPolicy.DEFAULT_RAW_BASE_URL,
                CommunityPolicy.ASSET_BASE_URL,
                emptyList(),
                emptyMap(),
                emptyMap(),
                emptyList(),
                false,
            )
        }
    }

    class RefreshResult(
        @JvmField val catalog: Catalog,
        @JvmField val updated: Boolean,
        @JvmField val noRemoteData: Boolean,
        @JvmField val message: String,
    )

    companion object {
        private const val SYNC_PREFS = "community_sync"
        private const val KEY_HAS_SYNCED = "has_synced_once"
        private const val KEY_LAST_SYNC_MS = "last_sync_ms"
        private const val AUTO_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L
        private const val BAD_MIRROR_TTL_MS = 3L * 60L * 1000L
        private const val MEMORY_CACHE_MAX_KB = 8 * 1024

        @Volatile private var activeCatalog = Catalog.EMPTY
        @Volatile private var preferredMirrorKey = ""
        private val BAD_MIRROR_UNTIL_MS = ConcurrentHashMap<String, Long>()
        private val BITMAP_CACHE = object : LruCache<String, Bitmap>(MEMORY_CACHE_MAX_KB) {
            override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount / 1024)
        }

        private fun syncPrefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences(SYNC_PREFS, Context.MODE_PRIVATE)

        @JvmStatic
        fun hasSyncedOnce(ctx: Context): Boolean = syncPrefs(ctx).getBoolean(KEY_HAS_SYNCED, false)

        @JvmStatic
        fun isAutoRefreshDue(ctx: Context): Boolean {
            val prefs = syncPrefs(ctx)
            if (!prefs.getBoolean(KEY_HAS_SYNCED, false)) return false
            val last = prefs.getLong(KEY_LAST_SYNC_MS, 0L)
            val now = System.currentTimeMillis()
            return last <= 0L || now < last || now - last >= AUTO_REFRESH_INTERVAL_MS
        }

        @JvmStatic
        fun rootDir(ctx: Context): File = File(ctx.filesDir, "community")

        private fun cachedIndexFile(ctx: Context): File = File(rootDir(ctx), "index.json")

        private fun cachedAssetFile(ctx: Context, relPath: String): File =
            File(File(rootDir(ctx), "cache"), relPath)

        @JvmStatic
        fun loadLocal(ctx: Context): Catalog {
            val resolved = loadCached(ctx) ?: loadBundled(ctx) ?: Catalog.EMPTY
            activeCatalog = resolved
            return resolved
        }

        private fun loadBundled(ctx: Context): Catalog? {
            return try {
                ctx.assets.open("community/index.json").use { input ->
                    val data = readLimited(input, CommunityPolicy.MAX_INDEX_BYTES)
                    parseCatalog(data.toString(Charsets.UTF_8), false)
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun loadCached(ctx: Context): Catalog? {
            val file = cachedIndexFile(ctx)
            if (!file.isFile || file.length() > CommunityPolicy.MAX_INDEX_BYTES) return null
            return try {
                FileInputStream(file).use { input ->
                    val data = readLimited(input, CommunityPolicy.MAX_INDEX_BYTES)
                    parseCatalog(data.toString(Charsets.UTF_8), true)
                }
            } catch (_: Exception) {
                null
            }
        }

        @JvmStatic
        fun refreshFromRemote(ctx: Context): RefreshResult {
            val current = loadLocal(ctx)
            var saw404 = false
            var sawOtherFailure = false
            for (endpoint in CommunityPolicy.INDEX_ENDPOINTS) {
                var conn: HttpURLConnection? = null
                try {
                    conn = URL(endpoint).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.useCaches = false
                    conn.connectTimeout = 6000
                    conn.readTimeout = 8000
                    conn.setRequestProperty("Accept", "application/json")
                    val status = conn.responseCode
                    if (status == 404) {
                        saw404 = true
                        continue
                    }
                    val contentType = conn.contentType
                    if (status != 200 || contentType == null ||
                        !contentType.lowercase(Locale.ROOT).startsWith("application/json")
                    ) {
                        sawOtherFailure = true
                        continue
                    }
                    val body = conn.inputStream.use { readLimited(it, CommunityPolicy.MAX_INDEX_BYTES) }
                    val remote = parseCatalog(body.toString(Charsets.UTF_8), true)
                    if (remote == null) {
                        sawOtherFailure = true
                        continue
                    }
                    writeAtomic(cachedIndexFile(ctx), body)
                    if (remote.updatedAt != current.updatedAt) BITMAP_CACHE.evictAll()
                    activeCatalog = remote
                    clearBadMirrors()
                    syncPrefs(ctx).edit()
                        .putBoolean(KEY_HAS_SYNCED, true)
                        .putLong(KEY_LAST_SYNC_MS, System.currentTimeMillis())
                        .apply()
                    val message = if (remote.icons.isEmpty()) {
                        "已同步最新列表（暂无审核收录图标）"
                    } else {
                        "已同步 ${remote.icons.size} 枚社区图标"
                    }
                    return RefreshResult(remote, true, false, message)
                } catch (_: Exception) {
                    sawOtherFailure = true
                } finally {
                    conn?.disconnect()
                }
            }
            return if (saw404 && !sawOtherFailure) {
                RefreshResult(current, false, true, "线上社区列表尚未发布，当前展示本地收录")
            } else {
                RefreshResult(current, false, false, "同步失败，请检查网络或稍后重试")
            }
        }

        @JvmStatic
        fun parseCatalog(jsonText: String?, fromRemote: Boolean): Catalog? {
            if (jsonText == null || jsonText.trim { it <= ' ' }.isEmpty()) return null
            return try {
                val doc = JSONObject(jsonText)
                if (doc.optInt("schemaVersion", 0) != CommunityPolicy.SCHEMA_VERSION) return null
                val updatedAt = CommunityPolicy.sanitizeText(doc.optString("updatedAt", ""), 40)
                val rawBaseUrl = doc.trimmedString("rawBaseUrl")
                val assetBaseUrl = doc.trimmedString("assetBaseUrl")

                val mirrors = ArrayList<UpdatePolicy.Source>()
                val mirrorsArr = doc.optJSONArray("mirrors")
                if (mirrorsArr != null) {
                    for (i in 0 until mirrorsArr.length()) {
                        val mirror = mirrorsArr.optJSONObject(i) ?: continue
                        val name = CommunityPolicy.sanitizeText(mirror.optString("name", ""), 32)
                        val prefix = mirror.trimmedString("prefix")
                        if (name.isNotEmpty() && UpdatePolicy.validMirrorPrefix(prefix)) {
                            mirrors.add(UpdatePolicy.Source(name, prefix, true))
                        }
                    }
                }

                val styles = LinkedHashMap<String, String>()
                val stylesObj = doc.optJSONObject("styles")
                val names = stylesObj?.names()
                if (stylesObj != null && names != null) {
                    for (i in 0 until names.length()) {
                        val key = names.optString(i, "")
                        if (key.isEmpty()) continue
                        val label = CommunityPolicy.sanitizeText(stylesObj.optString(key, key), 24)
                        styles[key] = label.ifEmpty { key }
                    }
                }

                val authors = LinkedHashMap<String, Author>()
                val authorsArr = doc.optJSONArray("authors")
                if (authorsArr != null) {
                    for (i in 0 until authorsArr.length()) {
                        val author = authorsArr.optJSONObject(i) ?: continue
                        val id = author.trimmedString("id")
                        if (!CommunityPolicy.isValidAuthorId(id)) continue
                        val name = CommunityPolicy.sanitizeAuthorName(author.optString("name", "")).ifEmpty { id }
                        val avatar = author.trimmedString("avatar")
                            .takeIf(CommunityPolicy::isSafeRelativeAssetPath).orEmpty()
                        val bio = CommunityPolicy.sanitizeBio(author.optString("bio", ""))
                        val joinedAt = CommunityPolicy.sanitizeText(author.optString("joinedAt", ""), 32)
                        val featured = author.optInt("featuredCount", 0)
                        val popularity = author.optInt("popularityScore", 0)
                        val avatarSha = author.trimmedString("avatarSha256").lowercase(Locale.ROOT)
                        authors[id] = Author(id, name, avatar, bio, joinedAt, featured, popularity, avatarSha)
                    }
                }

                val icons = ArrayList<IconEntry>()
                val iconsArr = doc.optJSONArray("icons")
                if (iconsArr != null) {
                    for (i in 0 until iconsArr.length()) {
                        val icon = iconsArr.optJSONObject(i) ?: continue
                        val id = icon.trimmedString("id")
                        val style = icon.trimmedString("style")
                        val authorId = icon.trimmedString("authorId")
                        val appName = CommunityPolicy.sanitizeAppName(icon.optString("appName", ""))
                        val pkg = icon.trimmedString("packageName")
                        val comp = icon.trimmedString("component")
                        val iconPath = icon.trimmedString("iconPath")
                        if (id.isEmpty() || style.isEmpty() || !CommunityPolicy.isSafeRelativeAssetPath(iconPath)) {
                            continue
                        }
                        val author = authors[authorId]
                        val authorName = CommunityPolicy.sanitizeAuthorName(
                            icon.optString("authorName", author?.name ?: authorId),
                        ).ifEmpty { "创作者" }
                        val authorAvatar = author?.avatarPath.orEmpty()
                        val styleLabel = styles[style]
                            ?: CommunityPolicy.sanitizeText(icon.optString("styleLabel", style), 24)
                        val approvedAt = CommunityPolicy.sanitizeText(icon.optString("approvedAt", ""), 32)
                        val popularity = icon.optInt("popularity", 0)
                        val featured = icon.optBoolean("featured", false)
                        val note = CommunityPolicy.sanitizeNote(icon.optString("note", ""))
                        val sha256 = icon.trimmedString("sha256").lowercase(Locale.ROOT)
                        icons.add(
                            IconEntry(
                                id, style, styleLabel, authorId, authorName, authorAvatar,
                                appName.ifEmpty { pkg }, pkg, comp, iconPath, approvedAt,
                                popularity, featured, note, sha256,
                            ),
                        )
                    }
                }
                Catalog(
                    CommunityPolicy.SCHEMA_VERSION, updatedAt, rawBaseUrl, assetBaseUrl,
                    mirrors, styles, authors, icons, fromRemote,
                )
            } catch (_: JSONException) {
                null
            }
        }

        private fun JSONObject.trimmedString(name: String): String = optString(name, "").trim { it <= ' ' }

        @JvmStatic
        fun buildLeaderboard(
            catalog: Catalog?,
            styleFilterOrNull: String?,
            mode: CommunityPolicy.RankMode?,
        ): List<CommunityPolicy.AuthorRank> {
            if (catalog == null || catalog.icons.isEmpty()) return Collections.emptyList()
            val byAuthor = LinkedHashMap<String, MutableList<IconEntry>>()
            for (icon in catalog.icons) {
                if (styleFilterOrNull != null && styleFilterOrNull != icon.style) continue
                byAuthor.getOrPut(icon.authorId) { ArrayList() }.add(icon)
            }
            val ranks = ArrayList<CommunityPolicy.AuthorRank>(byAuthor.size)
            for ((authorId, icons) in byAuthor) {
                val meta = catalog.authors[authorId]
                val name = meta?.name ?: icons[0].authorName
                val avatar = meta?.avatarPath ?: icons[0].authorAvatar
                val bio = meta?.bio.orEmpty()
                val styles = HashSet<String>()
                var popularity = 0
                var featured = 0
                var latest = ""
                for (icon in icons) {
                    styles.add(icon.style)
                    popularity += icon.popularity
                    if (icon.featured) featured++
                    if (icon.approvedAt > latest) latest = icon.approvedAt
                }
                if (styleFilterOrNull == null && meta != null && meta.popularityScore > popularity) {
                    popularity = meta.popularityScore
                }
                ranks.add(
                    CommunityPolicy.AuthorRank(
                        authorId, name, avatar, bio, icons.size, styles.size, popularity, featured, latest,
                    ),
                )
            }
            return CommunityPolicy.rankAuthors(ranks, mode)
        }

        @JvmStatic
        fun loadBitmap(ctx: Context?, relPath: String?, targetPx: Int): Bitmap? {
            if (relPath == null || !CommunityPolicy.isSafeRelativeAssetPath(relPath)) return null
            val clamped = targetPx.coerceIn(48, 384)
            val cacheKey = "$relPath@$clamped"
            val cached = BITMAP_CACHE.get(cacheKey)
            if (cached != null && !cached.isRecycled) return cached
            val data = loadAssetBytes(ctx!!, relPath, true) ?: return null
            if (data.isEmpty()) return null
            val decoded = decodeScaled(data, clamped)
            if (decoded != null) BITMAP_CACHE.put(cacheKey, decoded)
            return decoded
        }

        @JvmStatic
        fun loadFullBitmap(ctx: Context?, relPath: String?): Bitmap? {
            if (relPath == null || !CommunityPolicy.isSafeRelativeAssetPath(relPath)) return null
            val data = loadAssetBytes(ctx!!, relPath, true) ?: return null
            if (data.isEmpty()) return null
            return decodeScaled(data, 384)
        }

        private fun loadAssetBytes(ctx: Context, relPath: String, allowRemote: Boolean): ByteArray? {
            val catalog = activeCatalog
            val expectedSha = catalog.assetShaByPath[relPath].takeIf(CommunityPolicy::isValidSha256).orEmpty()
            val disk = cachedAssetFile(ctx, relPath)
            if (disk.isFile && disk.length() > 0 && disk.length() <= CommunityPolicy.MAX_REMOTE_IMAGE_BYTES) {
                try {
                    FileInputStream(disk).use { input ->
                        val cached = readLimited(input, CommunityPolicy.MAX_REMOTE_IMAGE_BYTES)
                        if (expectedSha.isEmpty() || matchesSha256(cached, expectedSha)) return cached
                        disk.delete()
                    }
                } catch (_: IOException) {
                }
            }
            try {
                ctx.assets.open("community/$relPath").use { input ->
                    val bundled = readLimited(input, CommunityPolicy.MAX_REMOTE_IMAGE_BYTES)
                    if (expectedSha.isEmpty() || matchesSha256(bundled, expectedSha)) return bundled
                }
            } catch (_: IOException) {
            }
            if (!allowRemote) return null

            val candidates = orderCandidates(
                CommunityPolicy.candidateAssetSources(relPath, catalog.rawBaseUrl, catalog.assetBaseUrl, catalog.mirrors),
            )
            for (source in candidates) {
                val key = CommunityPolicy.mirrorKey(source)
                val data = fetchSourceBytes(source)
                if (data != null && data.isNotEmpty() && decodeBoundsValid(data) &&
                    (expectedSha.isEmpty() || matchesSha256(data, expectedSha))
                ) {
                    if (key.isNotEmpty()) {
                        preferredMirrorKey = key
                        BAD_MIRROR_UNTIL_MS.remove(key)
                    }
                    try {
                        writeAtomic(disk, data)
                    } catch (_: IOException) {
                    }
                    return data
                }
                if (key.isNotEmpty()) BAD_MIRROR_UNTIL_MS[key] = System.currentTimeMillis() + BAD_MIRROR_TTL_MS
            }
            return null
        }

        private fun orderCandidates(candidates: List<UpdatePolicy.Source>): List<UpdatePolicy.Source> {
            if (candidates.size <= 1) return candidates
            val now = System.currentTimeMillis()
            val preferred = preferredMirrorKey
            val best = ArrayList<UpdatePolicy.Source>()
            val healthy = ArrayList<UpdatePolicy.Source>()
            val cooled = ArrayList<UpdatePolicy.Source>()
            for (source in candidates) {
                val key = CommunityPolicy.mirrorKey(source)
                val until = if (key.isEmpty()) null else BAD_MIRROR_UNTIL_MS[key]
                if (until != null && until > now) {
                    cooled.add(source)
                } else {
                    if (until != null) BAD_MIRROR_UNTIL_MS.remove(key)
                    if (preferred.isNotEmpty() && preferred == key) {
                        best.add(source)
                    } else {
                        healthy.add(source)
                    }
                }
            }
            return ArrayList<UpdatePolicy.Source>(candidates.size).apply {
                addAll(best)
                addAll(healthy)
                addAll(cooled)
            }
        }

        private fun fetchSourceBytes(source: UpdatePolicy.Source): ByteArray? {
            var current = source.url
            for (hop in 0..3) {
                var conn: HttpURLConnection? = null
                try {
                    conn = URL(current).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 4000
                    conn.readTimeout = 6000
                    val status = conn.responseCode
                    if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                        if (!source.allowRedirect || hop == 3) return null
                        current = UpdatePolicy.resolveSafeRedirect(current, conn.getHeaderField("Location"), false)
                            ?: return null
                        continue
                    }
                    if (status != 200) return null
                    val contentType = conn.contentType
                    if (contentType != null && contentType.lowercase(Locale.ROOT).contains("text/html")) return null
                    return conn.inputStream.use { readLimited(it, CommunityPolicy.MAX_REMOTE_IMAGE_BYTES) }
                } catch (_: Exception) {
                    return null
                } finally {
                    conn?.disconnect()
                }
            }
            return null
        }

        private fun matchesSha256(data: ByteArray, expectedHex: String): Boolean {
            return try {
                val digest = MessageDigest.getInstance("SHA-256").digest(data)
                val out = CharArray(digest.size * 2)
                val hex = "0123456789abcdef"
                for (i in digest.indices) {
                    val value = digest[i].toInt() and 0xff
                    out[i * 2] = hex[value ushr 4]
                    out[i * 2 + 1] = hex[value and 0x0f]
                }
                expectedHex == out.concatToString()
            } catch (_: NoSuchAlgorithmException) {
                false
            }
        }

        private fun clearBadMirrors() {
            BAD_MIRROR_UNTIL_MS.clear()
        }

        private fun decodeBoundsValid(data: ByteArray): Boolean {
            val options = BitmapFactory.Options()
            options.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(data, 0, data.size, options)
            return options.outWidth in 1..2048 && options.outHeight in 1..2048
        }

        private fun decodeScaled(data: ByteArray, maxEdge: Int): Bitmap? {
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) {
                sample *= 2
            }
            val options = BitmapFactory.Options()
            options.inSampleSize = sample
            options.inPreferredConfig = Bitmap.Config.ARGB_8888
            val raw = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
            val longest = maxOf(raw.width, raw.height)
            if (longest > maxEdge) {
                val scale = maxEdge.toFloat() / longest
                val width = maxOf(1, Math.round(raw.width * scale))
                val height = maxOf(1, Math.round(raw.height * scale))
                val scaled = Bitmap.createScaledBitmap(raw, width, height, true)
                if (scaled !== raw) raw.recycle()
                return scaled
            }
            return raw
        }

        @Throws(IOException::class)
        private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                if (out.size() + count > maxBytes) throw IOException("数据超出上限")
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        }

        @Throws(IOException::class)
        private fun writeAtomic(target: File, data: ByteArray) {
            val parent = target.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
                throw IOException("无法创建缓存目录")
            }
            val tmp = File(parent, "${target.name}.tmp")
            FileOutputStream(tmp).use { it.write(data) }
            if (target.exists() && !target.delete()) {
                tmp.delete()
                throw IOException("无法更新缓存文件")
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("无法替换缓存文件")
            }
        }

        @JvmStatic
        fun clearMemoryCache() {
            BITMAP_CACHE.evictAll()
        }
    }
}
