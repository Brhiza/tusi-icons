package com.alice.tusi.packer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import com.alice.toast.ToastAppearanceBridge
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.OriginalsCatalogStore
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.deploy.OemBrand
import com.alice.tusi.deploy.OemBrandDetector
import com.alice.tusi.studio.IconCanvasNormalizer
import com.alice.tusi.studio.IconTransformEngine
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.StudioRepository
import iconkit.PackMapping
import iconkit.ThemeArchive
import iconkit.ThemeVendorRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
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

    fun suggestedFileName(recipe: MixRecipe): String {
        val slug = OnlineThemeExporter.resolveThemeFileSlug(recipe)
        return when (this) {
            CUSTOM_APK -> "tusi-custom-$slug.apk"
            MAGISK -> "tusi-magisk-$slug.zip"
            PNG_ZIP -> "tusi-png-$slug.zip"
            else -> "tusi-$slug.$extension"
        }
    }
}

data class ThemeExportOptions(
    val vivoCompat192: Boolean = false,
    val miuiUiVersion: Int = 15,
    val colorEditorVersion: String = ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION,
    val vivoLegacy1x1ClockHands: Boolean = OnlineThemeExporter.defaultVivoLegacy1x1ClockHands(),
    val includeDynamicIcons: Boolean = true,
)

data class OnlineThemeResult(
    val outputFile: File,
    val iconCount: Int,
    val outputBytes: Long,
    val dynamicWritten: Int = 0,
)

/**
 * Online multi-vendor theme & module exporter powered by shared iconkit.ThemeArchive.
 * Uses only public android.os.Build fields for brand detection (no SystemProperties reflection).
 */
object OnlineThemeExporter {
    private val DYNAMIC_CALENDAR_PKGS = setOf(
        "com.bbk.calendar", "com.android.calendar", "com.xiaomi.calendar",
        "com.huawei.calendar", "com.huawei.hmos.calendar", "com.hihonor.calendar",
        "com.coloros.calendar", "com.oplus.calendar", "com.oneplus.calendar",
    )
    private val DYNAMIC_CLOCK_PKGS = setOf(
        "com.android.bbkclock", "com.android.deskclock", "com.miui.deskclock",
        "com.huawei.deskclock", "com.huawei.hmos.clock", "com.hihonor.deskclock",
        "com.coloros.alarmclock", "com.oneplus.deskclock",
    )
    private val DYNAMIC_WEATHER_PKGS = setOf(
        "com.vivo.weather", "com.miui.weather2", "com.miui.weather",
        "com.huawei.android.totemweather", "com.huawei.hmsapp.totemweather",
        "com.hihonor.android.totemweather", "com.hihonor.android.totemweatherapp",
        "com.coloros.weather2", "com.coloros.weather", "com.oneplus.weather", "com.oppo.weather",
    )

    internal data class DynamicSlotFlags(
        val calendar: Boolean,
        val clock: Boolean,
        val weather: Boolean,
    ) {
        val hasAny: Boolean get() = calendar || clock || weather
    }

    internal fun resolveDynamicSlotAllowFlags(recipe: MixRecipe): DynamicSlotFlags {
        val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
        if (recipe.preferOriginalsFor(primaryStyle) && OriginalsCatalogStore.originalsPoolKeyForStyle(primaryStyle) != null) {
            return DynamicSlotFlags(calendar = false, clock = false, weather = false)
        }
        val ovPkgs = recipe.overridesFor(primaryStyle).keys
            .mapTo(HashSet()) { it.substringBefore('/').lowercase(Locale.ROOT) }
        return DynamicSlotFlags(
            calendar = ovPkgs.none { it in DYNAMIC_CALENDAR_PKGS },
            clock = ovPkgs.none { it in DYNAMIC_CLOCK_PKGS },
            weather = ovPkgs.none { it in DYNAMIC_WEATHER_PKGS },
        )
    }

    fun resolveThemeTitle(recipe: MixRecipe, catalog: CatalogData?): String {
        val custom = recipe.exportAppLabel.trim()
        if (custom.isNotEmpty()) return CustomApkPacker.truncateUtf16Safe(custom, 40)
        val packName = (catalog?.packById?.get(normalizeStyleId(recipe.primaryStyleId))?.name ?: "吐司图标")
            .removeSuffix("图标包")
            .trim()
            .ifBlank { "吐司图标" }
        return "$packName · ${recipe.name}"
    }

    internal fun resolveThemeVariantSuffix(recipe: MixRecipe): String {
        val style = CustomApkPacker.safeStyleSegment(recipe.primaryStyleId).ifEmpty { "toast" }
        val customLabel = recipe.exportAppLabel.trim()
        val customPkg = recipe.exportPackageName.trim().lowercase(Locale.ROOT)
        if (recipe.id == StudioRepository.DEFAULT_RECIPE_ID && customLabel.isEmpty() && customPkg.isEmpty()) {
            return ""
        }
        val seed = "$style|${recipe.id}|$customLabel|$customPkg"
        val hash = "v" + CustomApkPacker.sha256Hex(seed.toByteArray(Charsets.UTF_8)).take(7)
        val asciiHint = customLabel.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(16)
            .trimEnd('_')
        return if (asciiHint.isNotEmpty()) "${asciiHint}_$hash" else hash
    }

