package com.alice.toast.assistant.itz

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Process
import android.os.UserManager
import com.alice.toast.assistant.vivo.InstalledToastPack
import com.alice.toast.assistant.vivo.VivoOsProfile
import iconkit.PackMapping
import iconkit.ThemeArchive
import iconkit.ThemeVendorRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.Locale
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.ZipFile

data class ToastApkCapabilities(
    val isCustomPack: Boolean = false,
    val canSynthesize: Boolean = false,
    val hasFullTheme: Boolean = false,
    val hasDynamicIcons: Boolean = false,
)

data class SynthesizeResult(
    val ok: Boolean,
    val outputFile: File,
    val outputBytes: Long,
    val writtenIcons: Int,
    val message: String,
)

internal data class ResolvedToastPack(
    val icons: LinkedHashMap<String, String>,
    val drawablePaths: Map<String, String>,
    val aliasToBase: Map<String, String>,
    val conflicts: Set<String>,
    val protectedPackages: Set<String> = emptySet(),
) {
    fun resolveZipPath(drawableId: String): String? {
        drawablePaths[drawableId]?.let { return it }
        val base = aliasToBase[drawableId] ?: return null
        return drawablePaths[base]
    }
}

private data class CachedApkCaps(
    val length: Long,
    val lastModified: Long,
    val caps: ToastApkCapabilities,
)

object ToastApkSynthesizer {
    private const val DRAWABLE_PREFIX = "res/drawable-nodpi-v4/"
    private const val PNG_CACHE_LIMIT = 16 * 1024 * 1024
    private val apkCapsCache = ConcurrentHashMap<String, CachedApkCaps>()

    fun inspectApk(apkFile: File, packageName: String): ToastApkCapabilities {
        if (packageName.endsWith(".custom")) {
            return ToastApkCapabilities(isCustomPack = true, canSynthesize = false)
        }
        if (!apkFile.exists() || !apkFile.isFile || !apkFile.canRead()) {
            return ToastApkCapabilities(isCustomPack = false, canSynthesize = false)
        }
        val len = apkFile.length()
        val mod = apkFile.lastModified()
        apkCapsCache[packageName]?.let { cached ->
            if (cached.length == len && cached.lastModified == mod) {
                return cached.caps
            }
        }
        val result = runCatching {
            ZipFile(apkFile).use { zip ->
                val hasAppFilter = zip.getEntry("assets/appfilter.xml") != null
                val hasCatalog = zip.getEntry("assets/catalog.tsv") != null
                val hasFullTheme = zip.getEntry("assets/theme/theme.json") != null
                val hasDynamic = hasCompleteDynamicAssets { entryName ->
                    zip.getEntry(entryName) != null
                }
                ToastApkCapabilities(
                    isCustomPack = false,
                    canSynthesize = hasAppFilter && hasCatalog,
                    hasFullTheme = hasFullTheme,
                    hasDynamicIcons = hasDynamic,
                )
            }
        }.getOrDefault(ToastApkCapabilities(isCustomPack = false, canSynthesize = false))
        apkCapsCache[packageName] = CachedApkCaps(len, mod, result)
        return result
    }

    suspend fun synthesizeVivoItz(
        context: Context,
        pack: InstalledToastPack,
        outputFile: File,
        deviceOnly: Boolean = true,
        includeDynamicIcons: Boolean = true,
        includeFullTheme: Boolean = true,
        vivoLegacy1x1ClockHands: Boolean = resolveVivoLegacy1x1ClockHands(),
        onProgress: (String) -> Unit = {},
    ): SynthesizeResult = synthesizeTheme(
        context = context,
        pack = pack,
        format = ThemeArchive.Format.ITZ,
        outputFile = outputFile,
        deviceOnly = deviceOnly,
        includeDynamicIcons = includeDynamicIcons,
        includeFullTheme = includeFullTheme,
        vivoLegacy1x1ClockHands = vivoLegacy1x1ClockHands,
        onProgress = onProgress,
    )

    suspend fun synthesizeTheme(
        context: Context,
        pack: InstalledToastPack,
        format: ThemeArchive.Format,
        outputFile: File,
        deviceOnly: Boolean = true,
        includeDynamicIcons: Boolean = true,
        includeFullTheme: Boolean = true,
        miuiUiVersion: Int = 0,
        colorEditorVersion: String = ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
        vivoLegacy1x1ClockHands: Boolean = resolveVivoLegacy1x1ClockHands(),
        onProgress: (String) -> Unit = {},
    ): SynthesizeResult = withContext(Dispatchers.IO) {
        if (pack.isCustomPack) {
            return@withContext SynthesizeResult(
                ok = false,
                outputFile = outputFile,
                outputBytes = 0L,
                writtenIcons = 0,
                message = "自选衍生包不支持直读合成，请点击「打开」在包内导出",
            )
        }
        val sourceFile = File(pack.sourceDir)
        if (pack.sourceDir.isBlank() || !sourceFile.exists() || !sourceFile.canRead()) {
            return@withContext SynthesizeResult(
                ok = false,
                outputFile = outputFile,
                outputBytes = 0L,
                writtenIcons = 0,
                message = "系统限制读取该图标包，请点「打开」在图标包内导出",
            )
        }

        val pm = context.packageManager
        val labels = PackMapping.Labels()
        val visibleComponents = LinkedHashSet<String>()
        val installedPackages = LinkedHashSet<String>()

        onProgress("正在扫描本机桌面应用…")
        runCatching {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(launcherIntent, 0)
            for (info in resolved) {
                val ai = info.activityInfo ?: continue
                val pkg = ai.packageName?.trim().orEmpty()
                val cls = ai.name?.trim().orEmpty()
                if (pkg.isEmpty() || cls.isEmpty()) continue
                val fullCls = if (cls.startsWith(".")) pkg + cls else cls
                val flat = "ComponentInfo{$pkg/$fullCls}"
                visibleComponents += flat
                installedPackages += pkg
                val entryLabel = runCatching { info.loadLabel(pm).toString() }.getOrDefault("")
                if (entryLabel.isNotBlank()) labels.entries[flat] = entryLabel
                if (!labels.apps.containsKey(pkg)) {
                    val appLabel = runCatching {
                        ai.applicationInfo?.let { pm.getApplicationLabel(it).toString() }.orEmpty()
                    }.getOrDefault("")
                    if (appLabel.isNotBlank()) labels.apps[pkg] = appLabel
                }
            }
        }
        runCatching {
            val launcherApps = context.getSystemService(LauncherApps::class.java)
            if (launcherApps != null) {
                val userManager = context.getSystemService(UserManager::class.java)
                val profiles = collectProfileHandles(
                    readUserProfiles = { userManager?.userProfiles },
                    fallbackHandle = Process.myUserHandle(),
                )
                for (profile in profiles) {
                    val list = runCatching { launcherApps.getActivityList(null, profile) }.getOrDefault(emptyList())
                    for (item in list) {
                        val cn = item.componentName ?: continue
                        val pkg = cn.packageName?.trim().orEmpty()
                        val cls = cn.className?.trim().orEmpty()
                        if (pkg.isEmpty() || cls.isEmpty()) continue
                        val fullCls = if (cls.startsWith(".")) pkg + cls else cls
                        val flat = "ComponentInfo{$pkg/$fullCls}"
                        visibleComponents += flat
                        installedPackages += pkg
                        val entryLabel = runCatching { item.label?.toString().orEmpty() }.getOrDefault("")
                        if (entryLabel.isNotBlank() && !labels.entries.containsKey(flat)) {
                            labels.entries[flat] = entryLabel
                        }
                        if (!labels.apps.containsKey(pkg)) {
                            val appLabel = runCatching {
                                item.applicationInfo?.let { pm.getApplicationLabel(it).toString() }.orEmpty()
                            }.getOrDefault("")
                            if (appLabel.isNotBlank()) labels.apps[pkg] = appLabel
                        }
                    }
                }
            }
        }
        runCatching {
            pm.getInstalledPackages(0).forEach { pi ->
                pi.packageName?.trim()?.takeIf { it.isNotEmpty() }?.let { installedPackages += it }
            }
        }
        val effectiveDeviceOnly = deviceOnly && visibleComponents.isNotEmpty()
        val expandedInstalled = if (effectiveDeviceOnly) {
            ThemeVendorRules.expandInstalledPackages(installedPackages)
        } else {
            null
        }
        if (effectiveDeviceOnly) {
            labels.visible = visibleComponents
        }

        val zipFile = try {
            ZipFile(sourceFile)
        } catch (_: Throwable) {
            return@withContext SynthesizeResult(
                ok = false,
                outputFile = outputFile,
                outputBytes = 0L,
                writtenIcons = 0,
                message = "系统限制读取该图标包，请点「打开」在图标包内导出",
            )
        }

        zipFile.use { zip ->
            onProgress("正在解析图标映射…")
            val resolvedPack = resolvePackEntriesFromZip(
                source = zip,
                visibleComponents = visibleComponents,
                installedPackages = expandedInstalled,
                deviceOnly = effectiveDeviceOnly,
                labels = labels,
                format = format,
            )
            if (resolvedPack.icons.isEmpty()) {
                return@withContext SynthesizeResult(
                    ok = false,
                    outputFile = outputFile,
                    outputBytes = 0L,
                    writtenIcons = 0,
                    message = "未匹配到可合成的应用图标，请点「打开」在图标包内导出",
                )
            }

            outputFile.parentFile?.mkdirs()
            val sampleKeys = resolvedPack.icons.values.distinct().take(64)
            val sharedKeys = resolvedPack.icons.values
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys
            val asciiTitle = pack.packageName
                .removePrefix("com.alice.")
                .replace('.', ' ')
                .split(Regex("[-_\\s]+"))
                .filter { it.isNotEmpty() }
                .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase(Locale.ROOT) } }
                .ifBlank { "Toast" }
            val version = pack.versionName.ifBlank { "1.0.0" }
            val title = "${pack.label} $version"

