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
 * Exposes explicitly generated feedback ZIP archives strictly from cacheDir/feedback/.
 */
open class FeedbackFileProvider : ContentProvider() {
    companion object {
        const val MIME_ZIP = "application/zip"
        private val FEEDBACK_FILE_REGEX = Regex("^(feedback-[A-Za-z0-9_-]+\\.zip|online_mix_[A-Za-z0-9_-]+\\.itz)$")

        fun directory(context: Context): File =
            File(context.cacheDir, "feedback").apply { mkdirs() }

        fun contentUri(context: Context, file: File): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.feedback")
                .appendPath(file.name)
                .build()

        internal fun isAllowedFileName(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
            return FEEDBACK_FILE_REGEX.matches(name)
        }
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = if (uri.lastPathSegment?.endsWith(".itz") == true) "application/octet-stream" else MIME_ZIP

    private fun resolve(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException("Context unavailable")
        val name = uri.lastPathSegment
        if (!isAllowedFileName(name)) {
            throw FileNotFoundException("Disallowed feedback file")
        }
        val file = File(directory(ctx), name!!)
        if (uri != contentUri(ctx, file) || !file.isFile) {
            throw FileNotFoundException("Feedback archive not found")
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
            val displayName = when {
                file.name.endsWith(".itz") -> "toast-theme.itz"
                file.name.startsWith("feedback-") && file.name.endsWith(".zip") -> "toast-feedback.zip"
                else -> file.name
            }
            for (col in cols) {
                when (col) {
                    OpenableColumns.DISPLAY_NAME -> row.add(displayName)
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
