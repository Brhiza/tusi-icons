package com.alice.toast

import android.content.ComponentName
import android.content.Context
import android.graphics.*
import android.net.Uri
import iconkit.PackMapping
import iconkit.ThemeArchive
import iconkit.ThemeVendorRules
import java.io.*
import java.util.*
import java.nio.file.Files
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer
import java.util.regex.Pattern
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** One export snapshot. Resolve the same catalog and choices as the APK writer. */
class ThemeExport : ThemeArchive.Renderer {
    class DynamicSupport {
        @JvmField
        val hasCalendar: Boolean
        @JvmField
        val hasClock: Boolean
        @JvmField
        val hasWeather: Boolean

        constructor(hasCalendar: Boolean, hasClock: Boolean, hasWeather: Boolean) {
            this.hasCalendar = hasCalendar
            this.hasClock = hasClock
            this.hasWeather = hasWeather
        }

        fun hasAny(): Boolean {
            return hasCalendar || hasClock || hasWeather
        }

        fun summary(): String {
            if (!hasAny()) return "当前包暂未内置动态素材，开启后待素材上线自动生效"
            val items = ArrayList<String>(3)
            if (hasCalendar) items.add("动态日历")
            if (hasClock) items.add("动态时钟")
            if (hasWeather) items.add("动态天气")
            val suffix = if (items.size < 3) "（其余素材补齐后自动生效）" else ""
            return "当前包已就绪：" + java.lang.String.join(" / ", items) + suffix
        }

        companion object {
            @JvmField
            val NONE: DynamicSupport = DynamicSupport(false, false, false)
        }
    }

    class FullThemeSupport {
        @JvmField
        val available: Boolean
        @JvmField
        val displayName: String

        constructor(available: Boolean, displayName: String) {
            this.available = available
            this.displayName = displayName
        }

        companion object {
            @JvmField
            val NONE: FullThemeSupport = FullThemeSupport(false, "")
        }
    }

    private var fullThemeMeta: ThemeArchive.FullThemeMeta? = null
    private val catalog: PackWriter
    private val local: MutableMap<String, File> = HashMap()
    private val unadaptedComponents: MutableMap<String, ComponentName> = HashMap()
    private val staticMaskCache: MutableMap<String, ByteArray?> = HashMap()
    private val appContext: Context
    private val maskMode: UnadaptedIconMask.Mode
    private val source: ZipFile
    private val tone: IconTone.Profile?
    private val progress: Consumer<String>
    private val cancelled: AtomicBoolean?
    private val sample: MutableList<String> = ArrayList()
    private val sharedKeys: MutableSet<String> = HashSet()
    private val encodedCache: MutableMap<String, ByteArray> = HashMap()
    private val batchCache: MutableMap<String, ByteArray> = HashMap()
    private val previewBitmaps: MutableMap<String, Bitmap?> = HashMap()
    private val format: ThemeArchive.Format
    private val size: Int
    private val inset: Int
    private val reusable: Bitmap
    private val reusableCanvas: Canvas
    private val paint: Paint = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    private val fullCanvas: Rect
    private val tmpDir: File?
    private var dynamicFontFile: File? = null
    private var dynamicTypeface: Typeface? = null
    private var dynamicTypefaceLoaded: Boolean = false
    private var dynamicMeta: ThemeArchive.DynamicMeta? = null
    @Volatile
    private var cachedClockDialFill: Float = -1f
    @Volatile
    private var cachedVivoWrapperScale: Float = Float.NaN
    @Volatile
    private var cachedClockSurfaceLum: Float = Float.NaN
    private var calendarSelKey: String? = null
    private var clockSelKey: String? = null
    private var weatherSelKey: String? = null
    private var allowDynamicCalendar: Boolean = true
    private var allowDynamicClock: Boolean = true
    private var allowDynamicWeather: Boolean = true
    private var cachedClockDialRaw: Bitmap? = null
    private var cachedCalendarBgRaw: Bitmap? = null
    private val renderPool: ExecutorService
    private val workerScratch: ThreadLocal<WorkerScratch>
    private val workerBitmaps: MutableList<Bitmap?> = Collections.synchronizedList(ArrayList())
    private var cachedBytes: Int = 0
    private var count: Int = 0
    private var total: Int = 0

    private class WorkerScratch(size: Int) {
        @JvmField val bitmap: Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        @JvmField val canvas: Canvas = Canvas(bitmap)
        @JvmField val paint: Paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    }

    private constructor(appContext: Context, labels: PackMapping.Labels, source: ZipFile, tone: IconTone.Profile?,
                        maskMode: UnadaptedIconMask.Mode?, progress: Consumer<String>, format: ThemeArchive.Format,
                        cancelled: AtomicBoolean?, tmpDir: File?) {
        this.appContext = appContext
        this.maskMode = if (maskMode == null) UnadaptedIconMask.Mode.OFF else maskMode
        catalog = PackWriter(labels)
        this.source = source
        this.tone = tone
        this.progress = progress
        this.cancelled = cancelled
        this.tmpDir = tmpDir
        this.format = format
        size = format.canvas()
        inset = format.inset()
        reusable = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        reusableCanvas = Canvas(reusable)
        fullCanvas = Rect(0, 0, size, size)
        val workers = Math.min(4, Math.max(2, Runtime.getRuntime().availableProcessors() / 2))
        renderPool = Executors.newFixedThreadPool(workers) { r ->
            val t = Thread(r,"toast-theme-worker")
            t.setDaemon(true)
            t
        }
        workerScratch = ThreadLocal.withInitial {
            val ws = WorkerScratch(size)
            workerBitmaps.add(ws.bitmap)
            ws
        }
    }

    private fun clearPreviewCache() {
        for (bmp in previewBitmaps.values) {
            if (bmp != null && !bmp.isRecycled) bmp.recycle()
        }
        previewBitmaps.clear()
    }

    private fun close() {
        renderPool.shutdownNow()
        clearPreviewCache()
        synchronized (workerBitmaps) {
            for (bmp in workerBitmaps) {
                if (bmp != null && !bmp.isRecycled) bmp.recycle()
            }
            workerBitmaps.clear()
        }
        reusable.recycle()
        dynamicFontFile?.delete()
        dynamicFontFile = null
        dynamicTypeface = null
        cachedClockDialRaw?.let { if (!it.isRecycled) it.recycle() }
        cachedClockDialRaw = null
        cachedCalendarBgRaw?.let { if (!it.isRecycled) it.recycle() }
        cachedCalendarBgRaw = null
        encodedCache.clear()
        batchCache.clear()
    }