            val useFullTheme = includeFullTheme && zip.getEntry("assets/theme/theme.json") != null
            val resolvedMiuiUi = if (miuiUiVersion > 0) miuiUiVersion else 0
            val legacyMiui = (format == ThemeArchive.Format.MTZ || format == ThemeArchive.Format.MAGISK) &&
                resolvedMiuiUi in 1..14
            writeWithCleanup(outputFile) { target ->
                ApkItzRenderer(
                    source = zip,
                    resolvedPack = resolvedPack,
                    sampleKeys = sampleKeys,
                    sharedKeys = sharedKeys,
                    total = minOf(resolvedPack.icons.size, format.maxIcons()),
                    format = format,
                    tempDir = target.parentFile,
                    onProgress = onProgress,
                ).use { renderer ->
                    val result = BufferedOutputStream(FileOutputStream(target), 131_072).use { out ->
                        writeSynthesizedArchive(
                            out = out,
                            format = format,
                            title = title,
                            asciiTitle = "$asciiTitle $version",
                            author = "Brhiza",
                            version = version,
                            colorEditorVersion = colorEditorVersion,
                            icons = resolvedPack.icons,
                            renderer = renderer,
                            tempDir = target.parentFile,
                            includeDynamicIcons = includeDynamicIcons,
                            useFullTheme = useFullTheme,
                            legacyMiui = legacyMiui,
                            vivoLegacy1x1ClockHands = vivoLegacy1x1ClockHands,
                            miuiUiVersion = resolvedMiuiUi,
                            protectedPackages = resolvedPack.protectedPackages + installedPackages,
                        )
                    }
                    SynthesizeResult(
                        ok = true,
                        outputFile = target,
                        outputBytes = result.bytes,
                        writtenIcons = result.written,
                        message = buildString {
                            append("已从「${pack.label}」合成 ${result.written} 枚本机图标")
                            if (result.fullThemeModules > 0) {
                                append("（含 ${result.fullThemeModules} 组完整主题模块）")
                            }
                            if (result.dynamicWritten > 0) {
                                append("（含 ${result.dynamicWritten} 组动态图标）")
                            }
                        },
                    )
                }
            }
        }
    }

    internal fun writeSynthesizedArchive(
        out: OutputStream,
        format: ThemeArchive.Format,
        title: String,
        asciiTitle: String,
        author: String,
        version: String,
        colorEditorVersion: String,
        icons: Map<String, String>,
        renderer: ThemeArchive.Renderer,
        tempDir: File?,
        includeDynamicIcons: Boolean,
        useFullTheme: Boolean,
        legacyMiui: Boolean,
        vivoLegacy1x1ClockHands: Boolean,
        miuiUiVersion: Int,
        protectedPackages: Set<String>,
    ): ThemeArchive.Result = ThemeArchive.write(
        out,
        format,
        title,
        asciiTitle,
        author,
        version,
        colorEditorVersion,
        icons,
        renderer,
        tempDir,
        null,
        includeDynamicIcons,
        useFullTheme,
        false,
        legacyMiui,
        vivoLegacy1x1ClockHands,
        miuiUiVersion,
        protectedPackages,
    )

    internal inline fun <T> writeWithCleanup(outputFile: File, block: (File) -> T): T {
        var succeeded = false
        try {
            val result = block(outputFile)
            succeeded = true
            return result
        } finally {
            if (!succeeded && outputFile.exists()) {
                outputFile.delete()
            }
        }
    }

    internal fun resolvePackEntriesFromZip(
        source: ZipFile,
        visibleComponents: Set<String>,
        installedPackages: Set<String>?,
        deviceOnly: Boolean,
        labels: PackMapping.Labels = PackMapping.Labels(),
        format: ThemeArchive.Format = ThemeArchive.Format.ITZ,
    ): ResolvedToastPack {
        val drawablePaths = LinkedHashMap<String, String>()
        val aliasToBase = HashMap<String, String>()

        fun readCatalogTable(entryName: String, isAliases: Boolean) {
            val entry = source.getEntry(entryName) ?: return
            BufferedReader(InputStreamReader(source.getInputStream(entry), StandardCharsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty() || line.startsWith("#")) continue
                    val fields = line.split('\t')
                    if (fields.size == 2) continue
                    labels.readRow(fields.toTypedArray())
                    val id = fields[0].trim()
                    if (id.isEmpty()) continue
                    if (isAliases && fields.size >= 3) {
                        val base = fields[1].trim()
                        if (base.isNotEmpty()) aliasToBase[id] = base
                        continue
                    }
                    val webp = "$DRAWABLE_PREFIX$id.webp"
                    val png = "$DRAWABLE_PREFIX$id.png"
                    when {
                        source.getEntry(webp) != null -> drawablePaths[id] = webp
                        source.getEntry(png) != null -> drawablePaths[id] = png
                    }
                }
            }
        }

        readCatalogTable("assets/catalog.tsv", isAliases = false)
        readCatalogTable("assets/aliases.tsv", isAliases = true)

        source.getEntry("assets/launcher-labels.tsv")?.let { entry ->
            source.getInputStream(entry).use { labels.readAlternates(it) }
        }

        val appFilterEntry = source.getEntry("assets/appfilter.xml")
            ?: throw IOException("图标包缺少 assets/appfilter.xml，请打开图标包手动导出")
        val raw = source.getInputStream(appFilterEntry).use { PackMapping.parse(it) }
        val rules = PackMapping(raw, emptyMap(), emptyMap(), visibleComponents, labels)

        val conflicts = TreeSet<String>()
        val effectiveVisible = if (deviceOnly && visibleComponents.isNotEmpty()) visibleComponents else null
        val resolved = rules.themeEntries(
            effectiveVisible,
            if (effectiveVisible != null) installedPackages else null,
            format.supportsActivityNames(),
            conflicts,
        )

        fun resolveAvailableDrawable(id: String?): String? {
            if (id.isNullOrEmpty()) return null
            if (drawablePaths.containsKey(id)) return id
            return aliasToBase[id]?.takeIf { drawablePaths.containsKey(it) }
        }

        fun hasDrawable(id: String?): Boolean = resolveAvailableDrawable(id) != null

        val filteredResolved = LinkedHashMap<String, String>(resolved.size)
        for ((key, value) in resolved) {
            resolveAvailableDrawable(value)?.let { filteredResolved[key] = it }
        }

        val supplemented = ThemeArchive.supplementSystemSlots(
            format,
            filteredResolved,
            ::resolveAvailableDrawable,
            if (effectiveVisible != null) installedPackages else null,
        )
        // Deduplicate multi-activity entries before vendor alias expansion so aliases never suppress real packages.
        val deduped = if (effectiveVisible != null && effectiveVisible.isNotEmpty()) {
            ThemeVendorRules.deduplicateDeviceEntries(format, supplemented, effectiveVisible, installedPackages)
        } else {
            supplemented
        }
        val expanded = ThemeArchive.expandAliases(format, deduped)

        val visibleKeys = HashSet<String>()
        for (flat in visibleComponents) {
            visibleKeys += entryPackage(flat)
            val cls = entryClass(flat)
            if (cls.isNotEmpty()) visibleKeys += cls
        }

        val ordered = LinkedHashMap<String, String>(expanded.size)
        for ((k, v) in expanded) {
            if (hasDrawable(v) && k in visibleKeys) ordered[k] = v
        }
        for ((k, v) in expanded) {
            if (hasDrawable(v) && k !in ordered && ItzEntryClassifier.stripSizeVariantSuffix(k) in visibleKeys) {
                ordered[k] = v
            }
        }
        for ((k, v) in expanded) {
            if (hasDrawable(v) && k !in ordered && ThemeArchive.isVendorSystemKey(format, k)) {
                ordered[k] = v
            }
        }
        for ((k, v) in expanded) {
            if (hasDrawable(v)) ordered.putIfAbsent(k, v)
        }
        conflicts.removeIf { ordered.containsKey(it) }

        val protectedPackages = LinkedHashSet<String>(raw.packagesMap().size + raw.itemsMap().size + visibleComponents.size)
        protectedPackages.addAll(raw.packagesMap().keys)
        for (comp in raw.itemsMap().keys) {
            val pkg = entryPackage(comp)
            if (pkg.isNotEmpty()) protectedPackages.add(pkg)
        }
        for (flat in visibleComponents) {
            val pkg = entryPackage(flat)
            if (pkg.isNotEmpty()) protectedPackages.add(pkg)
        }
        if (installedPackages != null) {
            for (pkg in installedPackages) {
                if (pkg.isNotEmpty()) protectedPackages.add(pkg)
            }
        }

        return ResolvedToastPack(
            icons = ordered,
            drawablePaths = drawablePaths,
            aliasToBase = aliasToBase,
            conflicts = conflicts,
            protectedPackages = protectedPackages,
        )
    }

    internal data class DynamicLayerTransform(
        val drawBackdrop: Boolean,
        val fgScale: Float,
    )

    internal const val OS_TARGET_AUTO = "auto"
    internal const val VIVO_OS_LEGACY = "legacy"
    internal const val VIVO_OS_7 = "os7"
    internal val COLOR_OS_TARGETS = setOf("14000", "15000", "16000", "17000")
    internal val MIUI_OS_TARGETS = setOf("14", "15", "17")

    internal fun normalizeVivoOsTarget(raw: String?): String = when (raw?.trim()) {
        VIVO_OS_LEGACY -> VIVO_OS_LEGACY
        VIVO_OS_7 -> VIVO_OS_7
        else -> OS_TARGET_AUTO
    }

    internal fun normalizeColorOsTarget(raw: String?): String {
        val v = raw?.trim().orEmpty()
        return if (v in COLOR_OS_TARGETS) v else OS_TARGET_AUTO
    }

    internal fun normalizeMiuiOsTarget(raw: String?): String {
        val v = raw?.trim().orEmpty()
        return if (v in MIUI_OS_TARGETS) v else OS_TARGET_AUTO
    }

    internal fun resolveVivoLegacy1x1ClockHands(
        osProfile: VivoOsProfile? = null,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean = when (osProfile) {
        VivoOsProfile.ORIGIN_OS_4,
        VivoOsProfile.ORIGIN_OS_5,
        VivoOsProfile.ORIGIN_OS_6,
        VivoOsProfile.ORIGIN_OS_LEGACY,
        -> true
        VivoOsProfile.ORIGIN_OS_7_PLUS -> false
        VivoOsProfile.FUNTOUCH_GLOBAL, VivoOsProfile.UNKNOWN, null -> sdkInt <= 36
    }

    internal fun resolveVivoLegacy1x1ClockHands(
        target: String?,
        osProfile: VivoOsProfile?,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean = when (normalizeVivoOsTarget(target)) {
        VIVO_OS_LEGACY -> true
        VIVO_OS_7 -> false
        else -> resolveVivoLegacy1x1ClockHands(osProfile, sdkInt)
    }

    internal fun resolveColorOsEditorTarget(
        target: String?,
        detectedVersion: String,
    ): String {
        val normalized = normalizeColorOsTarget(target)
        return if (normalized == OS_TARGET_AUTO) detectedVersion else normalized
    }

    internal fun resolveMiuiUiVersionTarget(target: String?, fallbackUiVersion: Int = 0): Int =
        when (normalizeMiuiOsTarget(target)) {
            "14" -> 14
            "15" -> 15
            "17" -> 17
            else -> fallbackUiVersion
        }

    internal fun hasCompleteDynamicAssets(hasEntry: (String) -> Boolean): Boolean {
        val hasAllCalendarSprites = (1..31).all { day ->
            hasEntry("${DRAWABLE_PREFIX}calendar_d$day.webp") ||
                hasEntry("${DRAWABLE_PREFIX}calendar_d$day.png")
        }
        val hasCalendarBg = hasEntry("assets/dynamic/calendar_bg.png")
        val hasCalendarDigits = (0..9).all { d ->
            hasEntry("assets/dynamic/calendar_digit_$d.png")
        }
        val hasCalendar = hasAllCalendarSprites ||
            (hasCalendarBg && hasEntry("assets/dynamic/digits.ttf")) ||
            (hasCalendarBg && hasCalendarDigits)
        val hasClock = hasEntry("assets/dynamic/clock_dial.png") &&
            hasEntry("assets/dynamic/clock_hour.png") &&
            hasEntry("assets/dynamic/clock_minute.png")
        val hasWeather = hasEntry("assets/dynamic/weather_sunny.png")
        return hasCalendar || hasClock || hasWeather
    }

    internal fun <T : Any> collectProfileHandles(
        readUserProfiles: () -> List<T?>?,
        fallbackHandle: T,
    ): List<T> {
        val result = LinkedHashSet<T>()
        result.add(fallbackHandle)
        val profiles = runCatching { readUserProfiles() }.getOrNull()
        if (!profiles.isNullOrEmpty()) {
            for (profile in profiles) {
                if (profile != null) result.add(profile)
            }
        }
        return result.toList()
    }

    internal fun isDynamicOverlayLayer(relPath: String, hasClockBg: Boolean = false): Boolean =
        relPath == "dynamic/clock_hour.png" ||
            relPath == "dynamic/clock_minute.png" ||
            relPath == "dynamic/clock_second.png" ||
            (hasClockBg && relPath == "dynamic/clock_dial.png") ||
            relPath.startsWith("dynamic/calendar_digit_")

    internal fun resolveDynamicLayerTransform(
        relPath: String,
        packStyle: String?,
        weatherBgTransparent: Boolean,
        hasClockBg: Boolean = false,
    ): DynamicLayerTransform {
        val isOverlay = isDynamicOverlayLayer(relPath, hasClockBg)
        val isTransparentWeatherBg = relPath == "dynamic/weather_bg.png" && weatherBgTransparent
        val fgScale = defaultBackdropFgScale(packStyle)
        val drawBackdrop = !isOverlay && !isTransparentWeatherBg && fgScale < 0.999f
        return DynamicLayerTransform(drawBackdrop = drawBackdrop, fgScale = fgScale)
    }

    // Mirrors GlassStudioPanel.defaultBackdropForProduct(): only glass/line default to a backdrop plate.
    internal fun defaultBackdropFgScale(packStyle: String?): Float = when (packStyle?.trim()?.lowercase(Locale.ROOT)) {
        "glass" -> 0.74f
        "line" -> 0.68f
        else -> 1f
    }

internal fun scaledInnerRect(bounds: RectF, scale: Float): RectF {
    if (scale >= 0.999f) return bounds
    val cx = bounds.centerX()
    val cy = bounds.centerY()
    val hw = bounds.width() * scale / 2f
    val hh = bounds.height() * scale / 2f
    return RectF(cx - hw, cy - hh, cx + hw, cy + hh)
}

internal fun drawDefaultPackBackdrop(canvas: Canvas, rect: RectF, packStyle: String?) {
    val style = packStyle?.trim()?.lowercase(Locale.ROOT) ?: return
    val side = minOf(rect.width(), rect.height())
    if (side <= 1f) return
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.FILL }
    val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    when (style) {
        "glass" -> {
            val rad = side * 0.25f
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                0xD8F8FBFF.toInt(), 0xB8DCE8F8.toInt(), Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, rad, rad, fillPaint)
            val strokeOuter = maxOf(1.2f, side * 0.008f)
            rimPaint.strokeWidth = strokeOuter
            rimPaint.color = 0x44334155
            val insetO = strokeOuter / 2f
            canvas.drawRoundRect(
                RectF(rect.left + insetO, rect.top + insetO, rect.right - insetO, rect.bottom - insetO),
                maxOf(0f, rad - insetO), maxOf(0f, rad - insetO), rimPaint,
            )
            val strokeIn = maxOf(1.5f, side * 0.012f)
            rimPaint.strokeWidth = strokeIn
            rimPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                0xCCFFFFFF.toInt(), 0x22FFFFFF, Shader.TileMode.CLAMP,
            )
            val insetI = strokeOuter + strokeIn / 2f
            canvas.drawRoundRect(
                RectF(rect.left + insetI, rect.top + insetI, rect.right - insetI, rect.bottom - insetI),
                maxOf(0f, rad - insetI), maxOf(0f, rad - insetI), rimPaint,
            )
        }
        "line" -> {
            val rad = side * 0.23f
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.left, rect.bottom,
                0xF2161C26.toInt(), 0xF80D1119.toInt(), Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, rad, rad, fillPaint)
            val strokeIn = maxOf(1.4f, side * 0.01f)
            rimPaint.strokeWidth = strokeIn
            rimPaint.color = 0x4094A3B8
            val insetI = strokeIn / 2f
            canvas.drawRoundRect(
                RectF(rect.left + insetI, rect.top + insetI, rect.right - insetI, rect.bottom - insetI),
                maxOf(0f, rad - insetI), maxOf(0f, rad - insetI), rimPaint,
            )
        }
    }
}

