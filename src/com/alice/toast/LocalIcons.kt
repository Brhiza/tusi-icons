package com.alice.toast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

class LocalIcons {
    companion object {
        private const val EDGE = 384
        private const val ORPHAN_GRACE_MS = 3600L * 1000L
        private val KEY_PATTERN = Regex("u/[0-9a-f-]{36}")

        @JvmStatic
        fun directory(context: Context): File = File(context.filesDir, "local-icons")

        @JvmStatic
        @Throws(IOException::class)
        fun read(context: Context, uri: Uri): Bitmap {
            val bitmap = if (Build.VERSION.SDK_INT >= 28) decodeImage(context, uri) else decodeLegacy(context, uri)
            var square: Bitmap? = null
            var ok = false
            try {
                square = Bitmap.createBitmap(EDGE, EDGE, Bitmap.Config.ARGB_8888)
                val ratio = minOf(1.0, EDGE.toDouble() / maxOf(bitmap.width, bitmap.height))
                val w = maxOf(1, (bitmap.width * ratio).toInt())
                val h = maxOf(1, (bitmap.height * ratio).toInt())
                val left = (EDGE - w) / 2
                val top = (EDGE - h) / 2
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                Canvas(square).drawBitmap(bitmap, null, Rect(left, top, left + w, top + h), paint)
                ok = true
                return square
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                if (!ok && square != null && !square.isRecycled) square.recycle()
            }
        }

        @Throws(IOException::class)
        private fun decodeImage(context: Context, uri: Uri): Bitmap =
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val ratio = minOf(1.0, EDGE.toDouble() / maxOf(w, h))
                decoder.setTargetSize(maxOf(1, (w * ratio).toInt()), maxOf(1, (h * ratio).toInt()))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }

        @Throws(IOException::class)
        private fun decodeLegacy(context: Context, uri: Uri): Bitmap {
            val options = BitmapFactory.Options()
            options.inJustDecodeBounds = true
            context.contentResolver.openInputStream(uri).use { input ->
                BitmapFactory.decodeStream(input, null, options)
            }
            if (options.outWidth < 1 || options.outHeight < 1) throw IOException()
            val max = maxOf(options.outWidth, options.outHeight)
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (max / options.inSampleSize > EDGE * 2) options.inSampleSize *= 2
            context.contentResolver.openInputStream(uri).use { input ->
                return BitmapFactory.decodeStream(input, null, options) ?: throw IOException()
            }
        }

        @JvmStatic
        fun render(icon: Drawable, edge: Int): Bitmap {
            val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            val rawW = icon.intrinsicWidth
            val rawH = icon.intrinsicHeight
            val w = if (rawW > 0) rawW else edge
            val h = if (rawH > 0) rawH else edge
            val scale = edge.toDouble() / maxOf(w, h)
            val width = maxOf(1, (w * scale).toInt())
            val height = maxOf(1, (h * scale).toInt())
            val left = (edge - width) / 2
            val top = (edge - height) / 2
            val old = Rect(icon.bounds)
            icon.setBounds(left, top, left + width, top + height)
            icon.draw(Canvas(bitmap))
            icon.bounds = old
            return bitmap
        }

        @JvmStatic
        @Throws(IOException::class)
        fun store(context: Context, image: Bitmap): String {
            val dir = directory(context)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException()
            val key = "u/" + UUID.randomUUID()
            val file = file(context, key)
            val tmp = File.createTempFile(".local-", ".tmp", dir)
            var complete = false
            try {
                FileOutputStream(tmp).use { out ->
                    if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException()
                }
                if (!tmp.renameTo(file)) throw IOException()
                complete = true
                return key
            } finally {
                if (!complete && tmp.exists()) tmp.delete()
            }
        }

        @JvmStatic
        fun pruneOrphans(context: Context, activeKeys: Set<String>?) {
            val files = directory(context).listFiles() ?: return
            val cutoff = System.currentTimeMillis() - ORPHAN_GRACE_MS
            for (file in files) {
                if (!file.isFile || file.lastModified() >= cutoff) continue
                val name = file.name
                if (name.endsWith(".tmp")) {
                    file.delete()
                } else if (name.endsWith(".png")) {
                    val key = "u/" + name.substring(0, name.length - 4)
                    if (activeKeys == null || !activeKeys.contains(key)) file.delete()
                }
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        fun file(context: Context, key: String?): File {
            if (key == null || !KEY_PATTERN.matches(key)) throw IOException()
            return File(directory(context), key.substring(2) + ".png")
        }

        @JvmStatic
        fun remove(context: Context, key: String?) {
            if (key == null || !key.startsWith("u/")) return
            try {
                file(context, key).delete()
            } catch (_: IOException) {
            }
        }
    }
}
