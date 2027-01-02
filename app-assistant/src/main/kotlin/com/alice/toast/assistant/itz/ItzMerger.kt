package com.alice.toast.assistant.itz

import iconkit.ThemeZip
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class ItzMergeReport(
    val outputFile: File,
    val outputBytes: Long,
    val mergedEntryCount: Int,
    val includedIconCount: Int = 0,
    val skippedIconCount: Int = 0,
    val includedDynamicCount: Int = 0,
    val skippedDynamicCount: Int = 0,
    val appliedModules: Set<ItzModule> = emptySet(),
)

private data class SourceScanSummary(
    val activeSourceModules: Set<ItzModule>,
    val sourceHasPreview: Boolean,
    val sourceSystemUiEntry: ZipEntry? = null,
    val sourceStandaloneIconsZipEntry: ZipEntry? = null,
)

private class IconWriteCounters {
    var mergedEntries = 0
    var includedIcons = 0
    var skippedIcons = 0
    var includedDynamic = 0
    var skippedDynamic = 0
    var hitIconLimit = false
    var totalReadBytes = 0L
    var hasExactIconsPrefix = false
}

object ItzMerger {
    private const val MAX_ARCHIVE_BYTES = 240L * 1024 * 1024
    private const val MAX_STATIC_ICONS = 2000
    private const val MAX_TOTAL_ENTRIES = 20_000
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 512L * 1024 * 1024
    private const val MAX_MERGED_ENTRY_BYTES = 80L * 1024 * 1024
    private const val MIN_FREE_SPACE_BUFFER = 16L * 1024 * 1024
    private const val ICON_MASK_ENTRY = "launcher/icon_mask.png"
    private val BASE_FALLBACK_LAUNCHER_ENTRIES = setOf(
        "launcher/icon_mask.png",
        "launcher/iconsize.xml",
        "launcher/xxxhdpi/iconsize.xml",
    )
    private const val CLONE_FLAG_NORMAL_ENTRY = "launcher/clone_flag_normal.png"
    private const val COMPAT_MIX_ENTRY = "compatMix"
    private const val BASE_VIVO_ENTRY = "vivo"
    private const val ICONS_SENTINEL_ENTRY = "icons/.keep"
    private const val MAX_STATUS_BAR_ARCHIVE_BYTES = 64L * 1024 * 1024
    private const val MAX_STANDALONE_ICONS_ZIP_BYTES = 160L * 1024 * 1024
    private val NATIVE_SYSTEM_MODULES = setOf(
        ItzModule.STATUS_BAR,
        ItzModule.SYSTEM_UI,
        ItzModule.LAUNCHER,
    )
    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val FALLBACK_ICON_MASK_PNG: ByteArray by lazy { generateFallbackIconMaskPng() }
    private val TRANSPARENT_BACKDROP_PNG: ByteArray by lazy { generateTransparentPng(168) }

    /**
     * Stream-merges [sourceItz] onto the official placeholder [baseTemplate]:
     * - Always preserves placeholder skeleton (`description.xml`, `key`) and drops placeholder modules/style/.
     * - Always filters icons to [options].installedPackages when non-empty (preserving system aliases).
     * - Always replaces icon backdrops (`icon_bg*`/`icon_border*`/`icon_cover*`/`icon_mix*`) with transparent PNGs.
     * - Keeps placeholder preview/thumb entries only when the merged output has no preview from source.
     */
    fun merge(
        sourceItz: File,
        baseTemplate: File,
        outputFile: File,
        options: ItzMergeOptions = ItzMergeOptions(),
    ): ItzMergeReport = writeMergedItz(
        sourceItz = sourceItz,
        baseTemplate = baseTemplate,
        outputFile = outputFile,
        options = options,
    )

    /**
     * Exports a standalone cleaned/remixed `.itz` without requiring a placeholder base template:
     * - Preserves the source theme's own `description.xml` and `key`.
     * - Applies module selection, `style/1/` normalization, `icons/dark/` toggle, optional
     *   `installedPackages` filtering, transparent backdrop replacement, fallback `icon_mask.png`,
     *   standalone `STATUS_BAR` extraction, `compatMix` marker, and `PREVIEW` preservation.
     * - Enforces the 240 MiB and 2000 static icon limits and cleans up partial [outputFile] on failure.
     */
    fun exportStandaloneItz(
        sourceItz: File,
        outputFile: File,
        options: ItzMergeOptions = ItzMergeOptions(),
    ): ItzMergeReport = writeMergedItz(
        sourceItz = sourceItz,
        baseTemplate = null,
        outputFile = outputFile,
        options = options,
    )

