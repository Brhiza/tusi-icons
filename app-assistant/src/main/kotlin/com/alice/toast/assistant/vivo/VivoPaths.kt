package com.alice.toast.assistant.vivo

import java.io.File

object VivoPaths {
    const val ITHEME_PACKAGE = "com.bbk.theme"
    const val BBKCORE_DWD_THEME_DIR = "/data/bbkcore/theme/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"
    const val SDCARD_DWD_THEME_DIR = "/sdcard/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"
    const val ITHEME_EXT_DWD_THEME_DIR = "/sdcard/Android/data/com.bbk.theme/files/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"
    const val DEFAULT_TARGET_NAME = "简单白.itz"
    private const val MAX_FILE_NAME_UTF8_BYTES = 255
    private const val ITZ_SUFFIX = ".itz"

    fun bbkCoreDwdThemeDirForUser(userId: Int): String = if (userId > 0) {
        "/data/bbkcore/theme/$userId/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"
    } else {
        BBKCORE_DWD_THEME_DIR
    }

    fun sdcardDwdThemeDirForUser(userId: Int): String = if (userId > 0) {
        "/storage/emulated/$userId/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"
    } else {
        SDCARD_DWD_THEME_DIR
    }

    fun ithemeExtDwdThemeDirForUser(userId: Int): String = if (userId > 0) {
        "/storage/emulated/$userId/Android/data/com.bbk.theme/files/.dwd/c/o/m/b/b/k/t/h/e/m/e/T"
    } else {
        ITHEME_EXT_DWD_THEME_DIR
    }

    fun candidateDwdDirsFor(preferBbkCore: Boolean, userId: Int = 0): List<String> {
        val primary = if (preferBbkCore) {
            listOf(
                bbkCoreDwdThemeDirForUser(userId),
                sdcardDwdThemeDirForUser(userId),
                ithemeExtDwdThemeDirForUser(userId),
            )
        } else {
            listOf(
                sdcardDwdThemeDirForUser(userId),
                bbkCoreDwdThemeDirForUser(userId),
                ithemeExtDwdThemeDirForUser(userId),
            )
        }
        if (userId <= 0) return primary
        val owner = if (preferBbkCore) {
            listOf(BBKCORE_DWD_THEME_DIR, SDCARD_DWD_THEME_DIR, ITHEME_EXT_DWD_THEME_DIR)
        } else {
            listOf(SDCARD_DWD_THEME_DIR, BBKCORE_DWD_THEME_DIR, ITHEME_EXT_DWD_THEME_DIR)
        }
        return (primary + owner).distinct()
    }

    fun officialHintDirsFor(userId: Int = 0): List<String> = buildList {
        if (userId > 0) {
            add("/data/bbkcore/theme/$userId/.dwd/c/o/m/b/b/k/t/h/e/m/e/O")
            add("/storage/emulated/$userId/.dwd/c/o/m/b/b/k/t/h/e/m/e/O")
        }
        add("/data/bbkcore/theme/.dwd/c/o/m/b/b/k/t/h/e/m/e/O")
        add("/sdcard/.dwd/c/o/m/b/b/k/t/h/e/m/e/O")
    }.distinct()

    fun iconPackHintDirsFor(userId: Int = 0): List<String> = buildList {
        if (userId > 0) {
            add("/data/bbkcore/theme/$userId/.dwd/c/o/m/b/b/k/t/h/e/m/e/I")
            add("/storage/emulated/$userId/.dwd/c/o/m/b/b/k/t/h/e/m/e/I")
        }
        add("/data/bbkcore/theme/.dwd/c/o/m/b/b/k/t/h/e/m/e/I")
        add("/sdcard/.dwd/c/o/m/b/b/k/t/h/e/m/e/I")
    }.distinct()

    private val BBKCORE_USER_DIR_REGEX = Regex("""^/data/bbkcore/theme/(\d+)/""")