    fun resolveThemeFileSlug(recipe: MixRecipe): String {
        val style = CustomApkPacker.safeStyleSegment(recipe.primaryStyleId).ifEmpty { "toast" }
        val suffix = resolveThemeVariantSuffix(recipe)
        return if (suffix.isEmpty()) style else "$style-$suffix"
    }

    fun resolveThemeAsciiTitle(recipe: MixRecipe): String = "tusi-${resolveThemeFileSlug(recipe)}"

    fun detectDeviceTarget(): ThemeExportTarget = detectDeviceTarget(Build.BRAND, Build.MANUFACTURER)

    internal fun detectDeviceTarget(brandRaw: String?, manufacturerRaw: String?): ThemeExportTarget {
        return when (OemBrandDetector.detect(brandRaw, manufacturerRaw)) {
            OemBrand.VIVO -> ThemeExportTarget.VIVO_ITZ
            OemBrand.XIAOMI -> ThemeExportTarget.XIAOMI_MTZ
            OemBrand.HONOR -> ThemeExportTarget.HONOR_HNT
            OemBrand.HUAWEI -> ThemeExportTarget.HUAWEI_HWT
            OemBrand.OPPO -> ThemeExportTarget.COLOR_THEME
            OemBrand.SAMSUNG, OemBrand.GENERIC -> ThemeExportTarget.CUSTOM_APK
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
            appearanceCode = recipe.appearanceCodeFor(recipe.primaryStyleId),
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

        val iconKeys = LinkedHashMap<String, String>()
        val pkgPriority = HashMap<String, Int>()
        val existingLower = HashSet<String>()
        val nullSiblingPkgsLower = HashSet<String>()
        val candidatePkgIcons = HashMap<String, String>()
        val globalClsOwners = HashMap<String, String>()
        for (cand in candidates) {
            val pLow = cand.pkg.lowercase(Locale.ROOT)
            if (cand.renderKey == null) {
                nullSiblingPkgsLower.add(pLow)
            }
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

        val multiIconPkgsLower = HashSet<String>()
        for ((pLow, token) in candidatePkgIcons) {
            if (token.isEmpty()) multiIconPkgsLower.add(pLow)
        }
        for ((pLow, keys) in mappingPkgKeys) {
            if (keys.size > 1) multiIconPkgsLower.add(pLow)
        }
        val canEmitByIndex = BooleanArray(candidates.size)
        if (supportsActivityNames) {
            for (i in candidates.indices) {
                val cand = candidates[i]
                if (cand.pkg.lowercase(Locale.ROOT) !in multiIconPkgsLower) continue
                val rKey = cand.renderKey ?: continue
                val fullCls = normalizeActivityClass(cand.pkg, cand.activityName)
                if (fullCls.isEmpty()) continue
                canEmitByIndex[i] = PackMapping.canEmitActivityKey(
                    cand.pkg,
                    fullCls,
                    rKey,
                    globalClsOwners,
                    clsDeclarersLower,
                    knownPkgIconsLower,
                )
            }
        }

        for (i in candidates.indices) {
            val cand = candidates[i]
            val rKey = cand.renderKey ?: continue
            val pLow = cand.pkg.lowercase(Locale.ROOT)
            // Keep package slot empty when another entry in the same package is KeepOriginal/null
            // so activity-aware launchers never fall back to the sibling's overridden icon.
            if (supportsActivityNames && pLow in nullSiblingPkgsLower) continue
            val fullCls = normalizeActivityClass(cand.pkg, cand.activityName)
            val dialerPkg = isDialerPackage(cand.pkg)
            val basePriority = when {
                dialerPkg && isDialerActivity(fullCls) -> 3
                !dialerPkg && !isDialerActivity(fullCls) && !isSecondaryShortcutActivity(fullCls) -> 3
                !dialerPkg && !isDialerActivity(fullCls) -> 2
                else -> 1
            }
            // In multi-icon packages, prefer an entry whose class cannot be emitted as the package
            // fallback so it is never masked by an earlier sibling's emitted activity icon.
            val unemittableBoost = if (supportsActivityNames && pLow in multiIconPkgsLower && !canEmitByIndex[i]) 4 else 0
            val priority = basePriority + unemittableBoost
            val prev = pkgPriority[cand.pkg] ?: 0
            if (priority > prev || cand.pkg !in iconKeys) {
                iconKeys[cand.pkg] = rKey
                pkgPriority[cand.pkg] = priority
                existingLower.add(pLow)
            }
        }
        if (supportsActivityNames) {
            for (i in candidates.indices) {
                if (!canEmitByIndex[i]) continue
                val cand = candidates[i]
                val rKey = cand.renderKey ?: continue
                val fullCls = normalizeActivityClass(cand.pkg, cand.activityName)
                val lowCls = fullCls.lowercase(Locale.ROOT)
                if (existingLower.add(lowCls)) {
                    iconKeys[fullCls] = rKey
                }
            }
        }
        return iconKeys
    }

    internal fun buildProtectedPackages(
        rawInstalledPackages: Set<String>,
        mapping: MappingBundle,
        coreExtraPackages: Collection<String> = emptyList(),
    ): Set<String> {
        val out = LinkedHashSet<String>(
            rawInstalledPackages.size + mapping.packageToDrawable.size + mapping.componentToDrawable.size + coreExtraPackages.size,
        )
        for (pkg in rawInstalledPackages) {
            if (pkg.isNotEmpty()) out.add(pkg)
        }
        for (pkg in mapping.packageToDrawable.keys) {
            if (pkg.isNotEmpty()) out.add(pkg)
        }
        for (comp in mapping.componentToDrawable.keys) {
            val slash = comp.indexOf('/')
            if (slash > 0) {
                out.add(comp.substring(0, slash))
            }
        }
        for (pkg in coreExtraPackages) {
            if (pkg.isNotEmpty()) out.add(pkg)
        }
        return out
    }

    internal fun writeThemeArchive(
        out: OutputStream,
        format: ThemeArchive.Format,
        title: String,
        asciiTitle: String,
        author: String,
        version: String,
        options: ThemeExportOptions,
        iconKeys: Map<String, String>,
        renderer: ThemeArchive.Renderer,
        archiveDir: File?,
        cancelled: AtomicBoolean,
        protectedPackages: Set<String>,
        themeIdKey: String? = null,
        excludedIconKeys: Set<String> = emptySet(),
    ): ThemeArchive.Result = ThemeArchive.write(
        out,
        format,
        title,
        asciiTitle,
        author,
        version,
        options.colorEditorVersion,
        iconKeys,
        renderer,
        archiveDir,
        { cancelled.get() },
        options.includeDynamicIcons,
        false,
        false,
        options.miuiUiVersion < 15,
        options.vivoLegacy1x1ClockHands,
        options.miuiUiVersion,
        protectedPackages,
        themeIdKey,
        excludedIconKeys.ifEmpty { null },
    )

    internal fun estimateSafeExtraIconBudget(
        format: ThemeArchive.Format,
        installedUniqueCount: Int,
        includeFullCatalog: Boolean,
    ): Int {
        val maxBytes = format.maxBytes()
        if (maxBytes == Long.MAX_VALUE) return Int.MAX_VALUE
        val shellReserve = 8L * 1024L * 1024L
        val canvas = format.canvas()
        val plan = planThemeCompression(
            format = format,
            installedUniqueCount = installedUniqueCount,
            extraUniqueCount = 1_000,
            includeFullCatalog = includeFullCatalog,
        )
        val installedPerIcon = if (plan.compressInstalled) {
            14_000L
        } else {
            when {
                canvas <= 192 -> 36_000L
                canvas <= 224 -> 46_000L
                else -> 54_000L
            }
        }
        val extraPerIcon = when {
            canvas <= 192 -> 11_500L
            canvas <= 224 -> 14_000L
            else -> 16_000L
        }
        val remaining = (maxBytes - shellReserve - installedUniqueCount.coerceAtLeast(0).toLong() * installedPerIcon)
            .coerceAtLeast(0L)
        return (remaining / extraPerIcon).toInt()
    }

    internal fun planCoreExtrasForTheme(
        dedupedKeys: Map<String, String>,
        coreExtras: List<CoreExtraEntry>,
        maxThemeEntries: Int,
        isAvailable: ((IconAssetKey) -> Boolean)? = null,
        maxUniqueExtras: Int = Int.MAX_VALUE,
        preferPrimaryPackageFirst: Boolean = maxThemeEntries <= 2_500,
    ): List<Pair<CoreExtraEntry, List<String>>> {
        if (coreExtras.isEmpty() || dedupedKeys.size >= maxThemeEntries || maxUniqueExtras <= 0) return emptyList()
        val seenPlannedLower = HashSet<String>(dedupedKeys.size + coreExtras.size)
        for (entryName in dedupedKeys.keys) {
            seenPlannedLower.add(entryName.lowercase(Locale.ROOT))
        }
        var plannedTotal = dedupedKeys.size
        if (!preferPrimaryPackageFirst) {
            val planned = ArrayList<Pair<CoreExtraEntry, List<String>>>()
            for (entry in coreExtras) {
                if (plannedTotal >= maxThemeEntries || planned.size >= maxUniqueExtras) break
                val remainingPkgs = entry.packages.filter { pkg ->
                    VALID_CLASS.matcher(pkg).matches() && pkg.lowercase(Locale.ROOT) !in seenPlannedLower
                }
                if (remainingPkgs.isEmpty()) continue
                if (isAvailable != null && !isAvailable(entry.key)) continue
                val takeCount = minOf(remainingPkgs.size, maxThemeEntries - plannedTotal)
                val accepted = if (takeCount == remainingPkgs.size) remainingPkgs else remainingPkgs.take(takeCount)
                for (pkg in accepted) seenPlannedLower.add(pkg.lowercase(Locale.ROOT))
                planned.add(entry to accepted)
                plannedTotal += accepted.size
            }
            return planned
        }

        // Two-pass allocation under tight entry caps (e.g. vivo .itz 2,000):
        // Pass 1 reserves one primary package per app; Pass 2 fills leftover slots with aliases.
        val pickedPkgs = ArrayList<Pair<CoreExtraEntry, MutableList<String>>>()
        val extrasQueue = ArrayList<Pair<Int, List<String>>>()
        for (entry in coreExtras) {
            if (plannedTotal >= maxThemeEntries || pickedPkgs.size >= maxUniqueExtras) break
            val remainingPkgs = entry.packages.filter { pkg ->
                VALID_CLASS.matcher(pkg).matches() && pkg.lowercase(Locale.ROOT) !in seenPlannedLower
            }
            if (remainingPkgs.isEmpty()) continue
            if (isAvailable != null && !isAvailable(entry.key)) continue
            val primary = remainingPkgs.first()
            seenPlannedLower.add(primary.lowercase(Locale.ROOT))
            val idx = pickedPkgs.size
            pickedPkgs.add(entry to mutableListOf(primary))
            plannedTotal++
            if (remainingPkgs.size > 1) {
                extrasQueue.add(idx to remainingPkgs.subList(1, remainingPkgs.size))
            }
        }
        if (plannedTotal < maxThemeEntries) {
            for ((idx, rest) in extrasQueue) {
                if (plannedTotal >= maxThemeEntries) break
                val bucket = pickedPkgs[idx].second
                for (pkg in rest) {
                    if (plannedTotal >= maxThemeEntries) break
                    if (seenPlannedLower.add(pkg.lowercase(Locale.ROOT))) {
                        bucket.add(pkg)
                        plannedTotal++
                    }
                }
            }
        }
        return pickedPkgs.map { (entry, list) -> entry to list }
    }

    internal data class ThemeCompressionPlan(
        val compressInstalled: Boolean,
        val compressExtras: Boolean,
    )

    internal fun planThemeCompression(
        format: ThemeArchive.Format,
        installedUniqueCount: Int,
        extraUniqueCount: Int,
        includeFullCatalog: Boolean,
    ): ThemeCompressionPlan {
        val canvas = format.canvas()
        val estRgbaBytes = when {
            canvas <= 192 -> 36_000L
            canvas <= 224 -> 46_000L
            else -> 54_000L
        }
        val maxBytes = format.maxBytes()
        if (maxBytes == Long.MAX_VALUE) {
            return ThemeCompressionPlan(
                compressInstalled = false,
                compressExtras = extraUniqueCount > 600,
            )
        }
        val safeInstalled = installedUniqueCount.toLong().coerceAtLeast(0L)
        val safeExtras = extraUniqueCount.toLong().coerceAtLeast(0L)
        val installedBytes = safeInstalled * estRgbaBytes
        val totalBytes = (safeInstalled + safeExtras) * estRgbaBytes
        return ThemeCompressionPlan(
            compressInstalled = installedBytes > (maxBytes * 0.45).toLong(),
            compressExtras = totalBytes > (maxBytes * 0.75).toLong() || extraUniqueCount > 600,
        )
    }

    private data class ThemeRenderJob(
        val source: ResolvedIconSource,
        val pkg: String?,
        val compressToPng8: Boolean,
    )

    private const val SHARED_ENCODED_CACHE_BYTES = 16L * 1024L * 1024L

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
        includeCoreApps: Boolean = true,
        includeFullCatalog: Boolean = false,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onProgress: (String, Int) -> Unit = { _, _ -> },
    ): Result<OnlineThemeResult> = withContext(Dispatchers.IO) {
        val archiveDir = Files.createTempDirectory(context.cacheDir.toPath(), "theme-export-").toFile()
        var renderPool: java.util.concurrent.ExecutorService? = null
        try {
            ToastAppearanceBridge.init(context)
            val format = resolveArchiveFormat(target, options)
            val canvasSize = format.canvas()
            val supportsActivities = format.supportsActivityNames()
            val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
            val primaryBit = catalog.packBitIndex(primaryStyle)
            val effAppearance = recipe.appearanceCodeFor(recipe.primaryStyleId)
            val maskEnabled = recipe.unadaptedMaskFor(recipe.primaryStyleId)
            val recipeHasPlate = ToastAppearanceBridge.hasPlate(effAppearance)
            val localOnly = assetStore.isLocalOnly

            val remoteNeeded = LinkedHashSet<IconAssetKey>()
            val sourceByRenderKey = LinkedHashMap<String, ResolvedIconSource>()
            val pkgByRenderKey = HashMap<String, String>()
            val themeCandidates = ArrayList<ThemeKeyCandidate>(installedApps.size)
            val visibleComponents = LinkedHashSet<String>()
            val rawInstalledPackages = HashSet<String>(installedApps.size)
            val keepOriginalSeeds = LinkedHashSet<String>()
            for (app in installedApps) {
                if (cancelled.get()) error("已取消导出")
                rawInstalledPackages.add(app.packageName)
                if (app.activityName.isNotEmpty()) {
                    visibleComponents.add("ComponentInfo{${app.packageName}/${app.activityName}}")
                }
                val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                val include = when (src) {
                    is ResolvedIconSource.RemoteAsset -> {
                        if (!localOnly) remoteNeeded.add(src.key)
                        true
                    }
                    is ResolvedIconSource.LocalFile,
                    is ResolvedIconSource.MaskedOriginal,
                    -> true
                    ResolvedIconSource.Unadapted -> maskEnabled
                    ResolvedIconSource.KeepOriginal -> false
                }
                if (!include) {
                    if (src is ResolvedIconSource.KeepOriginal) {
                        keepOriginalSeeds.add(app.packageName)
                        if (app.activityName.isNotEmpty()) {
                            val normAct = normalizeActivityClass(app.packageName, app.activityName)
                            if (normAct.isNotEmpty()) keepOriginalSeeds.add(normAct)
                        }
                    }
                    themeCandidates.add(ThemeKeyCandidate(app.packageName, app.activityName, null))
                    continue
                }
                val rKey = renderKeyForSource(src, app.packageName)
                sourceByRenderKey.putIfAbsent(rKey, src)
                pkgByRenderKey.putIfAbsent(rKey, app.packageName)
                themeCandidates.add(ThemeKeyCandidate(app.packageName, app.activityName, rKey))
            }
            val keepOriginalExcluded: Set<String> = if (keepOriginalSeeds.isEmpty()) {
                emptySet()
            } else {
                ThemeArchive.expandExcludedKeys(format, keepOriginalSeeds)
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
                    if (!localOnly) remoteNeeded.add(key)
                    rKey
                },
                expandedInstalled,
                keepOriginalExcluded,
            )
            val dedupedKeys = if (format.vivo() && visibleComponents.isNotEmpty()) {
                ThemeVendorRules.deduplicateDeviceEntries(format, supplementedKeys, visibleComponents, expandedInstalled)
            } else {
                supplementedKeys
            }

            val maxThemeEntries = format.maxIcons()
            val maxUniqueExtras = estimateSafeExtraIconBudget(
                format = format,
                installedUniqueCount = dedupedKeys.values.toHashSet().size,
                includeFullCatalog = includeFullCatalog,
            )
            val coreExtras = if (includeCoreApps) {
                CustomApkPacker.resolveCoreExtras(
                    recipe = recipe,
                    catalog = catalog,
                    mapping = mapping,
                    excludedComponents = emptySet(),
                    excludedPackages = rawInstalledPackages + keepOriginalExcluded,
                    includeFullCatalog = includeFullCatalog,
                )
            } else {
                emptyList()
            }
            val plannedExtras = planCoreExtrasForTheme(
                dedupedKeys = dedupedKeys,
                coreExtras = coreExtras,
                maxThemeEntries = maxThemeEntries,
                isAvailable = if (localOnly) assetStore::hasLocalAsset else null,
                maxUniqueExtras = maxUniqueExtras,
            )
            if (sourceByRenderKey.isEmpty() && plannedExtras.isEmpty()) {
                throw IllegalStateException("未匹配到可导出的图标，请检查网络或切换主风格")
            }
            val extraRemoteNeeded = LinkedHashSet<IconAssetKey>()
            if (!localOnly) {
                for ((entry, _) in plannedExtras) {
                    if (entry.key !in remoteNeeded) {
                        extraRemoteNeeded.add(entry.key)
                    }
                }
            }

            val fetched = if (localOnly) {
                onProgress("正在准备本地全量图标…", 14)
                emptyMap()
            } else {
                val installedList = remoteNeeded.toList()
                val extraList = extraRemoteNeeded.toList()
                val grandTotal = (installedList.size + extraList.size).coerceAtLeast(1)
                onProgress("拉取图标 0 / $grandTotal", 12)
                val merged = LinkedHashMap<IconAssetKey, ByteArray>(grandTotal)
                if (installedList.isNotEmpty()) {
                    merged.putAll(
                        assetStore.prefetch(
                            keys = installedList,
                            cancelled = cancelled,
                            allowWorkerFallback = true,
                        ) { done, _ ->
                            val pct = 12 + ((done * 42f) / grandTotal).toInt()
                            onProgress("拉取图标 $done / $grandTotal", pct)
                        },
                    )
                }
                if (extraList.isNotEmpty()) {
                    val baseDone = installedList.size
                    merged.putAll(
                        assetStore.prefetch(
                            keys = extraList,
                            cancelled = cancelled,
                            allowWorkerFallback = false,
                            maxConsecutiveFailedChunks = 2,
                        ) { done, _ ->
                            val totalDone = baseDone + done
                            val pct = 12 + ((totalDone * 42f) / grandTotal).toInt()
                            onProgress("拉取图标 $totalDone / $grandTotal", pct)
                        },
                    )
                }
                merged
            }
            if (cancelled.get()) error("已取消导出")

            val installedUniqueKeys = dedupedKeys.values.toHashSet()
            val candidateExtras = if (localOnly) {
                plannedExtras
            } else {
                plannedExtras.filter { (entry, _) -> entry.key in fetched }
            }

            val compressionPlan = planThemeCompression(
                format = format,
                installedUniqueCount = installedUniqueKeys.size,
                extraUniqueCount = candidateExtras.size,
                includeFullCatalog = includeFullCatalog,
            )

            val renderJobByKey = LinkedHashMap<String, ThemeRenderJob>(sourceByRenderKey.size + candidateExtras.size)
            for ((rKey, src) in sourceByRenderKey) {
                if (rKey !in installedUniqueKeys) continue
                val available = when (src) {
                    is ResolvedIconSource.RemoteAsset -> if (localOnly) assetStore.hasLocalAsset(src.key) else src.key in fetched
                    is ResolvedIconSource.LocalFile -> true
                    is ResolvedIconSource.MaskedOriginal, ResolvedIconSource.Unadapted -> pkgByRenderKey[rKey] != null
                    ResolvedIconSource.KeepOriginal -> false
                }
                if (!available) continue
                renderJobByKey[rKey] = ThemeRenderJob(
                    source = src,
                    pkg = pkgByRenderKey[rKey],
                    compressToPng8 = compressionPlan.compressInstalled,
                )
            }

            val plannedTotal = dedupedKeys.size + candidateExtras.sumOf { it.second.size }
            val iconKeys = LinkedHashMap<String, String>(plannedTotal.coerceAtLeast(dedupedKeys.size))
            for ((entryName, rKey) in dedupedKeys) {
                if (rKey in renderJobByKey && entryName.lowercase(Locale.ROOT) !in keepOriginalExcluded) {
                    iconKeys[entryName] = rKey
                }
            }
            val addedCorePackages = ArrayList<String>(candidateExtras.size)
            for ((entry, pkgs) in candidateExtras) {
                val sharedKey = "core_${entry.itemId}"
                renderJobByKey[sharedKey] = ThemeRenderJob(
                    source = ResolvedIconSource.RemoteAsset(
                        key = entry.key,
                        brandHex = entry.brandHex,
                        regionBadge = null,
                    ),
                    pkg = pkgs.firstOrNull(),
                    compressToPng8 = compressionPlan.compressExtras,
                )
                for (pkg in pkgs) {
                    if (iconKeys.size >= maxThemeEntries) break
                    iconKeys[pkg] = sharedKey
                    addedCorePackages.add(pkg)
                }
            }

            if (iconKeys.isEmpty()) {
                throw IllegalStateException("未获取到可用图标，请稍后重试")
            }

            val keyRefCounts = HashMap<String, Int>(renderJobByKey.size)
            for (rKey in iconKeys.values) {
                keyRefCounts[rKey] = (keyRefCounts[rKey] ?: 0) + 1
            }

            fun decodeJobToStyledBitmap(job: ThemeRenderJob): Pair<Bitmap, Int>? {
                var wasTransformed = false
                var wasPlated = false
                val src = job.source
                val finalBytes = when (src) {
                    is ResolvedIconSource.RemoteAsset -> {
                        val raw = if (localOnly) assetStore.loadLocalBytesBlocking(src.key) else fetched[src.key]
                        if (raw != null && !IconTransformEngine.needsTransform(effAppearance, src.regionBadge)) {
                            val bmp = IconCanvasNormalizer.decodeBoundedBitmap(raw, IconCanvasNormalizer.STANDARD_CANVAS * 2)
                                ?: return null
                            return bmp to 0
                        }
                        raw?.let {
                            val normalized = IconCanvasNormalizer.normalizePngBytesTo288(it)
                            wasTransformed = true
                            wasPlated = recipeHasPlate
                            IconTransformEngine.transformPngBytes(
                                normalized,
                                effAppearance,
                                src.key.styleId,
                                src.key.iconId,
                                src.brandHex,
                                src.regionBadge,
                                canvasSize,
                            )
                        }
                    }
                    is ResolvedIconSource.LocalFile -> studioRepo.localIconBytes(src.fileName)?.let { raw ->
                        if (!IconTransformEngine.needsTransform(effAppearance, src.regionBadge)) {
                            val bmp = IconCanvasNormalizer.decodeBoundedBitmap(raw, IconCanvasNormalizer.STANDARD_CANVAS * 2)
                                ?: return null
                            return bmp to 0
                        }
                        val normalized = IconCanvasNormalizer.normalizePngBytesTo288(raw)
                        wasTransformed = true
                        wasPlated = recipeHasPlate
                        IconTransformEngine.transformPngBytes(
                            normalized,
                            effAppearance,
                            recipe.primaryStyleId,
                            null,
                            src.brandHex,
                            src.regionBadge,
                            canvasSize,
                        )
                    }
                    is ResolvedIconSource.MaskedOriginal,
                    ResolvedIconSource.Unadapted,
                    -> job.pkg?.let { pkg ->
                        wasTransformed = true
                        wasPlated = recipeHasPlate
                        renderMaskedPackageBytes(context, pkg, recipe, canvasSize)
                    }
                    ResolvedIconSource.KeepOriginal -> null
                } ?: return null
                val bmp = BitmapFactory.decodeByteArray(finalBytes, 0, finalBytes.size) ?: return null
                val mode = when {
                    wasPlated -> 2
                    wasTransformed -> 1
                    else -> 0
                }
                return bmp to mode
            }

            fun encodeJobBytes(job: ThemeRenderJob): ByteArray? {
                val (bmp, mode) = decodeJobToStyledBitmap(job) ?: return null
                val canvasBmp = try {
                    when (mode) {
                        2 -> IconCanvasNormalizer.renderPlatedThemeBitmap(bmp, format)
                        1 -> IconCanvasNormalizer.renderPreStyledThemeBitmap(bmp, format, recipe.primaryStyleId)
                        else -> IconCanvasNormalizer.renderNormalizedThemeBitmap(bmp, format)
                    }
                } finally {
                    bmp.recycle()
                }
                return try {
                    fun encodeRgba(): ByteArray {
                        val out = ByteArrayOutputStream(24 * 1024)
                        canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                        return out.toByteArray()
                    }
                    if (!job.compressToPng8) {
                        encodeRgba()
                    } else {
                        val w = canvasBmp.width
                        val h = canvasBmp.height
                        val pixels = IntArray(w * h)
                        canvasBmp.getPixels(pixels, 0, w, 0, 0, w, h)
                        ThemePngEncoder.encodeAdaptivePng(pixels, w, h, true, ::encodeRgba)
                    }
                } finally {
                    canvasBmp.recycle()
                }
            }

            val packMeta = catalog.packById[recipe.primaryStyleId]
            val title = resolveThemeTitle(recipe, catalog)
            val asciiTitle = resolveThemeAsciiTitle(recipe)
            val orderedKeys = iconKeys.keys.toList()
            val maskAssetCache = ConcurrentHashMap<String, ByteArray>()
            val maskAssetMisses = ConcurrentHashMap.newKeySet<String>()
            val batchCache = HashMap<String, ByteArray>()
            var sharedCacheBytes = 0L
            val sharedCache = object : LinkedHashMap<String, ByteArray>(256, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean {
                    if (sharedCacheBytes > SHARED_ENCODED_CACHE_BYTES && eldest != null) {
                        sharedCacheBytes -= eldest.value.size.toLong()
                        return true
                    }
                    return false
                }
            }
            val pool = Executors.newFixedThreadPool(
                minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2)),
            ) { r ->
                Thread(r, "tusi-theme-render").apply { isDaemon = true }
            }
            renderPool = pool
            val totalRenderCount = iconKeys.size.coerceAtLeast(1)
            val progressStartPct = if (localOnly) 18 else 55
            val progressSpan = if (localOnly) 74 else 37
            var renderedCount = 0
            fun reportRenderProgress() {
                renderedCount++
                if (renderedCount == 1 || renderedCount % 40 == 0 || renderedCount == totalRenderCount) {
                    val pct = (progressStartPct + (renderedCount.toLong() * progressSpan / totalRenderCount)).toInt().coerceAtMost(95)
                    val modeHint = if (compressionPlan.compressExtras) "（智能压缩）" else ""
                    onProgress("正在合成图标$modeHint $renderedCount / $totalRenderCount", pct)
                }
            }

