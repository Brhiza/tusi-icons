package com.alice.toast

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.regex.Pattern

/** Shared thumbnail/full icon decoder with cached R.drawable IDs and backdrop preview cache. */
class IconLoader(context: Context) {
    private val app = context.applicationContext
    private val cache: LruCache<String, Bitmap>
    private val packCache: LruCache<String, Bitmap>
    private val backdropCache: LruCache<String, Bitmap>
    private val resIds = ConcurrentHashMap<String, Int>()
    private val executor: ExecutorService
    @Volatile private var preloaded = false

    init {
        BackdropImageStore.init(app)
        val maxMem = Math.min(
            48L * 1024 * 1024,
            Math.max(20L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8),
        ).toInt()
        cache = object : LruCache<String, Bitmap>(maxMem) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
        }
        packCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
        }
        backdropCache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
        }
        val threads = Math.min(4, Math.max(2, Runtime.getRuntime().availableProcessors() / 2))
        executor = Executors.newFixedThreadPool(threads)
    }

    fun preloadResIds() {
        if (preloaded || executor.isShutdown) return
        preloaded = true
        executor.execute {
            try {
                for (field in R.drawable::class.java.fields) {
                    if (field.type == Int::class.javaPrimitiveType) {
                        resIds.putIfAbsent(field.name, field.getInt(null))
                    }
                }
            } catch (_: Throwable) {
                // Fall back to cached getIdentifier lookups.
            }
        }
    }

    @Throws(IOException::class)
    fun openIcon(key: String?): InputStream = openIconStatic(app, key, resIds)

    fun hasOriginalAsset(id: String?): Boolean {
        if (!Product.SMARTISAN || id == null || !id.matches(Regex("[a-zA-Z0-9_]+"))) return false
        val files = assetSet(app, "smartisan")
        if (files.isNotEmpty()) return files.contains("$id.webp") || files.contains("$id.png")
        return try {
            app.assets.open("smartisan/$id.webp").use { true }
        } catch (_: IOException) {
            try {
                app.assets.open("smartisan/$id.png").use { true }
            } catch (_: IOException) {
                false
            }
        }
    }

    fun getCachedThumbnail(key: String?, targetPx: Int): Bitmap? =
        if (key == null) null else cache.get("t:$targetPx:$key")

    fun getCachedFull(key: String?): Bitmap? =
        if (key == null) null else cache.get("f:$key")

    fun getCachedBaseThumbnail(key: String?, targetPx: Int): Bitmap? {
        val baseKey = resolveBaseKey(key) ?: return null
        return getCachedThumbnail(baseKey, targetPx)
    }

    fun getCachedBaseFull(key: String?): Bitmap? {
        val baseKey = resolveBaseKey(key) ?: return null
        return getCachedFull(baseKey)
    }

    fun loadThumbnailSync(key: String?, targetPx: Int): Bitmap? {
        if (key == null) return null
        val cacheKey = "t:$targetPx:$key"
        val cached = cache.get(cacheKey)
        if (cached != null) return cached
        val loaded = decodeSampled(key, targetPx)
        if (loaded != null) cache.put(cacheKey, loaded)
        return loaded
    }

    fun loadFullSync(key: String?): Bitmap? {
        if (key == null) return null
        val cached = getCachedFull(key)
        if (cached != null) return cached
        val loaded = decodeSampled(key, 0)
        if (loaded != null) cache.put("f:$key", loaded)
        return loaded
    }

    fun loadPackPreviewSync(pack: IconSources.PackIcons, name: String?, targetPx: Int): Bitmap? {
        val cacheKey = "${pack.pkg}:$name:$targetPx"
        val cached = packCache.get(cacheKey)
        if (cached != null) return cached
        return try {
            val loaded = pack.bitmap(name, targetPx)
            if (loaded != null) packCache.put(cacheKey, loaded)
            loaded
        } catch (_: RuntimeException) {
            null
        }
    }

    fun getCachedLauncherIcon(component: String?, targetPx: Int): Bitmap? =
        if (component == null) null else packCache.get("app:$targetPx:$component")

    fun loadLauncherIconSync(component: String?, targetPx: Int): Bitmap? {
        if (component == null) return null
        val cacheKey = "app:$targetPx:$component"
        val cached = packCache.get(cacheKey)
        if (cached != null) return cached
        val drawable = RedrawStore.loadLauncherDrawable(app, component) ?: return null
        return try {
            val loaded = LocalIcons.render(drawable, targetPx)
            packCache.put(cacheKey, loaded)
            loaded
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    fun loadPackageIconSync(ctx: Context, packageName: String?, targetPx: Int): Bitmap? {
        if (packageName.isNullOrEmpty()) return null
        val cacheKey = "app:$targetPx:pkg:$packageName"
        val cached = packCache.get(cacheKey)
        if (cached != null) return cached
        val drawable = CustomUiApps.loadPackageDrawable(ctx, packageName) ?: return null
        return try {
            val loaded = LocalIcons.render(drawable, targetPx)
            packCache.put(cacheKey, loaded)
            loaded
        } catch (_: RuntimeException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    fun getBackdropPreview(cacheKey: String?): Bitmap? {
        val bitmap = backdropCache.get(cacheKey)
        return if (bitmap != null && !bitmap.isRecycled) bitmap else null
    }

    fun putBackdropPreview(cacheKey: String?, bmp: Bitmap?) {
        if (bmp != null && !bmp.isRecycled) backdropCache.put(cacheKey, bmp)
    }

    fun trimMemory(aggressive: Boolean) {
        backdropCache.evictAll()
        if (aggressive) {
            cache.evictAll()
            packCache.evictAll()
        } else {
            cache.trimToSize(cache.maxSize() / 2)
            packCache.trimToSize(packCache.maxSize() / 2)
        }
    }

    fun execute(task: Runnable?) {
        if (!executor.isShutdown) executor.execute(task)
    }

    private fun decodeSampled(key: String, maxEdge: Int): Bitmap? =
        decodeSampledStatic(app, key, maxEdge, resIds)

    /** Decode base icon bitmap cleanly at target size (without baking RegionBadge yet). */
    fun loadBaseThumbnailSync(key: String?, targetPx: Int): Bitmap? {
        if (key == null) return null
        val spec = if (key.startsWith("r/")) RegionSeries.parseSynthetic(key.substring(2)) else null
        if (spec == null) return loadThumbnailSync(key, targetPx)
        val baseKey = (if (spec.baseDrawableId.startsWith("series_")) "r/" else "t/") + spec.baseDrawableId
        return loadThumbnailSync(baseKey, targetPx)
    }

    /** Decode base icon bitmap cleanly at full resolution (without baking RegionBadge yet). */
    fun loadBaseFullSync(key: String?): Bitmap? {
        if (key == null) return null
        val spec = if (key.startsWith("r/")) RegionSeries.parseSynthetic(key.substring(2)) else null
        if (spec == null) return loadFullSync(key)
        val baseKey = (if (spec.baseDrawableId.startsWith("series_")) "r/" else "t/") + spec.baseDrawableId
        return loadFullSync(baseKey)
    }

    fun clearBackdropCache() {
        backdropCache.evictAll()
    }

    fun shutdown() {
        executor.shutdownNow()
        backdropCache.evictAll()
    }

    companion object {
        private val STRICT_KEY = Pattern.compile("[tsr]/[a-zA-Z0-9_]+")
        private val STATIC_RES_CACHE = ConcurrentHashMap<String, Int>()
        private const val MAX_SINGLE_READ_BYTES = 2 * 1024 * 1024
        private const val MAX_REUSED_BUF_BYTES = 512 * 1024
        private val DECODE_BUF = ThreadLocal.withInitial { ByteArrayOutputStream(32 * 1024) }
        @Volatile private var sSeriesAssets: Set<String>? = null
        @Volatile private var sSmartisanAssets: Set<String>? = null

        @JvmStatic
        fun isValidKey(key: String?): Boolean = key != null && STRICT_KEY.matcher(key).matches()

        @JvmStatic
        @Throws(IOException::class)
        fun openIconStatic(context: Context, key: String?): InputStream =
            openIconStatic(context, key, STATIC_RES_CACHE)

        private fun assetSet(context: Context, dir: String): Set<String> {
            val isSeries = dir == "series"
            val cached = if (isSeries) sSeriesAssets else sSmartisanAssets
            if (cached != null) return cached
            synchronized(IconLoader::class.java) {
                val cachedInLock = if (isSeries) sSeriesAssets else sSmartisanAssets
                if (cachedInLock != null) return cachedInLock
                val loaded = try {
                    val names = context.assets.list(dir)
                    if (names != null && names.isNotEmpty()) names.toHashSet() else emptySet()
                } catch (_: IOException) {
                    emptySet()
                }
                if (isSeries) sSeriesAssets = loaded else sSmartisanAssets = loaded
                return loaded
            }
        }

        @JvmStatic
        fun resolveBaseKey(key: String?): String? {
            if (key == null || !key.startsWith("r/")) return key
            val spec = RegionSeries.parseSynthetic(key.substring(2)) ?: return key
            return (if (spec.baseDrawableId.startsWith("series_")) "r/" else "t/") + spec.baseDrawableId
        }

        @JvmStatic
        @Throws(IOException::class)
        fun openIconStatic(
            context: Context,
            key: String?,
            resCache: ConcurrentHashMap<String, Int>?,
        ): InputStream {
            if (key != null && key.startsWith("u/")) return FileInputStream(LocalIcons.file(context, key))
            if (key == null || !isValidKey(key)) throw FileNotFoundException()
            val id = key.substring(2)
            if (key.startsWith("s/")) {
                if (!Product.SMARTISAN) throw FileNotFoundException()
                val files = assetSet(context, "smartisan")
                if (files.isNotEmpty()) {
                    val webp = "$id.webp"
                    if (files.contains(webp)) return context.assets.open("smartisan/$webp")
                    val png = "$id.png"
                    if (files.contains(png)) return context.assets.open("smartisan/$png")
                    throw FileNotFoundException()
                }
                return try {
                    context.assets.open("smartisan/$id.webp")
                } catch (_: IOException) {
                    context.assets.open("smartisan/$id.png")
                }
            }
            if (key.startsWith("r/")) {
                val spec = RegionSeries.parseSynthetic(id)
                if (spec != null) {
                    val baseKey = (if (spec.baseDrawableId.startsWith("series_")) "r/" else "t/") + spec.baseDrawableId
                    return openIconStatic(context, baseKey, resCache)
                }
                val files = assetSet(context, "series")
                if (files.isNotEmpty()) {
                    val webp = "$id.webp"
                    if (files.contains(webp)) return context.assets.open("series/$webp")
                    val png = "$id.png"
                    if (files.contains(png)) return context.assets.open("series/$png")
                    throw FileNotFoundException()
                }
                return try {
                    context.assets.open("series/$id.webp")
                } catch (_: IOException) {
                    context.assets.open("series/$id.png")
                }
            }
            val map = resCache ?: STATIC_RES_CACHE
            val cached = map[id]
            val res = if (cached != null) {
                cached
            } else {
                context.resources.getIdentifier(id, "drawable", context.packageName).also { map[id] = it }
            }
            if (res == 0) throw FileNotFoundException()
            return context.resources.openRawResource(res)
        }

        @JvmStatic
        fun decodeBaseForKey(context: Context, key: String?, maxEdge: Int): Bitmap? {
            if (key == null) return null
            val spec = if (key.startsWith("r/")) RegionSeries.parseSynthetic(key.substring(2)) else null
            val baseKey = if (spec == null) key else
                (if (spec.baseDrawableId.startsWith("series_")) "r/" else "t/") + spec.baseDrawableId
            return decodeSampledStatic(context, baseKey, maxEdge, STATIC_RES_CACHE)
        }

        private fun decodeSampledStatic(
            context: Context,
            key: String,
            maxEdge: Int,
            resCache: ConcurrentHashMap<String, Int>,
        ): Bitmap? {
            try {
                val regionSpec = if (key.startsWith("r/")) RegionSeries.parseSynthetic(key.substring(2)) else null
                val baseKey = if (regionSpec == null) key else
                    (if (regionSpec.baseDrawableId.startsWith("series_")) "r/" else "t/") + regionSpec.baseDrawableId
                val opts = BitmapFactory.Options()
                opts.inScaled = false
                val decoded = if (maxEdge > 0) {
                    val baos = DECODE_BUF.get()!!
                    baos.reset()
                    val chunk = ByteArray(16 * 1024)
                    var total = 0
                    var overflow = false
                    openIconStatic(context, baseKey, resCache).use { input ->
                        while (true) {
                            val n = input.read(chunk)
                            if (n == -1) break
                            total += n
                            if (total > MAX_SINGLE_READ_BYTES) {
                                overflow = true
                                break
                            }
                            baos.write(chunk, 0, n)
                        }
                    }
                    if (overflow) {
                        DECODE_BUF.set(ByteArrayOutputStream(32 * 1024))
                        opts.inJustDecodeBounds = true
                        openIconStatic(context, baseKey, resCache).use { bounds ->
                            BitmapFactory.decodeStream(bounds, null, opts)
                        }
                        val longest = Math.max(opts.outWidth, opts.outHeight)
                        if (longest <= 0) return null
                        var sample = 1
                        while (longest / (sample * 2) >= maxEdge) sample *= 2
                        opts.inJustDecodeBounds = false
                        opts.inSampleSize = sample
                        openIconStatic(context, baseKey, resCache).use { input ->
                            BitmapFactory.decodeStream(input, null, opts)
                        }
                    } else {
                        val data = baos.toByteArray()
                        if (baos.size() > MAX_REUSED_BUF_BYTES) {
                            DECODE_BUF.set(ByteArrayOutputStream(32 * 1024))
                        } else {
                            baos.reset()
                        }
                        opts.inJustDecodeBounds = true
                        BitmapFactory.decodeByteArray(data, 0, data.size, opts)
                        val longest = Math.max(opts.outWidth, opts.outHeight)
                        if (longest <= 0) return null
                        var sample = 1
                        while (longest / (sample * 2) >= maxEdge) sample *= 2
                        opts.inJustDecodeBounds = false
                        opts.inSampleSize = sample
                        BitmapFactory.decodeByteArray(data, 0, data.size, opts)
                    }
                } else {
                    openIconStatic(context, baseKey, resCache).use { input ->
                        BitmapFactory.decodeStream(input, null, opts)
                    }
                }
                var bitmap = decoded ?: return null
                if (maxEdge > 0) {
                    val w = bitmap.width
                    val h = bitmap.height
                    val longest = Math.max(w, h)
                    if (longest > maxEdge) {
                        val scale = maxEdge.toFloat() / longest
                        val scaled = Bitmap.createScaledBitmap(
                            bitmap,
                            Math.max(1, Math.round(w * scale)),
                            Math.max(1, Math.round(h * scale)),
                            true,
                        )
                        if (scaled !== bitmap) {
                            bitmap.recycle()
                            bitmap = scaled
                        }
                    }
                }
                if (regionSpec != null) {
                    val badged = RegionBadge.apply(bitmap, regionSpec.badge)
                    if (badged !== bitmap) {
                        bitmap.recycle()
                        bitmap = badged
                    }
                }
                bitmap.setHasMipMap(true)
                return bitmap
            } catch (_: IOException) {
                return null
            } catch (_: Resources.NotFoundException) {
                return null
            } catch (_: OutOfMemoryError) {
                return null
            }
        }
    }
}
