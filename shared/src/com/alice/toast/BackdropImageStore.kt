package com.alice.toast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads, caches, analyzes, and manages built-in WebP material plates (assets/backdrops/)
 * and user-uploaded custom backdrop images (filesDir/custom-backdrops/).
 */
class BackdropImageStore private constructor() {
    class BuiltinSpec(
        @JvmField val index: Int,
        @JvmField val id: String,
        @JvmField val label: String,
        @JvmField val defaultDark: Boolean,
    )

    class CustomPlateInfo(
        @JvmField val id: String,
        @JvmField val label: String,
        @JvmField val hasNativeAlpha: Boolean,
        @JvmField val isDark: Boolean,
    ) {
        @JvmField val key = CUSTOM_KEY_PREFIX + id
    }

    class PlateEntry(
        @JvmField val bitmap: Bitmap?,
        @JvmField val centerLuminance: Float,
        @JvmField val hasNativeAlpha: Boolean,
    ) {
        @JvmField val isDark = centerLuminance < 128f
    }

    companion object {
        const val BUILTIN_COUNT = 53
        const val MAX_CUSTOM_PLATES = 8
        const val PLATE_SIZE = 288
        const val CUSTOM_KEY_PREFIX = "custom:"
        private const val ASSETS_DIR = "backdrops"
        private const val OVERLAYS_DIR = "overlays"
        private const val CUSTOM_DIR = "custom-backdrops"
        private const val PREF_NAME = "toast_custom_backdrops"
        private const val PREF_INDEX = "items"
        private const val MAX_DECODE_DIM = 1024
        private const val NATIVE_ALPHA_CONTENT_SIZE = 252 // ~6% margin matching built-in plates

        @JvmField val BUILTINS = arrayOf(
            BuiltinSpec(0, "wool_felt", "羊毛毡", false),
            BuiltinSpec(1, "jade_white", "冰种白玉", false),
            BuiltinSpec(2, "resin_flower", "干花滴胶", false),
            BuiltinSpec(3, "stoneware", "手作软陶", false),
            BuiltinSpec(4, "leather_stitch", "缝线真皮", true),
            BuiltinSpec(5, "forged_carbon", "锻造碳纤", true),
            BuiltinSpec(6, "vinyl_record", "复古黑胶", true),
            BuiltinSpec(7, "walnut_wood", "黑胡桃木", true),
            BuiltinSpec(8, "cinnabar_lacquer", "朱漆鎏金", true),
            BuiltinSpec(9, "crimson_brocade", "红锦刺绣", true),
            BuiltinSpec(10, "red_agate", "红玛瑙玉", true),
            BuiltinSpec(11, "festive_xuan", "洒金红宣", true),
            BuiltinSpec(12, "mother_of_pearl", "螺钿黑漆", true),
            BuiltinSpec(13, "blue_porcelain", "青花瓷釉", false),
            BuiltinSpec(14, "emerald_jade", "帝王翡翠", true),
            BuiltinSpec(15, "lapis_lazuli", "金星青金", true),
            BuiltinSpec(16, "denim_stitch", "丹宁牛仔", true),
            BuiltinSpec(17, "frosted_ice", "冰晶霜砖", false),
            BuiltinSpec(18, "hammered_copper", "锤纹古铜", true),
            BuiltinSpec(19, "rose_quartz", "粉晶玉石", false),
            BuiltinSpec(20, "wax_seal", "火漆蜡封", true),
            BuiltinSpec(21, "octagon_jade", "八角玉牌", false),
            BuiltinSpec(22, "cloud_silicone", "云朵软胶", false),
            BuiltinSpec(23, "vintage_ticket", "复古票根", false),
            BuiltinSpec(24, "transparent_pcb", "透明拆机", true),
            BuiltinSpec(25, "camera_lens", "光学镜头", true),
            BuiltinSpec(26, "anodized_alu", "阳极铝牌", false),
            BuiltinSpec(27, "brick_studs", "积木方砖", false),
            BuiltinSpec(28, "butter_biscuit", "黄油曲奇", false),
            BuiltinSpec(29, "terrazzo_stone", "意式水磨", false),
            BuiltinSpec(30, "bamboo_weave", "和风竹编", false),
            BuiltinSpec(31, "cat_ear_jelly", "猫耳果冻", false),
            BuiltinSpec(32, "blueprint_grid", "工程蓝图", true),
            BuiltinSpec(33, "neon_brick", "霓虹暗砖", true),
            BuiltinSpec(34, "chalk_slate", "复古黑板", true),
            BuiltinSpec(35, "oscilloscope_crt", "示波器屏", true),
            BuiltinSpec(36, "grid_notebook", "手账方格", false),
            BuiltinSpec(37, "cork_board", "软木公告", false),
            BuiltinSpec(38, "kraft_journal", "牛皮手账", false),
            BuiltinSpec(39, "suitcase_ribbed", "铝箱凹凸", false),
            BuiltinSpec(40, "floppy_disk", "3.5寸软盘", false),
            BuiltinSpec(41, "mac_bezel", "1984机壳", false),
            BuiltinSpec(42, "tractor_paper", "打孔连纸", false),
            BuiltinSpec(43, "classic_window", "经典窗口", false),
            BuiltinSpec(44, "win95_button", "Win95灰按钮", false),
            BuiltinSpec(45, "win95_window", "Win95蓝条窗", false),
            BuiltinSpec(46, "cd_jewel_case", "透明光盘盒", true),
            BuiltinSpec(47, "led_dot_panel", "LED点阵面板", true),
            BuiltinSpec(48, "embroidery_hoop", "木质刺绣绷", false),
            BuiltinSpec(49, "watercolor_paper", "撕边水彩纸", false),
            BuiltinSpec(50, "washi_frame", "和纸折卡", false),
            BuiltinSpec(51, "y2k_ice_box", "Y2K透塑盒", true),
            BuiltinSpec(52, "win95_teal", "Win95青绿桌", true),
        )

        @Volatile private var sAppContext: Context? = null
        private val CACHE = ConcurrentHashMap<String, PlateEntry>()
        private val OVERLAY_CACHE = ConcurrentHashMap<Int, Bitmap>()
        private val CUSTOM_LABELS = ConcurrentHashMap<String, String>()
        private val CUSTOM_DARK = ConcurrentHashMap<String, Boolean>()

        private fun overlayAssetName(overlayId: Int): String? = when (overlayId) {
            IconBackdrop.OVERLAY_RAINDROPS -> "raindrops"
            IconBackdrop.OVERLAY_GOLD_FLAKES -> "gold_flakes"
            IconBackdrop.OVERLAY_FROST_RIM -> "frost_rim"
            IconBackdrop.OVERLAY_VINTAGE_FILM -> "vintage_film"
            IconBackdrop.OVERLAY_WATER_DROPLET -> "dew_dome"
            IconBackdrop.OVERLAY_PRISM_CRYSTAL -> "prism_crystal"
            IconBackdrop.OVERLAY_SUN_WINDOW -> "sun_window"
            IconBackdrop.OVERLAY_LIQUID_CHROME -> "liquid_chrome"
            IconBackdrop.OVERLAY_OPAL_PEARL -> "opal_pearl"
            IconBackdrop.OVERLAY_AMBER_CAUSTIC -> "amber_caustic"
            else -> null
        }

        @JvmStatic
        fun loadOverlay(overlayId: Int): Bitmap? {
            val name = overlayAssetName(overlayId) ?: return null
            val ctx = sAppContext ?: return null
            val hit = OVERLAY_CACHE[overlayId]
            if (hit != null && !hit.isRecycled) return hit
            synchronized(OVERLAY_CACHE) {
                val cached = OVERLAY_CACHE[overlayId]
                if (cached != null && !cached.isRecycled) return cached
                return try {
                    ctx.assets.open("$OVERLAYS_DIR/$name.webp").use { input ->
                        val opts = BitmapFactory.Options()
                        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                        val bmp = BitmapFactory.decodeStream(input, null, opts)
                        if (bmp != null) OVERLAY_CACHE[overlayId] = bmp
                        bmp
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }

        @JvmStatic
        fun init(ctx: Context?) {
            if (ctx == null) return
            sAppContext = ctx.applicationContext ?: ctx
        }

        @JvmStatic
        fun builtinSpec(variant: Int): BuiltinSpec {
            if (variant !in BUILTINS.indices) return BUILTINS[0]
            return BUILTINS[variant]
        }

        @JvmStatic
        fun builtinLabel(variant: Int): String = builtinSpec(variant).label

        @JvmStatic
        fun customLabel(plateImageKey: String?): String {
            if (plateImageKey == null || !plateImageKey.startsWith(CUSTOM_KEY_PREFIX)) return "自定义材质"
            val id = plateImageKey.substring(CUSTOM_KEY_PREFIX.length)
            val cached = CUSTOM_LABELS[id]
            if (!cached.isNullOrEmpty()) return cached
            val ctx = sAppContext
            if (ctx != null) {
                for (info in listCustomPlates(ctx)) {
                    if (info.id == id) return info.label
                }
            }
            return "自定义材质"
        }

        @JvmStatic
        fun isDark(b: IconBackdrop?): Boolean {
            if (b == null || !b.isImagePlate) return false
            val entry = resolve(b)
            if (entry != null) return entry.isDark
            val imageKey = b.plateImageKey
            if (imageKey.startsWith(CUSTOM_KEY_PREFIX)) {
                val id = imageKey.substring(CUSTOM_KEY_PREFIX.length)
                return CUSTOM_DARK[id] ?: false
            }
            return builtinSpec(b.plateVariant).defaultDark
        }

        @JvmStatic
        fun hasNativeAlpha(b: IconBackdrop?): Boolean {
            if (b == null || !b.isImagePlate) return false
            val entry = resolve(b)
            if (entry != null) return entry.hasNativeAlpha
            return b.plateImageKey.isNullOrEmpty()
        }

        @JvmStatic
        fun resolve(b: IconBackdrop?): PlateEntry? {
            if (b == null || !b.isImagePlate) return null
            val ctx = sAppContext ?: return null
            val imageKey = b.plateImageKey.orEmpty()
            if (imageKey.startsWith(CUSTOM_KEY_PREFIX)) {
                val id = imageKey.substring(CUSTOM_KEY_PREFIX.length)
                if (!isSafeId(id)) return null
                return loadCustom(ctx, id)
            }
            return loadBuiltin(ctx, builtinSpec(b.plateVariant))
        }

        @JvmStatic
        fun loadBuiltinPreview(variant: Int): Bitmap? {
            val ctx = sAppContext ?: return null
            val bitmap = loadBuiltin(ctx, builtinSpec(variant))?.bitmap
            return bitmap?.takeUnless { it.isRecycled }
        }

        private fun loadBuiltin(ctx: Context, spec: BuiltinSpec): PlateEntry? {
            val cacheKey = "builtin:${spec.index}"
            val hit = CACHE[cacheKey]
            if (hit != null && hit.bitmap != null && !hit.bitmap.isRecycled) return hit
            synchronized(CACHE) {
                val cached = CACHE[cacheKey]
                if (cached != null && cached.bitmap != null && !cached.bitmap.isRecycled) return cached
                val path = "$ASSETS_DIR/${spec.id}.webp"
                return try {
                    ctx.assets.open(path).use { input ->
                        val opts = BitmapFactory.Options()
                        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                        val bmp = BitmapFactory.decodeStream(input, null, opts) ?: return null
                        val lum = measureCenterLuminance(bmp)
                        val alpha = detectNativeAlpha(bmp)
                        val entry = PlateEntry(bmp, lum, alpha)
                        CACHE[cacheKey] = entry
                        entry
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }

        private fun loadCustom(ctx: Context, id: String): PlateEntry? {
            val cacheKey = CUSTOM_KEY_PREFIX + id
            val hit = CACHE[cacheKey]
            if (hit != null && hit.bitmap != null && !hit.bitmap.isRecycled) return hit
            synchronized(CACHE) {
                val cached = CACHE[cacheKey]
                if (cached != null && cached.bitmap != null && !cached.bitmap.isRecycled) return cached
                val file = customFile(ctx, id)
                if (!file.isFile) return null
                return try {
                    file.inputStream().use { input ->
                        val opts = BitmapFactory.Options()
                        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
                        val bmp = BitmapFactory.decodeStream(input, null, opts) ?: return null
                        val lum = measureCenterLuminance(bmp)
                        val alpha = detectNativeAlpha(bmp)
                        CUSTOM_DARK[id] = lum < 128f
                        val entry = PlateEntry(bmp, lum, alpha)
                        CACHE[cacheKey] = entry
                        entry
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }

        @JvmStatic
        fun importCustomPlate(ctx: Context?, uri: Uri?): CustomPlateInfo? {
            if (ctx == null || uri == null) return null
            init(ctx)
            val decoded = decodeScaledFromUri(ctx, uri) ?: return null
            try {
                val hasAlpha = detectNativeAlpha(decoded)
                val normalized = normalizePlateBitmap(decoded, hasAlpha) ?: return null
                try {
                    val lum = measureCenterLuminance(normalized)
                    val isDark = lum < 128f
                    val id = "p_${UUID.randomUUID().toString().replace("-", "").take(12)}"
                    val label = sanitizeLabel(queryDisplayName(ctx, uri))
                    val dir = customDir(ctx)
                    if (!dir.isDirectory && !dir.mkdirs()) return null
                    val outFile = File(dir, "$id.png")
                    val bos = ByteArrayOutputStream()
                    if (!normalized.compress(Bitmap.CompressFormat.PNG, 100, bos)) {
                        return null
                    }
                    try {
                        writeAtomicBytes(outFile, bos.toByteArray())
                    } catch (_: IOException) {
                        return null
                    }
                    val existing = ArrayList(listCustomPlates(ctx))
                    val created = CustomPlateInfo(id, label, hasAlpha, isDark)
                    existing.add(0, created)
                    while (existing.size > MAX_CUSTOM_PLATES) {
                        val removed = existing.removeAt(existing.lastIndex)
                        customFile(ctx, removed.id).delete()
                        CACHE.remove(removed.key)
                        CUSTOM_LABELS.remove(removed.id)
                        CUSTOM_DARK.remove(removed.id)
                    }
                    saveIndex(ctx, existing)
                    CUSTOM_LABELS[id] = label
                    CUSTOM_DARK[id] = isDark
                    CACHE.remove(created.key)
                    return created
                } finally {
                    if (normalized !== decoded) normalized.recycle()
                }
            } finally {
                decoded.recycle()
            }
        }

        @JvmStatic
        fun listCustomPlates(ctx: Context?): List<CustomPlateInfo> {
            if (ctx == null) return Collections.emptyList()
            val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(PREF_INDEX, "")
            if (raw.isNullOrEmpty()) return Collections.emptyList()
            val out = ArrayList<CustomPlateInfo>()
            var dirty = false
            for (line in raw.split('\n')) {
                if (line.isEmpty()) continue
                val parts = line.split('\t', limit = 4)
                if (parts.size < 4) {
                    dirty = true
                    continue
                }
                val id = parts[0]
                if (!isSafeId(id) || !customFile(ctx, id).isFile) {
                    dirty = true
                    continue
                }
                val label = sanitizeLabel(parts[1])
                val hasAlpha = parts[2] == "1"
                val isDark = parts[3] == "1"
                CUSTOM_LABELS[id] = label
                CUSTOM_DARK[id] = isDark
                out.add(CustomPlateInfo(id, label, hasAlpha, isDark))
                if (out.size >= MAX_CUSTOM_PLATES) break
            }
            if (dirty) saveIndex(ctx, out)
            return out
        }

        @JvmStatic
        fun deleteCustomPlate(ctx: Context?, id: String?): Boolean {
            if (ctx == null || id == null || !isSafeId(id)) return false
            val file = customFile(ctx, id)
            file.delete()
            CACHE.remove(CUSTOM_KEY_PREFIX + id)
            CUSTOM_LABELS.remove(id)
            CUSTOM_DARK.remove(id)
            val current = listCustomPlates(ctx)
            val next = ArrayList<CustomPlateInfo>(current.size)
            var removed = false
            for (info in current) {
                if (info.id == id) removed = true else next.add(info)
            }
            if (removed) saveIndex(ctx, next)
            return removed || !file.exists()
        }

        private fun saveIndex(ctx: Context, items: List<CustomPlateInfo>) {
            val sb = StringBuilder()
            for (i in 0 until minOf(items.size, MAX_CUSTOM_PLATES)) {
                val info = items[i]
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(info.id).append('\t')
                    .append(sanitizeLabel(info.label)).append('\t')
                    .append(if (info.hasNativeAlpha) '1' else '0').append('\t')
                    .append(if (info.isDark) '1' else '0')
            }
            ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(PREF_INDEX, sb.toString()).apply()
        }

        private fun writeAtomicBytes(dest: File, bytes: ByteArray) {
            val parent = dest.parentFile ?: throw IOException("Invalid target directory")
            if (!parent.isDirectory && !parent.mkdirs()) {
                throw IOException("Cannot create custom backdrop directory")
            }
            val tmp = File.createTempFile(".${dest.name}.", ".tmp", parent)
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                try {
                    Files.move(
                        tmp.toPath(),
                        dest.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    if (!tmp.renameTo(dest)) {
                        throw IOException("Atomic replace failed")
                    }
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }

        private fun customDir(ctx: Context): File = File(ctx.filesDir, CUSTOM_DIR)

        private fun customFile(ctx: Context, id: String): File = File(customDir(ctx), "$id.png")

        private fun isSafeId(id: String): Boolean {
            if (id.isEmpty() || id.length > 48) return false
            return id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
        }

        private fun queryDisplayName(ctx: Context, uri: Uri): String {
            try {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null).use { cursor ->
                    if (cursor != null && cursor.moveToFirst()) {
                        val name = cursor.getString(0)
                        if (!name.isNullOrEmpty()) return name
                    }
                }
            } catch (_: Throwable) {
                // Fall back to default label.
            }
            return "自选底板"
        }

        private fun sanitizeLabel(raw: String?): String {
            if (raw == null) return "自选底板"
            var cleaned = raw.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim { it <= ' ' }
            val dot = cleaned.lastIndexOf('.')
            if (dot > 0 && cleaned.length - dot <= 5) {
                cleaned = cleaned.substring(0, dot).trim { it <= ' ' }
            }
            return if (cleaned.isEmpty()) "自选底板" else cleaned.take(8)
        }

        private fun decodeScaledFromUri(ctx: Context, uri: Uri): Bitmap? {
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            try {
                ctx.contentResolver.openInputStream(uri).use { input ->
                    if (input == null) return null
                    BitmapFactory.decodeStream(input, null, bounds)
                }
            } catch (_: Throwable) {
                return null
            }
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while (maxOf(w / sample, h / sample) > MAX_DECODE_DIM) {
                sample *= 2
            }
            val opts = BitmapFactory.Options()
            opts.inSampleSize = sample
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888
            return try {
                ctx.contentResolver.openInputStream(uri).use { input ->
                    if (input == null) return null
                    BitmapFactory.decodeStream(input, null, opts)
                }
            } catch (_: Throwable) {
                null
            }
        }

        private fun normalizePlateBitmap(src: Bitmap, hasAlpha: Boolean): Bitmap? {
            val w = src.width
            val h = src.height
            if (w <= 0 || h <= 0) return null
            val out = Bitmap.createBitmap(PLATE_SIZE, PLATE_SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (hasAlpha) {
                // Preserve aspect & native transparency silhouette with ~6% outer margin.
                val scale = minOf(NATIVE_ALPHA_CONTENT_SIZE.toFloat() / w, NATIVE_ALPHA_CONTENT_SIZE.toFloat() / h)
                val dw = w * scale
                val dh = h * scale
                val left = (PLATE_SIZE - dw) * 0.5f
                val top = (PLATE_SIZE - dh) * 0.5f
                canvas.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), paint)
            } else {
                // Center-crop opaque photo into a crisp square plate tile.
                val sq = minOf(w, h)
                val sx = (w - sq) / 2
                val sy = (h - sq) / 2
                canvas.drawBitmap(src, Rect(sx, sy, sx + sq, sy + sq), RectF(0f, 0f, PLATE_SIZE.toFloat(), PLATE_SIZE.toFloat()), paint)
            }
            return out
        }

        @JvmStatic
        fun measureCenterLuminance(bmp: Bitmap): Float {
            val w = bmp.width
            val h = bmp.height
            if (w <= 0 || h <= 0) return 128f
            val x0 = maxOf(0, w / 4)
            val x1 = minOf(w, (w * 3) / 4)
            val y0 = maxOf(0, h / 4)
            val y1 = minOf(h, (h * 3) / 4)
            val rw = x1 - x0
            val rh = y1 - y0
            if (rw <= 0 || rh <= 0) return 128f
            val px = IntArray(rw * rh)
            bmp.getPixels(px, 0, rw, x0, y0, rw, rh)
            var sum = 0.0
            var count = 0
            val step = maxOf(1, (rw * rh) / 2000)
            for (i in px.indices step step) {
                val c = px[i]
                val a = (c ushr 24) and 0xFF
                if (a <= 80) continue
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
                count++
            }
            return if (count > 0) (sum / count).toFloat() else 128f
        }

        @JvmStatic
        fun detectNativeAlpha(bmp: Bitmap): Boolean {
            if (!bmp.hasAlpha()) return false
            val w = bmp.width
            val h = bmp.height
            if (w <= 0 || h <= 0) return false
            var edgeSamples = 0
            var transparentCount = 0
            val stepX = maxOf(1, w / 24)
            val stepY = maxOf(1, h / 24)
            for (x in 0 until w step stepX) {
                edgeSamples += 2
                if ((bmp.getPixel(x, 0) ushr 24) < 220) transparentCount++
                if ((bmp.getPixel(x, h - 1) ushr 24) < 220) transparentCount++
            }
            for (y in 0 until h step stepY) {
                edgeSamples += 2
                if ((bmp.getPixel(0, y) ushr 24) < 220) transparentCount++
                if ((bmp.getPixel(w - 1, y) ushr 24) < 220) transparentCount++
            }
            return edgeSamples > 0 && transparentCount * 100 >= edgeSamples * 2
        }
    }
}