private fun unwrapComponent(flat: String): String =
        if (flat.startsWith("ComponentInfo{") && flat.endsWith("}")) flat.substring(14, flat.length - 1) else flat

    private fun entryPackage(flat: String): String {
        val raw = unwrapComponent(flat)
        val slash = raw.indexOf('/')
        return if (slash > 0) raw.substring(0, slash) else raw
    }

    private fun entryClass(flat: String): String {
        val raw = unwrapComponent(flat)
        val slash = raw.indexOf('/')
        if (slash <= 0 || slash == raw.length - 1) return ""
        val pkg = raw.substring(0, slash)
        val cls = raw.substring(slash + 1)
        return if (cls.startsWith(".")) pkg + cls else cls
    }

    private class WorkerScratch(size: Int) {
        val bitmap: Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas: Canvas = Canvas(bitmap)
        val paint: Paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    }

    private class ApkItzRenderer(
        private val source: ZipFile,
        private val resolvedPack: ResolvedToastPack,
        private val sampleKeys: List<String>,
        private val sharedKeys: Set<String>,
        private val total: Int,
        private val format: ThemeArchive.Format,
        private val tempDir: File?,
        private val onProgress: (String) -> Unit,
    ) : ThemeArchive.Renderer, Closeable {
        private val size = format.canvas()
        private val inset = format.inset()
        private val fullCanvas = Rect(0, 0, size, size)
        private val packStyle: String? by lazy {
            readFullThemeMeta()?.let { ThemeArchive.FullThemeMeta.parse(it).style.takeIf(String::isNotBlank) }
        }
        private var fullThemeMeta: ThemeArchive.FullThemeMeta? = null
        private var dynamicFontFile: File? = null
        private var dynamicTypeface: Typeface? = null
        private var dynamicTypefaceLoaded = false
        private var dynamicMeta: ThemeArchive.DynamicMeta? = null
        private val reusable = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        private val reusableCanvas = Canvas(reusable)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val encodedCache = ConcurrentHashMap<String, ByteArray>()
        private val batchCache = ConcurrentHashMap<String, ByteArray>()
        private val previewBitmaps = HashMap<String, Bitmap>()
        private val workerBitmaps = Collections.synchronizedList(ArrayList<Bitmap>())
        private val renderPool = Executors.newFixedThreadPool(
            minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2)),
        ) { runnable ->
            Thread(runnable, "toast-apk-itz-worker").apply { isDaemon = true }
        }
        private val workerScratch = ThreadLocal.withInitial {
            WorkerScratch(size).also { workerBitmaps += it.bitmap }
        }
        @Volatile
        private var cachedBytes = 0
        private var count = 0

        override fun prepareBatch(keys: MutableList<String>) {
            clearPreviewCache()
            batchCache.clear()
            val unique = keys.filterNot { encodedCache.containsKey(it) }.distinct()
            if (unique.size <= 1) return
            val futures = LinkedHashMap<String, Future<ByteArray>>(unique.size)
            for (key in unique) {
                futures[key] = renderPool.submit<ByteArray> {
                    val ws = workerScratch.get()!!
                    ws.bitmap.eraseColor(Color.TRANSPARENT)
                    drawIcon(ws.canvas, key, fullCanvas, ws.paint, applyFormatScale = true)
                    val out = ByteArrayOutputStream(32_768)
                    if (!ws.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw IOException("图标编码失败，请检查可用存储空间")
                    }
                    out.toByteArray()
                }
            }
            for ((key, future) in futures) {
                batchCache[key] = future.get()
            }
        }

        override fun icon(key: String, out: OutputStream) {
            if (count % 30 == 0) {
                onProgress("正在合成图标 $count / $total…")
            }
            encodedCache[key]?.let {
                out.write(it)
                count++
                return
            }
            batchCache.remove(key)?.let { prepared ->
                if (key in sharedKeys && cachedBytes + prepared.size <= PNG_CACHE_LIMIT) {
                    encodedCache[key] = prepared
                    cachedBytes += prepared.size
                }
                out.write(prepared)
                count++
                return
            }
            reusable.eraseColor(Color.TRANSPARENT)
            drawIcon(reusableCanvas, key, fullCanvas, paint, applyFormatScale = true)
            val buf = ByteArrayOutputStream(32_768)
            if (!reusable.compress(Bitmap.CompressFormat.PNG, 100, buf)) {
                throw IOException("图标编码失败，请检查可用存储空间")
            }
            val bytes = buf.toByteArray()
            if (key in sharedKeys && cachedBytes + bytes.size <= PNG_CACHE_LIMIT) {
                encodedCache[key] = bytes
                cachedBytes += bytes.size
            }
            out.write(bytes)
            count++
        }

        override fun preview(offset: Int, cols: Int, rows: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
            val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(page)
                canvas.drawColor(if (offset == 0) 0xFFFAF5EE.toInt() else 0xFF2C3039.toInt())
                if (sampleKeys.isNotEmpty()) {
                    val cell = minOf(w / cols, h / rows)
                    val half = cell * 36 / 100
                    val clipHalf = cell / 2
                    val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                    for (i in 0 until cols * rows) {
                        val x = (2 * (i % cols) + 1) * w / (2 * cols)
                        val y = (2 * (i / cols) + 1) * h / (2 * rows)
                        canvas.save()
                        canvas.clipRect(x - clipHalf, y - clipHalf, x + clipHalf, y + clipHalf)
                        val bmp = renderPreviewBitmap(sampleKeys[(offset + i) % sampleKeys.size])
                        if (bmp != null) {
                            canvas.drawBitmap(bmp, null, Rect(x - half, y - half, x + half, y + half), drawPaint)
                        }
                        canvas.restore()
                    }
                }
                val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!page.compress(format, if (png) 100 else 90, out)) {
                    throw IOException("预览图写入失败")
                }
            } finally {
                page.recycle()
            }
        }

        override fun wallpaper(w: Int, h: Int, lock: Boolean, png: Boolean, out: OutputStream) {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bmp)
                val p = Paint(Paint.DITHER_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        w.toFloat(),
                        h.toFloat(),
                        if (lock) {
                            intArrayOf(0xFF2A3140.toInt(), 0xFF3E4554.toInt(), 0xFF232833.toInt())
                        } else {
                            intArrayOf(0xFFFDF9F3.toInt(), 0xFFF4EBDD.toInt(), 0xFFEDE1CE.toInt())
                        },
                        null,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!bmp.compress(format, if (png) 100 else 90, out)) {
                    throw IOException("壁纸写入失败")
                }
            } finally {
                bmp.recycle()
            }
        }

        private fun renderPreviewBitmap(key: String): Bitmap? {
            previewBitmaps[key]?.takeIf { !it.isRecycled }?.let { return it }
            val edge = 288
            val bmp = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            return try {
                val c = Canvas(bmp)
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                drawIcon(c, key, Rect(0, 0, edge, edge), p, applyFormatScale = false)
                previewBitmaps[key] = bmp
                bmp
            } catch (_: Throwable) {
                bmp.recycle()
                null
            }
        }

        private fun computeStaticDrawSide(raw: Bitmap, targetSize: Int): Int {
            val drawSide = ThemeVendorRules.packDrawSide(format, packStyle)
            val safeBox = targetSize - 2 * inset
            if (drawSide <= safeBox) return drawSide
            val w = raw.width
            val h = raw.height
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
            if (maxX < minX || maxY < minY) return safeBox
            val cx = w / 2f
            val cy = h / 2f
            val spanX = maxOf(1f, 2f * maxOf(cx - minX, (maxX + 1) - cx))
            val spanY = maxOf(1f, 2f * maxOf(cy - minY, (maxY + 1) - cy))
            val pad = if (inset == 0) 2 else 0
            val maxNoClip = ((safeBox - 2 * pad) * minOf(w.toFloat() / spanX, h.toFloat() / spanY)).toInt()
            return minOf(drawSide, maxOf(safeBox, maxNoClip))
        }

        private fun drawIcon(
            canvas: Canvas,
            key: String,
            area: Rect,
            localPaint: Paint,
            applyFormatScale: Boolean,
        ) {
            val zipPath = resolvedPack.resolveZipPath(key)
                ?: throw IOException("图标资源缺失：$key")
            val rawBytes = synchronized(source) {
                val entry = source.getEntry(zipPath) ?: throw IOException("图标资源缺失：$zipPath")
                source.getInputStream(entry).use { it.readBytes() }
            }
            val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                ?: throw IOException("图标文件损坏：$key")
            try {
                val baseSide = if (applyFormatScale) {
                    computeStaticDrawSide(raw, size).toFloat()
                } else {
                    minOf(area.width().toFloat(), area.height().toFloat())
                }
                val fgScale = defaultBackdropFgScale(packStyle)
                val cx = area.exactCenterX()
                val cy = area.exactCenterY()
                canvas.save()
                canvas.clipRect(area)
                if (fgScale < 0.999f) {
                    val plateRect = RectF(cx - baseSide / 2f, cy - baseSide / 2f, cx + baseSide / 2f, cy + baseSide / 2f)
                    drawDefaultPackBackdrop(canvas, plateRect, packStyle)
                }
                val effSide = baseSide * fgScale
                val scale = effSide / maxOf(raw.width, raw.height)
                val halfW = raw.width * scale / 2f
                val halfH = raw.height * scale / 2f
                canvas.drawBitmap(raw, null, RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH), localPaint)
                canvas.restore()
            } finally {
                raw.recycle()
            }
        }

        private fun clearPreviewCache() {
            previewBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
            previewBitmaps.clear()
        }

        override fun hasDynamicAsset(relPath: String?): Boolean {
            if (relPath.isNullOrEmpty()) return false
            return synchronized(source) {
                if (relPath.startsWith("dynamic/")) {
                    source.getEntry("assets/$relPath") != null
                } else {
                    source.getEntry("$DRAWABLE_PREFIX$relPath.webp") != null ||
                        source.getEntry("$DRAWABLE_PREFIX$relPath.png") != null
                }
            }
        }

        override fun readDynamicMeta(): ByteArray? = readZipEntryBytesOrNull("assets/dynamic/meta.json")

        override fun readDynamicFont(): ByteArray? = readZipEntryBytesOrNull("assets/dynamic/digits.ttf")

        override fun dynamicAsset(relPath: String, targetSize: Int, targetInset: Int, out: OutputStream) {
            dynamicAsset(relPath, targetSize, targetInset, 0, out)
        }

        override fun dynamicAsset(
            relPath: String,
            targetSize: Int,
            targetInset: Int,
            rotateDegrees: Int,
            out: OutputStream,
        ) {
            val zipEntryPath = if (relPath.startsWith("dynamic/")) {
                "assets/$relPath"
            } else {
                val webp = "$DRAWABLE_PREFIX$relPath.webp"
                val png = "$DRAWABLE_PREFIX$relPath.png"
                synchronized(source) {
                    when {
                        source.getEntry(webp) != null -> webp
                        source.getEntry(png) != null -> png
                        else -> throw IOException("动态图标资源缺失：$relPath")
                    }
                }
            }
            val rawBytes = readZipEntryBytesOrNull(zipEntryPath)
                ?: throw IOException("动态图标资源缺失：$zipEntryPath")
            val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                ?: throw IOException("动态图标资源损坏：$relPath")
            val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(canvasBmp)
                val dst = Rect(targetInset, targetInset, targetSize - targetInset, targetSize - targetInset)
                val isWeatherBg = relPath == "dynamic/weather_bg.png"
                val meta = if (isWeatherBg) {
                    dynamicMeta ?: ThemeArchive.DynamicMeta.parse(readDynamicMeta()).also { dynamicMeta = it }
                } else {
                    null
                }
                val hasClockBg = !format.vivo() && hasDynamicAsset("dynamic/clock_bg.png")
                val transform = resolveDynamicLayerTransform(
                    relPath = relPath,
                    packStyle = packStyle,
                    weatherBgTransparent = meta?.weatherBgTransparent == true,
                    hasClockBg = hasClockBg,
                )
                if (transform.drawBackdrop) {
                    drawDefaultPackBackdrop(canvas, RectF(dst), packStyle)
                }
                val baseScale = minOf(dst.width().toFloat() / raw.width, dst.height().toFloat() / raw.height)
                val scale = baseScale * transform.fgScale
                val drawW = raw.width * scale
                val drawH = raw.height * scale
                val cx = dst.exactCenterX()
                val cy = dst.exactCenterY()
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                if (rotateDegrees != 0) {
                    val matrix = Matrix().apply {
                        postTranslate(-raw.width / 2f, -raw.height / 2f)
                        postScale(scale, scale)
                        postRotate(rotateDegrees.toFloat())
                        postTranslate(cx, cy)
                    }
                    canvas.drawBitmap(raw, matrix, p)
                } else {
                    canvas.drawBitmap(
                        raw,
                        null,
                        RectF(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f),
                        p,
                    )
                }
                if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("动态图标编码失败：$relPath")
                }
            } finally {
                canvasBmp.recycle()
                raw.recycle()
            }
        }

        override fun renderStyledCalendarDay(day: Int, targetSize: Int, targetInset: Int, out: OutputStream): Boolean {
            val tf = loadDynamicTypeface() ?: return false
            val bgBytes = readZipEntryBytesOrNull("assets/dynamic/calendar_bg.png") ?: return false
            val meta = dynamicMeta ?: ThemeArchive.DynamicMeta.parse(readDynamicMeta()).also { dynamicMeta = it }
            val bg = BitmapFactory.decodeByteArray(bgBytes, 0, bgBytes.size) ?: return false
            val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(canvasBmp)
                val imgPaint = Paint(if (meta.calendarAntiAlias) Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG else 0)
                val dst = Rect(targetInset, targetInset, targetSize - targetInset, targetSize - targetInset)
                val dstF = RectF(dst)
                val fgScale = defaultBackdropFgScale(packStyle)
                if (fgScale < 0.999f) {
                    drawDefaultPackBackdrop(canvas, dstF, packStyle)
                }
                val innerDst = scaledInnerRect(dstF, fgScale)
                canvas.drawBitmap(bg, null, innerDst, imgPaint)

                val text = day.toString()
                val side = innerDst.width()
                val cx = innerDst.left + side * meta.calendarDateX
                val cy = innerDst.top + side * meta.calendarDateY
                val textPx = maxOf(8f, side * meta.calendarDateSize)
                val tp = Paint(if (meta.calendarAntiAlias) Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG else 0).apply {
                    typeface = tf
                    textSize = textPx
                    textAlign = Paint.Align.LEFT
                }
                val bounds = Rect()
                tp.getTextBounds(text, 0, text.length, bounds)
                val tx = cx - bounds.exactCenterX()
                val ty = cy - bounds.exactCenterY()
                canvas.save()
                if (kotlin.math.abs(meta.calendarDateRotate) > 0.05f) {
                    canvas.rotate(-meta.calendarDateRotate, cx, cy)
                }
                val shadowColor = parseColorInt(meta.calendarDateShadowColor, Color.TRANSPARENT)
                if (Color.alpha(shadowColor) > 0 && kotlin.math.abs(meta.calendarDateShadowDy) > 0.001f) {
                    tp.style = Paint.Style.FILL
                    tp.color = shadowColor
                    canvas.drawText(text, tx, ty + side * meta.calendarDateShadowDy, tp)
                }
                val strokeColor = parseColorInt(meta.calendarDateStrokeColor, Color.TRANSPARENT)
                val strokeW = side * meta.calendarDateStrokeWidth
                if (Color.alpha(strokeColor) > 0 && strokeW > 0.2f) {
                    tp.style = Paint.Style.STROKE
                    tp.strokeWidth = strokeW * 2f
                    tp.strokeJoin = Paint.Join.ROUND
                    tp.color = strokeColor
                    canvas.drawText(text, tx, ty, tp)
                }
                tp.style = Paint.Style.FILL
                tp.color = parseColorInt(meta.calendarDateColor, 0xFF222222.toInt())
                canvas.drawText(text, tx, ty, tp)
                canvas.restore()

                if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("动态日历编码失败")
                }
                return true
            } finally {
                canvasBmp.recycle()
                bg.recycle()
            }
        }

        override fun renderVivoWeatherSprite(
            relPath: String,
            targetSize: Int,
            targetInset: Int,
            out: OutputStream,
        ): Boolean {
            val rawBytes = readZipEntryBytesOrNull("assets/$relPath") ?: return false
            val raw = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return false
            val canvasBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(canvasBmp)
                val imgPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                val dst = RectF(
                    targetInset.toFloat(),
                    targetInset.toFloat(),
                    (targetSize - targetInset).toFloat(),
                    (targetSize - targetInset).toFloat(),
                )
                val fgScale = defaultBackdropFgScale(packStyle)
                if (fgScale < 0.999f) {
                    drawDefaultPackBackdrop(c, dst, packStyle)
                }
                val innerDst = scaledInnerRect(dst, fgScale)
                c.drawBitmap(raw, null, innerDst, imgPaint)
                if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("动态天气编码失败：$relPath")
                }
                return true
            } finally {
                raw.recycle()
                canvasBmp.recycle()
            }
        }

        private fun decodeAssetBitmap(relPath: String): Bitmap? {
            val raw = readZipEntryBytesOrNull("assets/$relPath") ?: return null
            return BitmapFactory.decodeByteArray(raw, 0, raw.size)
        }

        private fun centerCropRect(sw: Int, sh: Int, tw: Int, th: Int): Rect {
            val sr = sw.toFloat() / maxOf(1, sh)
            val tr = tw.toFloat() / maxOf(1, th)
            if (sr > tr) {
                val nw = maxOf(1, Math.round(sh * tr))
                val left = (sw - nw) / 2
                return Rect(left, 0, left + nw, sh)
            }
            val nh = maxOf(1, Math.round(sw / tr))
            val top = (sh - nh) / 2
            return Rect(0, top, sw, top + nh)
        }

        override fun hasFullThemeAsset(relPath: String?): Boolean {
            if (relPath.isNullOrEmpty()) return false
            return synchronized(source) { source.getEntry("assets/$relPath") != null }
        }

        override fun readFullThemeMeta(): ByteArray? = readZipEntryBytesOrNull("assets/theme/theme.json")

        // Preserves pack-authored wrapper assets (assistant has no custom Style Studio backdrop override).
        override fun readFullThemeAssetBytes(relPath: String?): ByteArray? {
            if (relPath.isNullOrEmpty()) return null
            return readZipEntryBytesOrNull("assets/$relPath")
        }

        override fun themeImage(relPath: String, targetW: Int, targetH: Int, png: Boolean, out: OutputStream) {
            val src = decodeAssetBitmap(relPath) ?: throw IOException("缺少完整主题素材：$relPath")
            val dst = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(dst)
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                if (png) {
                    c.drawBitmap(src, null, Rect(0, 0, targetW, targetH), p)
                } else {
                    c.drawBitmap(src, centerCropRect(src.width, src.height, targetW, targetH), Rect(0, 0, targetW, targetH), p)
                }
                val fmt = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!dst.compress(fmt, if (png) 100 else 86, out)) {
                    throw IOException("主题图片写入失败：$relPath")
                }
            } finally {
                src.recycle()
                dst.recycle()
            }
        }

        override fun themeImageNinePatch(relPath: String, targetW: Int, targetH: Int): ByteArray? {
            val src = decodeAssetBitmap(relPath) ?: return null
            val nw = targetW + 2
            val nh = targetH + 2
            val dst = Bitmap.createBitmap(nw, nh, Bitmap.Config.ARGB_8888)
            return try {
                val c = Canvas(dst)
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                c.drawBitmap(src, centerCropRect(src.width, src.height, targetW, targetH), Rect(1, 1, targetW + 1, targetH + 1), p)
                for (x in 1..targetW) {
                    dst.setPixel(x, 0, Color.BLACK)
                    dst.setPixel(x, nh - 1, Color.BLACK)
                }
                for (y in 1..targetH) {
                    dst.setPixel(0, y, Color.BLACK)
                    dst.setPixel(nw - 1, y, Color.BLACK)
                }
                val out = ByteArrayOutputStream(32_768)
                if (!dst.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("九宫格主题图片写入失败：$relPath")
                }
                out.toByteArray()
            } finally {
                src.recycle()
                dst.recycle()
            }
        }

        override fun themeImageCompiledNinePatch(relPath: String, targetW: Int, targetH: Int): ByteArray? {
            val src = decodeAssetBitmap(relPath) ?: return null
            val dst = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            return try {
                val c = Canvas(dst)
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                c.drawBitmap(src, centerCropRect(src.width, src.height, targetW, targetH), Rect(0, 0, targetW, targetH), p)
                val out = ByteArrayOutputStream(32_768)
                if (!dst.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("编译态九宫格图片写入失败：$relPath")
                }
                ThemeArchive.injectFullStretchNpTc(out.toByteArray(), targetW, targetH)
            } finally {
                src.recycle()
                dst.recycle()
            }
        }

        override fun renderFullPreview(kind: String, w: Int, h: Int, png: Boolean, out: OutputStream) {
            val m = fullThemeMeta ?: ThemeArchive.FullThemeMeta.parse(readFullThemeMeta()).also { fullThemeMeta = it }
            val wallKey = when (kind) {
                "land" -> "theme/wallpaper_land.webp"
                "lock" -> "theme/wallpaper_lock.webp"
                else -> "theme/wallpaper_home_light.webp"
            }
            val page = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                val c = Canvas(page)
                val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                val wall = decodeAssetBitmap(wallKey)
                if (wall != null) {
                    try {
                        c.drawBitmap(wall, centerCropRect(wall.width, wall.height, w, h), Rect(0, 0, w, h), p)
                    } finally {
                        wall.recycle()
                    }
                } else {
                    c.drawColor(parseColorInt(m.surfaceLight, 0xFFFAF5EE.toInt()))
                }
                if (kind == "lock") {
                    val scale = w / 1080f
                    val clockY = Math.round(h * m.clockYRatio)
                    decodeAssetBitmap("theme/lock_clock_frame.png")?.let { frame ->
                        try {
                            val fw = maxOf(1, Math.round(640 * scale))
                            val fh = maxOf(1, Math.round(260 * scale))
                            c.drawBitmap(frame, null, Rect(w / 2 - fw / 2, clockY - fh / 2, w / 2 + fw / 2, clockY + fh / 2), p)
                        } finally {
                            frame.recycle()
                        }
                    }
                    decodeAssetBitmap("theme/lock_badge.png")?.let { badge ->
                        try {
                            val bs = maxOf(1, Math.round(92 * scale))
                            val by = clockY - Math.round(178 * scale)
                            c.drawBitmap(badge, null, Rect(w / 2 - bs / 2, by - bs / 2, w / 2 + bs / 2, by + bs / 2), p)
                        } finally {
                            badge.recycle()
                        }
                    }
                    val tp = Paint(if (m.antiAlias) Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG else 0)
                    loadDynamicTypeface()?.let { tp.typeface = it }
                    val cSize = maxOf(18f, m.clockSize * scale * 0.85f)
                    tp.textSize = cSize
                    val clockColor = parseColorInt(m.clockColor, Color.WHITE)
                    tp.color = clockColor
                    val cx = w / 2f
                    val midY = clockY - Math.round(22 * scale)
                    val fm = tp.fontMetrics
                    val baselineY = midY - (fm.ascent + fm.descent) / 2f
                    val numGap = maxOf(14f, cSize * 0.24f)
                    tp.textAlign = Paint.Align.RIGHT
                    c.drawText("08", cx - numGap, baselineY, tp)
                    tp.textAlign = Paint.Align.LEFT
                    c.drawText("08", cx + numGap, baselineY, tp)
                    val dotPaint = Paint(if (m.antiAlias) Paint.ANTI_ALIAS_FLAG else 0).apply { color = clockColor }
                    val dotR = maxOf(4f, cSize * 0.08f)
                    val dotGap = maxOf(10f, cSize * 0.22f)
                    if (m.styleVariant == "voxel") {
                        c.drawRect(cx - dotR, midY - dotGap - dotR, cx + dotR, midY - dotGap + dotR, dotPaint)
                        c.drawRect(cx - dotR, midY + dotGap - dotR, cx + dotR, midY + dotGap + dotR, dotPaint)
                    } else {
                        c.drawCircle(cx, midY - dotGap, dotR, dotPaint)
                        c.drawCircle(cx, midY + dotGap, dotR, dotPaint)
                    }
                    tp.textAlign = Paint.Align.CENTER
                    tp.typeface = Typeface.DEFAULT
                    tp.textSize = maxOf(18f, m.dateSize * scale * 1.15f)
                    tp.color = parseColorInt(m.dateColor, 0xFFE8D9C5.toInt())
                    c.drawText("12月26日 星期六", cx, clockY + Math.round(78 * scale).toFloat(), tp)
                    tp.textSize = maxOf(16f, 32f * scale)
                    tp.color = parseColorInt(m.hintColor, 0xCCF5EDE2.toInt())
                    c.drawText(m.unlockHint, cx, h * 0.90f, tp)
                } else if (sampleKeys.isNotEmpty()) {
                    val offset = if (kind == "icons2") 32 else 0
                    val cols = when {
                        kind == "land" -> 6
                        h < 420 -> 3
                        w == h && w <= 700 -> 2
                        else -> 4
                    }
                    val rows = when {
                        kind == "land" -> 4
                        h < 420 -> 2
                        w == h && w <= 700 -> 2
                        else -> 6
                    }
                    val topPad = Math.round(h * if (kind == "home") 0.14f else 0.08f)
                    val botPad = Math.round(h * if (kind == "home") 0.16f else 0.08f)
                    val usableH = maxOf(1, h - topPad - botPad)
                    val cell = minOf(w / cols, usableH / rows)
                    val side = maxOf(1, cell * 72 / 100)
                    val folderBg = if (kind == "home" && rows >= 4) {
                        decodeAssetBitmap("theme/folder_bg.png") ?: if (defaultBackdropFgScale(packStyle) < 0.999f) {
                            Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { bmp ->
                                drawDefaultPackBackdrop(Canvas(bmp), RectF(0f, 0f, 256f, 256f), packStyle)
                            }
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                    try {
                        for (i in 0 until cols * rows) {
                            val cx = (2 * (i % cols) + 1) * w / (2 * cols)
                            val cy = topPad + (2 * (i / cols) + 1) * usableH / (2 * rows)
                            if (i == 0 && folderBg != null) {
                                c.drawBitmap(folderBg, null, Rect(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2), p)
                                val mini = maxOf(1, side / 3)
                                for (j in 0 until 4) {
                                    val mb = renderPreviewBitmap(sampleKeys[j % sampleKeys.size]) ?: continue
                                    val mx = cx + (if (j % 2 == 0) -1 else 1) * (mini / 2 + 2)
                                    val my = cy + (if (j < 2) -1 else 1) * (mini / 2 + 2)
                                    c.drawBitmap(mb, null, Rect(mx - mini / 2, my - mini / 2, mx + mini / 2, my + mini / 2), p)
                                }
                            } else {
                                val bmp = renderPreviewBitmap(sampleKeys[(offset + i) % sampleKeys.size]) ?: continue
                                c.drawBitmap(bmp, null, Rect(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2), p)
                            }
                        }
                    } finally {
                        folderBg?.recycle()
                    }
                    if (kind == "home" && h >= 900) {
                        val dockW = Math.round(w * 0.88f)
                        val dockH = Math.round(side * 1.38f)
                        val dockX = (w - dockW) / 2
                        val dockY = h - botPad + Math.round(botPad * 0.14f)
                        val rad = maxOf(12f, m.folderCornerRadius * (w / 1080f) * 1.8f)
                        val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = parseColorInt(m.folderBgLight, 0xCCFAF3E8.toInt()) }
                        c.drawRoundRect(RectF(dockX.toFloat(), dockY.toFloat(), (dockX + dockW).toFloat(), minOf(h - 10, dockY + dockH).toFloat()), rad, rad, dp)
                        for (k in 0 until 4) {
                            val dcx = dockX + (2 * k + 1) * dockW / 8
                            val dcy = dockY + dockH / 2
                            val bmp = renderPreviewBitmap(sampleKeys[(16 + k) % sampleKeys.size]) ?: continue
                            c.drawBitmap(bmp, null, Rect(dcx - side / 2, dcy - side / 2, dcx + side / 2, dcy + side / 2), p)
                        }
                    }
                }
                val fmt = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!page.compress(fmt, if (png) 100 else 88, out)) {
                    throw IOException("完整主题预览图写入失败")
                }
            } finally {
                page.recycle()
            }
        }

        private fun readZipEntryBytesOrNull(entryPath: String): ByteArray? = synchronized(source) {
            val entry = source.getEntry(entryPath) ?: return@synchronized null
            source.getInputStream(entry).use { it.readBytes() }
        }

        private fun loadDynamicTypeface(): Typeface? {
            if (dynamicTypefaceLoaded) return dynamicTypeface
            dynamicTypefaceLoaded = true
            val fontBytes = readDynamicFont() ?: return null
            if (fontBytes.isEmpty()) return null
            val fontFile = if (tempDir != null && tempDir.isDirectory) {
                File.createTempFile("toast-digits-", ".ttf", tempDir)
            } else {
                File.createTempFile("toast-digits-", ".ttf")
            }
            var committed = false
            try {
                fontFile.writeBytes(fontBytes)
                val tf = runCatching { Typeface.createFromFile(fontFile) }.getOrNull()
                if (tf != null) {
                    dynamicFontFile = fontFile
                    dynamicTypeface = tf
                    committed = true
                }
                return tf
            } finally {
                if (!committed) fontFile.delete()
            }
        }

        private fun parseColorInt(argbHex: String?, fallback: Int): Int {
            if (argbHex.isNullOrBlank()) return fallback
            return runCatching { Color.parseColor(argbHex) }.getOrDefault(fallback)
        }

        override fun close() {
            renderPool.shutdownNow()
            clearPreviewCache()
            synchronized(workerBitmaps) {
                workerBitmaps.forEach { if (!it.isRecycled) it.recycle() }
                workerBitmaps.clear()
            }
            if (!reusable.isRecycled) reusable.recycle()
            dynamicFontFile?.delete()
            dynamicFontFile = null
            dynamicTypeface = null
            encodedCache.clear()
            batchCache.clear()
        }
    }
}
