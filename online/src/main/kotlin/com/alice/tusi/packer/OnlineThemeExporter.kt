package com.alice.tusi.packer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import com.alice.toast.ToastAppearanceBridge
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.studio.IconCanvasNormalizer
import com.alice.tusi.studio.IconTransformEngine
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.StudioRepository
import iconkit.PackMapping
import iconkit.ThemeArchive
import iconkit.ThemeVendorRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern

enum class ThemeExportTarget(
    val label: String,
    val extension: String,
    val mimeType: String,
    val isVendorTheme: Boolean,
) {
    VIVO_ITZ("vivo / iQOO", "itz", "application/octet-stream", true),
    XIAOMI_MTZ("小米 / 澎湃", "mtz", "application/octet-stream", true),
    HUAWEI_HWT("华为", "hwt", "application/octet-stream", true),
    HONOR_HNT("荣耀", "hnt", "application/octet-stream", true),
    COLOR_THEME("OPPO / 一加 / 真我", "theme", "application/octet-stream", true),
    CUSTOM_APK("图标包 APK", "apk", "application/vnd.android.package-archive", false),
    MAGISK("Magisk / KernelSU", "zip", "application/zip", false),
    PNG_ZIP("透明 PNG 包", "zip", "application/zip", false);

    fun suggestedFileName(styleId: String): String = when (this) {
        CUSTOM_APK -> "tusi-custom-$styleId.apk"
        MAGISK -> "tusi-magisk-$styleId.zip"
        PNG_ZIP -> "tusi-png-$styleId.zip"
        else -> "tusi-$styleId.$extension"
    }
}

data class ThemeExportOptions(
    val vivoCompat192: Boolean = false,
    val miuiUiVersion: Int = 15,
    val colorEditorVersion: String = ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
    val vivoLegacy1x1ClockHands: Boolean = OnlineThemeExporter.defaultVivoLegacy1x1ClockHands(),
)

data class OnlineThemeResult(
    val outputFile: File,
    val iconCount: Int,
    val outputBytes: Long,
)

/**
 * Online multi-vendor theme & module exporter powered by shared iconkit.ThemeArchive.
 * Uses only public android.os.Build fields for brand detection (no SystemProperties reflection).
 */
object OnlineThemeExporter {
    fun detectDeviceTarget(): ThemeExportTarget = detectDeviceTarget(Build.BRAND, Build.MANUFACTURER)

    internal fun detectDeviceTarget(brandRaw: String?, manufacturerRaw: String?): ThemeExportTarget {
        val brand = (brandRaw ?: "").lowercase(Locale.ROOT)
        val maker = (manufacturerRaw ?: "").lowercase(Locale.ROOT)
        val combined = "$brand $maker"
        return when {
            "vivo" in combined || "iqoo" in combined -> ThemeExportTarget.VIVO_ITZ
            "xiaomi" in combined || "redmi" in combined || "poco" in combined || "blackshark" in combined -> ThemeExportTarget.XIAOMI_MTZ
            "honor" in combined || "hihonor" in combined -> ThemeExportTarget.HONOR_HNT
            "huawei" in combined -> ThemeExportTarget.HUAWEI_HWT
            "oppo" in combined || "oneplus" in combined || "realme" in combined || "oplus" in combined -> ThemeExportTarget.COLOR_THEME
            else -> ThemeExportTarget.CUSTOM_APK
        }
    }

    fun isKnownVendorDevice(): Boolean = detectDeviceTarget().isVendorTheme

    fun defaultExportTargetForDevice(
        brandRaw: String? = Build.BRAND,
        manufacturerRaw: String? = Build.MANUFACTURER,
    ): ThemeExportTarget {
        return when (detectDeviceTarget(brandRaw, manufacturerRaw)) {
            ThemeExportTarget.XIAOMI_MTZ -> ThemeExportTarget.XIAOMI_MTZ
            ThemeExportTarget.HUAWEI_HWT -> ThemeExportTarget.HUAWEI_HWT
            ThemeExportTarget.HONOR_HNT -> ThemeExportTarget.HONOR_HNT
            else -> ThemeExportTarget.CUSTOM_APK
        }
    }

