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
class ApkInstallProvider : ContentProvider() {
    companion object {
        const val MIME_APK = "application/vnd.android.package-archive"
        const val CUSTOM_APK_NAME = "custom_pack.apk"
        private val SHA_APK_REGEX = Regex("^[a-fA-F0-9]{64}\\.apk$")

        fun directory(context: Context): File =
            File(context.cacheDir, "updates").apply { mkdirs() }

        fun customApkFile(context: Context): File =
            File(directory(context), CUSTOM_APK_NAME)

        fun contentUri(context: Context, apkFile: File): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.updates")
                .appendPath(apkFile.name)
                .build()

        internal fun isAllowedFileName(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
            return name == CUSTOM_APK_NAME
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
        val file = File(directory(ctx), name!!)
        if (uri != contentUri(ctx, file) || !file.isFile) {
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
                        if (file.name == CUSTOM_APK_NAME) "toast-custom-pack.apk" else "toast-update.apk",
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