            val slotFlags = resolveDynamicSlotAllowFlags(recipe)
            val dynamicAssets = if (options.includeDynamicIcons && format != ThemeArchive.Format.ZIP && slotFlags.hasAny) {
                onProgress("准备动态图标素材…", 10)
                assetStore.loadDynamicAssetBundle(recipe.primaryStyleId, cancelled)
            } else {
                emptyMap()
            }
            val effectiveIncludeDynamic = options.includeDynamicIcons && dynamicAssets.isNotEmpty() && slotFlags.hasAny
            var dynamicMetaCache: ThemeArchive.DynamicMeta? = null
            var dynamicTypefaceLoaded = false
            var dynamicTypeface: Typeface? = null
            val hasDynamicClockBg = "dynamic/clock_bg.png" in dynamicAssets

            val renderer = object : ThemeArchive.Renderer {
                override fun allowDynamicSlot(slot: String?): Boolean = when (slot) {
                    "calendar" -> slotFlags.calendar
                    "clock" -> slotFlags.clock
                    "weather" -> slotFlags.weather
                    else -> true
                }

                override fun hasDynamicAsset(relPath: String?): Boolean =
                    !relPath.isNullOrBlank() && relPath in dynamicAssets

                override fun readDynamicMeta(): ByteArray? =
                    dynamicAssets["dynamic/meta.json"]?.let { ToastAppearanceBridge.adaptDynamicMeta(it, effAppearance) }

                override fun readDynamicFont(): ByteArray? = dynamicAssets["dynamic/digits.ttf"]

                override fun renderStyledCalendarDay(
                    day: Int,
                    targetSize: Int,
                    targetInset: Int,
                    out: OutputStream,
                ): Boolean {
                    val bgBytes = dynamicAssets["dynamic/calendar_bg.png"] ?: return false
                    if (!dynamicTypefaceLoaded) {
                        dynamicTypefaceLoaded = true
                        val fontBytes = dynamicAssets["dynamic/digits.ttf"]
                        if (fontBytes != null && fontBytes.isNotEmpty()) {
                            val fontFile = File(archiveDir, "digits.ttf")
                            fontFile.writeBytes(fontBytes)
                            dynamicTypeface = runCatching { Typeface.createFromFile(fontFile) }.getOrNull()
                        }
                    }
                    val tf = dynamicTypeface ?: return false
                    val meta = dynamicMetaCache ?: ThemeArchive.DynamicMeta.parse(readDynamicMeta()).also {
                        dynamicMetaCache = it
                    }
                    val png = ToastAppearanceBridge.renderStyledCalendarDay(
                        bgBytes = bgBytes,
                        day = day,
                        typeface = tf,
                        meta = meta,
                        format = format,
                        targetSize = targetSize,
                        targetInset = targetInset,
                        styleId = recipe.primaryStyleId,
                        appearanceCode = effAppearance,
                        cancelled = { cancelled.get() },
                    ) ?: return false
                    out.write(png)
                    return true
                }

                override fun renderVivoWeatherSprite(
                    relPath: String,
                    targetSize: Int,
                    targetInset: Int,
                    out: OutputStream,
                ): Boolean {
                    val rawBytes = dynamicAssets[relPath] ?: return false
                    val png = ToastAppearanceBridge.renderVivoWeatherSprite(
                        rawBytes = rawBytes,
                        format = format,
                        targetSize = targetSize,
                        targetInset = targetInset,
                        styleId = recipe.primaryStyleId,
                        appearanceCode = effAppearance,
                        cancelled = { cancelled.get() },
                    ) ?: return false
                    out.write(png)
                    return true
                }

                override fun dynamicAsset(relPath: String, size: Int, inset: Int, out: OutputStream) {
                    dynamicAsset(relPath, size, inset, 0, out)
                }

                override fun dynamicAsset(
                    relPath: String,
                    size: Int,
                    inset: Int,
                    rotateDegrees: Int,
                    out: OutputStream,
                ) {
                    val rawBytes = dynamicAssets[relPath]
                        ?: throw java.io.IOException("缺少动态图标素材：$relPath")
                    val refBytes = when {
                        relPath.startsWith("dynamic/clock_") -> dynamicAssets["dynamic/clock_bg.png"] ?: dynamicAssets["dynamic/clock_dial.png"]
                        relPath.startsWith("dynamic/calendar_digit_") -> dynamicAssets["dynamic/calendar_bg.png"]
                        else -> null
                    }
                    val png = ToastAppearanceBridge.renderDynamicAsset(
                        relPath = relPath,
                        rawBytes = rawBytes,
                        refBaseBytes = refBytes,
                        hasClockBg = hasDynamicClockBg,
                        format = format,
                        targetSize = size,
                        targetInset = inset,
                        rotateDegrees = rotateDegrees,
                        styleId = recipe.primaryStyleId,
                        appearanceCode = effAppearance,
                        cancelled = { cancelled.get() },
                    ) ?: throw java.io.IOException("动态图标渲染失败：$relPath")
                    out.write(png)
                }

                override fun renderUnadaptedMaskAsset(slot: String?, targetSize: Int): ByteArray? {
                    if (!maskEnabled || slot.isNullOrBlank() || targetSize <= 0) return null
                    val cacheKey = "$slot@$targetSize@${format.vivo()}"
                    maskAssetCache[cacheKey]?.let { return it }
                    if (cacheKey in maskAssetMisses) return null
                    val bytes = runCatching {
                        IconTransformEngine.renderVendorMaskSlot(
                            slot = slot,
                            size = targetSize,
                            primaryStyleId = recipe.primaryStyleId,
                            appearanceCode = effAppearance,
                            vivoOuterMask = format.vivo(),
                        )
                    }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        maskAssetCache[cacheKey] = bytes
                        return bytes
                    }
                    maskAssetMisses.add(cacheKey)
                    return null
                }

