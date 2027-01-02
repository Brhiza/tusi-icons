package com.alice.tusi.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Exposes verified downloaded APKs and locally synthesized custom-pack APKs
 * strictly via an allowlisted filename set inside cacheDir/updates/.
 */
open class ApkInstallProvider : ContentProvider() {
    companion object {
        const val MIME_APK = "application/vnd.android.package-archive"
        const val CUSTOM_APK_NAME = "custom_pack.apk"
        private val CUSTOM_STYLE_APK_REGEX = Regex("^custom_pack_[a-z][a-z0-9_]{0,31}\\.apk$")
        private val CUSTOM_STYLE_SEG_REGEX = Regex("^[a-z][a-z0-9_]{0,31}$")
        private val SHA_APK_REGEX = Regex("^[a-fA-F0-9]{64}\\.apk$")
        private const val ACTIVE_INSTALL_TTL_MS = 10L * 60L * 1000L
        private const val MAX_ACTIVE_INSTALL_SHAS = 4
        private const val STALE_TEMP_MS = 60L * 60L * 1000L
        private val activeInstallShas = LinkedHashMap<String, Long>()

        fun directory(context: Context): File =
            File(context.cacheDir, "updates").apply { mkdirs() }

        fun customApkFile(context: Context): File =
            File(directory(context), CUSTOM_APK_NAME)

        fun customApkFile(context: Context, styleSegment: String): File {
            val clean = styleSegment.trim()
            if (clean.isEmpty()) return customApkFile(context)
            require(CUSTOM_STYLE_SEG_REGEX.matches(clean)) { "无效的自选包风格标识" }
            return File(directory(context), "custom_pack_$clean.apk")
        }

        fun verifiedApkFile(context: Context, sha256: String): File {
            val clean = sha256.trim().lowercase()
            require(clean.length == 64 && clean.all { it in '0'..'9' || it in 'a'..'f' }) {
                "无效的 SHA-256 校验值"
            }
            return File(directory(context), "$clean.apk")
        }

        fun markActiveInstallSha(sha256: String) {
            val clean = sha256.trim().lowercase()
            if (clean.length != 64 || !clean.all { it in '0'..'9' || it in 'a'..'f' }) return
            val now = System.currentTimeMillis()
            synchronized(activeInstallShas) {
                pruneActiveInstallShasLocked(now)
                activeInstallShas.remove(clean)
                activeInstallShas[clean] = now
                while (activeInstallShas.size > MAX_ACTIVE_INSTALL_SHAS) {
                    val oldest = activeInstallShas.entries.iterator().next().key
                    activeInstallShas.remove(oldest)
                }
            }
        }

        fun unmarkActiveInstallSha(sha256: String) {
            val clean = sha256.trim().lowercase()
            synchronized(activeInstallShas) {
                activeInstallShas.remove(clean)
            }
        }

        private fun pruneActiveInstallShasLocked(now: Long) {
            val it = activeInstallShas.entries.iterator()
            while (it.hasNext()) {
                if (now - it.next().value > ACTIVE_INSTALL_TTL_MS) {
                    it.remove()
                }
            }
        }

        internal fun activeInstallFileNames(now: Long = System.currentTimeMillis()): Set<String> =
            synchronized(activeInstallShas) {
                pruneActiveInstallShasLocked(now)
                activeInstallShas.keys.mapTo(HashSet()) { "$it.apk" }
            }

        fun cleanupStaleVerifiedApks(context: Context, keepSha256: String? = null) {
            val now = System.currentTimeMillis()
            val keepName = keepSha256?.trim()?.lowercase()?.takeIf { it.length == 64 }?.let { "$it.apk" }
            val activeNames = activeInstallFileNames(now)
            val dir = directory(context)
            dir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val name = file.name
                if (isCustomApkName(name) || name == keepName || name in activeNames) return@forEach
                if (SHA_APK_REGEX.matches(name) || name.endsWith(".part")) {
                    file.delete()
                } else if (name.endsWith(".signing") && now - file.lastModified() > STALE_TEMP_MS) {
                    file.delete()
                }
            }
        }

        fun contentUri(context: Context, apkFile: File): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.updates")
                .appendPath(apkFile.name)
                .build()

        internal fun isCustomApkName(name: String?): Boolean =
            name == CUSTOM_APK_NAME || (name != null && CUSTOM_STYLE_APK_REGEX.matches(name))

        internal fun isAllowedFileName(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
            return isCustomApkName(name) || SHA_APK_REGEX.matches(name)
        }
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = MIME_APK

    private fun resolve(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException("Context unavailable")
        val name = uri.lastPathSegment
        if (!isAllowedFileName(name)) {
            throw FileNotFoundException("Disallowed APK name")
        }
        val dir = directory(ctx)
        val file = File(dir, name!!)
        val canonicalOk = runCatching {
            file.canonicalFile.parentFile == dir.canonicalFile
        }.getOrDefault(false)
        if (!canonicalOk || uri != contentUri(ctx, file) || !file.isFile) {
            throw FileNotFoundException("APK not found")
        }
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read-only provider")
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        return try {
            val file = resolve(uri)
            val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            val cursor = MatrixCursor(cols)
            val row = cursor.newRow()
            for (col in cols) {
                when (col) {
                    OpenableColumns.DISPLAY_NAME -> row.add(
                        if (isCustomApkName(file.name)) "toast-custom-pack.apk" else "toast-update.apk",
                    )
                    OpenableColumns.SIZE -> row.add(file.length())
                    else -> row.add(null)
                }
            }
            cursor
        } catch (_: FileNotFoundException) {
            null
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException()
}
