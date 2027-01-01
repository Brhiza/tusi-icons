package com.alice.tusi.updater

import android.content.Context
import com.alice.tusi.catalog.MirrorSource
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.provider.ApkInstallProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

data class DownloadRoute(
    val label: String,
    val url: String,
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
 * ZIP magic header checking, SHA-256 verification, and atomic cache promotion.
 */
object ApkUpdateDownloader {
    private val GITHUB_RELEASE_APK_RE =
        Regex("^https://github\\.com/Brhiza/tusi-icons/releases/download/[\\w.-]+/[\\w.-]+\\.apk$")
    private val MIRROR_PREFIX_RE = Regex("^https://[a-z0-9.-]+/$")
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val MAX_REDIRECTS = 5
    private const val MAX_HARD_BYTES = 450L * 1024L * 1024L
    private const val EXTRA_ALLOWANCE_BYTES = 1024L * 1024L
    private const val PROGRESS_INTERVAL_MS = 100L

    fun buildCandidateRoutes(
        artifact: RemoteArtifactInfo,
        mirrors: List<MirrorSource>,
    ): List<DownloadRoute> {
        val seen = LinkedHashSet<String>()
        val routes = ArrayList<DownloadRoute>()
        fun add(label: String, url: String) {
            val clean = url.trim()
            if (clean.startsWith("https://") && seen.add(clean)) {
                routes.add(DownloadRoute(label = label, url = clean))
            }
        }

        val fallback = artifact.fallbackUrl.trim()
        val hasValidGhFallback = GITHUB_RELEASE_APK_RE.matches(fallback)
        if (hasValidGhFallback) {
            for (mirror in mirrors) {
                val prefix = mirror.prefix.trim()
                if (mirror.name.isNotBlank() && MIRROR_PREFIX_RE.matches(prefix)) {
                    add(mirror.name.trim(), prefix + fallback)
                }
            }
        }
        val primary = artifact.apkUrl.trim()
        if (primary.startsWith("https://download.tusi.cc/")) {
            add("吐司加速", primary)
        }
        if (hasValidGhFallback) {
            add("GitHub 直链", fallback)
        }
        return routes
    }

    fun verifyFileSha256AndZipMagic(
        file: File,
        expectedSha256: String,
        expectedSize: Long,
    ): Boolean {
        val cleanSha = expectedSha256.trim().lowercase()
        if (cleanSha.length != 64 || !file.isFile) return false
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
            if (!verifyFileSha256AndZipMagic(targetFile, cleanSha, artifact.apkSize)) {
                ApkInstallProvider.cleanupStaleVerifiedApks(context, keepSha256 = null)
            } else {
                ApkInstallProvider.cleanupStaleVerifiedApks(context, keepSha256 = cleanSha)
            }
            downloadToVerifiedFile(
                targetFile = targetFile,
                expectedSha256 = cleanSha,
                expectedSize = artifact.apkSize,
                routes = routes,
                cancelled = cancelled,
                openStream = ::openHttpsStreamWithRedirects,
                onProgress = onProgress,
            )
        }
    }

    internal fun downloadToVerifiedFile(
        targetFile: File,
        expectedSha256: String,
        expectedSize: Long,
        routes: List<DownloadRoute>,
        cancelled: AtomicBoolean,
        openStream: (String) -> RouteStreamResponse,
        onProgress: (DownloadProgress) -> Unit,
    ): File {
        val cleanSha = expectedSha256.trim().lowercase()
        if (verifyFileSha256AndZipMagic(targetFile, cleanSha, expectedSize)) {
            val total = if (expectedSize > 0L) expectedSize else targetFile.length()
            onProgress(DownloadProgress(downloadedBytes = total, totalBytes = total, routeLabel = "本地缓存"))
            return targetFile
        }

        val maxAllowed = if (expectedSize > 0L) {
            minOf(MAX_HARD_BYTES, expectedSize + EXTRA_ALLOWANCE_BYTES)
        } else {
            MAX_HARD_BYTES
        }
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        targetFile.parentFile?.mkdirs()

        var lastError: String? = null
        for (route in routes) {
            if (cancelled.get()) {
                partFile.delete()
                throw CancellationException("已取消下载")
            }
            partFile.delete()
            try {
                openStream(route.url).use { resp ->
                    val ct = resp.contentType?.lowercase().orEmpty()
                    if (ct.startsWith("text/html") || ct.startsWith("text/plain") || ct.startsWith("application/json")) {
                        throw IOException("返回内容非安装包")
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
                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    onProgress(DownloadProgress(downloaded, total.takeIf { it > 0L } ?: downloaded, route.label))
                    return targetFile
                }
            } catch (ce: CancellationException) {
                partFile.delete()
                throw ce
            } catch (e: Exception) {
                partFile.delete()
                lastError = "${route.label}：${e.message ?: "连接失败"}"
            }
        }
        throw IOException(lastError ?: "所有下载线路均不可用，请稍后重试或使用浏览器下载")
    }

    private fun openHttpsStreamWithRedirects(startUrl: String): RouteStreamResponse {
        var current = startUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            val url = URL(current)
            if (!url.protocol.equals("https", ignoreCase = true)) {
                throw IOException("仅允许 HTTPS 下载地址")
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "ToastIconAssistant/1.0")
                setRequestProperty("Accept", "application/vnd.android.package-archive,application/octet-stream,*/*")
            }
            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                conn.disconnect()
                if (loc.isEmpty() || hop >= MAX_REDIRECTS) {
                    throw IOException("下载重定向次数过多或地址为空")
                }
                val resolved = URL(url, loc).toString()
                if (!resolved.startsWith("https://", ignoreCase = true)) {
                    throw IOException("拒绝非 HTTPS 重定向")
                }
                current = resolved
                return@repeat
            }
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                throw IOException("HTTP $code")
            }
            val stream = try {
                conn.inputStream
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            return object : RouteStreamResponse {
                override val contentLength: Long = conn.contentLengthLong
                override val contentType: String? = conn.contentType
                override val inputStream: InputStream = stream
                override fun close() {
                    runCatching { stream.close() }
                    conn.disconnect()
                }
            }
        }
        throw IOException("下载重定向失败")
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