    private fun writeMergedItz(
        sourceItz: File,
        baseTemplate: File?,
        outputFile: File,
        options: ItzMergeOptions,
    ): ItzMergeReport {
        val parentDir = outputFile.parentFile
        parentDir?.mkdirs()
        val usable = parentDir?.usableSpace ?: 0L
        val requiredSpace = maxOf(sourceItz.length() + MIN_FREE_SPACE_BUFFER, 64L * 1024 * 1024)
        if (usable in 1 until requiredSpace) {
            throw IllegalStateException("设备可用存储空间不足，请清理空间后重试")
        }

        val installedLower = options.installedPackages
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?.let { ItzEntryClassifier.expandInstalledAliases(it) }
        val writtenLower = HashSet<String>()
        val counters = IconWriteCounters()
        val appliedModules = LinkedHashSet<ItzModule>()
        var succeeded = false

        ItzInspector.checkCentralDirectorySecurity(sourceItz, "源主题")?.let { err ->
            throw IllegalArgumentException(err)
        }
        if (baseTemplate != null) {
            ItzInspector.checkCentralDirectorySecurity(baseTemplate, "占位底包")?.let { err ->
                throw IllegalArgumentException(err)
            }
        }

        try {
            ZipFile(sourceItz).use { zSource ->
                val scan = scanSource(zSource, options, parentDir)
                val applyIcons = options.applyIcons && ItzModule.ICONS in scan.activeSourceModules
                val overrideCloneBadge = applyIcons && options.cloneBadgeMode != CloneBadgeMode.FOLLOW_THEME
                val cloneBadgeOverlays = if (overrideCloneBadge) {
                    CloneBadgeRenderer.renderOverlays(options.cloneBadgeMode, options.customCloneBadgeOverlays)
                } else {
                    emptyMap()
                }
                val applyStatusBarOnly = ItzModule.STATUS_BAR in scan.activeSourceModules &&
                    ItzModule.SYSTEM_UI !in scan.activeSourceModules
                val deferredStyleEntries = ArrayList<Pair<String, ZipEntry>>()
                val zBase = baseTemplate?.let { ZipFile(it) }

                try {
                    val zOut = ThemeZip(FileOutputStream(outputFile))
                    try {
                        zOut.setLimits(MAX_TOTAL_ENTRIES, MAX_ARCHIVE_BYTES)

                        // 1. Copy skeleton (description.xml / key) from placeholder base when merging,
                        //    or from the source archive itself when exporting standalone.
                        //    When merging onto a T/ placeholder, also preserve base `vivo` because
                        //    BBKTheme MD5 digest validates `description.xml + vivo`.
                        val skeletonZip = zBase ?: zSource
                        val skeletonLabel = if (zBase != null) "占位底包" else "源主题"
                        val skeletonEntries = skeletonZip.entries()
                        var skeletonCount = 0
                        while (skeletonEntries.hasMoreElements()) {
                            val info = skeletonEntries.nextElement()
                            if (++skeletonCount > MAX_TOTAL_ENTRIES) {
                                throw IllegalArgumentException("${skeletonLabel}条目数量超出上限（$MAX_TOTAL_ENTRIES）")
                            }
                            if (!ItzInspector.isSafeZipPath(info.name)) {
                                throw IllegalArgumentException("${skeletonLabel}包含不安全路径：${info.name}")
                            }
                            if (info.isDirectory) continue
                            val cleanName = cleanEntryPath(info.name)
                            if (cleanName.isEmpty()) continue
                            val norm = ItzEntryClassifier.normalize(cleanName)
                            val keepAsBaseChecksum = zBase != null && norm == BASE_VIVO_ENTRY
                            if (!keepAsBaseChecksum &&
                                ItzEntryClassifier.classify(cleanName).category != ItzEntryCategory.SKELETON
                            ) {
                                continue
                            }
                            if (!writtenLower.add(norm)) continue
                            val ok = putBoundedStream(skeletonZip, info, cleanName, zOut, parentDir, counters, skeletonLabel)
                            if (!ok) {
                                throw IllegalStateException("合成结果超出 vivo 240 MiB 体积上限，请取消部分模块或精简图标后重试")
                            }
                            if (cleanName.startsWith("icons/")) counters.hasExactIconsPrefix = true
                        }

                        // 2. Two-pass stream of selected source entries so `icons/` ALWAYS precedes
                        //    `lockscreen*`, `fonts*`, and other modules (BBKTheme y3.java type-sniffs
                        //    ZIP entries in order and stops at the first matching prefix).
                        val deferredOtherModules = ArrayList<Triple<String, ItzModule, ZipEntry>>()
                        val deferredPreviews = ArrayList<Pair<String, ZipEntry>>()
                        val srcEntries = zSource.entries()
                        var srcEntryCount = 0
                        while (srcEntries.hasMoreElements()) {
                            val info = srcEntries.nextElement()
                            if (++srcEntryCount > MAX_TOTAL_ENTRIES) {
                                throw IllegalArgumentException("源主题条目数量超出上限（$MAX_TOTAL_ENTRIES）")
                            }
                            if (info.isDirectory) continue
                            if (!ItzInspector.isSafeZipPath(info.name)) {
                                throw IllegalArgumentException("源主题包含不安全路径：${info.name}")
                            }
                            val cleanName = cleanEntryPath(info.name)
                            if (cleanName.isEmpty()) continue
                            val norm = ItzEntryClassifier.normalize(cleanName)
                            val promotedStylePath = ItzEntryClassifier.promoteStyle1IconPath(cleanName)
                                ?: ItzEntryClassifier.promoteStyle1LauncherPath(cleanName)
                            if (promotedStylePath != null) {
                                if (applyIcons) {
                                    deferredStyleEntries += promotedStylePath to info
                                }
                                continue
                            }
                            val classified = ItzEntryClassifier.classify(cleanName)
                            if (classified.category == ItzEntryCategory.PREVIEW) {
                                deferredPreviews += cleanName to info
                                continue
                            }
                            if (classified.category != ItzEntryCategory.MODULE) continue
                            val module = classified.module ?: continue
                            if (module !in scan.activeSourceModules) continue
                            // When merging onto a placeholder (`zBase != null`), top-level `vivo` is strictly
                            // governed by the placeholder's signed `key` digest (preserved in step 1 if present;
                            // never injected from source if absent, otherwise BBKTheme deletes the theme on scan).
                            // In standalone export mode, strip top-level `vivo` by default so third-party
                            // placeholder replacers cannot overwrite the placeholder's signed `vivo` file.
                            if (norm == BASE_VIVO_ENTRY && (zBase != null || options.stripVivoModule)) continue
                            if (module == ItzModule.ICONS) {
                                writeSourceModuleEntry(
                                    zSource = zSource,
                                    info = info,
                                    targetName = cleanName,
                                    module = module,
                                    zOut = zOut,
                                    parentDir = parentDir,
                                    options = options,
                                    installedLower = installedLower,
                                    writtenLower = writtenLower,
                                    counters = counters,
                                    appliedModules = appliedModules,
                                    overrideCloneBadge = overrideCloneBadge,
                                )
                            } else {
                                deferredOtherModules += Triple(cleanName, module, info)
                            }
                        }

                        // 2b. Promote style/1/icons/* and style/1/launcher/{iconsize.xml,icon_mask*,clone_flag_*}
                        //     when root icons/ or launcher/ has no entry with the same target path.
                        if (applyIcons && deferredStyleEntries.isNotEmpty()) {
                            for ((promotedPath, info) in deferredStyleEntries) {
                                writeSourceModuleEntry(
                                    zSource = zSource,
                                    info = info,
                                    targetName = promotedPath,
                                    module = ItzModule.ICONS,
                                    zOut = zOut,
                                    parentDir = parentDir,
                                    options = options,
                                    installedLower = installedLower,
                                    writtenLower = writtenLower,
                                    counters = counters,
                                    appliedModules = appliedModules,
                                    overrideCloneBadge = overrideCloneBadge,
                                )
                            }
                        }

                        // 2b'. Unpack vivo standalone icon packs (themeicon/icons.zip) directly into root
                        //      icons/ & launcher/ paths; never emit raw themeicon/icons.zip into T/ output.
                        if (applyIcons && scan.sourceStandaloneIconsZipEntry != null) {
                            mergeStandaloneIconsZipIntoOutput(
                                zSource = zSource,
                                iconsZipEntry = scan.sourceStandaloneIconsZipEntry,
                                zOut = zOut,
                                parentDir = parentDir,
                                options = options,
                                installedLower = installedLower,
                                writtenLower = writtenLower,
                                counters = counters,
                                appliedModules = appliedModules,
                                overrideCloneBadge = overrideCloneBadge,
                            )
                        }

                        // 2b'.5 Ensure at least one exact lowercase `icons/` entry precedes non-icon modules so BBKTheme
                        //       ee.a() type-sniffs the archive as category 1 (theme) even on non-icon merges,
                        //       uppercase `Icons/` sources, or when installedPackages filtering leaves zero icons.
                        if (!counters.hasExactIconsPrefix) {
                            zOut.putBytes(ICONS_SENTINEL_ENTRY, ByteArray(0), false)
                            writtenLower += ICONS_SENTINEL_ENTRY
                            counters.hasExactIconsPrefix = true
                        }

                        // 2b''. Now emit non-icon modules and preview assets after `icons/`.
                        for ((cleanName, module, info) in deferredOtherModules) {
                            writeSourceModuleEntry(
                                zSource = zSource,
                                info = info,
                                targetName = cleanName,
                                module = module,
                                zOut = zOut,
                                parentDir = parentDir,
                                options = options,
                                installedLower = installedLower,
                                writtenLower = writtenLower,
                                counters = counters,
                                appliedModules = appliedModules,
                                overrideCloneBadge = overrideCloneBadge,
                            )
                        }
                        for ((cleanName, info) in deferredPreviews) {
                            val norm = ItzEntryClassifier.normalize(cleanName)
                            if (!writtenLower.add(norm)) continue
                            val written = putBoundedStream(zSource, info, cleanName, zOut, parentDir, counters, "源主题")
                            if (!written) {
                                writtenLower.remove(norm)
                                throw IllegalStateException("合成结果超出 vivo 240 MiB 体积上限，请取消部分模块或精简图标后重试")
                            }
                            if (cleanName.startsWith("icons/")) counters.hasExactIconsPrefix = true
                            counters.mergedEntries++
                        }

                        // 2c. Merge status bar icons and matching theme_values.xml keys into nested com.android.systemui.
                        if (applyStatusBarOnly) {
                            val srcSysUiEntry = scan.sourceSystemUiEntry
                                ?: throw IllegalStateException("未在源主题中找到 com.android.systemui 状态栏资源")
                            mergeStatusBarIntoOutput(zSource, srcSysUiEntry, zBase, zOut, parentDir, writtenLower, counters, appliedModules)
                        }

                        // 3. Retain placeholder icon support files, transparent backdrops, and preview fallback.
                        if (zBase != null) {
                            val baseEntries = zBase.entries()
                            var baseCount = 0
                            while (baseEntries.hasMoreElements()) {
                                val info = baseEntries.nextElement()
                                if (++baseCount > MAX_TOTAL_ENTRIES) {
                                    throw IllegalArgumentException("占位底包条目数量超出上限（$MAX_TOTAL_ENTRIES）")
                                }
                                if (!ItzInspector.isSafeZipPath(info.name)) {
                                    throw IllegalArgumentException("占位底包包含不安全路径：${info.name}")
                                }
                                if (info.isDirectory) continue
                                val cleanName = cleanEntryPath(info.name)
                                if (cleanName.isEmpty()) continue
                                val norm = ItzEntryClassifier.normalize(cleanName)
                                if (norm in writtenLower) continue
                                val classified = ItzEntryClassifier.classify(cleanName)
                                when (classified.category) {
                                    ItzEntryCategory.SKELETON -> {
                                        writtenLower += norm
                                        val ok = putBoundedStream(zBase, info, cleanName, zOut, parentDir, counters, "占位底包")
                                        if (!ok) {
                                            throw IllegalStateException("合成结果超出 vivo 240 MiB 体积上限，请取消部分模块或精简图标后重试")
                                        }
                                    }
                                    ItzEntryCategory.CONFLICT_STYLE,
                                    ItzEntryCategory.THEME_ICON_NESTED,
                                    -> Unit
                                    ItzEntryCategory.PREVIEW -> {
                                        if (!scan.sourceHasPreview) {
                                            // Safety fallback: keep placeholder preview so iTheme list renders thumbnail.
                                            writtenLower += norm
                                            val ok = putBoundedStream(zBase, info, cleanName, zOut, parentDir, counters, "占位底包")
                                            if (!ok) {
                                                throw IllegalStateException("合成结果超出 vivo 240 MiB 体积上限，请取消部分模块或精简图标后重试")
                                            }
                                        }
                                    }
                                    ItzEntryCategory.MODULE -> {
                                        val module = classified.module ?: continue
                                        if (module == ItzModule.ICONS && applyIcons) {
                                            when {
                                                norm.startsWith("icons/") -> Unit
                                                ItzEntryClassifier.isIconBackdropEntry(cleanName) -> {
                                                    writtenLower += norm
                                                    zOut.putBytes(cleanName, TRANSPARENT_BACKDROP_PNG, ThemeZip.shouldDeflate(cleanName))
                                                }
                                                norm in BASE_FALLBACK_LAUNCHER_ENTRIES ||
                                                    (!overrideCloneBadge && ItzEntryClassifier.isCloneFlagEntry(cleanName)) -> {
                                                    writtenLower += norm
                                                    val ok = putBoundedStream(zBase, info, cleanName, zOut, parentDir, counters, "占位底包")
                                                    if (!ok) {
                                                        throw IllegalStateException("合成结果超出 vivo 240 MiB 体积上限，请取消部分模块或精简图标后重试")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Safety net injections when icons or native system modules are applied.
                        if (applyIcons) {
                            // OriginOS VivoTheme.getThemePath() checks launcher/icon_mask.png and falls back
                            // to default icons if missing; inject a compliant 168x168 mask as safety net.
                            if (ICON_MASK_ENTRY !in writtenLower) {
                                zOut.putBytes(ICON_MASK_ENTRY, FALLBACK_ICON_MASK_PNG, false)
                                writtenLower += ICON_MASK_ENTRY
                            }
                            injectStandardTransparentBackdrops(zOut, writtenLower)
                            if (overrideCloneBadge) {
                                for ((entryPath, pngBytes) in cloneBadgeOverlays) {
                                    val norm = ItzEntryClassifier.normalize(entryPath)
                                    if (writtenLower.add(norm)) {
                                        zOut.putBytes(entryPath, pngBytes, false)
                                    }
                                }
                            } else if (options.cloneBadgeMode == CloneBadgeMode.FOLLOW_THEME &&
                                CLONE_FLAG_NORMAL_ENTRY !in writtenLower
                            ) {
                                // Prevent OriginOS from falling back to misaligned legacy red "2nd" artwork
                                // in vivo-res.apk when neither source nor placeholder ships clone_flag_normal.png.
                                val fallbackOverlays = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.OFFICIAL)
                                for ((entryPath, pngBytes) in fallbackOverlays) {
                                    val norm = ItzEntryClassifier.normalize(entryPath)
                                    if (writtenLower.add(norm)) {
                                        zOut.putBytes(entryPath, pngBytes, false)
                                    }
                                }
                            }
                        }
                        // Vivo uses built-in shared resources when compatMix is absent on native mixed themes.
                        if (appliedModules.any { it in NATIVE_SYSTEM_MODULES } &&
                            ItzEntryClassifier.normalize(COMPAT_MIX_ENTRY) !in writtenLower
                        ) {
                            zOut.putBytes(COMPAT_MIX_ENTRY, ByteArray(0), false)
                            writtenLower += ItzEntryClassifier.normalize(COMPAT_MIX_ENTRY)
                        }

                        zOut.finish()
                    } catch (t: Throwable) {
                        zOut.abort()
                        throw t
                    } finally {
                        zOut.close()
                    }
                } finally {
                    zBase?.close()
                }
            }
            succeeded = true
        } finally {
            if (!succeeded && outputFile.exists()) {
                outputFile.delete()
            }
        }

        return ItzMergeReport(
            outputFile = outputFile,
            outputBytes = outputFile.length(),
            mergedEntryCount = counters.mergedEntries,
            includedIconCount = counters.includedIcons,
            skippedIconCount = counters.skippedIcons,
            includedDynamicCount = counters.includedDynamic,
            skippedDynamicCount = counters.skippedDynamic,
            appliedModules = appliedModules.toSet(),
        )
    }

    private fun putBoundedStream(
        zip: ZipFile,
        info: ZipEntry,
        targetName: String,
        zOut: ThemeZip,
        parentDir: File?,
        counters: IconWriteCounters,
        label: String,
    ): Boolean {
        val remaining = MAX_TOTAL_UNCOMPRESSED_BYTES - counters.totalReadBytes
        if (remaining <= 0L) {
            throw IllegalArgumentException("${label}解压总体积超出安全上限（512 MiB），已中止合成")
        }
        val limit = minOf(MAX_MERGED_ENTRY_BYTES, remaining)
        if (info.size > limit) {
            throw IllegalArgumentException("${label}单个资源体积超限：$targetName")
        }
        zip.getInputStream(info).use { raw ->
            val counting = object : InputStream() {
                override fun read(): Int {
                    val b = raw.read()
                    if (b >= 0) {
                        counters.totalReadBytes++
                        if (counters.totalReadBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            throw IllegalArgumentException("${label}解压总体积超出安全上限（512 MiB），已中止合成")
                        }
                    }
                    return b
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = raw.read(b, off, len)
                    if (n > 0) {
                        counters.totalReadBytes += n
                        if (counters.totalReadBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            throw IllegalArgumentException("${label}解压总体积超出安全上限（512 MiB），已中止合成")
                        }
                    }
                    return n
                }
            }
            return zOut.putInputStream(
                targetName,
                counting,
                limit,
                parentDir,
                ThemeZip.shouldDeflate(targetName),
            )
        }
    }

    private fun writeSourceModuleEntry(
        zSource: ZipFile,
        info: ZipEntry,
        targetName: String,
        module: ItzModule,
        zOut: ThemeZip,
        parentDir: File?,
        options: ItzMergeOptions,
        installedLower: Set<String>?,
        writtenLower: MutableSet<String>,
        counters: IconWriteCounters,
        appliedModules: MutableSet<ItzModule>,
        overrideCloneBadge: Boolean,
    ) {
        val norm = ItzEntryClassifier.normalize(targetName)
        if (norm in writtenLower) return
        val isIconModule = module == ItzModule.ICONS
        val isDynamic = isIconModule && ItzEntryClassifier.isDynamicIconEntry(targetName)
        val isStaticPng = isIconModule && ItzEntryClassifier.isStaticIconFile(targetName)
        if (isIconModule) {
            if (ItzEntryClassifier.isIconBackdropEntry(targetName)) return
            if (overrideCloneBadge && ItzEntryClassifier.isCloneFlagEntry(targetName)) return
            if (!options.preserveDarkIcons && ItzEntryClassifier.isDarkIconEntry(targetName)) return
            if (!canAcceptIconEntry(targetName, isDynamic, isStaticPng, options, installedLower, counters)) return
        }
        if (!writtenLower.add(norm)) return
        val written = putBoundedStream(zSource, info, targetName, zOut, parentDir, counters, "源主题")
        if (!written) {
            writtenLower.remove(norm)
            if (isStaticPng) {
                counters.hitIconLimit = true
                counters.skippedIcons++
                return
            }
            if (isDynamic) {
                counters.skippedDynamic++
                return
            }
            throw IllegalStateException("合成结果超出 vivo 240 MiB 体积上限，请取消部分模块或精简图标后重试")
        }
        if (targetName.startsWith("icons/")) {
            counters.hasExactIconsPrefix = true
        }
        if (isStaticPng) {
            counters.includedIcons++
        } else if (isDynamic) {
            counters.includedDynamic++
        }
        counters.mergedEntries++
        appliedModules += module
    }

    private fun cleanEntryPath(rawName: String): String =
        rawName.replace('\\', '/').trimStart('/').trimEnd('/')

    private fun mergeStatusBarIntoOutput(
        zSource: ZipFile,
        srcSysUiEntry: ZipEntry,
        zBase: ZipFile?,
        zOut: ThemeZip,
        tempDir: File?,
        writtenLower: MutableSet<String>,
        counters: IconWriteCounters,
        appliedModules: MutableSet<ItzModule>,
    ) {
        val srcTmp = createTempZipFile("sb-src-", tempDir)
        val baseTmp = createTempZipFile("sb-base-", tempDir)
        val mergedTmp = createTempZipFile("sb-out-", tempDir)
        try {
            if (!ItzStatusBarMerger.copyEntryToFile(zSource, srcSysUiEntry, srcTmp, MAX_STATUS_BAR_ARCHIVE_BYTES)) {
                throw IllegalStateException("源主题状态栏资源为空，无法分离")
            }
            val baseEntry = zBase?.let { findZipEntryIgnoreCase(it, ItzStatusBarMerger.SYSTEM_UI_ENTRY) }
            val hasBase = zBase != null && baseEntry != null &&
                ItzStatusBarMerger.copyEntryToFile(zBase, baseEntry, baseTmp, MAX_STATUS_BAR_ARCHIVE_BYTES)
            ItzStatusBarMerger.merge(
                sourceSystemUiZip = srcTmp,
                currentSystemUiZip = if (hasBase) baseTmp else null,
                outputSystemUiZip = mergedTmp,
                requireArtwork = true,
            )
            val targetName = ItzStatusBarMerger.SYSTEM_UI_ENTRY
            val norm = ItzEntryClassifier.normalize(targetName)
            if (writtenLower.add(norm)) {
                val ok = FileInputStream(mergedTmp).use { stream ->
                    zOut.putInputStream(
                        targetName,
                        stream,
                        MAX_STATUS_BAR_ARCHIVE_BYTES,
                        tempDir,
                        ThemeZip.shouldDeflate(targetName),
                    )
                }
                if (!ok) {
                    writtenLower.remove(norm)
                    throw IllegalStateException("合成结果超出 vivo 240 MiB 体积上限，请取消部分模块或精简图标后重试")
                }
                counters.mergedEntries++
                appliedModules += ItzModule.STATUS_BAR
            }
        } finally {
            srcTmp.delete()
            baseTmp.delete()
            mergedTmp.delete()
        }
    }

    private fun findZipEntryIgnoreCase(zip: ZipFile, name: String): ZipEntry? {
        val target = ItzEntryClassifier.normalize(name)
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory) continue
            if (ItzEntryClassifier.normalize(cleanEntryPath(entry.name)) == target) {
                return entry
            }
        }
        return null
    }

    private fun createTempZipFile(prefix: String, tempDir: File?): File {
        return if (tempDir != null && tempDir.isDirectory) {
            File.createTempFile(prefix, ".zip", tempDir)
        } else {
            File.createTempFile(prefix, ".zip")
        }
    }

    private fun mergeStandaloneIconsZipIntoOutput(
        zSource: ZipFile,
        iconsZipEntry: ZipEntry,
        zOut: ThemeZip,
        parentDir: File?,
        options: ItzMergeOptions,
        installedLower: Set<String>?,
        writtenLower: MutableSet<String>,
        counters: IconWriteCounters,
        appliedModules: MutableSet<ItzModule>,
        overrideCloneBadge: Boolean,
    ) {
        val standaloneTmp = createTempZipFile("itz-iconszip-", parentDir)
        try {
            val copied = ItzInspector.copyZipEntryToFile(
                zip = zSource,
                entry = iconsZipEntry,
                target = standaloneTmp,
                maxBytes = minOf(MAX_STANDALONE_ICONS_ZIP_BYTES, (MAX_TOTAL_UNCOMPRESSED_BYTES - counters.totalReadBytes).coerceAtLeast(0L)),
                limitLabel = "独立图标包 themeicon/icons.zip",
                onBytesRead = { delta ->
                    counters.totalReadBytes += delta
                    if (counters.totalReadBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                        throw IllegalArgumentException("独立图标包解压总体积超出安全上限（512 MiB），已中止合成")
                    }
                },
            )
            if (!copied) {
                throw IllegalArgumentException("独立图标包 themeicon/icons.zip 为空，无法解包")
            }
            ItzInspector.checkCentralDirectorySecurity(standaloneTmp, "独立图标包 themeicon/icons.zip")?.let { err ->
                throw IllegalArgumentException(err)
            }
            val deferredNestedStyle = ArrayList<Pair<String, ZipEntry>>()
            ZipFile(standaloneTmp).use { iconsZip ->
                val entries = iconsZip.entries()
                var iconZipEntryCount = 0
                while (entries.hasMoreElements()) {
                    val info = entries.nextElement()
                    if (++iconZipEntryCount > MAX_TOTAL_ENTRIES) {
                        throw IllegalArgumentException("独立图标包条目数量超出上限（$MAX_TOTAL_ENTRIES）")
                    }
                    if (info.isDirectory) continue
                    if (!ItzInspector.isSafeZipPath(info.name)) {
                        throw IllegalArgumentException("独立图标包包含不安全路径：${info.name}")
                    }
                    val cleanName = cleanEntryPath(info.name)
                    if (cleanName.isEmpty()) continue
                    val promotedStylePath = ItzEntryClassifier.promoteStyle1IconPath(cleanName)
                        ?: ItzEntryClassifier.promoteStyle1LauncherPath(cleanName)
                    if (promotedStylePath != null) {
                        deferredNestedStyle += promotedStylePath to info
                        continue
                    }
                    val classified = ItzEntryClassifier.classify(cleanName)
                    if (classified.category != ItzEntryCategory.MODULE || classified.module != ItzModule.ICONS) continue
                    writeSourceModuleEntry(
                        zSource = iconsZip,
                        info = info,
                        targetName = cleanName,
                        module = ItzModule.ICONS,
                        zOut = zOut,
                        parentDir = parentDir,
                        options = options,
                        installedLower = installedLower,
                        writtenLower = writtenLower,
                        counters = counters,
                        appliedModules = appliedModules,
                        overrideCloneBadge = overrideCloneBadge,
                    )
                }
                for ((promotedPath, info) in deferredNestedStyle) {
                    writeSourceModuleEntry(
                        zSource = iconsZip,
                        info = info,
                        targetName = promotedPath,
                        module = ItzModule.ICONS,
                        zOut = zOut,
                        parentDir = parentDir,
                        options = options,
                        installedLower = installedLower,
                        writtenLower = writtenLower,
                        counters = counters,
                        appliedModules = appliedModules,
                        overrideCloneBadge = overrideCloneBadge,
                    )
                }
            }
        } catch (t: Throwable) {
            if (ItzInspector.isEncryptedZipError(t)) {
                throw IllegalArgumentException("独立图标包 themeicon/icons.zip 包含加密条目，无法解析", t)
            }
            throw t
        } finally {
            standaloneTmp.delete()
        }
    }

    private fun scanSource(zSource: ZipFile, options: ItzMergeOptions, tempDir: File?): SourceScanSummary {
        val sourceModules = LinkedHashSet<ItzModule>()
        var sourceHasPreview = false
        var sourceSystemUiEntry: ZipEntry? = null
        var sourceStandaloneIconsZipEntry: ZipEntry? = null
        val en = zSource.entries()
        var count = 0
        while (en.hasMoreElements()) {
            val info = en.nextElement()
            if (++count > MAX_TOTAL_ENTRIES) {
                throw IllegalArgumentException("源主题条目数量超出上限（$MAX_TOTAL_ENTRIES）")
            }
            if (info.isDirectory) continue
            val name = info.name
            if (!ItzInspector.isSafeZipPath(name)) {
                throw IllegalArgumentException("源主题包含不安全路径：$name")
            }
            val norm = ItzEntryClassifier.normalize(cleanEntryPath(name))
            if (norm == ItzInspector.STANDALONE_ICONS_ZIP_ENTRY && sourceStandaloneIconsZipEntry == null) {
                sourceStandaloneIconsZipEntry = info
                sourceModules += ItzModule.ICONS
            }
            if (ItzEntryClassifier.isStyle1IconEntry(name) || ItzEntryClassifier.promoteStyle1LauncherPath(name) != null) {
                sourceModules += ItzModule.ICONS
            }
            val classified = ItzEntryClassifier.classify(name)
            if (classified.category == ItzEntryCategory.MODULE && classified.module != null) {
                sourceModules += classified.module
            }
            if (norm == ItzStatusBarMerger.SYSTEM_UI_ENTRY && sourceSystemUiEntry == null) {
                sourceSystemUiEntry = info
                if (ItzStatusBarMerger.hasStatusBarContent(zSource, info, tempDir)) {
                    sourceModules += ItzModule.STATUS_BAR
                }
            }
            if (ItzEntryClassifier.isPreviewEntry(name)) {
                sourceHasPreview = true
            }
        }
        val activeSourceModules = options.effectiveModules(sourceModules)
        return SourceScanSummary(
            activeSourceModules = activeSourceModules,
            sourceHasPreview = sourceHasPreview,
            sourceSystemUiEntry = sourceSystemUiEntry,
            sourceStandaloneIconsZipEntry = sourceStandaloneIconsZipEntry,
        )
    }

    private fun canAcceptIconEntry(
        name: String,
        isDynamic: Boolean,
        isStaticPng: Boolean,
        options: ItzMergeOptions,
        installedLower: Set<String>?,
        counters: IconWriteCounters,
    ): Boolean {
        if (isDynamic && !options.includeDynamicIcons) {
            counters.skippedDynamic++
            return false
        }
        if (installedLower != null && (isDynamic || isStaticPng)) {
            if (!ItzEntryClassifier.matchesInstalledPackageExpanded(name, installedLower)) {
                if (isStaticPng) counters.skippedIcons++
                if (isDynamic) counters.skippedDynamic++
                return false
            }
        }
        if (isStaticPng && (counters.hitIconLimit || counters.includedIcons >= MAX_STATIC_ICONS)) {
            counters.hitIconLimit = true
            counters.skippedIcons++
            return false
        }
        return true
    }

    private fun injectStandardTransparentBackdrops(
        zOut: ThemeZip,
        writtenLower: MutableSet<String>,
    ) {
        for (entry in ItzEntryClassifier.STANDARD_BACKDROP_ENTRIES) {
            val norm = ItzEntryClassifier.normalize(entry)
            if (writtenLower.add(norm)) {
                zOut.putBytes(entry, TRANSPARENT_BACKDROP_PNG, false)
            }
        }
    }

    /**
     * Generates a pure-JDK 168x168 RGBA PNG: transparent canvas with an opaque black (0,0,0,255)
     * rounded square inset at (15,15)-(153,153) (~82.1% fill) matching OriginOS 7 stock icon_mask.png.
     */
    private fun generateFallbackIconMaskPng(): ByteArray {
        val size = 168
        val minCoord = 15.0
        val maxCoord = 153.0
        val radius = 31.0
        val raw = ByteArray(size * (1 + size * 4))
        var pos = 0
        for (y in 0 until size) {
            raw[pos++] = 0 // filter: None
            val py = y + 0.5
            for (x in 0 until size) {
                val px = x + 0.5
                val alpha = roundedRectAlpha(px, py, minCoord, maxCoord, radius)
                raw[pos++] = 0
                raw[pos++] = 0
                raw[pos++] = 0
                raw[pos++] = alpha.toByte()
            }
        }
        return encodeRgbaPng(size, size, raw)
    }

    private fun generateTransparentPng(size: Int = 168): ByteArray {
        val raw = ByteArray(size * (1 + size * 4))
        return encodeRgbaPng(size, size, raw)
    }

    private fun encodeRgbaPng(width: Int, height: Int, rawScanlines: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(rawScanlines)
        deflater.finish()
        val idatStream = ByteArrayOutputStream()
        val temp = ByteArray(4096)
        while (!deflater.finished()) {
            val count = deflater.deflate(temp)
            if (count > 0) idatStream.write(temp, 0, count)
        }
        deflater.end()

        val ihdr = ByteBuffer.allocate(13).apply {
            putInt(width)
            putInt(height)
            put(8) // bit depth
            put(6) // RGBA
            put(0) // compression
            put(0) // filter
            put(0) // interlace
        }.array()

        val png = ByteArrayOutputStream()
        png.write(PNG_SIGNATURE)
        writePngChunk(png, "IHDR", ihdr)
        writePngChunk(png, "IDAT", idatStream.toByteArray())
        writePngChunk(png, "IEND", ByteArray(0))
        return png.toByteArray()
    }

    private fun roundedRectAlpha(x: Double, y: Double, min: Double, max: Double, r: Double): Int {
        if (x < min || x > max || y < min || y > max) return 0
        val innerMin = min + r
        val innerMax = max - r
        val cx = when {
            x < innerMin -> innerMin
            x > innerMax -> innerMax
            else -> return 255
        }
        val cy = when {
            y < innerMin -> innerMin
            y > innerMax -> innerMax
            else -> return 255
        }
        val dx = x - cx
        val dy = y - cy
        return if (dx * dx + dy * dy <= r * r) 255 else 0
    }

    /**
     * Verifies BBKTheme `y3.java:parseResItzFile` invariants before overwriting a placeholder:
     * - valid ZIP containing `description.xml`
     * - first matching type-sniff prefix is `icons/` (type == 1)
     * - when [baseTemplate] is provided, `MD5(description.xml)` and (if present in base) `MD5(vivo)`
     *   match [baseTemplate] byte-for-byte so iTheme will not delete the theme file on scan.
     */
    fun verifyBBKThemeCompliance(mergedFile: File, baseTemplate: File? = null): String? {
        if (!mergedFile.exists() || !mergedFile.isFile || mergedFile.length() <= 0L) {
            return "合成主题文件不存在或为空"
        }
        return try {
            ZipFile(mergedFile).use { merged ->
                if (merged.getEntry("description.xml") == null) {
                    return "缺少 description.xml，i主题会直接删除该文件"
                }
                var firstSniffedType = 0
                var hasIconsEntry = false
                val entries = merged.entries()
                var count = 0
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (++count > MAX_TOTAL_ENTRIES) {
                        return "主题包条目数量超出上限（$MAX_TOTAL_ENTRIES）"
                    }
                    if (!ItzInspector.isSafeZipPath(name)) {
                        return "检测到不安全路径：$name"
                    }
                    if (name.startsWith("icons/")) {
                        hasIconsEntry = true
                    }
                    if (firstSniffedType == 0) {
                        firstSniffedType = when {
                            name.startsWith("icons/") -> 1
                            name.startsWith("fonts/") -> 4
                            name.startsWith("lockscreen/") -> 5
                            name.startsWith("desktop/") -> 3
                            name.startsWith("livewallpaper/") -> 2
                            name.startsWith("screenclock/") -> 7
                            name.startsWith("inputmethod/") -> 12
                            name.startsWith("behavior") -> 13
                            !name.startsWith("preview/") && name.startsWith("videoringtone/") -> 14
                            name.startsWith("widget/") -> 16
                            else -> 0
                        }
                    }
                }
                if (firstSniffedType != 1) {
                    return if (!hasIconsEntry) {
                        "缺少 icons/ 目录标识（i主题识别类型为 $firstSniffedType 而非 1，扫描会直接删除主题）"
                    } else {
                        "ZIP 条目顺序异常（i主题识别类型为 $firstSniffedType 而非 1，可能导致主题丢失）"
                    }
                }
                if (baseTemplate != null) {
                    ZipFile(baseTemplate).use { base ->
                        val baseDesc = entryMd5(base, "description.xml")
                        val mergedDesc = entryMd5(merged, "description.xml")
                        if (baseDesc != null && baseDesc != mergedDesc) {
                            return "description.xml 校验摘要与占位主题不一致"
                        }
                        val baseVivo = entryMd5(base, BASE_VIVO_ENTRY)
                        val mergedVivo = entryMd5(merged, BASE_VIVO_ENTRY)
                        if (baseVivo != mergedVivo) {
                            return if (baseVivo == null) {
                                "占位主题不含 vivo 校验文件，合并包不得写入源主题的 vivo（否则 i主题扫描会直接删除）"
                            } else {
                                "vivo 校验摘要与占位主题不一致"
                            }
                        }
                    }
                }
                null
            }
        } catch (t: Throwable) {
            "主题包无法通过 ZIP 校验：${t.message ?: t.javaClass.simpleName}"
        }
    }

    private fun entryMd5(zip: ZipFile, entryName: String, maxBytes: Long = MAX_MERGED_ENTRY_BYTES): String? {
        val entry = zip.getEntry(entryName) ?: return null
        if (entry.size > maxBytes) {
            throw IllegalArgumentException("校验条目 $entryName 体积超出上限")
        }
        val md = MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        var total = 0L
        zip.getInputStream(entry).use { stream ->
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                if (n == 0) continue
                total += n
                if (total > maxBytes) {
                    throw IllegalArgumentException("校验条目 $entryName 解压体积超出上限")
                }
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        out.write(ByteBuffer.allocate(4).putInt(data.size).array())
        out.write(typeBytes)
        out.write(data)
        out.write(ByteBuffer.allocate(4).putInt(crc.value.toInt()).array())
    }
}