    fun shortDwdDirLabel(dir: String): String {
        val userMatch = BBKCORE_USER_DIR_REGEX.find(dir)?.groupValues?.getOrNull(1)
        return when {
            userMatch != null -> "bbkcore/$userMatch/.../T"
            dir.startsWith("/data/bbkcore/") -> "bbkcore/.../T"
            dir.startsWith("/sdcard/Android/data/") || dir.contains("/Android/data/com.bbk.theme/") -> "Android/data/.../T"
            dir.startsWith("/sdcard/.dwd/") || dir.contains("/.dwd/") -> "sdcard/.dwd/.../T"
            else -> dir
        }
    }

    val KNOWN_TOAST_PACKAGES: List<String>
        get() = com.alice.tusi.deploy.ToastEcosystem.KNOWN_PACK_AND_CUSTOM_PACKAGES

    fun isToastPackPackage(packageName: String): Boolean {
        if (packageName == "com.alice.toast.assistant") return false
        return packageName == "com.alice.toast" || packageName.startsWith("com.alice.toast.")
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }

    fun normalizePosixPath(raw: String): String? {
        if (raw.isEmpty()) return null
        if (raw.any { it == '\\' || it == '|' || it == '\r' || it == '\n' || it == '\u0000' || it.code < 0x20 || it.code == 0x7F }) {
            return null
        }
        val trimmed = raw.trimEnd('/')
        if (trimmed.isEmpty() || !trimmed.startsWith('/')) return null
        val segments = trimmed.substring(1).split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        return "/${segments.joinToString("/")}"
    }

    fun validateAllowedDwdDir(rawDir: String, userId: Int = 0): String? {
        val normalized = normalizePosixPath(rawDir) ?: return null
        val allowed = candidateDwdDirsFor(preferBbkCore = true, userId = userId)
        val matched = allowed.firstOrNull { normalizePosixPath(it) == normalized } ?: return null
        val actualCanonical = runCatching { File(normalized).canonicalPath }.getOrDefault(normalized)
        val allowedCanonical = allowed.mapTo(HashSet()) { candidate ->
            runCatching { File(candidate).canonicalPath }.getOrDefault(candidate)
        }
        return if (actualCanonical in allowedCanonical) matched else null
    }

    fun validateAllowedDwdRemotePath(rawRemotePath: String, userId: Int = 0): Pair<String, String>? {
        val normalized = normalizePosixPath(rawRemotePath) ?: return null
        val slash = normalized.lastIndexOf('/')
        if (slash <= 0 || slash == normalized.lastIndex) return null
        val rawDir = normalized.substring(0, slash)
        val fileName = normalized.substring(slash + 1)
        val allowedDir = validateAllowedDwdDir(rawDir, userId) ?: return null
        if (!isValidDwdItzFileName(fileName)) return null
        return allowedDir to fileName
    }

    fun sanitizeItzFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]"""), "_")
            .trim('.')
        val base = cleaned.ifBlank { DEFAULT_TARGET_NAME }
        val withSuffix = if (base.lowercase().endsWith(ITZ_SUFFIX)) base else "$base$ITZ_SUFFIX"
        val maxStemBytes = MAX_FILE_NAME_UTF8_BYTES - ITZ_SUFFIX.toByteArray(Charsets.UTF_8).size
        val stem = withSuffix.dropLast(ITZ_SUFFIX.length)
        val truncatedStem = truncateUtf8ByBytes(stem, maxStemBytes).trimEnd('.').ifBlank {
            DEFAULT_TARGET_NAME.removeSuffix(ITZ_SUFFIX)
        }
        return "$truncatedStem$ITZ_SUFFIX"
    }

    private fun truncateUtf8ByBytes(input: String, maxBytes: Int): String {
        if (input.toByteArray(Charsets.UTF_8).size <= maxBytes) return input
        val sb = StringBuilder(input.length)
        var used = 0
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            val cpBytes = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (used + cpBytes > maxBytes) break
            sb.appendCodePoint(cp)
            used += cpBytes
            i += charCount
        }
        return sb.toString()
    }
}
