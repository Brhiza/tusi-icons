package com.alice.tusi.deploy

/**
 * Shared ZIP path traversal guard and UTF-8 BOM stripper.
 */
object ZipSecurity {
    fun isSafeZipPath(name: String): Boolean {
        if (name.isEmpty() || name.startsWith("/") || name.startsWith("\\") ||
            name.contains('\u0000') || name.contains('\r') || name.contains('\n')
        ) {
            return false
        }
        val normalized = name.replace('\\', '/')
        if (normalized.length >= 2 &&
            (normalized[0] in 'A'..'Z' || normalized[0] in 'a'..'z') &&
            normalized[1] == ':'
        ) {
            return false
        }
        return normalized.split('/').none { it == ".." }
    }

    fun stripUtf8Bom(bytes: ByteArray): ByteArray {
        return if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            bytes.copyOfRange(3, bytes.size)
        } else {
            bytes
        }
    }
}
