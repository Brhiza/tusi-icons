package com.alice.tusi.updater

import android.content.Context
import com.alice.tusi.catalog.MirrorRouter
import com.alice.tusi.catalog.MirrorSource
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.catalog.SecurityIo
import com.alice.tusi.provider.ApkInstallProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class DownloadRoute(
    val label: String,
    val url: String,
    val allowedRedirectDomains: Set<String> = emptySet(),
    val routerKey: String? = null,
)

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val routeLabel: String,
) {
    val percent: Int
        get() = if (totalBytes <= 0L) 0 else ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
}

internal interface RouteStreamResponse : AutoCloseable {
    val contentLength: Long
    val contentType: String?
    val inputStream: InputStream
}

/**
 * Multi-route streaming APK downloader with strict HTTPS redirect validation,
 * ZIP magic header checking, SHA-256 verification, per-SHA locking, and atomic cache promotion.
 */
object ApkUpdateDownloader {
    private val GITHUB_RELEASE_APK_RE =
        Regex("^https://github\\.com/Brhiza/tusi-icons/releases/download/[\\w.-]+/[\\w.-]+\\.apk$")
    private val PRIMARY_APK_PATH_RE =
        Regex("^/apps/[a-z0-9][a-z0-9_-]{0,63}/android/[0-9A-Za-z._-]+/[A-Za-z0-9_][A-Za-z0-9_.-]*\\.apk$")
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val MAX_HARD_BYTES = 450L * 1024L * 1024L
    private const val EXTRA_ALLOWANCE_BYTES = 1024L * 1024L
    private const val PROGRESS_INTERVAL_MS = 100L
    private const val STALE_TEMP_AGE_MS = 30L * 60L * 1000L
    private const val STALE_APK_AGE_MS = 2L * 60L * 60L * 1000L
    private val shaLocks = ConcurrentHashMap<String, ReentrantLock>()

    private fun lockForSha(sha: String): ReentrantLock =
        shaLocks.computeIfAbsent(sha) { ReentrantLock() }

    private fun hostOf(urlStr: String): String =
        runCatching { SecurityIo.normalizeHost(URI.create(urlStr).host) }.getOrDefault("")

    private fun isValidPrimaryApkUrl(urlStr: String): Boolean {
        val clean = urlStr.trim()
        if (!SecurityIo.isTrustedHttpsUrl(clean) { it == "download.tusi.cc" }) return false
        return runCatching {
            val uri = URI.create(clean)
            val path = uri.rawPath.orEmpty()
            uri.rawQuery == null &&
                uri.rawFragment == null &&
                !path.contains("..") &&
                PRIMARY_APK_PATH_RE.matches(path)
        }.getOrDefault(false)
    }

    fun buildCandidateRoutes(
        artifact: RemoteArtifactInfo,
        mirrors: List<MirrorSource>,
    ): List<DownloadRoute> {
        val seen = LinkedHashSet<String>()
        val routes = ArrayList<DownloadRoute>()
        val validMirrorHosts = LinkedHashSet<String>()
        val validMirrors = mirrors.filter { mirror ->
            val prefix = mirror.prefix.trim()
            val ok = mirror.name.isNotBlank() && SecurityIo.isValidMirrorPrefix(prefix)
            if (ok) {
                hostOf(prefix).takeIf { it.isNotEmpty() }?.let { validMirrorHosts.add(it) }
            }
            ok
        }

        fun add(label: String, url: String, allowedDomains: Set<String>, routerKey: String? = null) {
            val clean = url.trim()
            if (SecurityIo.isTrustedHttpsUrl(clean) { h -> allowedDomains.any { SecurityIo.isHostOrSubdomain(h, it) } } &&
                seen.add(clean)
            ) {
                routes.add(DownloadRoute(label = label, url = clean, allowedRedirectDomains = allowedDomains, routerKey = routerKey))
            }
        }

        val fallback = artifact.fallbackUrl.trim()
        val hasValidGhFallback = GITHUB_RELEASE_APK_RE.matches(fallback) &&
            SecurityIo.isTrustedHttpsUrl(fallback) { it == "github.com" }
        if (hasValidGhFallback) {
            val mirrorAllow = validMirrorHosts + setOf("github.com", "githubusercontent.com")
            val orderedMirrors = MirrorRouter.shared.orderByHealth(validMirrors, { it.prefix.trim() })
            for (mirror in orderedMirrors) {
                val prefix = mirror.prefix.trim()
                add(mirror.name.trim(), prefix + fallback, mirrorAllow, routerKey = prefix)
            }
        }
        val primary = artifact.apkUrl.trim()
        if (isValidPrimaryApkUrl(primary)) {
            add("吐司加速", primary, setOf("download.tusi.cc", "tusi.cc"))
        }
        if (hasValidGhFallback) {
            add("GitHub 直链", fallback, setOf("github.com", "githubusercontent.com"), routerKey = MirrorRouter.DIRECT_RAW_KEY)
        }
        return routes
    }