    @Throws(IOException::class)
    private fun readRawIconBytes(openKey: String?, file: File?): ByteArray {
        if (file != null) {
            return Files.readAllBytes(file.toPath())
        }
        synchronized (source) {
            catalog.image(source, openKey).use { input ->
                val raw = ByteArrayOutputStream(16384)
                val buf = ByteArray(16384)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    raw.write(buf, 0, n)
                }
                return raw.toByteArray()
            }
        }
    }

    private fun computeStaticDrawSide(file: File?, raw: Bitmap, targetSize: Int): Int {
        val drawSide = ThemeVendorRules.packDrawSide(format, if (file == null) Product.STYLE else null)
        val safeBox = targetSize - 2 * inset
        if (drawSide <= safeBox) return drawSide
        val bounds = measureOpaqueBounds(raw)
        if (bounds == null) return safeBox
        val cx = raw.width / 2f
        val cy = raw.height / 2f
        val spanX = Math.max(1f, 2f * Math.max(cx - bounds[0], bounds[2] - cx))
        val spanY = Math.max(1f, 2f * Math.max(cy - bounds[1], bounds[3] - cy))
        val pad = if (inset == 0) 2 else 0
        val maxNoClip = ((safeBox - 2 * pad) * Math.min(raw.width.toFloat() / spanX, raw.height.toFloat() / spanY)).toInt()
        return Math.min(drawSide, Math.max(safeBox, maxNoClip))
    }

    private fun computeScaledDrawSide(file: File?, raw: Bitmap, targetSize: Int, userScale: Float): Float {
        val baseSide = computeStaticDrawSide(file, raw, targetSize).toFloat()
        if (userScale <= 1.0f) return Math.max(1f, baseSide * userScale)
        val bbox = measureOpaqueBbox(raw)
        val fill = if (bbox == null) 1.0f else Math.max(bbox[0].toFloat() / raw.width, bbox[1].toFloat() / raw.height)
        return clampScaledSide(targetSize, baseSide, fill, userScale)
    }

    private fun measureDynamicFill(raw: Bitmap?, relPath: String?): Float {
        val isClockHand = relPath != null && (relPath.equals("dynamic/clock_hour.png") ||
                relPath.equals("dynamic/clock_minute.png") ||
                relPath.equals("dynamic/clock_second.png"))
        if (isClockHand) {
            var dialFill = cachedClockDialFill
            if (dialFill > 0f) return dialFill
            try {
                val dialBytes = readAssetBytes("assets/dynamic/clock_dial.png")
                if (dialBytes != null) {
                    val dial = BitmapFactory.decodeByteArray(dialBytes, 0, dialBytes.size)
                    if (dial != null) {
                        try {
                            val bb = measureOpaqueBbox(dial)
                            dialFill = if (bb == null) 1f else Math.max(bb[0].toFloat() / dial.width, bb[1].toFloat() / dial.height)
                        } finally {
                            dial.recycle()
                        }
                        cachedClockDialFill = dialFill
                        return dialFill
                    }
                }
            } catch (ignored: IOException) {
            }
            return 1f
        }
        if (raw == null) return 1f
        val bb = measureOpaqueBbox(raw)
        val fill = if (bb == null) 1f else Math.max(bb[0].toFloat() / raw.width, bb[1].toFloat() / raw.height)
        if ("dynamic/clock_dial.png".equals(relPath)) cachedClockDialFill = fill
        return fill
    }

    private fun plateRect(area: Rect, applyFormatScale: Boolean): RectF {
        if (!applyFormatScale) return RectF(area)
        val pi = ThemeVendorRules.plateInset(format)
        return RectF(pi.toFloat(), pi.toFloat(), (size - pi).toFloat(), (size - pi).toFloat())
    }

    private fun scaledDynamicDst(raw: Bitmap?, relPath: String, targetSize: Int, targetInset: Int, active: IconTone?): RectF {
        val baseSide = targetSize - 2f * targetInset
        if (active == null || active.scale == IconTone.DEFAULT_SCALE) {
            return RectF(targetInset.toFloat(), targetInset.toFloat(), (targetSize - targetInset).toFloat(), (targetSize - targetInset).toFloat())
        }
        val f = active.scaleFactor()
        val desiredSide = if (f <= 1f) Math.max(1f, baseSide * f)
                else clampScaledSide(targetSize, baseSide, measureDynamicFill(raw, relPath), f)
        val c = targetSize / 2f
        val half = desiredSide / 2f
        return RectF(c - half, c - half, c + half, c + half)
    }

    @Throws(IOException::class)
    private fun draw(canvas: Canvas, key: String?, area: Rect, localPaint: Paint, applyFormatScale: Boolean) {
        if (key != null && key.startsWith("u_mask/")) {
            val cn = unadaptedComponents[key]
            if (cn == null) return
            val targetSize = if (applyFormatScale) size else Math.max(area.width(), area.height())
            val targetInset = if (applyFormatScale) inset else 0
            val rawApp = UnadaptedIconMask.loadAppIconBitmap(appContext.packageManager, cn, 288)
            if (rawApp == null) return
            var styled: Bitmap? = null
            try {
                styled = UnadaptedIconMask.stylizeAppIcon(
                        appContext, rawApp, targetSize, targetInset, Product.STYLE,
                        resolveGlobalStyleBackdrop(), resolveGlobalStyleTone(), themeAccentColor())
                if (styled != null) {
                    localPaint.setColorFilter(null)
                    canvas.save()
                    canvas.clipRect(area)
                    canvas.drawBitmap(styled, null, RectF(area), localPaint)
                    canvas.restore()
                }
            } finally {
                if (styled != null && styled !== rawApp && !styled.isRecycled) styled.recycle()
                if (!rawApp.isRecycled) rawApp.recycle()
            }
            return
        }
        val file = local[key]
        val regionSpec = if (file == null) RegionSeries.parseSynthetic(key) else null
        val openKey = if (regionSpec != null) regionSpec.baseDrawableId else key
        val rawBytes = readRawIconBytes(openKey, file)
        val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
        if (raw == null) throw IOException("图标文件损坏，请重新选图")
        var composed: Bitmap? = null
        var badged: Bitmap? = null
        try {
            val selKey = catalog.selectionKey(key)
            val active = if (tone == null) null else tone.resolve(selKey)
            val bg = if (tone == null) null else tone.resolveBackdrop(selKey)
            if (regionSpec != null) {
                // Composite backdrop/tone on the clean base icon first, then overlay the region badge last.
                if (bg != null && bg.hasPlate()) {
                    val plateArea = plateRect(area, applyFormatScale)
                    composed = IconTone.applyBitmap(raw, active, bg, Math.max(Math.round(plateArea.width()), Math.round(plateArea.height())))
                    badged = RegionBadge.apply(composed, regionSpec.badge)
                    localPaint.setColorFilter(null)
                    canvas.save()
                    canvas.clipRect(area)
                    canvas.drawBitmap(badged, null, plateArea, localPaint)
                    canvas.restore()
                } else {
                    val baseSize = if (applyFormatScale) size else Math.max(area.width(), area.height())
                    val userScale = if (active == null) 1f else active.scaleFactor()
                    val activeNoScale = if (active == null) null else active.withoutScale()
                    val overlayOnly = if (bg != null && bg.hasOverlay()) bg else null
                    val unbadged = IconTone.applyBitmap(raw, activeNoScale, overlayOnly, baseSize)
                    var canvasBmp: Bitmap? = null
                    try {
                        val scaledSide = if (applyFormatScale)
                                computeScaledDrawSide(file, raw, size, userScale)
                                else Math.min(area.width().toFloat(), area.height().toFloat()) * userScale
                        canvasBmp = Bitmap.createBitmap(baseSize, baseSize, Bitmap.Config.ARGB_8888)
                        val tmpCanvas = Canvas(canvasBmp)
                        val scale = scaledSide / Math.max(unbadged.width, unbadged.height)
                        val x = unbadged.width * scale / 2f
                        val y = unbadged.height * scale / 2f
                        tmpCanvas.drawBitmap(unbadged, null, RectF(baseSize / 2f - x, baseSize / 2f - y,
                                baseSize / 2f + x, baseSize / 2f + y), localPaint)
                        composed = canvasBmp
                        canvasBmp = null
                        badged = RegionBadge.apply(composed, regionSpec.badge)
                        localPaint.setColorFilter(null)
                        canvas.save()
                        canvas.clipRect(area)
                        canvas.drawBitmap(badged, null, RectF(area), localPaint)
                        canvas.restore()
                    } finally {
                        if (canvasBmp != null && !canvasBmp.isRecycled) canvasBmp.recycle()
                        if (unbadged !== raw && unbadged !== composed && !unbadged.isRecycled) unbadged.recycle()
                    }
                }
            } else if (bg != null && bg.hasPlate()) {
                val plateArea = plateRect(area, applyFormatScale)
                canvas.save()
                canvas.clipRect(area)
                IconBackdrop.drawForegroundOnBackdrop(canvas, plateArea, raw, active, bg, localPaint)
                canvas.restore()
            } else if ((bg != null && bg.hasOverlay()) || (active != null && (active.hasPixelEffect() || active.hasPreGrade()))) {
                var fgArea: RectF
                var fgTone = active
                if (applyFormatScale) {
                    val userScale = if (active == null) 1f else active.scaleFactor()
                    val half = computeScaledDrawSide(file, raw, size, userScale) / 2f
                    fgArea = RectF(area.centerX() - half, area.centerY() - half,
                            area.centerX() + half, area.centerY() + half)
                    fgTone = if (active == null) null else active.withoutScale()
                } else {
                    fgArea = RectF(area)
                }
                canvas.save()
                canvas.clipRect(area)
                IconBackdrop.drawForegroundOnBackdrop(canvas, fgArea, raw, fgTone, if (bg != null && bg.hasOverlay()) bg else null, localPaint)
                canvas.restore()
            } else {
                localPaint.setColorFilter(if (active == null) null else active.filter)
                val userScale = if (active == null) 1f else active.scaleFactor()
                val drawSide = if (applyFormatScale)
                        computeScaledDrawSide(file, raw, size, userScale)
                        else Math.min(area.width().toFloat(), area.height().toFloat()) * userScale
                val scale = drawSide / Math.max(raw.width, raw.height)
                val x = raw.width * scale / 2f
                val y = raw.height * scale / 2f
                canvas.save()
                canvas.clipRect(area)
                canvas.drawBitmap(raw, null, RectF(area.centerX() - x, area.centerY() - y,
                        area.centerX() + x, area.centerY() + y), localPaint)
                canvas.restore()
            }
        } finally {
            if (badged != null && badged !== composed) badged.recycle()
            if (composed != null && composed !== raw) composed.recycle()
            raw.recycle()
        }
    }

    @Throws(IOException::class)
    private fun renderPreviewBitmap(key: String): Bitmap {
        val cached = previewBitmaps[key]
        if (cached != null && !cached.isRecycled) return cached
        val previewEdge = 288
        val bmp = Bitmap.createBitmap(previewEdge, previewEdge, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        try {
            draw(c, key, Rect(0, 0, previewEdge, previewEdge), p, false)
        } catch (e: IOException) {
            bmp.recycle()
            throw e
        } catch (e: RuntimeException) {
            bmp.recycle()
            throw e
        }
        previewBitmaps.put(key, bmp)
        return bmp
    }

    @Throws(IOException::class)
    override fun prepareBatch(keys: List<String>?) {
        checkCancel(cancelled)
        clearPreviewCache()
        batchCache.clear()
        if (keys == null || keys.isEmpty()) return
        val unique = LinkedHashSet<String>()
        for (key in keys) {
            if (!encodedCache.containsKey(key)) unique.add(key)
        }
        if (unique.size <= 1) return
        val futures = LinkedHashMap<String, java.util.concurrent.Future<ByteArray>>(unique.size)
        for (key in unique) {
            futures.put(key, renderPool.submit<ByteArray> {
                checkCancel(cancelled)
                val ws = workerScratch.get()!!
                ws.bitmap.eraseColor(Color.TRANSPARENT)
                draw(ws.canvas, key, fullCanvas, ws.paint, true)
                val buf = ByteArrayOutputStream(32768)
                if (!ws.bitmap.compress(Bitmap.CompressFormat.PNG, 100, buf))
                    throw IOException("图标写入失败，请检查存储空间")
                buf.toByteArray()
            })
        }
        try {
            for (e in futures.entries) {
                checkCancel(cancelled)
                batchCache.put(e.key, e.value.get())
            }
        } catch (e: ExecutionException) {
            for (f in futures.values) f.cancel(true)
            val cause = e.cause
            if (cause is IOException) throw (cause as IOException)
            throw IOException(if (cause != null && cause.message != null) cause.message else "图标渲染失败", cause)
        } catch (e: InterruptedException) {
            for (f in futures.values) f.cancel(true)
            Thread.currentThread().interrupt()
            throw InterruptedIOException("已取消导出")
        }
    }

    @Throws(IOException::class)
    override fun icon(key: String, out: OutputStream) {
        checkCancel(cancelled)
        if (count % 40 == 0) progress.accept("打包 " + count + " / " + total)
        val cached = encodedCache[key]
        if (cached != null) {
            out.write(cached)
            count++
            return
        }
        val prepared = batchCache.remove(key)
        if (prepared != null) {
            if (sharedKeys.contains(key) && cachedBytes + prepared.size <= PNG_CACHE_LIMIT) {
                encodedCache.put(key, prepared)
                cachedBytes+=prepared.size
            }
            out.write(prepared)
            count++
            return
        }
        reusable.eraseColor(Color.TRANSPARENT)
        draw(reusableCanvas, key, fullCanvas, paint, true)
        if (sharedKeys.contains(key) && cachedBytes < PNG_CACHE_LIMIT) {
            val buf = ByteArrayOutputStream(32768)
            if (!reusable.compress(Bitmap.CompressFormat.PNG, 100, buf)) throw IOException("图标写入失败，请检查存储空间")
            val png = buf.toByteArray()
            if (cachedBytes + png.size <= PNG_CACHE_LIMIT) {
                encodedCache.put(key, png)
                cachedBytes+=png.size
            }
            out.write(png)
        } else {
            if (!reusable.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IOException("图标写入失败，请检查存储空间")
        }
        count++
    }

    @Throws(IOException::class)
    override fun preview(offset: Int, cols: Int, rows: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
        checkCancel(cancelled)
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(page)
            val darkHero = tone != null && IconBackdrop.needsDarkPreview(tone.backdrop, tone.global)
            if (offset == 0 && darkHero) {
                val heroPaint = Paint(Paint.DITHER_FLAG)
                heroPaint.setShader(LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
                        intArrayOf(0xff0e2356.toInt(), 0xff144c72.toInt(), 0xff156e7f.toInt(), 0xff0e224f.toInt()),
                        null, Shader.TileMode.CLAMP))
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), heroPaint)
            } else {
                canvas.drawColor(if (offset == 0) 0xfffaf5ee.toInt() else 0xff2c3039.toInt())
            }
            val cell = Math.min(w / cols, h / rows)
            val half = cell * 36 / 100
            val clipHalf = cell / 2
            val drawPaint = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            for (i in 0 until (cols * rows)) {
                val x = (2 * (i % cols) + 1) * w / (2 * cols)
                val y = (2 * (i / cols) + 1) * h / (2 * rows)
                canvas.save()
                canvas.clipRect(x - clipHalf, y - clipHalf, x + clipHalf, y + clipHalf)
                val bmp = renderPreviewBitmap(sample[(offset + i) % sample.size])
                canvas.drawBitmap(bmp, null, Rect(x - half, y - half, x + half, y + half), drawPaint)
                canvas.restore()
            }
            if (!page.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 90, out))
                throw IOException("预览图写入失败")
        } finally { page.recycle() }
    }

    @Throws(IOException::class)
    override fun renderUnadaptedMaskAsset(slot: String?, targetSize: Int): ByteArray? {
        if (!maskMode.includesStatic() || slot == null || targetSize <= 0) return null
        val cacheKey = slot + "@" + targetSize
        synchronized (staticMaskCache) {
            if (staticMaskCache.containsKey(cacheKey)) return staticMaskCache[cacheKey]
        }
        val rendered: ByteArray? = UnadaptedIconMask.renderVendorSlot(
                appContext, slot, targetSize, Product.STYLE, resolveGlobalStyleBackdrop(), resolveGlobalStyleTone(), themeAccentColor())
        synchronized (staticMaskCache) {
            staticMaskCache.put(cacheKey, rendered)
        }
        return rendered
    }

    override fun hasDynamicAsset(relPath: String?): Boolean {
        if (relPath == null || relPath.isEmpty()) return false
        synchronized (source) {
            if (relPath.startsWith("dynamic/")) {
                return source.getEntry("assets/" + relPath) != null
            }
            return hasApkDrawable(source, relPath)
        }
    }

    override fun allowDynamicSlot(slot: String?): Boolean {
        if ("calendar".equals(slot)) return allowDynamicCalendar
        if ("clock".equals(slot)) return allowDynamicClock
        if ("weather".equals(slot)) return allowDynamicWeather
        return true
    }

    private fun isSlotCustomized(choices: Map<String, String?>?, vararg pkgs: String): Boolean {
        if (choices == null || choices.isEmpty()) return false
        val targetSet = pkgs.toHashSet()
        for (flat in choices.keys) {
            val pkg = entryPackage(flat)
            if (targetSet.contains(pkg)) return true
        }
        return false
    }

    private fun resolveDynamicSelectionKeys(icons: Map<String, String>, choices: Map<String, String?>?,
                                             useOriginals: Boolean, seriesOverrides: Map<String, String>?) {
        val calPkgs = arrayOf(
                "com.bbk.calendar", "com.android.calendar", "com.xiaomi.calendar",
                "com.huawei.calendar", "com.hihonor.calendar", "com.coloros.calendar"
        )
        val clkPkgs = arrayOf(
                "com.android.BBKClock", "com.android.bbkclock", "com.android.deskclock",
                "com.miui.deskclock", "com.huawei.deskclock", "com.hihonor.deskclock",
                "com.coloros.alarmclock"
        )
        val wthPkgs = arrayOf(
                "com.vivo.weather", "com.miui.weather2", "com.miui.weather", "com.huawei.android.totemweather",
                "com.hihonor.android.totemweather", "com.coloros.weather2"
        )
        calendarSelKey = pickDynamicSelKey(icons, *calPkgs)
        clockSelKey = pickDynamicSelKey(icons, *clkPkgs)
        weatherSelKey = pickDynamicSelKey(icons, *wthPkgs)
        allowDynamicCalendar = !isSlotCustomized(choices, *calPkgs) &&
                !(useOriginals && calendarSelKey != null && calendarSelKey!!.startsWith("s/"))
        allowDynamicClock = !isSlotCustomized(choices, *clkPkgs) &&
                !(useOriginals && clockSelKey != null && clockSelKey!!.startsWith("s/"))
        allowDynamicWeather = !isSlotCustomized(choices, *wthPkgs) &&
                !(useOriginals && weatherSelKey != null && weatherSelKey!!.startsWith("s/"))
    }

    private fun pickDynamicSelKey(icons: Map<String, String>, vararg pkgs: String): String? {
        var first: String? = null
        for (pkg in pkgs) {
            val drawableId = icons[pkg]
            if (drawableId == null) continue
            val sel = catalog.selectionKey(drawableId)
            if (sel == null) continue
            if (tone != null && tone.hasOverride(sel)) return sel
            if (first == null) first = sel
        }
        return first
    }

    private fun resolveDynamicTone(role: DynamicIconStyle.Role): IconTone? {
        if (tone == null) return null
        val key = DynamicIconStyle.kindKey(role, calendarSelKey, clockSelKey, weatherSelKey)
        return if (key == null) null else tone.resolve(key)
    }

    private fun resolveDynamicBackdrop(role: DynamicIconStyle.Role): IconBackdrop? {
        if (tone == null) return null
        val key = DynamicIconStyle.kindKey(role, calendarSelKey, clockSelKey, weatherSelKey)
        return if (key == null) null else tone.resolveBackdrop(key)
    }

    private fun resolveGlobalStyleBackdrop(): IconBackdrop? {
        if (tone == null || !Product.BACKDROP || !tone.backdrop.hasPlate()) return null
        return tone.backdrop
    }

    private fun resolveGlobalStyleTone(): IconTone? {
        if (tone == null || tone.global.isDefault) return null
        return tone.global
    }

    private fun themeAccentColor(): Int {
        try {
            if (fullThemeMeta == null) fullThemeMeta = ThemeArchive.FullThemeMeta.parse(readFullThemeMeta())
            return parseColorInt(fullThemeMeta?.accent, 0)
        } catch (ignored: IOException) {
            return 0
        }
    }

    @Throws(IOException::class)
    private fun getCachedDynamicBase(clock: Boolean): Bitmap? {
        if (clock) {
            cachedClockDialRaw?.let { if (!it.isRecycled) return it }
            val path = if (hasDynamicAsset("dynamic/clock_bg.png")) "assets/dynamic/clock_bg.png" else "assets/dynamic/clock_dial.png"
            val bytes = readAssetBytes(path)
            if (bytes == null) return null
            cachedClockDialRaw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            return cachedClockDialRaw
        }
        cachedCalendarBgRaw?.let { if (!it.isRecycled) return it }
        val bytes = readAssetBytes("assets/dynamic/calendar_bg.png")
        if (bytes == null) return null
        cachedCalendarBgRaw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        return cachedCalendarBgRaw
    }

    @Throws(IOException::class)
    override fun readDynamicMeta(): ByteArray? {
        var rawBytes: ByteArray
        synchronized (source) {
            val entry = source.getEntry("assets/dynamic/meta.json")
            if (entry == null) return null
            source.getInputStream(entry).use { input ->
                val raw = ByteArrayOutputStream(1024)
                val buf = ByteArray(1024)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    raw.write(buf, 0, n)
                }
                rawBytes = raw.toByteArray()
            }
        }
        return DynamicIconStyle.adaptDynamicMetaJson(
                rawBytes,
                resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_CALENDAR),
                resolveDynamicTone(DynamicIconStyle.Role.BASE_CALENDAR),
                resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_WEATHER),
                resolveDynamicTone(DynamicIconStyle.Role.BASE_WEATHER))
    }

    @Throws(IOException::class)
    override fun readDynamicFont(): ByteArray? {
        synchronized (source) {
            val entry = source.getEntry("assets/dynamic/digits.ttf")
            if (entry == null) return null
            source.getInputStream(entry).use { input ->
                val raw = ByteArrayOutputStream(8192)
                val buf = ByteArray(4096)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    raw.write(buf, 0, n)
                }
                return raw.toByteArray()
            }
        }
    }

    @Throws(IOException::class)
    private fun loadDynamicTypeface(): Typeface? {
        if (dynamicTypefaceLoaded) return dynamicTypeface
        dynamicTypefaceLoaded = true
        val fontBytes = readDynamicFont()
        if (fontBytes == null || fontBytes.size == 0) return null
        dynamicFontFile = if (tmpDir == null)
                File.createTempFile("toast-digits-",".ttf")
                else File.createTempFile("toast-digits-",".ttf", tmpDir)
        FileOutputStream(dynamicFontFile).use { fos ->
            fos.write(fontBytes)
        }
        dynamicTypeface = Typeface.createFromFile(dynamicFontFile)
        return dynamicTypeface
    }

    @Throws(IOException::class)
    override fun renderStyledCalendarDay(day: Int, targetSize: Int, targetInset: Int, out: OutputStream): Boolean {
        checkCancel(cancelled)
        val tf = loadDynamicTypeface()
        if (tf == null) return false
        val meta = dynamicMeta ?: ThemeArchive.DynamicMeta.parse(readDynamicMeta()).also { dynamicMeta = it }
        var bgBytes: ByteArray
        synchronized (source) {
            val entry = source.getEntry("assets/dynamic/calendar_bg.png")
            if (entry == null) return false
            source.getInputStream(entry).use { input ->
                val bufOut = ByteArrayOutputStream(16384)
                val buf = ByteArray(16384)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    bufOut.write(buf, 0, n)
                }
                bgBytes = bufOut.toByteArray()
            }
        }
        val bg = BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.size)
        if (bg == null) return false
        val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(canvasBmp)
            val active = resolveDynamicTone(DynamicIconStyle.Role.BASE_CALENDAR)
            val bd = resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_CALENDAR)
            val dst = scaledDynamicDst(bg,"dynamic/calendar_bg.png", targetSize, targetInset, active)
            DynamicIconStyle.drawCalendarDayStyled(c, targetSize, targetInset, format, bg, day, tf, meta, dst, active, bd,
                    { cancelled != null && cancelled.get() })
            return canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        } finally {
            bg.recycle()
            canvasBmp.recycle()
        }
    }

    @Throws(IOException::class)
    override fun renderVivoWeatherSprite(relPath: String, targetSize: Int, targetInset: Int, out: OutputStream): Boolean {
        checkCancel(cancelled)
        val rawBytes = readAssetBytes("assets/" + relPath)
        if (rawBytes == null) return false
        val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
        if (raw == null) return false
        val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(canvasBmp)
            val imgPaint = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            val active = resolveDynamicTone(DynamicIconStyle.Role.BASE_WEATHER)
            val bd = resolveDynamicBackdrop(DynamicIconStyle.Role.BASE_WEATHER)
            val dst = scaledDynamicDst(raw, relPath, targetSize, targetInset, active)
            DynamicIconStyle.drawBaseLayer(c, targetSize, targetInset, format, raw, dst, active, bd, imgPaint, false,
                    { cancelled != null && cancelled.get() })
            return canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        } finally {
            raw.recycle()
            canvasBmp.recycle()
        }
    }

    @Throws(IOException::class)
    override fun dynamicAsset(relPath: String, targetSize: Int, targetInset: Int, out: OutputStream) {
        dynamicAsset(relPath, targetSize, targetInset, 0, out)
    }

    @Throws(IOException::class)
    override fun dynamicAsset(relPath: String, targetSize: Int, targetInset: Int, rotateDegrees: Int, out: OutputStream) {
        checkCancel(cancelled)
        val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(canvasBmp)
            if (rotateDegrees != 0) {
                c.rotate(rotateDegrees.toFloat(), targetSize / 2f, targetSize / 2f)
            }
            val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            val dst = Rect(targetInset, targetInset, targetSize - targetInset, targetSize - targetInset)
            if (relPath.startsWith("dynamic/")) {
                var rawBytes: ByteArray
                synchronized (source) {
                    var entry = source.getEntry("assets/" + relPath)
                    if (entry == null) throw IOException("缺少动态图标素材：" + relPath)
                    source.getInputStream(entry).use { input ->
                        val bufOut = ByteArrayOutputStream(16384)
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            bufOut.write(buf, 0, n)
                        }
                        rawBytes = bufOut.toByteArray()
                    }
                }
                val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                if (raw == null) throw IOException("动态图标素材损坏：" + relPath)
                try {
                    val role = DynamicIconStyle.classifyThemeAsset(
                            relPath, !format.vivo() && hasDynamicAsset("dynamic/clock_bg.png"))
                    val active = resolveDynamicTone(role)
                    val bd = resolveDynamicBackdrop(role)
                    val dstF = scaledDynamicDst(raw, relPath, targetSize, targetInset, active)
                    if (role === DynamicIconStyle.Role.OVERLAY_CLOCK ||
                            role === DynamicIconStyle.Role.OVERLAY_CALENDAR_DIGIT) {
                        val isClock = (role === DynamicIconStyle.Role.OVERLAY_CLOCK)
                        val refBase = getCachedDynamicBase(isClock)
                        var surfLum = Float.NaN
                        if (isClock && ((bd != null && bd.hasPlate()) || (active != null && (active.hasPixelEffect() || active.hasPreGrade())))) {
                            surfLum = cachedClockSurfaceLum
                            if (surfLum.isNaN()) {
                                val dialKey = if (hasDynamicAsset("dynamic/clock_bg.png")) "dynamic/clock_bg.png" else "dynamic/clock_dial.png"
                                val dialDst = scaledDynamicDst(refBase, dialKey, targetSize, targetInset, active)
                                surfLum = DynamicIconStyle.measureRenderedClockLum(targetSize, targetInset, format, refBase, dialDst, active, bd,
                                        { cancelled != null && cancelled.get() })
                                cachedClockSurfaceLum = surfLum
                            }
                        }
                        DynamicIconStyle.drawOverlayLayer(c, targetSize, targetInset, format, raw, refBase, dstF, active, bd, p,
                                isClock, surfLum, { cancelled != null && cancelled.get() })
                    } else if (role === DynamicIconStyle.Role.BASE_CLOCK) {
                        DynamicIconStyle.drawBaseLayer(c, targetSize, targetInset, format, raw, dstF, active, bd, p,
                                true, { cancelled != null && cancelled.get() })
                    } else {
                        DynamicIconStyle.drawBaseLayer(c, targetSize, targetInset, format, raw, dstF, active, bd, p,
                                false, { cancelled != null && cancelled.get() })
                    }
                } finally {
                    raw.recycle()
                }
            } else {
                var rawBytes: ByteArray
                synchronized (source) {
                    val webp = "res/drawable-nodpi-v4/" + relPath + ".webp"
                    val png = "res/drawable-nodpi-v4/" + relPath + ".png"
                    var entry = source.getEntry(webp)
                    if (entry == null) entry = source.getEntry(png)
                    if (entry == null) throw IOException("缺少动态日历图标：" + relPath)
                    source.getInputStream(entry).use { input ->
                        val bufOut = ByteArrayOutputStream(16384)
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            bufOut.write(buf, 0, n)
                        }
                        rawBytes = bufOut.toByteArray()
                    }
                }
                val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                if (raw == null) throw IOException("动态日历图标损坏：" + relPath)
                try {
                    val calKey = if (calendarSelKey != null) calendarSelKey else ("t/" + relPath)
                    val active = if (tone == null) null else tone.resolve(calKey)
                    val bg = if (tone == null) null else tone.resolveBackdrop(calKey)
                    if (bg != null && bg.hasPlate()) {
                        val plateArea = DynamicIconStyle.dynamicPlateRect(format, targetSize, targetInset)
                        IconBackdrop.drawForegroundOnBackdrop(c, plateArea, raw, active, bg, p)
                    } else if ((bg != null && bg.hasOverlay()) || (active != null && (active.hasPixelEffect() || active.hasPreGrade()))) {
                        val fgArea = scaledDynamicDst(raw, relPath, targetSize, targetInset, active)
                        c.save()
                        c.clipRect(0, 0, targetSize, targetSize)
                        IconBackdrop.drawForegroundOnBackdrop(c, fgArea, raw, if (active == null) null else active.withoutScale(),
                                if (bg != null && bg.hasOverlay()) bg else null, p)
                        c.restore()
                    } else {
                        p.setColorFilter(if (active == null) null else active.filter)
                        val userScale = if (active == null) 1f else active.scaleFactor()
                        val baseSide = dst.width().toFloat()
                        val scaledSide = if (userScale <= 1f) Math.max(1f, baseSide * userScale)
                                else clampScaledSide(targetSize, baseSide, measureDynamicFill(raw, relPath), userScale)
                        val scale = scaledSide / Math.max(raw.width, raw.height)
                        val hw = raw.width * scale / 2f
                        val hh = raw.height * scale / 2f
                        c.save()
                        c.clipRect(0, 0, targetSize, targetSize)
                        c.drawBitmap(raw, null, RectF(targetSize / 2f - hw, targetSize / 2f - hh,
                                targetSize / 2f + hw, targetSize / 2f + hh), p)
                        c.restore()
                    }
                } finally {
                    raw.recycle()
                }
            }
            if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("动态图标写入失败")
            }
        } finally {
            canvasBmp.recycle()
        }
    }

    @Throws(IOException::class)
    override fun wallpaper(w: Int, h: Int, lock: Boolean, png: Boolean, out: OutputStream) {
        checkCancel(cancelled)
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(page)
            val top = if (lock) 0xff222731.toInt() else 0xfffcf8f2.toInt()
            val mid = if (lock) 0xff2d3442.toInt() else 0xfff4ece0.toInt()
            val bottom = if (lock) 0xff1d212a.toInt() else 0xffebe0d0.toInt()
            val wallPaint = Paint(Paint.DITHER_FLAG)
            wallPaint.setShader(LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(top, mid, bottom),
                    floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP))
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), wallPaint)
            if (!page.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 86, out))
                throw IOException("壁纸写入失败")
        } finally { page.recycle() }
    }

    @Throws(IOException::class)
    private fun readAssetBytes(fullAssetPath: String): ByteArray? {
        synchronized (source) {
            val entry = source.getEntry(fullAssetPath)
            if (entry == null) return null
            source.getInputStream(entry).use { input ->
                val raw = ByteArrayOutputStream(8192)
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    raw.write(buf, 0, n)
                }
                return raw.toByteArray()
            }
        }
    }

    override fun hasFullThemeAsset(relPath: String?): Boolean {
        if (relPath == null || relPath.isEmpty()) return false
        synchronized (source) {
            return source.getEntry("assets/" + relPath) != null
        }
    }

    @Throws(IOException::class)
    override fun readFullThemeMeta(): ByteArray? {
        return readAssetBytes("assets/theme/theme.json")
    }

    @Throws(IOException::class)
    private fun resolveVivoWrapperScale(relPath: String, fallbackRaw: ByteArray): Float {
        val cached = cachedVivoWrapperScale
        if (!cached.isNaN()) return cached
        val userScale = tone!!.global.scaleFactor()
        var eff = userScale
        if (userScale > 1.0f) {
            var bgBytes = if ("theme/launcher_icon_bg_solid.png".equals(relPath))
                    fallbackRaw else readAssetBytes("assets/theme/launcher_icon_bg_solid.png")
            if (bgBytes == null) bgBytes = fallbackRaw
            val bg = BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.size)
            if (bg != null) {
                try {
                    val bb = measureOpaqueBbox(bg)
                    if (bb != null) {
                        val w = bg.width
                        val h = bg.height
                        val bgFill = Math.max(bb[0].toFloat() / w, bb[1].toFloat() / h)
                        val maxScale = (Math.max(1f, Math.min(w, h) - 8f) / Math.max(1f, Math.min(w, h).toFloat())) / Math.max(0.1f, bgFill)
                        eff = Math.min(userScale, Math.max(1.0f, maxScale))
                    }
                } finally {
                    bg.recycle()
                }
            }
        }
        cachedVivoWrapperScale = eff
        return eff
    }

    @Throws(IOException::class)
    private fun maybeScaleVivoWrapperAsset(relPath: String, raw: ByteArray): ByteArray {
        if (!format.vivo() || tone == null || tone.global.scale == IconTone.DEFAULT_SCALE) {
            return raw
        }
        if (!isVivoWrapperAsset(relPath)) return raw
        val effScale = resolveVivoWrapperScale(relPath, raw)
        if (Math.abs(effScale - 1.0f) < 0.001f) return raw
        val src = BitmapFactory.decodeByteArray(raw, 0, raw.size)
        if (src == null) return raw
        val dst = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(dst)
            val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            val hw = src.width * effScale / 2f
            val hh = src.height * effScale / 2f
            val cx = src.width / 2f
            val cy = src.height / 2f
            c.drawBitmap(src, null, RectF(cx - hw, cy - hh, cx + hw, cy + hh), p)
            val out = ByteArrayOutputStream(raw.size)
            return if (dst.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else raw
        } finally {
            src.recycle()
            dst.recycle()
        }
    }

    @Throws(IOException::class)
    override fun readFullThemeAssetBytes(relPath: String?): ByteArray? {
        if (relPath == null || relPath.isEmpty()) return null
        val raw = readAssetBytes("assets/" + relPath)
        if (raw == null) return null
        val globalBg = resolveGlobalStyleBackdrop()
        if (globalBg != null && isVivoWrapperAsset(relPath)) {
            val bo = BitmapFactory.Options()
            bo.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bo)
            val w = if (bo.outWidth > 0) bo.outWidth else (if ("theme/launcher_icon_mask.png".equals(relPath)) 168 else 240)
            val h = if (bo.outHeight > 0) bo.outHeight else w
            val globalTone = resolveGlobalStyleTone()
            val accent = themeAccentColor()
            val styled: ByteArray?
            if ("theme/launcher_icon_mask.png".equals(relPath)) {
                styled = DynamicIconStyle.renderWrapperMask(w, h, format, globalBg, globalTone)
            } else if ("theme/launcher_icon_bg_solid.png".equals(relPath)) {
                styled = DynamicIconStyle.renderWrapperPlate(w, h, format, globalBg, globalTone, accent, false)
            } else if ("theme/launcher_icon_bg_frost.png".equals(relPath)) {
                styled = DynamicIconStyle.renderWrapperPlate(w, h, format, globalBg, globalTone, accent, true)
            } else {
                styled = DynamicIconStyle.renderFolderPlate(w, h, globalBg, globalTone, accent, true)
            }
            if (styled != null) return styled
        }
        return maybeScaleVivoWrapperAsset(relPath, raw)
    }

    @Throws(IOException::class)
    private fun decodeAssetBitmap(relPath: String): Bitmap? {
        val raw = readAssetBytes("assets/" + relPath)
        if (raw == null) return null
        return BitmapFactory.decodeByteArray(raw, 0, raw.size)
    }

    @Throws(IOException::class)
    override fun themeImage(relPath: String, targetW: Int, targetH: Int, png: Boolean, out: OutputStream) {
        checkCancel(cancelled)
        if (png && isFolderPlateAsset(relPath)) {
            val globalBg = resolveGlobalStyleBackdrop()
            if (globalBg != null) {
                val styledFolder = DynamicIconStyle.renderFolderPlate(
                        targetW, targetH, globalBg, resolveGlobalStyleTone(), themeAccentColor(), relPath.endsWith("_dark.png"))
                if (styledFolder != null) {
                    out.write(styledFolder)
                    return
                }
            }
        }
        val src = decodeAssetBitmap(relPath)
        if (src == null) throw IOException("缺少完整主题素材：" + relPath)
        val dst = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(dst)
            val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            if (png && isFolderPlateAsset(relPath)) {
                val globalTone = resolveGlobalStyleTone()
                if (globalTone != null && globalTone.filter != null) p.setColorFilter(globalTone.filter)
            }
            if (png) {
                c.drawBitmap(src, null, Rect(0, 0, targetW, targetH), p)
            } else {
                val crop = centerCropRect(src.width, src.height, targetW, targetH)
                c.drawBitmap(src, crop, Rect(0, 0, targetW, targetH), p)
            }
            if (!dst.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 86, out)) {
                throw IOException("主题图片写入失败：" + relPath)
            }
        } finally {
            src.recycle()
            dst.recycle()
        }
    }

    @Throws(IOException::class)
    override fun themeImageNinePatch(relPath: String, targetW: Int, targetH: Int): ByteArray? {
        checkCancel(cancelled)
        val src = decodeAssetBitmap(relPath)
        if (src == null) return null
        val nw = targetW + 2
        val nh = targetH + 2
        val dst = Bitmap.createBitmap(nw, nh, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(dst)
            val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            val crop = centerCropRect(src.width, src.height, targetW, targetH)
            c.drawBitmap(src, crop, Rect(1, 1, targetW + 1, targetH + 1), p)
            for (x in 1..targetW) {
                dst.setPixel(x, 0, 0xFF000000.toInt())
                dst.setPixel(x, nh - 1, 0xFF000000.toInt())
            }
            for (y in 1..targetH) {
                dst.setPixel(0, y, 0xFF000000.toInt())
                dst.setPixel(nw - 1, y, 0xFF000000.toInt())
            }
            val out = ByteArrayOutputStream(131072)
            if (!dst.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("九宫格主题图片写入失败：" + relPath)
            }
            return out.toByteArray()
        } finally {
            src.recycle()
            dst.recycle()
        }
    }

    @Throws(IOException::class)
    override fun themeImageCompiledNinePatch(relPath: String, targetW: Int, targetH: Int): ByteArray? {
        checkCancel(cancelled)
        val src = decodeAssetBitmap(relPath)
        if (src == null) return null
        val dst = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(dst)
            val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            val crop = centerCropRect(src.width, src.height, targetW, targetH)
            c.drawBitmap(src, crop, Rect(0, 0, targetW, targetH), p)
            val out = ByteArrayOutputStream(131072)
            if (!dst.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IOException("编译态九宫格图片写入失败：" + relPath)
            }
            return ThemeArchive.injectFullStretchNpTc(out.toByteArray(), targetW, targetH)
        } finally {
            src.recycle()
            dst.recycle()
        }
    }

    @Throws(IOException::class)
    override fun renderFullPreview(kind: String, w: Int, h: Int, png: Boolean, out: OutputStream) {
        checkCancel(cancelled)
        val m = fullThemeMeta ?: ThemeArchive.FullThemeMeta.parse(readFullThemeMeta()).also { fullThemeMeta = it }
        val wallKey = if ("land".equals(kind)) "theme/wallpaper_land.webp"
                else (if ("lock".equals(kind)) "theme/wallpaper_lock.webp" else "theme/wallpaper_home_light.webp")
        val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(page)
            val p = Paint((Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            val wall = decodeAssetBitmap(wallKey)
            if (wall != null) {
                try {
                    c.drawBitmap(wall, centerCropRect(wall.width, wall.height, w, h), Rect(0, 0, w, h), p)
                } finally {
                    wall.recycle()
                }
            } else {
                c.drawColor(parseColorInt(m.surfaceLight, 0xfffaf5ee.toInt()))
            }
            if ("lock".equals(kind)) {
                val scale = w / 1080f
                val clockY = Math.round(h * m.clockYRatio)
                val frame = decodeAssetBitmap("theme/lock_clock_frame.png")
                if (frame != null) {
                    try {
                        val fw = Math.max(1, Math.round(640 * scale))
                        val fh = Math.max(1, Math.round(260 * scale))
                        c.drawBitmap(frame, null, Rect(w / 2 - fw / 2, clockY - fh / 2, w / 2 + fw / 2, clockY + fh / 2), p)
                    } finally { frame.recycle() }
                }
                val badge = decodeAssetBitmap("theme/lock_badge.png")
                if (badge != null) {
                    try {
                        val bs = Math.max(1, Math.round(92 * scale))
                        val by = clockY - Math.round(178 * scale)
                        c.drawBitmap(badge, null, Rect(w / 2 - bs / 2, by - bs / 2, w / 2 + bs / 2, by + bs / 2), p)
                    } finally { badge.recycle() }
                }
                val tp = Paint(if (m.antiAlias) (Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG) else 0)
                val tf = loadDynamicTypeface()
                if (tf != null) tp.setTypeface(tf)
                val cSize = Math.max(18f, m.clockSize * scale * 0.85f)
                tp.setTextSize(cSize)
                val clockColor = parseColorInt(m.clockColor, 0xffffffff.toInt())
                tp.setColor(clockColor)
                val cx = w / 2f
                val midY = (clockY - Math.round(22 * scale)).toFloat()
                val dotR = Math.max(4f, cSize * 0.08f)
                val dotGap = Math.max(10f, cSize * 0.22f)
                val numGap = Math.max(14f, cSize * 0.24f)
                val fm = tp.getFontMetrics()
                val baselineY = midY - (fm.ascent + fm.descent) / 2f
                tp.setTextAlign(Paint.Align.RIGHT)
                c.drawText("08", cx - numGap, baselineY, tp)
                tp.setTextAlign(Paint.Align.LEFT)
                c.drawText("08", cx + numGap, baselineY, tp)
                val dotPaint = Paint(if (m.antiAlias) Paint.ANTI_ALIAS_FLAG else 0)
                dotPaint.setColor(clockColor)
                if ("voxel".equals(m.styleVariant)) {
                    c.drawRect(cx - dotR, midY - dotGap - dotR, cx + dotR, midY - dotGap + dotR, dotPaint)
                    c.drawRect(cx - dotR, midY + dotGap - dotR, cx + dotR, midY + dotGap + dotR, dotPaint)
                } else {
                    c.drawCircle(cx, midY - dotGap, dotR, dotPaint)
                    c.drawCircle(cx, midY + dotGap, dotR, dotPaint)
                }
                tp.setTextAlign(Paint.Align.CENTER)
                tp.setTypeface(Typeface.DEFAULT)
                tp.setTextSize(Math.max(18f, m.dateSize * scale * 1.15f))
                tp.setColor(parseColorInt(m.dateColor, 0xffe8d9c5.toInt()))
                c.drawText("12月26日 星期六", cx, (clockY + Math.round(78 * scale)).toFloat(), tp)
                tp.setTextSize(Math.max(16f, 32f * scale))
                tp.setColor(parseColorInt(m.hintColor, 0xccf5ede2.toInt()))
                c.drawText(m.unlockHint, cx, h * 0.90f, tp)
            } else {
                val offset = if ("icons2".equals(kind)) 32 else 0
                val cols = if ("land".equals(kind)) 6 else (if (h < 420) 3 else (if (w == h && w <= 700) 2 else 4))
                val rows = if ("land".equals(kind)) 4 else (if (h < 420) 2 else (if (w == h && w <= 700) 2 else 6))
                val topPad = Math.round(h * (if ("home".equals(kind)) 0.14f else 0.08f))
                val botPad = Math.round(h * (if ("home".equals(kind)) 0.16f else 0.08f))
                val usableH = Math.max(1, h - topPad - botPad)
                val cell = Math.min(w / cols, usableH / rows)
                val side = Math.max(1, cell * 72 / 100)
                var folderBg: Bitmap? = null
                if ("home".equals(kind) && rows >= 4) {
                    val globalBg = resolveGlobalStyleBackdrop()
                    if (globalBg != null) {
                        val fb = DynamicIconStyle.renderFolderPlate(256, 256, globalBg, resolveGlobalStyleTone(), themeAccentColor(), false)
                        if (fb != null) folderBg = BitmapFactory.decodeByteArray(fb, 0, fb.size)
                    }
                    if (folderBg == null) folderBg = decodeAssetBitmap("theme/folder_bg.png")
                }
                try {
                    for (i in 0 until (cols * rows)) {
                        val cx = (2 * (i % cols) + 1) * w / (2 * cols)
                        val cy = topPad + (2 * (i / cols) + 1) * usableH / (2 * rows)
                        if (i == 0 && folderBg != null) {
                            c.drawBitmap(folderBg, null, Rect(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2), p)
                            val mini = Math.max(1, side / 3)
                            for (j in 0 until 4) {
                                val mb = renderPreviewBitmap(sample[j % sample.size])
                                val mx = cx + (if (j % 2 == 0) -1 else 1) * (mini / 2 + 2)
                                val my = cy + (if (j < 2) -1 else 1) * (mini / 2 + 2)
                                c.drawBitmap(mb, null, Rect(mx - mini / 2, my - mini / 2, mx + mini / 2, my + mini / 2), p)
                            }
                        } else {
                            val bmp = renderPreviewBitmap(sample[(offset + i) % sample.size])
                            c.drawBitmap(bmp, null, Rect(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2), p)
                        }
                    }
                } finally {
                    if (folderBg != null) folderBg.recycle()
                }
                if ("home".equals(kind) && h >= 900) {
                    val dockW = Math.round(w * 0.88f)
                    val dockH = Math.round(side * 1.38f)
                    val dockX = (w - dockW) / 2
                    val dockY = h - botPad + Math.round(botPad * 0.14f)
                    val rad = Math.max(12f, m.folderCornerRadius * (w / 1080f) * 1.8f)
                    val dp = Paint(Paint.ANTI_ALIAS_FLAG)
                    dp.setColor(parseColorInt(m.folderBgLight, 0xccfaf3e8.toInt()))
                    c.drawRoundRect(RectF(dockX.toFloat(), dockY.toFloat(), (dockX + dockW).toFloat(), Math.min(h - 10, dockY + dockH).toFloat()), rad, rad, dp)
                    for (k in 0 until 4) {
                        val dcx = dockX + (2 * k + 1) * dockW / 8
                        val dcy = dockY + dockH / 2
                        val bmp = renderPreviewBitmap(sample[(16 + k) % sample.size])
                        c.drawBitmap(bmp, null, Rect(dcx - side / 2, dcy - side / 2, dcx + side / 2, dcy + side / 2), p)
                    }
                }
            }
            if (!page.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, if (png) 100 else 88, out)) {
                throw IOException("完整主题预览图写入失败")
            }
        } finally {
            page.recycle()
        }
    }

    companion object {
        @JvmStatic
        fun detectFullThemeSupport(app: Context): FullThemeSupport {
            try {
                ZipFile(app.applicationInfo.sourceDir).use { z ->
                    val entry = z.getEntry("assets/theme/theme.json")
                    if (entry == null) return FullThemeSupport.NONE
                    z.getInputStream(entry).use { input ->
                        val raw = ByteArrayOutputStream(2048)
                        val buf = ByteArray(1024)

                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            raw.write(buf, 0, n)
                        }
                        val meta = ThemeArchive.FullThemeMeta.parse(raw.toByteArray())
                        return FullThemeSupport(true, meta.displayName)
                    }
                }
            } catch (ignored: IOException) {
                return FullThemeSupport.NONE
            }
        }

        private fun hasApkDrawable(z: ZipFile, id: String): Boolean {
            return z.getEntry("res/drawable-nodpi-v4/" + id + ".webp") != null ||
                    z.getEntry("res/drawable-nodpi-v4/" + id + ".png") != null
        }

        @JvmStatic
        fun detectDynamicSupport(app: Context): DynamicSupport {
            try {
                ZipFile(app.applicationInfo.sourceDir).use { z ->
                    var allSprites = true
                    for (day in 1..31) {
                        if (!hasApkDrawable(z, "calendar_d" + day)) {
                            allSprites = false
                            break
                        }
                    }
                    val hasCalendar = allSprites || z.getEntry("assets/dynamic/calendar_bg.png") != null
                    val hasClock = z.getEntry("assets/dynamic/clock_dial.png") != null &&
                            z.getEntry("assets/dynamic/clock_hour.png") != null &&
                            z.getEntry("assets/dynamic/clock_minute.png") != null
                    val hasWeather = z.getEntry("assets/dynamic/weather_bg.png") != null ||
                            z.getEntry("assets/dynamic/weather_sunny.png") != null
                    return DynamicSupport(hasCalendar, hasClock, hasWeather)
                }
            } catch (ignored: IOException) {
                return DynamicSupport.NONE
            }
        }

        private const val PNG_CACHE_LIMIT = 16 * 1024 * 1024

        @Throws(InterruptedIOException::class)
        private fun checkCancel(cancelled: AtomicBoolean?) {
            if (cancelled != null && cancelled.get()) throw InterruptedIOException("已取消导出")
        }

        private fun asciiProduct(prefix: String): String {
            val parts = Pattern.compile("[-_]+").split(prefix)
            val out = StringBuilder()
            for (part in parts) {
                if (part.isEmpty()) continue
                if (out.length > 0) out.append(' ')
                out.append(Character.toUpperCase(part[0]))
                if (part.length > 1) out.append(part.substring(1))
            }
            return if (out.length == 0) "Toast" else out.toString()
        }

        private fun unwrap(flat: String): String {
            return if (flat.startsWith("ComponentInfo{") && flat.endsWith("}"))
                    flat.substring(14, flat.length - 1) else flat
        }

        private fun entryPackage(entry: String): String {
            val flat = unwrap(entry)
            val slash = flat.indexOf('/')
            return if (slash > 0) flat.substring(0, slash) else flat
        }

        private fun entryClass(entry: String): String {
            val flat = unwrap(entry)
            val slash = flat.indexOf('/')
            if (slash <= 0 || slash == flat.length - 1) return ""
            val pkg = flat.substring(0, slash)
            val cls = flat.substring(slash + 1)
            return if (cls.startsWith(".")) pkg + cls else cls
        }

        private fun prioritize(icons: Map<String, String>,
                                                              choices: Map<String, String>,
                                                              visible: Set<String>,
                                                              packageKeys: Set<String>?,
                                                              format: ThemeArchive.Format): LinkedHashMap<String, String> {
            val ordered = LinkedHashMap<String, String>()
            val chosenKeys = HashSet<String>()
            for (flat in choices.keys) {
                chosenKeys.add(entryPackage(flat))
                val cls = entryClass(flat)
                if (!cls.isEmpty()) chosenKeys.add(cls)
            }
            val visibleKeys = HashSet<String>()
            for (flat in visible) {
                visibleKeys.add(entryPackage(flat))
                val cls = entryClass(flat)
                if (!cls.isEmpty()) visibleKeys.add(cls)
            }
            for (e in icons.entries) {
                if (chosenKeys.contains(e.key)) ordered.put(e.key, e.value)
            }
            for (e in icons.entries) {
                if (!ordered.containsKey(e.key) && visibleKeys.contains(e.key))
                    ordered.put(e.key, e.value)
            }
            for (e in icons.entries) {
                if (!ordered.containsKey(e.key) && ThemeArchive.isVendorSystemKey(format, e.key))
                    ordered.put(e.key, e.value)
            }
            if (packageKeys != null && !packageKeys.isEmpty()) {
                for (e in icons.entries) {
                    if (!ordered.containsKey(e.key) && packageKeys.contains(e.key))
                        ordered.put(e.key, e.value)
                }
            }
            for (e in icons.entries) {
                ordered.putIfAbsent(e.key, e.value)
            }
            return ordered
        }

        private const val THIRD_PARTY_THEME_NOTICE = "\n提示：第三方主题包可能触发厂商系统校验、试用限制或无法直接导入，这属于系统限制而非图标包本身问题，请自行搜索对应机型的第三方主题导入教程解决。"

        private fun importGuide(format: ThemeArchive.Format): String {
            return importGuide(format, false, 15)
        }

        private fun importGuide(format: ThemeArchive.Format, fullTheme: Boolean): String {
            return importGuide(format, fullTheme, 15)
        }

        private fun importGuide(format: ThemeArchive.Format, fullTheme: Boolean, miuiUiVersion: Int): String {
            return when (format) {
                ThemeArchive.Format.HWT -> (if (fullTheme)
                            "已打包为完整全局主题（适配 EMUI 10–12 / 鸿蒙 2–4，含折叠屏/平板预览与播控中心）。将文件放入内部存储 Huawei/Themes/，打开「主题 → 我的」整包应用或混搭勾选；纯血鸿蒙 5/6 暂不支持本地 .hwt 导入。"
                            else "适配 EMUI 10–12 / 鸿蒙 2–4（纯血鸿蒙 5/6 暂不支持本地 .hwt 导入）。将文件放入内部存储 Huawei/Themes/，打开「主题 → 我的」应用或在混搭中只选「图标」。") +
                            THIRD_PARTY_THEME_NOTICE
                ThemeArchive.Format.HNT -> (if (fullTheme)
                            "已打包为完整全局主题（适配 MagicOS 7–11，含折叠屏/平板与控制中心通透配色）。放入内部存储 Honor/Themes/（新版可放 Android/data/com.hihonor.android.thememanager/files/Download/Honor/Themes/）应用；混搭状态栏建议同步勾选控制中心。"
                            else "适配 MagicOS 7–11。放入内部存储 Honor/Themes/（新版可放 Android/data/com.hihonor.android.thememanager/files/Download/Honor/Themes/），打开「主题 → 我的」应用或混搭只选「图标」。") +
                            THIRD_PARTY_THEME_NOTICE
                ThemeArchive.Format.COLOR -> (if (fullTheme)
                            "已打包为完整全局主题（含壁纸、锁屏、桌面与系统界面配色）。仅换图标建议优先安装个性版 APK（无试用限制）；新版主题商店 17.27+ 已收紧本地 .theme 导入权限，完整主题请配合兼容导入工具使用。"
                            else "ColorOS 12–17 仅换图标建议直接安装个性版 APK（无试用限制）。新版主题商店 17.27+ 已收紧本地 .theme 导入权限，使用 .theme 请配合兼容工具导入并仅选「图标」。") +
                            THIRD_PARTY_THEME_NOTICE
                ThemeArchive.Format.MTZ -> (if (fullTheme)
                            (if (miuiUiVersion >= 17)
                                    "已打包为澎湃 3–4 完整全局主题（含锁屏、桌面时钟、状态栏、外屏与系统界面配色）。大陆稳定版需通过设计师账号或第三方工具导入，可整包应用或在「混搭」中按需勾选。"
                                    else "已打包为完整全局主题（含锁屏、桌面时钟、状态栏与系统界面配色）。大陆稳定版需通过设计师账号或第三方工具导入，可整包应用或在「混搭」中按需勾选。")
                            else "已打包为仅图标主题包。MIUI / 澎湃大陆稳定版需通过设计师账号或第三方工具导入，导入后在「主题壁纸 → 我的 → 混搭 → 图标」中应用。") +
                            THIRD_PARTY_THEME_NOTICE
                ThemeArchive.Format.ITZ, ThemeArchive.Format.ITZ_COMPAT -> (if (fullTheme)
                            "已打包为完整全局主题（适配 OriginOS 4–7 及折叠屏）。仅换图标在 OriginOS 7（2026-12 更新起）可直接安装个性版 APK；应用完整主题推荐用「吐司图标助手」按模块热替换。"
                            else "OriginOS 7（2026-12 更新起）仅换图标推荐直接安装个性版 APK（设置 → 桌面、锁屏与壁纸 → 图标 → 已下载）；旧版 OriginOS 4–6 请使用「吐司图标助手」或 VFont（配合 Shizuku）应用。") +
                            THIRD_PARTY_THEME_NOTICE
                ThemeArchive.Format.MAGISK -> "在 Magisk / KernelSU / APatch 中刷入后重启生效，启动时自动清理系统与云图标缓存；卸载模块即可恢复原图标。"
                ThemeArchive.Format.MAGISK_VIVO -> "在 Magisk / KernelSU / APatch 中刷入后重启生效；卸载模块即可恢复原图标。"
                else -> "解压即可获取透明 PNG。"
            }
        }

        private const val OS_PREFS = "toast_export_os_prefs"
        private const val KEY_VIVO_OS = "vivo_os_target"
        private const val KEY_MIUI_OS = "miui_os_target"
        private const val KEY_COLOR_OS = "color_os_target"

        private fun readSystemProperty(key: String): String {
            try {
                val sp = Class.forName("android.os.SystemProperties")
                val value = sp.getMethod("get", String::class.java, String::class.java)
                        .invoke(null, key, "")
                return if (value is String) ((value as String)).trim { it <= ' ' } else ""
            } catch (ignored: Throwable) {
                return ""
            }
        }

        @JvmStatic
        fun getVivoOsTarget(ctx: Context): String {
            val v = ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).getString(KEY_VIVO_OS, "auto")
            return if ("legacy".equals(v) || "os7".equals(v)) v!! else "auto"
        }

        @JvmStatic
        fun setVivoOsTarget(ctx: Context, value: String?) {
            val safe = if ("legacy".equals(value) || "os7".equals(value)) value else "auto"
            ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_VIVO_OS, safe).apply()
        }

        @JvmStatic
        fun getMiuiOsTarget(ctx: Context): String {
            val v = ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).getString(KEY_MIUI_OS, "auto")
            return if ("14".equals(v) || "15".equals(v) || "17".equals(v)) v!! else "auto"
        }

        @JvmStatic
        fun setMiuiOsTarget(ctx: Context, value: String?) {
            val safe = if ("14".equals(value) || "15".equals(value) || "17".equals(value)) value else "auto"
            ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MIUI_OS, safe).apply()
        }

        @JvmStatic
        fun getColorOsTarget(ctx: Context): String {
            val v = ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).getString(KEY_COLOR_OS, "auto")
            return if ("14000".equals(v) || "15000".equals(v) || "16000".equals(v) || "17000".equals(v)) v!! else "auto"
        }

        @JvmStatic
        fun setColorOsTarget(ctx: Context, value: String?) {
            val safe = if ("14000".equals(value) || "15000".equals(value) || "16000".equals(value) || "17000".equals(value)) value else "auto"
            ctx.getSharedPreferences(OS_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_COLOR_OS, safe).apply()
        }

        @JvmStatic
        fun isOplusDevice(): Boolean {
            val brand = (if (android.os.Build.BRAND == null) "" else android.os.Build.BRAND).lowercase(Locale.ROOT)
            val maker = (if (android.os.Build.MANUFACTURER == null) "" else android.os.Build.MANUFACTURER).lowercase(Locale.ROOT)
            if (brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") || brand.contains("oplus") ||
                    maker.contains("oppo") || maker.contains("oneplus") || maker.contains("realme") || maker.contains("oplus")) {
                return true
            }
            return !readSystemProperty("ro.oplus.theme.version").isEmpty() ||
                    !readSystemProperty("ro.build.version.oplusrom").isEmpty() ||
                    !readSystemProperty("ro.build.version.opporom").isEmpty()
        }

        @JvmStatic
        fun detectedVivoLegacy1x1ClockHands(): Boolean {
            return ThemeArchive.detectVivoLegacy1x1ClockHands(
                    readSystemProperty("ro.vivo.os.build.display.id"),
                    readSystemProperty("ro.vivo.os.version"),
                    isVivoDevice(),
                    android.os.Build.VERSION.SDK_INT)
        }

        @JvmStatic
        fun detectedVivoOsLabel(): String {
            return if (detectedVivoLegacy1x1ClockHands()) "OriginOS 4–6" else "OriginOS 7+"
        }

        @JvmStatic
        fun detectedMiuiUiVersion(): Int {
            return ThemeArchive.detectMiuiUiVersion(
                    readSystemProperty("ro.mi.os.version.name"),
                    readSystemProperty("ro.mi.os.version.code"),
                    readSystemProperty("ro.miui.ui.version.name"),
                    readSystemProperty("ro.miui.ui.version.code"),
                    android.os.Build.VERSION.SDK_INT)
        }

        @JvmStatic
        fun detectedMiuiMajorOs(): Int {
            return ThemeArchive.detectMiuiMajorOs(
                    readSystemProperty("ro.mi.os.version.name"),
                    readSystemProperty("ro.mi.os.version.code"),
                    readSystemProperty("ro.miui.ui.version.name"),
                    readSystemProperty("ro.miui.ui.version.code"),
                    android.os.Build.VERSION.SDK_INT)
        }

        @JvmStatic
        fun detectedMiuiOsLabel(): String {
            val major = detectedMiuiMajorOs()
            if (major == 14) return "MIUI 12–14"
            if (major == 4) return "澎湃 4"
            if (major == 3) return "澎湃 3"
            return "澎湃 1–2"
        }

        @JvmStatic
        fun readColorOsEditorVersion(): String {
            return ThemeArchive.detectColorOsEditorVersion(
                    readSystemProperty("ro.oplus.theme.version"),
                    readSystemProperty("ro.build.version.oplusrom"),
                    readSystemProperty("ro.build.version.opporom"),
                    isOplusDevice(),
                    android.os.Build.VERSION.SDK_INT)
        }

        @JvmStatic
        fun detectedColorOsLabel(): String {
            val ver = readColorOsEditorVersion()
            if ("14000".equals(ver)) return "ColorOS 14"
            if ("15000".equals(ver)) return "ColorOS 15"
            if ("16000".equals(ver)) return "ColorOS 16"
            if ("17000".equals(ver)) return "ColorOS 17"
            if (ver.length >= 5) return "ColorOS " + ver.substring(0, 2)
            return "ColorOS " + ver
        }

        @JvmStatic
        fun detectedHonorOsLabel(): String {
            return ThemeArchive.detectHonorOsLabel(readSystemProperty("ro.build.version.magic"))
        }

        @JvmStatic
        fun detectedHuaweiOsLabel(): String {
            return ThemeArchive.detectHuaweiOsLabel(
                    readSystemProperty("hw_sc.build.platform.version"),
                    readSystemProperty("ro.build.version.emui"))
        }

        @JvmStatic
        fun isXiaomiDevice(): Boolean {
            val brand = (if (android.os.Build.BRAND == null) "" else android.os.Build.BRAND).lowercase(Locale.ROOT)
            val maker = (if (android.os.Build.MANUFACTURER == null) "" else android.os.Build.MANUFACTURER).lowercase(Locale.ROOT)
            if (brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") || brand.contains("blackshark") ||
                    maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poco") || maker.contains("blackshark")) {
                return true
            }
            return !readSystemProperty("ro.mi.os.version.name").isEmpty() ||
                    !readSystemProperty("ro.mi.os.version.code").isEmpty() ||
                    !readSystemProperty("ro.miui.ui.version.name").isEmpty() ||
                    !readSystemProperty("ro.miui.ui.version.code").isEmpty()
        }

        @JvmStatic
        fun isLegacyMiuiDevice(): Boolean {
            return detectedMiuiUiVersion() < 15
        }

        @JvmStatic
        fun xiaomiProfileHint(): String? {
            if (!isXiaomiDevice()) return null
            val major = detectedMiuiMajorOs()
            if (major == 14) return "已自动适配经典 MIUI"
            if (major == 4) return "已自动适配澎湃 OS 4"
            if (major == 3) return "已自动适配澎湃 OS 3"
            return "已自动适配澎湃 OS 1–2"
        }

        private fun isVivoDevice(): Boolean {
            val brand = (if (android.os.Build.BRAND == null) "" else android.os.Build.BRAND).lowercase(Locale.ROOT)
            val maker = (if (android.os.Build.MANUFACTURER == null) "" else android.os.Build.MANUFACTURER).lowercase(Locale.ROOT)
            return brand.contains("vivo") || brand.contains("iqoo") || maker.contains("vivo") || maker.contains("iqoo")
        }

        @JvmStatic
        @Throws(Exception::class)
        fun save(app: Context, uri: Uri, format: ThemeArchive.Format?, deviceOnly: Boolean,
                           originals: Boolean, choices: Map<String, String?>?, tone: IconTone.Profile?,
                           progress: Consumer<String>, cancelled: AtomicBoolean?): String {
            return save(app, uri, format, deviceOnly, originals, Collections.emptyMap(), choices, tone, progress, cancelled)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun save(app: Context, uri: Uri, format: ThemeArchive.Format?, deviceOnly: Boolean,
                           originals: Boolean, seriesOverrides: Map<String, String>?, choices: Map<String, String?>?,
                           tone: IconTone.Profile?, progress: Consumer<String>, cancelled: AtomicBoolean?): String {
            return save(app, uri, format, deviceOnly, originals, seriesOverrides, choices, tone, false, progress, cancelled)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun save(app: Context, uri: Uri, format: ThemeArchive.Format?, deviceOnly: Boolean,
                           originals: Boolean, seriesOverrides: Map<String, String>?, choices: Map<String, String?>?,
                           tone: IconTone.Profile?, includeDynamicIcons: Boolean,
                           progress: Consumer<String>, cancelled: AtomicBoolean?): String {
            return save(app, uri, format, deviceOnly, originals, seriesOverrides, choices, tone, includeDynamicIcons, false, progress, cancelled)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun save(app: Context, uri: Uri, format: ThemeArchive.Format?, deviceOnly: Boolean,
                           originals: Boolean, seriesOverrides: Map<String, String>?, choices: Map<String, String?>?,
                           tone: IconTone.Profile?, includeDynamicIcons: Boolean, fullTheme: Boolean,
                           progress: Consumer<String>, cancelled: AtomicBoolean?): String {
            return save(app, uri, format, deviceOnly, originals, seriesOverrides, choices, tone,
                    includeDynamicIcons, fullTheme, UnadaptedIconMask.Mode.OFF, progress, cancelled)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun save(app: Context, uri: Uri, format: ThemeArchive.Format?, deviceOnly: Boolean,
                           originals: Boolean, seriesOverrides: Map<String, String>?, choices: Map<String, String?>?,
                           tone: IconTone.Profile?, includeDynamicIcons: Boolean, fullTheme: Boolean,
                           maskMode: UnadaptedIconMask.Mode?,
                           progress: Consumer<String>, cancelled: AtomicBoolean?): String {
            val targetFormat = if (format === ThemeArchive.Format.MAGISK && isVivoDevice()) ThemeArchive.Format.MAGISK_VIVO else format
            val effMask = if (maskMode == null) UnadaptedIconMask.Mode.OFF else maskMode
            val useOriginals = Product.SMARTISAN && originals
            val safeChoices = LinkedHashMap<String, String>()
            if (choices != null) {
                for ((key, value) in choices) {
                    if (value != null && (Product.SMARTISAN || !value.startsWith("s/"))) {
                        safeChoices[key] = value
                    }
                }
            }
            val labels = CustomUiApps.launchers(app, true)
            CustomUiApps.supplementChoices(app, labels, safeChoices.keys)
            val visible = labels.entries.keys
            if (deviceOnly) safeChoices.keys.retainAll(visible)
            val conflicts = TreeSet<String>()
            CustomPack.cleanupTempFiles(app.cacheDir)
            val tmpDir = CustomPack.tempDir(app.cacheDir)
            var saved = false
            var export: ThemeExport? = null
            try {
                ZipFile(app.applicationInfo.sourceDir).use { source ->
                    export = ThemeExport(app, labels, source, tone, effMask, progress, targetFormat!!, cancelled, tmpDir)
                    val rules = export.catalog.prepare(source, useOriginals, seriesOverrides, safeChoices, visible, LocalIcons.directory(app), export.local)
                    var rawInstalledPackages: MutableSet<String>? = null
                    if (deviceOnly) {
                        rawInstalledPackages = HashSet<String>()
                        for (flat in visible) rawInstalledPackages.add(entryPackage(flat))
                        try {
                            for (pi in app.packageManager.getInstalledPackages(0)) {
                                if (pi.packageName.isNotEmpty()) rawInstalledPackages.add(pi.packageName)
                            }
                        } catch (ignored: Throwable) {
                            // Keep visible launcher packages if querying all installed packages is restricted.
                        }
                    }
                    val resolved = rules.themeEntries(
                            if (deviceOnly) visible else null,
                            if (deviceOnly) rawInstalledPackages else null,
                            targetFormat.supportsActivityNames(),
                            conflicts)
                    val installedPackages = if (deviceOnly)
                            ThemeVendorRules.expandInstalledPackages(rawInstalledPackages)
                            else null
                    val supplemented = ThemeArchive.supplementSystemSlots(
                            targetFormat, resolved, export.catalog::availableDrawable, installedPackages)
                    var expanded = ThemeArchive.expandAliases(targetFormat, supplemented)
                    if (deviceOnly && !visible.isEmpty() && targetFormat.vivo()) {
                        expanded = ThemeVendorRules.deduplicateDeviceEntries(targetFormat, expanded, visible, installedPackages)
                    }
                    val icons = prioritize(expanded, safeChoices, visible, rules.packageKeys(), targetFormat)
                    conflicts.removeIf(icons::containsKey)
                    var unadaptedCount = 0
                    if (effMask.includesLocal()) {
                        val selfPkg = app.packageName
                        val customPkg = CustomPack.packageName(app)
                        var idx = 0
                        for (flat in visible) {
                            val pkg = entryPackage(flat)
                            val cls = entryClass(flat)
                            if (pkg.isEmpty() || selfPkg.equals(pkg) || customPkg.equals(pkg)) continue
                            val hasPkg = icons.containsKey(pkg)
                            val hasCls = !cls.isEmpty() && icons.containsKey(cls)
                            if (hasPkg || hasCls) continue
                            val synthKey = "u_mask/" + (idx++)
                            val cn = if (cls.isEmpty())
                                    ComponentName(pkg, pkg)
                                    else ComponentName(pkg, cls)
                            export.unadaptedComponents.put(synthKey, cn)
                            if (!hasPkg) icons.put(pkg, synthKey)
                            if (targetFormat.supportsActivityNames() && !cls.isEmpty() && !icons.containsKey(cls)) {
                                icons.put(cls, synthKey)
                            }
                            unadaptedCount++
                        }
                    }
                    if (icons.isEmpty()) throw IOException("没有可导出的图标，请手选图标或切换到完整图库")
                    export.resolveDynamicSelectionKeys(icons, safeChoices, useOriginals, seriesOverrides)
                    export.total = Math.min(icons.size, targetFormat.maxIcons())
                    val freq = HashMap<String, Int>()
                    for (key in icons.values) freq.merge(key, 1, Integer::sum)
                    for (e in freq.entries) if (e.value > 1) export.sharedKeys.add(e.key)
                    val sampleSet = LinkedHashSet<String>()
                    for (entry in safeChoices.keys) {
                        val cls = entryClass(entry)
                        var key = if (!cls.isEmpty()) icons[cls] else null
                        if (key == null) key = icons[entryPackage(entry)]
                        if (key != null && !key.startsWith("u_mask/")) sampleSet.add(key)
                        if (sampleSet.size == 64) break
                    }
                    for (key in icons.values) {
                        if (sampleSet.size == 64) break
                        if (!key.startsWith("u_mask/")) sampleSet.add(key)
                    }
                    if (sampleSet.isEmpty()) {
                        for (key in icons.values) {
                            if (sampleSet.size == 64) break
                            sampleSet.add(key)
                        }
                    }
                    export.sample.addAll(sampleSet)
                    val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
                    val customized = !safeChoices.isEmpty() || useOriginals ||
                            (seriesOverrides != null && !seriesOverrides.isEmpty()) ||
                            (tone != null && tone.hasAny())
                    val title = if (customized) (Product.CUSTOM + " " + version) else (Product.NAME + " " + version)
                    val asciiTitle = asciiProduct(Product.PREFIX) + " " + version + (if (customized) " Custom" else "")
                    val colorTarget = getColorOsTarget(app)
                    val editorVersion = if (targetFormat === ThemeArchive.Format.COLOR)
                            (if ("auto".equals(colorTarget)) readColorOsEditorVersion() else colorTarget)
                            else ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION
                    val miuiTarget = getMiuiOsTarget(app)
                    val miuiUiVersion = if ("14".equals(miuiTarget)) 14
                            else if ("15".equals(miuiTarget)) 15
                            else if ("17".equals(miuiTarget)) 17
                            else detectedMiuiUiVersion()
                    val legacyMiui = (targetFormat === ThemeArchive.Format.MTZ || targetFormat === ThemeArchive.Format.MAGISK) &&
                            miuiUiVersion < 15
                    val vivoTarget = getVivoOsTarget(app)
                    val vivoLegacy1x1ClockHands = if ("legacy".equals(vivoTarget)) true
                            else if ("os7".equals(vivoTarget)) false
                            else detectedVivoLegacy1x1ClockHands()
                    progress.accept("正在生成 " + targetFormat.suffix.uppercase(Locale.ROOT))
                    val stats = app.contentResolver.openOutputStream(uri, "wt").use { rawOut ->
                        if (rawOut == null) throw IOException("无法写入，请重新选择保存位置")
                        BufferedOutputStream(rawOut, 131072).use { buffered ->
                            ThemeArchive.write(buffered, targetFormat, title, asciiTitle,"Brhiza", version,
                                    editorVersion, icons, export, tmpDir,
                                    { cancelled != null && cancelled.get() }, includeDynamicIcons, fullTheme, false, legacyMiui,
                                    vivoLegacy1x1ClockHands, miuiUiVersion)
                        }
                    }
                    checkCancel(cancelled)
                    saved = true
                    val sizeText = java.lang.String.format(Locale.ROOT, "%.1f MiB", stats.bytes / (1024.0 * 1024.0))
                    val result = StringBuilder("已写入 " + stats.written + " 个图标（" + sizeText + "）· ." + targetFormat.suffix)
                    if (targetFormat === ThemeArchive.Format.MTZ || targetFormat === ThemeArchive.Format.MAGISK) {
                        val profileHint = if ("auto".equals(miuiTarget))
                                xiaomiProfileHint()
                                else (if (miuiUiVersion < 15) "已按手动选择适配 MIUI 12–14"
                                        else if (miuiUiVersion >= 17) "已按手动选择适配澎湃 OS 3–4" else "已按手动选择适配澎湃 OS 1–2")
                        if (profileHint != null) {
                            result.append(" · ").append(profileHint)
                        }
                    }
                    if (stats.fullThemeModules > 0) {
                        result.append("（含 ").append(stats.fullThemeModules).append(" 组完整主题模块）")
                    }
                    if (stats.dynamicWritten > 0) {
                        result.append("（含 ").append(stats.dynamicWritten).append(" 组动态图标）")
                    }
                    if (unadaptedCount > 0) {
                        result.append("（含 ").append(unadaptedCount).append(" 枚未适配精修）")
                    }
                    if (effMask.includesStatic() && targetFormat !== ThemeArchive.Format.ZIP) {
                        result.append(" · 已启用桌面遮罩")
                    }
                    if (stats.limitSkipped > 0) {
                        result.append("\n已按厂商单包上限优先打包本机应用，省略了 ").append(stats.limitSkipped).append(" 枚未安装图标。")
                    }
                    if (stats.caseSkipped > 0) {
                        result.append("\n跳过 ").append(stats.caseSkipped).append(" 个大小写重名项以防导入器拒收。")
                    }
                    if (!conflicts.isEmpty()) {
                        result.append("\n跳过 ").append(conflicts.size).append(" 个多图包名。可为同包入口统一选图后重试。\n")
                        var i = 0
                        for (pkg in conflicts) {
                            if (i++ == 4) {
                                result.append("…")
                                break
                            }
                            result.append(pkg).append('\n')
                        }
                    }
                    if (targetFormat === ThemeArchive.Format.MTZ && stats.bytes > 80L * 1024 * 1024) {
                        result.append("\n提示：包体超过 80 MiB，本地自用导入不受影响；如需上传小米主题设计师站，可改选「仅本机应用」缩减体积。")
                    }
                    return result.append('\n').append(importGuide(targetFormat, stats.fullThemeModules > 0, miuiUiVersion)).toString()
                }
            } finally {
                if (export != null) export.close()
                if (!saved) CustomPack.deleteQuietly(app, uri)
            }
        }

        private fun measureOpaqueBounds(raw: Bitmap): IntArray? {
            val w = raw.width
            val h = raw.height
            if (w <= 0 || h <= 0) return null
            val px = IntArray(w * h)
            raw.getPixels(px, 0, w, 0, 0, w, h)
            var minX = w
            var minY = h
            var maxX = -1
            var maxY = -1
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    if (((px[row + x] ushr 24) and 0xFF) > 12) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX < minX || maxY < minY) return null
            return intArrayOf(minX, minY, maxX + 1, maxY + 1)
        }

        private fun measureOpaqueBbox(raw: Bitmap): IntArray? {
            val bounds = measureOpaqueBounds(raw)
            if (bounds == null) return null
            return intArrayOf(Math.max(1, bounds[2] - bounds[0]), Math.max(1, bounds[3] - bounds[1]))
        }

        private fun clampScaledSide(targetSize: Int, baseSide: Float, fill: Float, userScale: Float): Float {
            if (userScale <= 1.0f) return Math.max(1f, baseSide * userScale)
            val desired = baseSide * userScale
            val canvasSafe = Math.max(1f, targetSize - 4f)
            val maxNoClip = canvasSafe / Math.max(0.1f, fill)
            return Math.min(desired, Math.max(baseSide, maxNoClip))
        }

        private fun parseColorInt(argbHex: String?, fallback: Int): Int {
            if (argbHex == null || argbHex.isEmpty()) return fallback
            try { return Color.parseColor(argbHex) } catch (ignored: IllegalArgumentException) { return fallback }
        }

        private fun isVivoWrapperAsset(relPath: String): Boolean {
            return "theme/launcher_icon_mask.png".equals(relPath) ||
                    "theme/launcher_icon_bg_solid.png".equals(relPath) ||
                    "theme/launcher_icon_bg_frost.png".equals(relPath) ||
                    "theme/launcher_icon_folder_dark.png".equals(relPath)
        }

        private fun centerCropRect(sw: Int, sh: Int, tw: Int, th: Int): Rect {
            val sr = sw.toFloat() / Math.max(1, sh)
            val tr = tw.toFloat() / Math.max(1, th)
            if (sr > tr) {
                val nw = Math.max(1, Math.round(sh * tr))
                val left = (sw - nw) / 2
                return Rect(left, 0, left + nw, sh)
            }
            val nh = Math.max(1, Math.round(sw / tr))
            val top = (sh - nh) / 2
            return Rect(0, top, sw, top + nh)
        }

        private fun isFolderPlateAsset(relPath: String): Boolean {
            return "theme/folder_bg.png".equals(relPath) ||
                    "theme/folder_bg_dark.png".equals(relPath) ||
                    "theme/folder_icon_cover.png".equals(relPath)
        }
    }
}
