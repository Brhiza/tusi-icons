package com.alice.tusi.catalog

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * Shared pure-JVM security primitives for SSRF-safe HTTPS requests, atomic file persistence,
 * digest verification, image magic checks, and bounded sampling calculations.
 */
internal object SecurityIo {
    private const val MAX_REDIRECTS = 5
    private const val DEFAULT_MAX_DECODED_PIXELS = 16_777_216L // 4096 x 4096
    private val MIRROR_PREFIX_RE = Regex("^https://[a-z0-9.-]+/$")
    private val SAFE_IDENTIFIER_RE = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
    private val SAFE_COMPONENT_ID_RE = Regex("^[a-z0-9_]+$")
    private val SHA256_HEX_RE = Regex("^[a-fA-F0-9]{64}$")
    private val SHA256_PREFIX_OR_FULL_RE = Regex("^[a-fA-F0-9]{12}|[a-fA-F0-9]{64}$")
    private val NUMERIC_LABEL_RE = Regex("^(?:0[xX][0-9a-fA-F]+|[0-9]+)$")
    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val WEBP_RIFF = byteArrayOf(0x52, 0x49, 0x46, 0x46)
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    data class HttpsStream(
        val code: Int,
        val contentLength: Long,
        val contentType: String?,
        val etag: String?,
        val inputStream: InputStream?,
        private val connection: HttpURLConnection,
    ) : AutoCloseable {
        override fun close() {
            runCatching { inputStream?.close() }
            connection.disconnect()
        }
    }

    fun isSafeIdentifier(id: String?): Boolean =
        id != null && SAFE_IDENTIFIER_RE.matches(id)

    fun isSafeComponentId(id: String?): Boolean =
        id != null && SAFE_COMPONENT_ID_RE.matches(id)

    fun isValidSha256Hex(hex: String?): Boolean =
        hex != null && SHA256_HEX_RE.matches(hex)

    fun isValidSha256PrefixOrFull(hex: String?): Boolean =
        hex != null && SHA256_PREFIX_OR_FULL_RE.matches(hex)