    fun verifyFileSha256AndZipMagic(
        file: File,
        expectedSha256: String,
        expectedSize: Long,
    ): Boolean {
        val cleanSha = expectedSha256.trim().lowercase()
        if (!SecurityIo.isValidSha256Hex(cleanSha) || !file.isFile) return false
        val len = file.length()
        if (len < ZIP_MAGIC.size.toLong()) return false
        if (expectedSize > 0L && len != expectedSize) return false
        return runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val head = ByteArray(4)
                if (input.read(head) != 4 || !head.contentEquals(ZIP_MAGIC)) return false
                md.update(head)
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            bytesToHex(md.digest()) == cleanSha
        }.getOrDefault(false)
    }

    private fun cleanupExpiredUpdates(dir: File, keepSha256: String) {
        val keepName = "$keepSha256.apk"
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            if (name == ApkInstallProvider.CUSTOM_APK_NAME || name == keepName) return@forEach
            val age = now - file.lastModified()
            // Avoid deleting an APK or in-flight temp file that another installer/download may still read.
            if (name.endsWith(".part") && age >= STALE_TEMP_AGE_MS) {
                file.delete()
            } else if (ApkInstallProvider.isAllowedFileName(name) && age >= STALE_APK_AGE_MS) {
                file.delete()
            }
        }
    }

    suspend fun downloadVerifiedApk(
        context: Context,
        artifact: RemoteArtifactInfo,
        mirrors: List<MirrorSource>,
        cancelled: AtomicBoolean,
        onProgress: (DownloadProgress) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanSha = artifact.sha256.trim().lowercase()
            val targetFile = ApkInstallProvider.verifiedApkFile(context, cleanSha)
            val routes = buildCandidateRoutes(artifact, mirrors)
            if (routes.isEmpty()) {
                throw IOException("未找到可用的安全下载地址")
            }
            targetFile.parentFile?.let { cleanupExpiredUpdates(it, cleanSha) }
            downloadToVerifiedFile(
                targetFile = targetFile,
                expectedSha256 = cleanSha,
                expectedSize = artifact.apkSize,
                routes = routes,
                cancelled = cancelled,
                openStreamWithRoute = { route -> openHttpsStreamWithRedirects(route) },
                onProgress = onProgress,
            )
        }.onFailure { if (it is CancellationException) throw it }
    }

    internal fun downloadToVerifiedFile(
        targetFile: File,
        expectedSha256: String,
        expectedSize: Long,
        routes: List<DownloadRoute>,
        cancelled: AtomicBoolean,
        openStream: (String) -> RouteStreamResponse,
        onProgress: (DownloadProgress) -> Unit,
    ): File = downloadToVerifiedFile(
        targetFile = targetFile,
        expectedSha256 = expectedSha256,
        expectedSize = expectedSize,
        routes = routes,
        cancelled = cancelled,
        openStreamWithRoute = { route -> openStream(route.url) },
        onProgress = onProgress,
    )

    private fun downloadToVerifiedFile(
        targetFile: File,
        expectedSha256: String,
        expectedSize: Long,
        routes: List<DownloadRoute>,
        cancelled: AtomicBoolean,
        openStreamWithRoute: (DownloadRoute) -> RouteStreamResponse,
        onProgress: (DownloadProgress) -> Unit,
    ): File {
        val cleanSha = expectedSha256.trim().lowercase()
        if (!SecurityIo.isValidSha256Hex(cleanSha)) {
            throw IOException("安装包校验值无效")
        }
        return lockForSha(cleanSha).withLock {
            if (verifyFileSha256AndZipMagic(targetFile, cleanSha, expectedSize)) {
                val total = if (expectedSize > 0L) expectedSize else targetFile.length()
                targetFile.setLastModified(System.currentTimeMillis())
                onProgress(DownloadProgress(downloadedBytes = total, totalBytes = total, routeLabel = "本地缓存"))
                return@withLock targetFile
            }

            val maxAllowed = if (expectedSize > 0L) {
                minOf(MAX_HARD_BYTES, expectedSize + EXTRA_ALLOWANCE_BYTES)
            } else {
                MAX_HARD_BYTES
            }
            val parentDir = targetFile.parentFile ?: throw IOException("缓存目录无效")
            if (!parentDir.exists() && !parentDir.mkdirs()) {
                throw IOException("无法创建缓存目录")
            }

            var lastError: String? = null
            for (route in routes) {
                if (cancelled.get()) {
                    throw CancellationException("已取消下载")
                }
                val partFile = File.createTempFile(".${targetFile.name}.", ".part", parentDir)
                val startedAtMs = System.currentTimeMillis()
                try {
                    openStreamWithRoute(route).use { resp ->
                        val ct = resp.contentType?.lowercase().orEmpty()
                        if (ct.startsWith("text/html") || ct.startsWith("text/plain") || ct.startsWith("application/json")) {
                            throw IOException("返回内容非安装包")
                        }
                        if (resp.contentLength > maxAllowed) {
                            throw IOException("下载文件超出预期大小")
                        }
                        val total = when {
                            expectedSize > 0L -> expectedSize
                            resp.contentLength > 0L -> resp.contentLength
                            else -> 0L
                        }
                        val md = MessageDigest.getInstance("SHA-256")
                        var downloaded = 0L
                        var headerChecked = false
                        var headerBuf = ByteArray(0)
                        var lastEmit = 0L
                        val buf = ByteArray(32 * 1024)

                        onProgress(DownloadProgress(0L, total, route.label))
                        FileOutputStream(partFile).use { out ->
                            while (true) {
                                if (cancelled.get()) {
                                    throw CancellationException("已取消下载")
                                }
                                val n = resp.inputStream.read(buf)
                                if (n < 0) break
                                if (n == 0) continue
                                downloaded += n
                                if (downloaded > maxAllowed) {
                                    throw IOException("下载文件超出预期大小")
                                }
                                if (!headerChecked) {
                                    val combined = ByteArray(headerBuf.size + n)
                                    System.arraycopy(headerBuf, 0, combined, 0, headerBuf.size)
                                    System.arraycopy(buf, 0, combined, headerBuf.size, n)
                                    headerBuf = combined
                                    if (headerBuf.size >= 4) {
                                        if (
                                            headerBuf[0] != ZIP_MAGIC[0] ||
                                            headerBuf[1] != ZIP_MAGIC[1] ||
                                            headerBuf[2] != ZIP_MAGIC[2] ||
                                            headerBuf[3] != ZIP_MAGIC[3]
                                        ) {
                                            throw IOException("下载内容不是有效 APK 文件")
                                        }
                                        headerChecked = true
                                        headerBuf = ByteArray(0)
                                    }
                                }
                                md.update(buf, 0, n)
                                out.write(buf, 0, n)
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= PROGRESS_INTERVAL_MS || (total > 0L && downloaded >= total)) {
                                    lastEmit = now
                                    onProgress(DownloadProgress(downloaded, total, route.label))
                                }
                            }
                            out.flush()
                            runCatching { out.fd.sync() }
                        }
                        if (!headerChecked) {
                            throw IOException("下载内容为空或已截断")
                        }
                        if (expectedSize > 0L && downloaded != expectedSize) {
                            throw IOException("安装包大小校验不通过")
                        }
                        val actualSha = bytesToHex(md.digest())
                        if (actualSha != cleanSha) {
                            throw IOException("安装包 SHA-256 校验失败")
                        }
                        SecurityIo.atomicReplace(partFile, targetFile)
                        route.routerKey?.let { key ->
                            MirrorRouter.shared.recordSuccess(key, System.currentTimeMillis() - startedAtMs)
                        }
                        onProgress(DownloadProgress(downloaded, total.takeIf { it > 0L } ?: downloaded, route.label))
                        return@withLock targetFile
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    if (t is Error) throw t
                    val msg = t.message
                    if (route.routerKey != null && msg != "HTTP 404") {
                        MirrorRouter.shared.recordFailure(
                            route.routerKey,
                            rateLimited = msg?.contains("429") == true || msg?.contains("403") == true,
                        )
                    }
                    lastError = "${route.label}：${msg ?: "连接失败"}"
                } finally {
                    if (partFile.exists()) partFile.delete()
                }
            }
            throw IOException(lastError ?: "所有下载线路均不可用，请稍后重试或使用浏览器下载")
        }
    }

    private fun openHttpsStreamWithRedirects(route: DownloadRoute): RouteStreamResponse {
        val allowedDomains = if (route.allowedRedirectDomains.isNotEmpty()) {
            route.allowedRedirectDomains
        } else {
            val h = hostOf(route.url)
            if (h.isNotEmpty()) setOf(h) else emptySet()
        }
        val stream = SecurityIo.openHttpsWithRedirects(
            startUrl = route.url,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
            accept = "application/vnd.android.package-archive,application/octet-stream,*/*",
            userAgent = "ToastIconAssistant/1.0",
            allowedHost = { host -> allowedDomains.any { SecurityIo.isHostOrSubdomain(host, it) } },
        )
        if (stream.code != HttpURLConnection.HTTP_OK || stream.inputStream == null) {
            val code = stream.code
            stream.close()
            throw IOException("HTTP $code")
        }
        return object : RouteStreamResponse {
            override val contentLength: Long = stream.contentLength
            override val contentType: String? = stream.contentType
            override val inputStream: InputStream = stream.inputStream
            override fun close() = stream.close()
        }
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val hex = CharArray(bytes.size * 2)
        val digits = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }
}
