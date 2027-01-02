package com.alice.tusi.deploy

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

/**
 * Shared bounded stream copy helper with streaming SHA-256 verification and cleanup on failure.
 */
object StreamSecurityIo {
    fun copyStreamWithLimitAndSha256(
        src: InputStream,
        dest: File,
        maxBytes: Long,
        subject: String = "主题包",
    ): String {
        dest.parentFile?.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L
        var succeeded = false
        try {
            FileOutputStream(dest, false).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    totalBytes += n
                    if (totalBytes > maxBytes) {
                        val limitMiB = maxBytes / (1024L * 1024L)
                        val limitLabel = if (limitMiB > 0L) "$limitMiB MiB" else "$maxBytes B"
                        throw IllegalArgumentException("${subject}超过 $limitLabel 上限，已中止导入")
                    }
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
                out.flush()
            }
            succeeded = true
            return digest.digest().joinToString("") { "%02x".format(it) }
        } finally {
            if (!succeeded && dest.exists()) {
                dest.delete()
            }
        }
    }
}
