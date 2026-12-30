package com.alice.toast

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

/** Exposes only explicitly granted feedback ZIPs from the private cache. */
class FeedbackProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "application/zip"

    @Throws(FileNotFoundException::class)
    private fun file(uri: Uri): File {
        val path = uri.path
        if (path == null || (!FEEDBACK_PATH.matches(path) && !COMMUNITY_PATH.matches(path))) {
            throw FileNotFoundException()
        }
        val target = File(directory(context!!), path.substring(1))
        if (!target.isFile) throw FileNotFoundException()
        return target
    }

    @Throws(FileNotFoundException::class)
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        try {
            val file = file(uri)
            val displayName = if (file.name.startsWith("community-")) {
                "toast-community-submission.zip"
            } else {
                "toast-feedback.zip"
            }
            val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            val cursor = MatrixCursor(cols)
            val row = cursor.newRow()
            for (col in cols) {
                row.add(when (col) {
                    OpenableColumns.DISPLAY_NAME -> displayName
                    OpenableColumns.SIZE -> file.length()
                    else -> null
                })
            }
            return cursor
        } catch (_: FileNotFoundException) {
            return null
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        private val FEEDBACK_PATH = Regex("/feedback-[A-Za-z0-9]+\\.zip")
        private val COMMUNITY_PATH = Regex("/community-[A-Za-z0-9]+\\.zip")

        @JvmStatic
        fun directory(context: Context): File = File(context.cacheDir, "feedback")
    }
}