    fun isVivoDevice(): Boolean = detectDeviceTarget() == ThemeExportTarget.VIVO_ITZ

    internal fun renderMaskedPackageBytes(
        context: Context,
        packageName: String,
        recipe: MixRecipe,
        outputSize: Int,
    ): ByteArray? = runCatching {
        val d = context.packageManager.getApplicationIcon(packageName)
        val raw = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val c = Canvas(raw)
        d.setBounds(0, 0, outputSize, outputSize)
        d.draw(c)
        val styled = IconTransformEngine.renderMaskedAppBitmap(
            src = raw,
            primaryStyleId = recipe.primaryStyleId,
            appearanceCode = recipe.appearanceCode,
            outputSize = outputSize,
        )
        try {
            val out = java.io.ByteArrayOutputStream(24 * 1024)
            styled.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } finally {
            if (styled !== raw && !styled.isRecycled) styled.recycle()
            if (!raw.isRecycled) raw.recycle()
        }
    }.getOrNull()

    fun defaultMiuiUiVersion(sdkInt: Int = Build.VERSION.SDK_INT): Int =
        if (sdkInt >= 36) 17 else 15

    fun defaultVivoLegacy1x1ClockHands(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt <= 36

    fun defaultColorEditorVersion(sdkInt: Int = Build.VERSION.SDK_INT): String = when {
        sdkInt >= 37 -> "17000"
        sdkInt == 36 -> "16000"
        sdkInt == 35 -> "15000"
        sdkInt == 34 -> "14000"
        else -> ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION
    }

    fun resolveArchiveFormat(
        target: ThemeExportTarget,
        options: ThemeExportOptions = ThemeExportOptions(),
    ): ThemeArchive.Format = when (target) {
        ThemeExportTarget.VIVO_ITZ -> if (options.vivoCompat192) ThemeArchive.Format.ITZ_COMPAT else ThemeArchive.Format.ITZ
        ThemeExportTarget.XIAOMI_MTZ -> ThemeArchive.Format.MTZ
        ThemeExportTarget.HUAWEI_HWT -> ThemeArchive.Format.HWT
        ThemeExportTarget.HONOR_HNT -> ThemeArchive.Format.HNT
        ThemeExportTarget.COLOR_THEME -> ThemeArchive.Format.COLOR
        ThemeExportTarget.MAGISK -> if (isVivoDevice()) ThemeArchive.Format.MAGISK_VIVO else ThemeArchive.Format.MAGISK
        ThemeExportTarget.PNG_ZIP, ThemeExportTarget.CUSTOM_APK -> ThemeArchive.Format.ZIP
    }

    private val VALID_CLASS: Pattern = Pattern.compile("[a-zA-Z0-9_$]+(\\.[a-zA-Z0-9_$]+)*")

    internal fun isDialerPackage(pkg: String): Boolean =
        pkg == "com.android.dialer" || pkg.endsWith(".dialer") || pkg.endsWith(".phone")

    internal fun isDialerActivity(fullCls: String): Boolean {
        val dot = fullCls.lastIndexOf('.')
        val simple = (if (dot >= 0) fullCls.substring(dot + 1) else fullCls).lowercase(Locale.ROOT)
        return "dial" in simple || "phone" in simple || "call" in simple || "twelvekey" in simple
    }

    internal fun isSecondaryShortcutActivity(fullCls: String): Boolean {
        val low = fullCls.lowercase(Locale.ROOT)
        if (".packet." in low) return true
        val dot = low.lastIndexOf('.')
        val simple = if (dot >= 0) low.substring(dot + 1) else low
        return simple.endsWith("shortcutactivity")
    }

    internal fun renderKeyForSource(src: ResolvedIconSource, pkg: String): String = when (src) {
        is ResolvedIconSource.RemoteAsset -> "r:${src.key.cacheKey}:${src.regionBadge.orEmpty()}"
        is ResolvedIconSource.LocalFile -> "l:${src.fileName}:${src.regionBadge.orEmpty()}"
        is ResolvedIconSource.MaskedOriginal,
        ResolvedIconSource.Unadapted,
        -> "m:$pkg"
        ResolvedIconSource.KeepOriginal -> "k:$pkg"
    }

    internal data class ThemeKeyCandidate(
        val pkg: String,
        val activityName: String,
        val renderKey: String?,
    )

    private fun mergeAgree(map: MutableMap<String, String>, key: String, value: String) {
        val prev = map[key]
        if (prev == null) {
            map[key] = value
        } else if (prev != value) {
            map[key] = ""
        }
    }

    private fun normalizeActivityClass(pkg: String, activityName: String): String {
        val raw = activityName.trim()
        if (raw.isEmpty()) return ""
        return if (raw.startsWith(".")) pkg + raw else raw
    }

    internal fun resolveThemeIconKeys(
        candidates: List<ThemeKeyCandidate>,
        mapping: MappingBundle,
        supportsActivityNames: Boolean,
    ): LinkedHashMap<String, String> {
        val mappingPkgKeys = HashMap<String, MutableSet<String>>()
        val mappingClsOwners = HashMap<String, String>()
        for ((pkg, raw) in mapping.packageToDrawable) {
            val base = mapping.resolveBaseDrawable(raw)
            mappingPkgKeys.getOrPut(pkg.lowercase(Locale.ROOT)) { HashSet() }.add(base)
        }
        for ((comp, raw) in mapping.componentToDrawable) {
            val slash = comp.indexOf('/')
            if (slash <= 0 || slash >= comp.length - 1) continue
            val pkg = comp.substring(0, slash)
            val fullCls = normalizeActivityClass(pkg, comp.substring(slash + 1))
            val base = mapping.resolveBaseDrawable(raw)
            mappingPkgKeys.getOrPut(pkg.lowercase(Locale.ROOT)) { HashSet() }.add(base)
            if (fullCls.isNotEmpty() && fullCls != pkg && VALID_CLASS.matcher(fullCls).matches()) {
                mergeAgree(mappingClsOwners, fullCls.lowercase(Locale.ROOT), base)
            }
        }
        val mappingConflictedClsLower = HashSet<String>()
        for ((lowCls, owner) in mappingClsOwners) {
            if (owner.isEmpty()) mappingConflictedClsLower.add(lowCls)
        }
        val knownPkgIconsLower = HashMap<String, String>(mappingPkgKeys.size + candidates.size)
        for ((pLow, keys) in mappingPkgKeys) {
            knownPkgIconsLower[pLow] = if (keys.size == 1) keys.first() else ""
        }

        val candidatePkgIcons = HashMap<String, String>()
        val globalClsOwners = HashMap<String, String>()
        for (cand in candidates) {
            val pLow = cand.pkg.lowercase(Locale.ROOT)
            val pkgToken = cand.renderKey ?: "\u0000unadapted:${cand.pkg}"
            mergeAgree(candidatePkgIcons, pLow, pkgToken)
            val fullCls = normalizeActivityClass(cand.pkg, cand.activityName)
            if (fullCls.isNotEmpty() && fullCls != cand.pkg && VALID_CLASS.matcher(fullCls).matches()) {
                mergeAgree(globalClsOwners, fullCls.lowercase(Locale.ROOT), pkgToken)
            }
        }
        for ((pLow, token) in candidatePkgIcons) {
            knownPkgIconsLower[pLow] = if (token.isEmpty() || token.startsWith("\u0000")) "" else token
        }
        for (lowCls in mappingConflictedClsLower) {
            globalClsOwners[lowCls] = ""
        }

        val clsDeclarersLower = HashMap<String, MutableSet<String>>()
        for (cand in candidates) {
            val rKey = cand.renderKey ?: continue
            val fullCls = normalizeActivityClass(cand.pkg, cand.activityName)
            if (fullCls.isEmpty() || fullCls == cand.pkg || !VALID_CLASS.matcher(fullCls).matches()) continue
            val lowCls = fullCls.lowercase(Locale.ROOT)
            if (rKey == globalClsOwners[lowCls]) {
                clsDeclarersLower.getOrPut(lowCls) { HashSet() }.add(cand.pkg.lowercase(Locale.ROOT))
            }
        }

        val iconKeys = LinkedHashMap<String, String>()
        val pkgPriority = HashMap<String, Int>()
        val existingLower = HashSet<String>()
        for (cand in candidates) {
            val rKey = cand.renderKey ?: continue
            val fullCls = normalizeActivityClass(cand.pkg, cand.activityName)
            val dialerPkg = isDialerPackage(cand.pkg)
            val priority = when {
                dialerPkg && isDialerActivity(fullCls) -> 3
                !dialerPkg && !isDialerActivity(fullCls) && !isSecondaryShortcutActivity(fullCls) -> 3
                !dialerPkg && !isDialerActivity(fullCls) -> 2
                else -> 1
            }
            val prev = pkgPriority[cand.pkg] ?: 0
            if (priority > prev || cand.pkg !in iconKeys) {
                iconKeys[cand.pkg] = rKey
                pkgPriority[cand.pkg] = priority
                existingLower.add(cand.pkg.lowercase(Locale.ROOT))
            }
        }
        if (supportsActivityNames) {
            for (cand in candidates) {
                val rKey = cand.renderKey ?: continue
                val fullCls = normalizeActivityClass(cand.pkg, cand.activityName)
                if (fullCls.isEmpty()) continue
                if (PackMapping.canEmitActivityKey(
                        cand.pkg,
                        fullCls,
                        rKey,
                        globalClsOwners,
                        clsDeclarersLower,
                        knownPkgIconsLower,
                    )
                ) {
                    val lowCls = fullCls.lowercase(Locale.ROOT)
                    if (existingLower.add(lowCls)) {
                        iconKeys[fullCls] = rKey
                    }
                }
            }
        }
        return iconKeys
    }

    internal fun assignThemeKeys(
        iconKeys: MutableMap<String, String>,
        pkgPriority: MutableMap<String, Int>,
        pkg: String,
        activityName: String,
        renderKey: String,
        supportsActivityNames: Boolean,
    ) {
        val validCls = activityName.isNotEmpty() && activityName != pkg
            && PackMapping.isSafeActivityClassName(activityName)
        if (supportsActivityNames && validCls) {
            iconKeys.putIfAbsent(activityName, renderKey)
        }
        val dialerPkg = isDialerPackage(pkg)
        val priority = when {
            dialerPkg && isDialerActivity(activityName) -> 3
            !dialerPkg && !isDialerActivity(activityName) && !isSecondaryShortcutActivity(activityName) -> 3
            !dialerPkg && !isDialerActivity(activityName) -> 2
            else -> 1
        }
        val prev = pkgPriority[pkg] ?: 0
        if (priority > prev || pkg !in iconKeys) {
            iconKeys[pkg] = renderKey
            pkgPriority[pkg] = priority
        }
    }

    suspend fun exportThemeToFile(
        context: Context,
        target: ThemeExportTarget,
        options: ThemeExportOptions,
        outputFile: File,
        recipe: MixRecipe,
        installedApps: List<InstalledAppEntry>,
        catalog: CatalogData,
        mapping: MappingBundle,
        assetStore: HybridIconAssetStore,
        studioRepo: StudioRepository,
        includeCoreApps: Boolean = false,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String, Int) -> Unit = { _, _ -> },
    ): Result<OnlineThemeResult> = withContext(Dispatchers.IO) {
        val archiveDir = Files.createTempDirectory(context.cacheDir.toPath(), "theme-export-").toFile()
        val stagedIconsDir = File(archiveDir, "icons").apply { mkdirs() }
        try {
            val format = resolveArchiveFormat(target, options)
            val canvasSize = format.canvas()
            val supportsActivities = format.supportsActivityNames()
            val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
            val primaryBit = catalog.packBitIndex(primaryStyle)
            val recipeHasPlate = ToastAppearanceBridge.hasPlate(recipe.appearanceCode)

            val remoteNeeded = LinkedHashSet<IconAssetKey>()
            val sourceByRenderKey = LinkedHashMap<String, ResolvedIconSource>()
            val pkgByRenderKey = HashMap<String, String>()
            val themeCandidates = ArrayList<ThemeKeyCandidate>(installedApps.size)
            val visibleComponents = LinkedHashSet<String>()
            val rawInstalledPackages = HashSet<String>(installedApps.size)
            for (app in installedApps) {
                if (cancelled.get()) error("已取消导出")
                rawInstalledPackages.add(app.packageName)
                if (app.activityName.isNotEmpty()) {
                    visibleComponents.add("ComponentInfo{${app.packageName}/${app.activityName}}")
                }
                val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                val include = when (src) {
                    is ResolvedIconSource.RemoteAsset -> {
                        remoteNeeded.add(src.key)
                        true
                    }
                    is ResolvedIconSource.LocalFile,
                    is ResolvedIconSource.MaskedOriginal,
                    -> true
                    ResolvedIconSource.Unadapted -> recipe.unadaptedMask
                    ResolvedIconSource.KeepOriginal -> false
                }
                if (!include) {
                    themeCandidates.add(ThemeKeyCandidate(app.packageName, app.activityName, null))
                    continue
                }
                val rKey = renderKeyForSource(src, app.packageName)
                sourceByRenderKey.putIfAbsent(rKey, src)
                pkgByRenderKey.putIfAbsent(rKey, app.packageName)
                themeCandidates.add(ThemeKeyCandidate(app.packageName, app.activityName, rKey))
            }
            val rawIconKeys = resolveThemeIconKeys(
                candidates = themeCandidates,
                mapping = mapping,
                supportsActivityNames = supportsActivities,
            )
            runCatching {
                context.packageManager.getInstalledPackages(0).forEach { pi ->
                    pi.packageName?.takeIf { it.isNotEmpty() }?.let { rawInstalledPackages.add(it) }
                }
            }
            val expandedInstalled = ThemeVendorRules.expandInstalledPackages(rawInstalledPackages)

            val supplementedKeys = ThemeArchive.supplementSystemSlots(
                format,
                rawIconKeys,
                { drawableId ->
                    if (drawableId.isNullOrEmpty()) return@supplementSystemSlots null
                    val baseId = mapping.resolveBaseDrawable(drawableId)
                    val item = catalog.itemById[drawableId] ?: catalog.itemById[baseId]
                        ?: return@supplementSystemSlots null
                    if (!item.hasMainIn(primaryBit)) return@supplementSystemSlots null
                    val key = IconAssetKey(primaryStyle, IconAssetKind.MAIN, item.id)
                    val src = ResolvedIconSource.RemoteAsset(
                        key = key,
                        brandHex = mapping.brandColors[item.id] ?: mapping.brandColors[drawableId],
                        regionBadge = null,
                    )
                    val rKey = renderKeyForSource(src, item.id)
                    sourceByRenderKey.putIfAbsent(rKey, src)
                    remoteNeeded.add(key)
                    rKey
                },
                expandedInstalled,
            )
            val dedupedKeys = if (format.vivo() && visibleComponents.isNotEmpty()) {
                ThemeVendorRules.deduplicateDeviceEntries(format, supplementedKeys, visibleComponents, expandedInstalled)
            } else {
                supplementedKeys
            }

            val coreExtras = if (includeCoreApps) {
                CustomApkPacker.resolveCoreExtras(
                    recipe = recipe,
                    catalog = catalog,
                    mapping = mapping,
                    excludedComponents = emptySet(),
                    excludedPackages = rawInstalledPackages,
                ).also { extras ->
                    for (entry in extras) {
                        if (entry.packages.isNotEmpty()) remoteNeeded.add(entry.key)
                    }
                }
            } else {
                emptyList()
            }
            if (sourceByRenderKey.isEmpty() && coreExtras.isEmpty()) {
                throw IllegalStateException("未匹配到可导出的图标，请检查网络或切换主风格")
            }

            onProgress("拉取图标 0 / ${remoteNeeded.size}", 12)
            val fetched = assetStore.prefetch(remoteNeeded.toList()) { done, total ->
                val pct = 12 + ((done * 58f) / total.coerceAtLeast(1)).toInt()
                onProgress("拉取图标 $done / $total", pct)
            }
            if (cancelled.get()) error("已取消导出")

            val iconFilesByKey = LinkedHashMap<String, File>()
            val transformedKeys = HashSet<String>()
            val platedKeys = HashSet<String>()
            var fileSeq = 0
            fun writeStagedIcon(bytes: ByteArray): File {
                val f = File(stagedIconsDir, "i_${fileSeq++}.png")
                f.writeBytes(bytes)
                return f
            }
            for ((rKey, src) in sourceByRenderKey) {
                if (cancelled.get()) error("已取消导出")
                var wasTransformed = false
                var wasPlated = false
                val finalBytes = when (src) {
                    is ResolvedIconSource.RemoteAsset -> fetched[src.key]?.let { raw ->
                        val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                        if (IconTransformEngine.needsTransform(recipe.appearanceCode, src.regionBadge)) {
                            wasTransformed = true
                            wasPlated = recipeHasPlate
                            IconTransformEngine.transformPngBytes(
                                normalized,
                                recipe.appearanceCode,
                                src.key.styleId,
                                src.key.iconId,
                                src.brandHex,
                                src.regionBadge,
                                canvasSize,
                            )
                        } else {
                            normalized
                        }
                    }
                    is ResolvedIconSource.LocalFile -> studioRepo.localIconBytes(src.fileName)?.let { raw ->
                        val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                        if (IconTransformEngine.needsTransform(recipe.appearanceCode, src.regionBadge)) {
                            wasTransformed = true
                            wasPlated = recipeHasPlate
                            IconTransformEngine.transformPngBytes(
                                normalized,
                                recipe.appearanceCode,
                                recipe.primaryStyleId,
                                null,
                                src.brandHex,
                                src.regionBadge,
                                canvasSize,
                            )
                        } else {
                            normalized
                        }
                    }
                    is ResolvedIconSource.MaskedOriginal,
                    ResolvedIconSource.Unadapted,
                    -> {
                        val pkg = pkgByRenderKey[rKey]
                        if (pkg == null) null else {
                            wasTransformed = true
                            wasPlated = recipeHasPlate
                            renderMaskedPackageBytes(context, pkg, recipe, canvasSize)
                        }
                    }
                    ResolvedIconSource.KeepOriginal -> null
                } ?: continue
                iconFilesByKey[rKey] = writeStagedIcon(finalBytes)
                if (wasTransformed) transformedKeys.add(rKey)
                if (wasPlated) platedKeys.add(rKey)
            }

            val iconKeys = LinkedHashMap<String, String>(dedupedKeys.size)
            for ((entryName, rKey) in dedupedKeys) {
                if (rKey in iconFilesByKey) {
                    iconKeys[entryName] = rKey
                }
            }

            val maxCoreEntries = minOf(1950, format.maxIcons())
            for (entry in coreExtras) {
                if (cancelled.get()) error("已取消导出")
                if (iconKeys.size >= maxCoreEntries) break
                val remainingPkgs = entry.packages.filter { it !in iconKeys }
                if (remainingPkgs.isEmpty()) continue
                val raw = fetched[entry.key] ?: continue
                val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                val wasTransformed = IconTransformEngine.needsTransform(recipe.appearanceCode, null)
                val finalBytes = if (wasTransformed) {
                    IconTransformEngine.transformPngBytes(
                        normalized,
                        recipe.appearanceCode,
                        entry.key.styleId,
                        entry.key.iconId,
                        entry.brandHex,
                        null,
                        canvasSize,
                    )
                } else {
                    normalized
                }
                val sharedKey = "core_${entry.itemId}"
                iconFilesByKey[sharedKey] = writeStagedIcon(finalBytes)
                if (wasTransformed) {
                    transformedKeys.add(sharedKey)
                    if (recipeHasPlate) platedKeys.add(sharedKey)
                }
                for (pkg in remainingPkgs) {
                    if (iconKeys.size >= maxCoreEntries) break
                    iconKeys[pkg] = sharedKey
                }
            }

            if (iconKeys.isEmpty()) {
                throw IllegalStateException("未获取到可用图标，请稍后重试")
            }

            val packMeta = catalog.packById[recipe.primaryStyleId]
            val packName = (packMeta?.name ?: "吐司图标").removeSuffix("图标包")
            val title = "$packName · ${recipe.name}"
            val orderedKeys = iconKeys.keys.toList()
            val renderer = object : ThemeArchive.Renderer {
                override fun icon(key: String, out: OutputStream) {
                    val file = iconFilesByKey[key] ?: return
                    val bmp = BitmapFactory.decodeFile(file.path) ?: return
                    val canvasBmp = when (key) {
                        in platedKeys -> IconCanvasNormalizer.renderPlatedThemeBitmap(bmp, format)
                        in transformedKeys -> IconCanvasNormalizer.renderPreStyledThemeBitmap(bmp, format, recipe.primaryStyleId)
                        else -> IconCanvasNormalizer.renderNormalizedThemeBitmap(bmp, format)
                    }
                    try {
                        canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } finally {
                        canvasBmp.recycle()
                        bmp.recycle()
                    }
                }

                override fun preview(offset: Int, cols: Int, rows: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                    val previewBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(previewBmp)
                        canvas.drawColor(0xFFF6F2EC.toInt())
                        val padX = w * 0.08f
                        val padY = h * 0.14f
                        val cellW = (w - padX * 2) / cols.coerceAtLeast(1)
                        val cellH = (h - padY * 2) / rows.coerceAtLeast(1)
                        val iconSize = minOf(cellW, cellH) * 0.68f
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        val maxCount = cols * rows
                        for (i in 0 until maxCount) {
                            val keyIdx = offset + i
                            if (keyIdx >= orderedKeys.size) break
                            val assetKey = iconKeys[orderedKeys[keyIdx]] ?: continue
                            val file = iconFilesByKey[assetKey] ?: continue
                            val bmp = BitmapFactory.decodeFile(file.path) ?: continue
                            val c = i % cols
                            val r = i / cols
                            val cx = padX + c * cellW + cellW / 2f
                            val cy = padY + r * cellH + cellH / 2f
                            canvas.drawBitmap(
                                bmp,
                                null,
                                RectF(cx - iconSize / 2f, cy - iconSize / 2f, cx + iconSize / 2f, cy + iconSize / 2f),
                                paint,
                            )
                            bmp.recycle()
                        }
                        val fmt = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                        val quality = if (png) 100 else 88
                        previewBmp.compress(fmt, quality, out)
                    } finally {
                        previewBmp.recycle()
                    }
                }
            }

            onProgress("封装 .${target.extension} 文件…", 82)
            outputFile.parentFile?.mkdirs()
            val tmp = File(outputFile.parentFile, "${outputFile.name}.tmp")
            val res = try {
                FileOutputStream(tmp).use { fos ->
                    ThemeArchive.write(
                        fos,
                        format,
                        title,
                        "tusi-${recipe.primaryStyleId}",
                        "Tusi Icons",
                        packMeta?.version ?: "1.0.0",
                        options.colorEditorVersion,
                        iconKeys,
                        renderer,
                        archiveDir,
                        { cancelled.get() },
                        false,
                        false,
                        false,
                        options.miuiUiVersion < 15,
                        options.vivoLegacy1x1ClockHands,
                        options.miuiUiVersion,
                    )
                }.also {
                    if (!tmp.renameTo(outputFile)) {
                        tmp.copyTo(outputFile, overwrite = true)
                        tmp.delete()
                    }
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
            onProgress("导出完成", 100)
            Result.success(
                OnlineThemeResult(
                    outputFile = outputFile,
                    iconCount = res.written,
                    outputBytes = outputFile.length(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            archiveDir.deleteRecursively()
        }
    }
}