                override fun prepareBatch(keys: MutableList<String>) {
                    batchCache.clear()
                    val unique = keys.distinct().filter { it !in sharedCache && it in renderJobByKey }
                    if (unique.size <= 1) return
                    val futures = LinkedHashMap<String, Future<ByteArray?>>(unique.size)
                    for (key in unique) {
                        val job = renderJobByKey[key] ?: continue
                        futures[key] = pool.submit<ByteArray?> { encodeJobBytes(job) }
                    }
                    for ((key, future) in futures) {
                        val bytes = future.get()
                        if (bytes != null && bytes.isNotEmpty()) {
                            batchCache[key] = bytes
                        }
                    }
                }

                override fun icon(key: String, out: OutputStream) {
                    reportRenderProgress()
                    sharedCache[key]?.let {
                        out.write(it)
                        return
                    }
                    val bytes = batchCache.remove(key) ?: renderJobByKey[key]?.let { encodeJobBytes(it) } ?: return
                    if (bytes.isEmpty()) return
                    if ((keyRefCounts[key] ?: 0) > 1 && bytes.size.toLong() <= SHARED_ENCODED_CACHE_BYTES / 4L) {
                        sharedCacheBytes += bytes.size.toLong()
                        sharedCache[key] = bytes
                    }
                    out.write(bytes)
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
                            val job = renderJobByKey[assetKey] ?: continue
                            val bmp = decodeJobToStyledBitmap(job)?.first ?: continue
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

            val protectedPackages = buildProtectedPackages(
                rawInstalledPackages = rawInstalledPackages,
                mapping = mapping,
                coreExtraPackages = addedCorePackages,
            )
            outputFile.parentFile?.mkdirs()
            val tmp = File(outputFile.parentFile, "${outputFile.name}.tmp")
            val res = try {
                FileOutputStream(tmp).use { fos ->
                    writeThemeArchive(
                        out = fos,
                        format = format,
                        title = title,
                        asciiTitle = asciiTitle,
                        author = "Tusi Icons",
                        version = packMeta?.version ?: "1.0.0",
                        options = options.copy(includeDynamicIcons = effectiveIncludeDynamic),
                        iconKeys = iconKeys,
                        renderer = renderer,
                        archiveDir = archiveDir,
                        cancelled = cancelled,
                        protectedPackages = protectedPackages,
                        themeIdKey = asciiTitle,
                        excludedIconKeys = keepOriginalExcluded,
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
                    dynamicWritten = res.dynamicWritten,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            renderPool?.shutdownNow()
            archiveDir.deleteRecursively()
        }
    }
}
