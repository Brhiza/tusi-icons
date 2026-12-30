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

class UpdateProvider : ContentProvider() {
    @Throws(FileNotFoundException::class)
    private fun resolve(uri: Uri): File {
        val name = uri.lastPathSegment
        if (name != CUSTOM_APK) throw FileNotFoundException()
        val providerContext = context!!
        val apk = File(directory(providerContext), name)
        if (uri != uri(providerContext, apk) || !apk.isFile) throw FileNotFoundException()
        return apk
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = TYPE

    @Throws(FileNotFoundException::class)
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        try {
            val apk = resolve(uri)
            val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            val cursor = MatrixCursor(cols)
            val row = cursor.newRow()
            for (col in cols) {
                row.add(when (col) {
                    OpenableColumns.DISPLAY_NAME -> Product.PREFIX + "-custom.apk"
                    OpenableColumns.SIZE -> apk.length()
                    else -> null
                })
            }
            return cursor
        } catch (_: FileNotFoundException) {
            return null
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        const val TYPE = "application/vnd.android.package-archive"
        const val CUSTOM_APK = "toast-custom-pack.apk"

        @JvmStatic
        fun directory(context: Context): File = File(context.cacheDir, "updates")

        @JvmStatic
        fun customApkFile(context: Context): File = File(directory(context), CUSTOM_APK)

        @JvmStatic
        fun uri(context: Context, apk: File): Uri = Uri.Builder()
            .scheme("content")
            .authority(context.packageName + ".updates")
            .appendPath(apk.name)
            .build()
    }
}