    fun sha256Hex(bytes: ByteArray): String =
        bytesToHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun sha256Hex(text: String): String =
        sha256Hex(text.toByteArray(StandardCharsets.UTF_8))

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return bytesToHex(md.digest())
    }

    fun matchesExpectedSha(bytes: ByteArray, expectedSha: String): Boolean {
        val clean = expectedSha.trim().lowercase(Locale.ROOT)
        if (!isValidSha256PrefixOrFull(clean)) return false
        val actual = sha256Hex(bytes)
        return if (clean.length == 64) actual == clean else actual.startsWith(clean)
    }

    fun matchesExpectedSha(file: File, expectedSha: String): Boolean {
        val clean = expectedSha.trim().lowercase(Locale.ROOT)
        if (!isValidSha256PrefixOrFull(clean) || !file.isFile) return false
        val actual = sha256Hex(file)
        return if (clean.length == 64) actual == clean else actual.startsWith(clean)
    }

    fun looksLikePngOrWebp(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val isPng = PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }
        if (isPng) return true
        return WEBP_RIFF.indices.all { bytes[it] == WEBP_RIFF[it] } &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
    }

    fun sanitizeDisplayText(raw: String?, maxLen: Int): String {
        if (raw == null || maxLen <= 0) return ""
        val sb = StringBuilder(minOf(raw.length, maxLen))
        for (c in raw) {
            if (isForbiddenControlChar(c)) {
                if (c == '\t' || c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029') {
                    sb.append(' ')
                }
                continue
            }
            sb.append(c)
        }
        val collapsed = sb.toString().trim().replace(Regex("\\s{2,}"), " ")
        return if (collapsed.length <= maxLen) collapsed else collapsed.substring(0, maxLen).trim()
    }

    fun isForbiddenControlChar(c: Char): Boolean {
        val code = c.code
        if (code < 0x20 || code == 0x7F || code in 0x80..0x9F) return true
        if (code == 0x061C || code == 0xFEFF) return true
        if (code in 0x200E..0x200F || code in 0x2028..0x202E || code in 0x2066..0x2069) return true
        return false
    }

    /**
     * Computes a power-of-two sample size using OR so very tall/wide images still downsample.
     */
    fun computeSampleSize(
        outWidth: Int,
        outHeight: Int,
        maxPx: Int,
        maxDecodedPixels: Long = DEFAULT_MAX_DECODED_PIXELS,
    ): Int {
        if (outWidth <= 0 || outHeight <= 0 || maxPx <= 0) return 1
        var sample = 1
        while (outWidth / (sample * 2) >= maxPx || outHeight / (sample * 2) >= maxPx) {
            sample *= 2
        }
        while (
            (outWidth.toLong() / sample) * (outHeight.toLong() / sample) > maxDecodedPixels &&
            sample < (1 shl 14)
        ) {
            sample *= 2
        }
        return sample
    }

    fun normalizeHost(rawHost: String?): String {
        if (rawHost == null) return ""
        var host = rawHost.trim().lowercase(Locale.ROOT)
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length - 1)
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length - 1)
        }
        return host
    }

    fun isBlockedHost(rawHost: String?): Boolean {
        if (rawHost.isNullOrBlank()) return true
        val host = normalizeHost(rawHost)
        if (host.isEmpty()) return true
        for (c in host) {
            if (c <= ' ' || c == '%' || c == '/' || c == '\\' || c == '@' || isForbiddenControlChar(c)) {
                return true
            }
        }
        if (
            host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal")
        ) {
            return true
        }
        if (':' in host) {
            val bytes = parseIpv6Literal(host) ?: return true
            return isBlockedIpv6Bytes(bytes)
        }
        val labels = host.split('.')
        val ipv4 = parseFlexibleIpv4(labels)
        if (ipv4 != null) {
            return isBlockedIpv4Bytes(ipv4)
        }
        // Reject obscure numeric TLDs (e.g. 2130706433, 0x7f000001, 127.1, 999.999.999.999).
        val lastLabel = labels.lastOrNull().orEmpty()
        if (lastLabel.isEmpty() || NUMERIC_LABEL_RE.matches(lastLabel)) {
            return true
        }
        return false
    }

    fun isValidMirrorPrefix(prefix: String?): Boolean {
        if (prefix == null || !MIRROR_PREFIX_RE.matches(prefix)) return false
        return try {
            val uri = URI.create(prefix)
            uri.scheme == "https" &&
                !uri.host.isNullOrEmpty() &&
                !isBlockedHost(uri.host) &&
                uri.rawUserInfo == null &&
                uri.port == -1 &&
                uri.rawPath == "/" &&
                uri.rawQuery == null &&
                uri.rawFragment == null
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private val JSDELIVR_HOSTS = setOf(
        "fastly.jsdelivr.net",
        "cdn.jsdelivr.net",
        "gcore.jsdelivr.net",
    )

    fun isTrustedTusiHost(host: String): Boolean {
        val h = normalizeHost(host)
        return h == "tusi.cc" || h == "download.tusi.cc"
    }

    fun isTrustedGithubAssetHost(host: String): Boolean {
        val h = normalizeHost(host)
        return h == "github.com" || h == "raw.githubusercontent.com" || h.endsWith(".githubusercontent.com")
    }

    fun isTrustedJsDelivrHost(host: String): Boolean =
        normalizeHost(host) in JSDELIVR_HOSTS

    fun isHostOrSubdomain(host: String, domain: String): Boolean {
        val h = normalizeHost(host)
        val d = normalizeHost(domain)
        return d.isNotEmpty() && (h == d || h.endsWith(".$d"))
    }

    fun isTrustedHttpsUrl(
        urlStr: String?,
        allowedHost: (String) -> Boolean,
    ): Boolean {
        if (urlStr.isNullOrBlank()) return false
        return try {
            val uri = URI.create(urlStr.trim())
            val scheme = uri.scheme ?: return false
            val host = uri.host ?: return false
            scheme.equals("https", ignoreCase = true) &&
                uri.rawUserInfo == null &&
                (uri.port == -1 || uri.port == 443) &&
                !isBlockedHost(host) &&
                allowedHost(normalizeHost(host))
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    fun resolveSafeRedirect(
        currentUrl: String,
        location: String?,
        allowedHost: (String) -> Boolean,
    ): String? {
        if (location.isNullOrBlank()) return null
        return try {
            val base = URI.create(currentUrl.trim())
            val target = base.resolve(location.trim())
            val resolved = target.toString()
            if (isTrustedHttpsUrl(resolved, allowedHost)) resolved else null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun openHttpsWithRedirects(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        accept: String,
        userAgent: String,
        allowedHost: (String) -> Boolean,
        extraHeaders: Map<String, String> = emptyMap(),
        allowNotModified: Boolean = false,
    ): HttpsStream {
        var current = startUrl.trim()
        if (!isTrustedHttpsUrl(current, allowedHost)) {
            throw IOException("拒绝不安全的请求地址")
        }
        repeat(MAX_REDIRECTS + 1) { hop ->
            val url = URL(current)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", accept)
                for ((k, v) in extraHeaders) {
                    setRequestProperty(k, v)
                }
            }
            val code = try {
                conn.responseCode
            } catch (ce: CancellationException) {
                conn.disconnect()
                throw ce
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            if (code in REDIRECT_CODES) {
                val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                conn.disconnect()
                if (loc.isEmpty() || hop >= MAX_REDIRECTS) {
                    throw IOException("重定向次数过多或地址为空")
                }
                val next = resolveSafeRedirect(current, loc, allowedHost)
                    ?: throw IOException("拒绝不安全的重定向目标")
                current = next
                return@repeat
            }
            if (allowNotModified && code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                return HttpsStream(code, 0L, conn.contentType, conn.getHeaderField("ETag"), null, conn)
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IOException("HTTP $code")
            }
            val stream = try {
                conn.inputStream
            } catch (ce: CancellationException) {
                conn.disconnect()
                throw ce
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            return HttpsStream(
                code = code,
                contentLength = conn.contentLengthLong,
                contentType = conn.contentType,
                etag = conn.getHeaderField("ETag")?.trim()?.takeIf { it.isNotEmpty() },
                inputStream = stream,
                connection = conn,
            )
        }
        throw IOException("重定向失败")
    }

    fun readBytesLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            total += n
            if (total > maxBytes) {
                throw IOException("响应内容超出大小上限")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun writeAtomicBytes(dest: File, bytes: ByteArray) {
        val parent = dest.parentFile ?: throw IOException("目标目录无效")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("无法创建缓存目录")
        }
        val tmp = File.createTempFile(".${dest.name}.", ".tmp", parent)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            atomicReplace(tmp, dest)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun writeAtomicText(dest: File, text: String) {
        writeAtomicBytes(dest, text.toByteArray(StandardCharsets.UTF_8))
    }

    fun createStagedTempFile(dest: File, bytes: ByteArray): File {
        val parent = dest.parentFile ?: throw IOException("目标目录无效")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("无法创建缓存目录")
        }
        val tmp = File.createTempFile(".${dest.name}.", ".tmp", parent)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            return tmp
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    fun atomicReplace(srcTemp: File, dest: File) {
        try {
            Files.move(
                srcTemp.toPath(),
                dest.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            if (!srcTemp.renameTo(dest)) {
                throw IOException("原子替换文件失败：${dest.name}")
            }
        }
    }

    private fun parseFlexibleIpv4(labels: List<String>): IntArray? {
        if (labels.isEmpty() || labels.size > 4) return null
        val values = LongArray(labels.size)
        for (i in labels.indices) {
            val part = labels[i]
            if (part.isEmpty() || !NUMERIC_LABEL_RE.matches(part)) return null
            val v = try {
                when {
                    part.startsWith("0x", ignoreCase = true) -> part.substring(2).toLong(16)
                    part.length > 1 && part.startsWith("0") -> part.substring(1).toLong(8)
                    else -> part.toLong(10)
                }
            } catch (_: NumberFormatException) {
                return null
            }
            if (v < 0L) return null
            values[i] = v
        }
        for (i in 0 until values.size - 1) {
            if (values[i] > 255L) return null
        }
        val last = values.last()
        val maxLast = when (values.size) {
            1 -> 0xFFFF_FFFFL
            2 -> 0x00FF_FFFFL
            3 -> 0x0000_FFFFL
            else -> 0xFFL
        }
        if (last > maxLast) return null
        val full = when (values.size) {
            1 -> last
            2 -> (values[0] shl 24) or last
            3 -> (values[0] shl 24) or (values[1] shl 16) or last
            else -> (values[0] shl 24) or (values[1] shl 16) or (values[2] shl 8) or last
        }
        return intArrayOf(
            ((full ushr 24) and 0xFF).toInt(),
            ((full ushr 16) and 0xFF).toInt(),
            ((full ushr 8) and 0xFF).toInt(),
            (full and 0xFF).toInt(),
        )
    }

    private fun isBlockedIpv4Bytes(octets: IntArray): Boolean {
        val a = octets[0]
        val b = octets[1]
        val c = octets[2]
        return a == 0 ||
            a == 10 ||
            (a == 100 && b in 64..127) ||
            a == 127 ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 0 && c == 0) ||
            (a == 192 && b == 168) ||
            (a == 198 && b in 18..19) ||
            a >= 224
    }

    private fun parseIpv6Literal(host: String): ByteArray? {
        val halves = host.split("::")
        if (halves.size > 2) return null
        val leftParts = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
        val rightParts = if (halves.size == 2 && halves[1].isNotEmpty()) halves[1].split(':') else emptyList()
        if (halves.size == 1 && leftParts.isEmpty()) return null

        val leftBytes = ArrayList<Byte>(16)
        val rightBytes = ArrayList<Byte>(16)

        fun appendGroups(parts: List<String>, target: MutableList<Byte>, allowIpv4Tail: Boolean): Boolean {
            for (i in parts.indices) {
                val p = parts[i]
                if (p.isEmpty()) return false
                if ('.' in p) {
                    if (!allowIpv4Tail || i != parts.lastIndex) return false
                    val v4 = parseFlexibleIpv4(p.split('.')) ?: return false
                    if (p.count { it == '.' } != 3) return false
                    for (oct in v4) target.add(oct.toByte())
                } else {
                    if (p.length > 4) return false
                    val valInt = p.toIntOrNull(16) ?: return false
                    if (valInt !in 0..0xFFFF) return false
                    target.add(((valInt ushr 8) and 0xFF).toByte())
                    target.add((valInt and 0xFF).toByte())
                }
            }
            return true
        }

        if (!appendGroups(leftParts, leftBytes, allowIpv4Tail = halves.size == 1)) return null
        if (!appendGroups(rightParts, rightBytes, allowIpv4Tail = halves.size == 2)) return null

        return if (halves.size == 1) {
            if (leftBytes.size != 16) null else leftBytes.toByteArray()
        } else {
            val zeros = 16 - leftBytes.size - rightBytes.size
            if (zeros < 2) return null
            val out = ByteArray(16)
            for (i in leftBytes.indices) out[i] = leftBytes[i]
            for (i in rightBytes.indices) out[leftBytes.size + zeros + i] = rightBytes[i]
            out
        }
    }

    private fun isBlockedIpv6Bytes(b: ByteArray): Boolean {
        val u0 = b[0].toInt() and 0xFF
        val u1 = b[1].toInt() and 0xFF
        val u2 = b[2].toInt() and 0xFF
        val u3 = b[3].toInt() and 0xFF
        val u4 = b[4].toInt() and 0xFF
        val u5 = b[5].toInt() and 0xFF
        val u10 = b[10].toInt() and 0xFF
        val u11 = b[11].toInt() and 0xFF

        val allZeroPrefix12 = (0 until 12).all { b[it] == 0.toByte() }
        // ::/96 (unspecified, ::1 loopback, IPv4-compatible)
        if (allZeroPrefix12) return true
        // ::ffff:0:0/96 (IPv4-mapped IPv6)
        if ((0 until 10).all { b[it] == 0.toByte() } && u10 == 0xFF && u11 == 0xFF) return true
        // NAT64 well-known 64:ff9b::/96 and local-use 64:ff9b:1::/48
        if (u0 == 0x00 && u1 == 0x64 && u2 == 0xFF && u3 == 0x9B) {
            if ((4 until 12).all { b[it] == 0.toByte() }) return true
            if (u4 == 0x00 && u5 == 0x01) return true
        }
        // Multicast ff00::/8
        if (u0 == 0xFF) return true
        // ULA fc00::/7
        if ((u0 and 0xFE) == 0xFC) return true
        // Link-local fe80::/10 and deprecated site-local fec0::/10
        if (u0 == 0xFE && (u1 and 0xC0) == 0x80) return true
        if (u0 == 0xFE && (u1 and 0xC0) == 0xC0) return true
        // 6to4 2002::/16 and Teredo 2001:0000::/32
        if (u0 == 0x20 && u1 == 0x02) return true
        if (u0 == 0x20 && u1 == 0x01 && u2 == 0x00 && u3 == 0x00) return true
        return false
    }

    private fun bytesToHex(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = digits[v ushr 4]
            out[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(out)
    }
}
