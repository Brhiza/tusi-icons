package com.alice.toast.assistant.itz

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource

data class ItzMetadata(
    val id: String = "",
    val title: String = "",
    val author: String = "",
    val designer: String = "",
    val version: String = "",
    val edition: String = "",
    val sysRomVer: String = "",
)

enum class ItzIssueSeverity { INFO, WARNING, ERROR }

data class ItzIssue(
    val severity: ItzIssueSeverity,
    val message: String,
)

data class ItzReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val meta: ItzMetadata,
    val iconCount: Int,
    val iconSizePx: Int?,
    val hasLauncher: Boolean,
    val hasWallpaper: Boolean,
    val hasFonts: Boolean,
    val npTcViolations: List<String>,
    val previewEntries: List<String>,
    val isStandaloneIconPack: Boolean = false,
    val issues: List<ItzIssue>,
    val modules: Set<ItzModule> = emptySet(),
    val hasDynamicIcons: Boolean = false,
    val hasStatusBarIcons: Boolean = false,
    val hasDarkIcons: Boolean = false,
    val hasStyleIcons: Boolean = false,
) {
    val hasFatalError: Boolean get() = issues.any { it.severity == ItzIssueSeverity.ERROR }
    val hasLockscreen: Boolean get() = ItzModule.LOCKSCREEN in modules
    val hasSystemModules: Boolean get() = ItzModule.SYSTEM_UI in modules
    val isFullTheme: Boolean
        get() = modules.any {
            it == ItzModule.LOCKSCREEN ||
                it == ItzModule.SYSTEM_UI ||
                it == ItzModule.LAUNCHER ||
                it == ItzModule.FONTS
        }
    val displayTitle: String get() = meta.title.ifBlank { fileName.removeSuffix(".itz") }
    val sizeSpecLabel: String
        get() = when (iconSizePx) {
            240 -> "240 px"
            320 -> "320 px"
            192 -> "192 px 兼容"
            null -> "未知尺寸"
            else -> "$iconSizePx px"
        }
}

object ItzInspector {
    internal const val STANDALONE_ICONS_ZIP_ENTRY = "themeicon/icons.zip"
    private const val MAX_ENTRY_BYTES = 80L * 1024 * 1024
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 512L * 1024 * 1024
    private const val MAX_PREVIEW_BYTES = 12L * 1024 * 1024
    private const val MAX_TOTAL_ENTRIES = 12_000
    private const val MAX_ICON_SIZE_SAMPLES = 5
    private const val MAX_NESTED_ZIP_BYTES = 64L * 1024 * 1024
    private const val MAX_STANDALONE_ICONS_ZIP_BYTES = 160L * 1024 * 1024
    private const val MAX_NESTED_ENTRY_BYTES = 4 * 1024 * 1024
    private const val MAX_NESTED_ENTRIES = 20_000
    private const val MAX_ICONSIZE_XML_BYTES = 256 * 1024
    private const val MAX_CENTRAL_DIR_SCAN_BYTES = 8 * 1024 * 1024
    private val NESTED_NPTC_SCAN_ENTRIES = setOf(ItzStatusBarMerger.SYSTEM_UI_ENTRY, "com.bbk.launcher2")
    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private class ByteBudget(private val limitBytes: Long = MAX_TOTAL_UNCOMPRESSED_BYTES) {
        private var consumed = 0L

        fun consume(delta: Long, label: String = "主题包") {
            if (delta <= 0L) return
            if (delta > limitBytes - consumed) {
                throw IllegalArgumentException("${label}解压总体积超出安全上限（${limitBytes / (1024 * 1024)} MiB）")
            }
            consumed += delta
        }

        fun remaining(): Long = (limitBytes - consumed).coerceAtLeast(0L)
    }

    fun inspect(file: File): ItzReport {
        val issues = mutableListOf<ItzIssue>()
        if (!file.exists() || !file.isFile) {
            return ItzReport(
                fileName = file.name,
                fileSizeBytes = 0L,
                meta = ItzMetadata(),
                iconCount = 0,
                iconSizePx = null,
                hasLauncher = false,
                hasWallpaper = false,
                hasFonts = false,
                npTcViolations = emptyList(),
                previewEntries = emptyList(),
                isStandaloneIconPack = false,
                issues = listOf(ItzIssue(ItzIssueSeverity.ERROR, "文件不存在或无法读取")),
            )
        }

        var meta = ItzMetadata()
        var iconCount = 0
        val sampledIconWidths = mutableListOf<Int>()
        var hasLauncher = false
        var hasFonts = false
        var isStandaloneIconPack = false
        var hasDescription = false
        var hasNestedStyle = false
        var hasDynamicIcons = false
        var hasStatusBarIcons = false
        var hasDarkIcons = false
        var hasStyleIcons = false
        val seenStaticIconPaths = HashSet<String>()
        val seenEntryPathsLower = HashSet<String>()
        val duplicateEntryNames = mutableListOf<String>()
        val parsedNestedEntries = HashSet<String>()
        var parsedStandaloneIconsZip = false
        val budget = ByteBudget()
        val modules = LinkedHashSet<ItzModule>()
        val npTcViolations = mutableListOf<String>()
        val previewEntries = mutableListOf<String>()
        var hasRootIconSizeXml = false
        var iconSizeWarning: String? = null
        var styleIconSizeWarning: String? = null
        var standaloneIconSizeWarning: String? = null
        var standaloneStyleIconSizeWarning: String? = null

        checkCentralDirectorySecurity(file)?.let { secErr ->
            return errorReport(file, secErr)
        }

        try {
            ZipFile(file).use { zip ->
                val writableTempDir = file.parentFile?.takeIf { it.isDirectory && it.canWrite() }
                val entries = zip.entries()
                var seen = 0
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    seen++
                    if (seen > MAX_TOTAL_ENTRIES) {
                        issues += ItzIssue(ItzIssueSeverity.ERROR, "压缩包条目数量异常（超过 $MAX_TOTAL_ENTRIES 项）")
                        break
                    }
                    val name = entry.name
                    if (!isSafeZipPath(name)) {
                        issues += ItzIssue(ItzIssueSeverity.ERROR, "检测到不安全路径：$name")
                        break
                    }
                    if (entry.isDirectory) continue
                    if (entry.size > MAX_ENTRY_BYTES) {
                        issues += ItzIssue(ItzIssueSeverity.ERROR, "单个资源体积超限：$name")
                        break
                    }

                    val lower = ItzEntryClassifier.normalize(name).trimStart('/')
                    if (!seenEntryPathsLower.add(lower)) {
                        duplicateEntryNames += name
                    }
                    val classified = ItzEntryClassifier.classify(name)
                    if (classified.category == ItzEntryCategory.MODULE && classified.module != null) {
                        modules += classified.module
                    }
                    val promotedStyleIcon = ItzEntryClassifier.promoteStyle1IconPath(name)
                    if (promotedStyleIcon != null) {
                        hasStyleIcons = true
                        modules += ItzModule.ICONS
                    }
                    val promotedStyleLauncher = ItzEntryClassifier.promoteStyle1LauncherPath(name)
                    if (promotedStyleLauncher != null) {
                        hasLauncher = true
                        modules += ItzModule.ICONS
                    }
                    val effectiveIconPath = promotedStyleIcon ?: name
                    if (ItzEntryClassifier.isDynamicIconEntry(effectiveIconPath)) {
                        hasDynamicIcons = true
                    }
                    if (ItzEntryClassifier.isDarkIconEntry(name)) {
                        hasDarkIcons = true
                    }
                    when {
                        name == "description.xml" -> {
                            hasDescription = true
                            val bytes = readBounded(zip.getInputStream(entry), 512 * 1024, budget)
                            if (bytes != null) {
                                meta = parseDescriptionXml(bytes)
                            }
                        }
                        lower == STANDALONE_ICONS_ZIP_ENTRY -> {
                            isStandaloneIconPack = true
                            if (parsedStandaloneIconsZip) {
                                issues += ItzIssue(ItzIssueSeverity.WARNING, "检测到重复的 themeicon/icons.zip，仅解析首份")
                                continue
                            }
                            parsedStandaloneIconsZip = true
                            val standaloneTmp = createTempZipFile("itz-iconszip-", writableTempDir)
                            try {
                                val copied = copyZipEntryToFile(
                                    zip = zip,
                                    entry = entry,
                                    target = standaloneTmp,
                                    maxBytes = minOf(MAX_STANDALONE_ICONS_ZIP_BYTES, budget.remaining()),
                                    limitLabel = "独立图标包 themeicon/icons.zip",
                                    onBytesRead = { budget.consume(it, "独立图标包 themeicon/icons.zip") },
                                )
                                if (!copied) {
                                    return errorReport(file, "独立图标包 themeicon/icons.zip 为空，无法解析")
                                }
                                checkCentralDirectorySecurity(standaloneTmp, "独立图标包 themeicon/icons.zip")?.let { err ->
                                    return errorReport(file, err)
                                }
                                val innerError = inspectStandaloneIconsZip(
                                    iconsZipFile = standaloneTmp,
                                    seenStaticIconPaths = seenStaticIconPaths,
                                    sampledIconWidths = sampledIconWidths,
                                    modules = modules,
                                    npTcViolations = npTcViolations,
                                    budget = budget,
                                    onIconFound = { iconCount++ },
                                    onHasLauncher = { hasLauncher = true },
                                    onHasNestedStyle = { hasNestedStyle = true },
                                    onHasDynamicIcons = { hasDynamicIcons = true },
                                    onHasDarkIcons = { hasDarkIcons = true },
                                    onHasStyleIcons = { hasStyleIcons = true },
                                    onRootIconSizeWarning = { standaloneIconSizeWarning = it },
                                    onStyleIconSizeWarning = { standaloneStyleIconSizeWarning = it },
                                )
                                if (innerError != null) {
                                    return errorReport(file, innerError)
                                }
                                modules += ItzModule.ICONS
                            } catch (t: Throwable) {
                                val msg = when {
                                    isEncryptedZipError(t) -> "独立图标包 themeicon/icons.zip 包含加密条目，无法解析"
                                    t is IllegalArgumentException -> t.message ?: "独立图标包 themeicon/icons.zip 超出安全限制"
                                    else -> "独立图标包 themeicon/icons.zip 已损坏或无法解析：${t.message ?: t.javaClass.simpleName}"
                                }
                                return errorReport(file, msg)
                            } finally {
                                standaloneTmp.delete()
                            }
                        }
                        ItzEntryClassifier.isStaticIconFile(effectiveIconPath) -> {
                            val normIcon = ItzEntryClassifier.normalize(effectiveIconPath)
                            if (seenStaticIconPaths.add(normIcon)) {
                                iconCount++
                            }
                            if (sampledIconWidths.size < MAX_ICON_SIZE_SAMPLES) {
                                val header = readHeaderBytes(zip.getInputStream(entry), 24, budget)
                                readPngWidth(header)?.let { sampledIconWidths += it }
                            }
                        }
                        lower in NESTED_NPTC_SCAN_ENTRIES -> {
                            if (!parsedNestedEntries.add(lower)) {
                                issues += ItzIssue(ItzIssueSeverity.WARNING, "检测到重复的嵌套包 $name，仅解析首份")
                                continue
                            }
                            val nestedTmp = createTempZipFile("itz-nested-", writableTempDir)
                            try {
                                val copied = copyZipEntryToFile(
                                    zip = zip,
                                    entry = entry,
                                    target = nestedTmp,
                                    maxBytes = minOf(MAX_NESTED_ZIP_BYTES, budget.remaining()),
                                    limitLabel = "嵌套包 $name",
                                    onBytesRead = { budget.consume(it, "嵌套包 $name") },
                                )
                                if (copied) {
                                    if (lower == ItzStatusBarMerger.SYSTEM_UI_ENTRY &&
                                        ItzStatusBarMerger.hasStatusBarContent(nestedTmp)
                                    ) {
                                        hasStatusBarIcons = true
                                        modules += ItzModule.STATUS_BAR
                                    }
                                    scanNestedNpTcViolations(nestedTmp, lower, npTcViolations, budget)
                                }
                            } catch (t: Throwable) {
                                when {
                                    isEncryptedZipError(t) -> throw t
                                    t is IllegalArgumentException -> return errorReport(file, t.message ?: "嵌套包 $name 超出安全限制")
                                    else -> throw t
                                }
                            } finally {
                                nestedTmp.delete()
                            }
                        }
                        lower == "launcher/iconsize.xml" -> {
                            hasLauncher = true
                            hasRootIconSizeXml = true
                            iconSizeWarning = validateIconSizeXml(zip, entry, budget)
                        }
                        lower == "style/1/launcher/iconsize.xml" -> {
                            hasLauncher = true
                            hasNestedStyle = true
                            styleIconSizeWarning = validateIconSizeXml(zip, entry, budget)
                        }
                        lower.startsWith("launcher/") -> hasLauncher = true
                        lower.startsWith("fonts/") || lower.startsWith("font/") -> hasFonts = true
                        lower.startsWith("style/") -> hasNestedStyle = true
                        lower.startsWith("preview/") && (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")) -> {
                            previewEntries += name
                        }
                        name.equals("thumbnail.png", ignoreCase = true) -> {
                            previewEntries.add(0, name)
                        }
                    }

                    if (lower.endsWith(".9.png")) {
                        val bytes = readBounded(zip.getInputStream(entry), 4 * 1024 * 1024, budget)
                        if (bytes != null && hasBinaryNpTcChunk(bytes)) {
                            npTcViolations += name
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            val message = when {
                isEncryptedZipError(t) -> "主题包包含加密条目，无法解析"
                t is IllegalArgumentException -> t.message ?: "主题包超出安全限制"
                else -> "压缩包损坏或不是有效 .itz 文件：${t.message ?: t.javaClass.simpleName}"
            }
            return errorReport(file, message)
        }

        val hasWallpaper = ItzModule.HOME_WALLPAPER in modules || ItzModule.LOCK_WALLPAPER in modules
        val isFullTheme = modules.any {
            it == ItzModule.LOCKSCREEN ||
                it == ItzModule.SYSTEM_UI ||
                it == ItzModule.LAUNCHER ||
                it == ItzModule.FONTS
        }
        if (isStandaloneIconPack) {
            issues += ItzIssue(ItzIssueSeverity.INFO, "检测到 vivo 独立图标包（themeicon/icons.zip），应用或导出时将自动解包并合入主题占位")
        }
        if (!hasDescription && !isStandaloneIconPack) {
            issues += ItzIssue(ItzIssueSeverity.WARNING, "缺少 description.xml，部分 i主题版本可能无法识别")
        }
        if (iconCount == 0 && !isStandaloneIconPack && !isFullTheme) {
            issues += ItzIssue(ItzIssueSeverity.WARNING, "未检测到 icons/ 下的应用图标")
        }
        if (iconCount > 2000) {
            issues += ItzIssue(ItzIssueSeverity.INFO, "超过 2000 枚图标，写入时将自动按本机已装应用精简")
        }
        if (hasFonts) {
            issues += ItzIssue(ItzIssueSeverity.WARNING, "包含 fonts/ 字体目录，应用前请留意系统字体兼容性")
        }
        if (hasStyleIcons) {
            issues += ItzIssue(ItzIssueSeverity.INFO, "检测到 style/1/icons/ 目录，合并时会自动规范化提升至 icons/ 并清理遗留 style/")
        } else if (hasNestedStyle) {
            issues += ItzIssue(ItzIssueSeverity.INFO, "包含 Style/ 子目录，与底包合并时会自动清理冲突项")
        }
        if (npTcViolations.isNotEmpty()) {
            val sample = npTcViolations.take(3).joinToString("、")
            issues += ItzIssue(ItzIssueSeverity.WARNING, "检测到二进制 npTc 点九图（${npTcViolations.size} 处：$sample），可能导致 OriginOS 主题失效")
        }
        val effectiveIconSizeWarning = when {
            hasRootIconSizeXml -> iconSizeWarning
            styleIconSizeWarning != null -> styleIconSizeWarning
            standaloneIconSizeWarning != null -> standaloneIconSizeWarning
            else -> standaloneStyleIconSizeWarning
        }
        if (effectiveIconSizeWarning != null) {
            issues += ItzIssue(ItzIssueSeverity.WARNING, effectiveIconSizeWarning)
        }
        if (duplicateEntryNames.isNotEmpty()) {
            val sample = duplicateEntryNames.take(3).joinToString("、")
            issues += ItzIssue(ItzIssueSeverity.WARNING, "检测到忽略大小写重复的文件路径（${duplicateEntryNames.size} 处：$sample），可能导致资源相互覆盖")
        }

        val iconSizePx = sampledIconWidths
            .groupingBy { it }
            .eachCount()
            .maxWithOrNull(compareBy<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
            ?.key

        return ItzReport(
            fileName = file.name,
            fileSizeBytes = file.length(),
            meta = meta,
            iconCount = iconCount,
            iconSizePx = iconSizePx,
            hasLauncher = hasLauncher,
            hasWallpaper = hasWallpaper,
            hasFonts = hasFonts,
            npTcViolations = npTcViolations,
            previewEntries = previewEntries.sortedWith(
                compareBy<String> { !it.equals("thumbnail.png", ignoreCase = true) }
                    .thenBy { it }
            ),
            isStandaloneIconPack = isStandaloneIconPack,
            issues = issues,
            modules = modules.toSet(),
            hasDynamicIcons = hasDynamicIcons,
            hasStatusBarIcons = hasStatusBarIcons,
            hasDarkIcons = hasDarkIcons,
            hasStyleIcons = hasStyleIcons,
        )
    }

    /** Extracts the best preview image to [outFile] if available. */
    fun extractPreview(
        itzFile: File,
        previewEntry: String,
        outFile: File,
        maxBytes: Long = MAX_PREVIEW_BYTES,
    ): Boolean {
        if (!isSafeZipPath(previewEntry) || maxBytes <= 0L) return false
        var completed = false
        return try {
            ZipFile(itzFile).use { zip ->
                val entry = zip.getEntry(previewEntry) ?: return false
                if (entry.isDirectory || entry.size > maxBytes) return false
                outFile.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(outFile, false).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            if (n == 0) continue
                            total += n
                            if (total > maxBytes) {
                                return false
                            }
                            output.write(buffer, 0, n)
                        }
                        output.flush()
                    }
                }
                completed = true
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            if (!completed && outFile.exists()) {
                outFile.delete()
            }
        }
    }

    internal fun isSafeZipPath(name: String): Boolean =
        com.alice.tusi.deploy.ZipSecurity.isSafeZipPath(name)

    internal fun readPngWidth(bytes: ByteArray): Int? {
        if (bytes.size < 24) return null
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[i] != PNG_SIGNATURE[i]) return null
        }
        // First chunk after signature is IHDR (len 13): bytes 12..15 == "IHDR", 16..19 == width
        val type = String(bytes, 12, 4, Charsets.US_ASCII)
        if (type != "IHDR") return null
        val w = ByteBuffer.wrap(bytes, 16, 4).int
        return if (w in 1..16384) w else null
    }

    internal fun hasBinaryNpTcChunk(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[i] != PNG_SIGNATURE[i]) return false
        }
        var offset = 8
        while (offset + 8 <= bytes.size) {
            val length = ByteBuffer.wrap(bytes, offset, 4).int
            if (length < 0 || offset + 12L + length > bytes.size) return false
            val chunkType = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            if (chunkType == "npTc") return true
            if (chunkType == "IEND") return false
            offset += 12 + length
        }
        return false
    }

    private fun readHeaderBytes(input: InputStream, count: Int, budget: ByteBudget? = null): ByteArray = input.use { stream ->
        val buffer = ByteArray(count)
        var pos = 0
        while (pos < count) {
            val n = stream.read(buffer, pos, count - pos)
            if (n < 0) break
            if (n == 0) continue
            budget?.consume(n.toLong())
            pos += n
        }
        if (pos == count) buffer else buffer.copyOf(pos)
    }

    private fun readBounded(input: InputStream, maxBytes: Int, budget: ByteBudget? = null): ByteArray? = input.use { stream ->
        val out = ArrayList<ByteArray>()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            if (n == 0) continue
            budget?.consume(n.toLong())
            total += n
            if (total > maxBytes) return@use null
            out += buf.copyOf(n)
        }
        val result = ByteArray(total)
        var pos = 0
        for (chunk in out) {
            System.arraycopy(chunk, 0, result, pos, chunk.size)
            pos += chunk.size
        }
        result
    }

    private fun errorReport(file: File, message: String): ItzReport = ItzReport(
        fileName = file.name,
        fileSizeBytes = file.length(),
        meta = ItzMetadata(),
        iconCount = 0,
        iconSizePx = null,
        hasLauncher = false,
        hasWallpaper = false,
        hasFonts = false,
        npTcViolations = emptyList(),
        previewEntries = emptyList(),
        isStandaloneIconPack = false,
        issues = listOf(ItzIssue(ItzIssueSeverity.ERROR, message)),
    )

    internal fun copyZipEntryToFile(
        zip: ZipFile,
        entry: ZipEntry,
        target: File,
        maxBytes: Long,
        limitLabel: String,
        onBytesRead: ((Long) -> Unit)? = null,
    ): Boolean {
        if (entry.isDirectory) return false
        if (entry.size > maxBytes) {
            throw IllegalArgumentException("$limitLabel 超出 ${maxBytes / (1024 * 1024)} MiB 体积上限")
        }
        var succeeded = false
        try {
            zip.getInputStream(entry).use { input ->
                FileOutputStream(target, false).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n == 0) continue
                        onBytesRead?.invoke(n.toLong())
                        total += n
                        if (total > maxBytes) {
                            throw IllegalArgumentException("$limitLabel 超出 ${maxBytes / (1024 * 1024)} MiB 体积上限")
                        }
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            }
            succeeded = true
            return target.length() > 0L
        } finally {
            if (!succeeded && target.exists()) {
                target.delete()
            }
        }
    }

    private fun inspectStandaloneIconsZip(
        iconsZipFile: File,
        seenStaticIconPaths: MutableSet<String>,
        sampledIconWidths: MutableList<Int>,
        modules: MutableSet<ItzModule>,
        npTcViolations: MutableList<String>,
        budget: ByteBudget,
        onIconFound: () -> Unit,
        onHasLauncher: () -> Unit,
        onHasNestedStyle: () -> Unit,
        onHasDynamicIcons: () -> Unit,
        onHasDarkIcons: () -> Unit,
        onHasStyleIcons: () -> Unit,
        onRootIconSizeWarning: (String?) -> Unit,
        onStyleIconSizeWarning: (String?) -> Unit,
    ): String? {
        ZipFile(iconsZipFile).use { iconsZip ->
            var seen = 0
            val entries = iconsZip.entries()
            while (entries.hasMoreElements()) {
                val inner = entries.nextElement()
                if (++seen > MAX_TOTAL_ENTRIES) {
                    return "独立图标包 themeicon/icons.zip 条目数量异常（超过 $MAX_TOTAL_ENTRIES 项）"
                }
                val innerName = inner.name
                if (!isSafeZipPath(innerName)) {
                    return "独立图标包 themeicon/icons.zip 包含不安全路径：$innerName"
                }
                if (inner.isDirectory) continue
                if (inner.size > MAX_ENTRY_BYTES) {
                    return "独立图标包 themeicon/icons.zip 单个资源体积超限：$innerName"
                }
                val innerLower = ItzEntryClassifier.normalize(innerName).trimStart('/')
                val promotedStyleIcon = ItzEntryClassifier.promoteStyle1IconPath(innerName)
                if (promotedStyleIcon != null) {
                    onHasStyleIcons()
                    modules += ItzModule.ICONS
                }
                val promotedStyleLauncher = ItzEntryClassifier.promoteStyle1LauncherPath(innerName)
                if (promotedStyleLauncher != null) {
                    onHasLauncher()
                    modules += ItzModule.ICONS
                }
                val effectivePath = promotedStyleIcon ?: innerName
                if (ItzEntryClassifier.isDynamicIconEntry(effectivePath)) {
                    onHasDynamicIcons()
                }
                if (ItzEntryClassifier.isDarkIconEntry(innerName)) {
                    onHasDarkIcons()
                }
                when {
                    ItzEntryClassifier.isStaticIconFile(effectivePath) -> {
                        val normIcon = ItzEntryClassifier.normalize(effectivePath)
                        if (seenStaticIconPaths.add(normIcon)) {
                            onIconFound()
                        }
                        if (sampledIconWidths.size < MAX_ICON_SIZE_SAMPLES) {
                            val header = readHeaderBytes(iconsZip.getInputStream(inner), 24, budget)
                            readPngWidth(header)?.let { sampledIconWidths += it }
                        }
                    }
                    innerLower == "launcher/iconsize.xml" -> {
                        onHasLauncher()
                        onRootIconSizeWarning(validateIconSizeXml(iconsZip, inner, budget))
                    }
                    innerLower == "style/1/launcher/iconsize.xml" -> {
                        onHasLauncher()
                        onHasNestedStyle()
                        onStyleIconSizeWarning(validateIconSizeXml(iconsZip, inner, budget))
                    }
                    innerLower.startsWith("launcher/") -> onHasLauncher()
                    innerLower.startsWith("style/") -> onHasNestedStyle()
                }
                if (innerLower.endsWith(".9.png") && inner.size <= MAX_NESTED_ENTRY_BYTES) {
                    val bytes = readBounded(iconsZip.getInputStream(inner), MAX_NESTED_ENTRY_BYTES, budget)
                    if (bytes != null && hasBinaryNpTcChunk(bytes)) {
                        val cleanInner = innerName.replace('\\', '/').trimStart('/')
                        npTcViolations += "$STANDALONE_ICONS_ZIP_ENTRY/$cleanInner"
                    }
                }
            }
        }
        return null
    }

    internal fun isEncryptedZipError(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is ZipException && cur.message?.contains("encrypt", ignoreCase = true) == true) {
                return true
            }
            if (cur.message?.contains("encrypted", ignoreCase = true) == true) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    /**
     * Strictly checks ZIP End of Central Directory comment bounds (`eocdOffset + 22 + commentLen == searchLen`)
     * and Central Directory headers for GPBF bit 0 (encryption), ZIP64 markers, entry/size limits, or I/O errors.
     * Returns `null` if safe (or if the file is too short / has no valid EOCD so [ZipFile] reports corruption).
     */
    internal fun checkCentralDirectorySecurity(
        file: File,
        subject: String = "主题包",
        allowMissingEocd: Boolean = true,
    ): String? {
        return try {
            val fileLen = file.length()
            if (fileLen < 22L) return if (allowMissingEocd) null else "${subject}压缩包损坏"
            RandomAccessFile(file, "r").use { raf ->
                val searchLen = minOf(fileLen, 65_557L).toInt()
                val tail = ByteArray(searchLen)
                raf.seek(fileLen - searchLen)
                raf.readFully(tail)
                val tailBuf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
                var eocdOffset = -1
                for (i in searchLen - 22 downTo 0) {
                    if (tail[i] == 0x50.toByte() &&
                        tail[i + 1] == 0x4B.toByte() &&
                        tail[i + 2] == 0x05.toByte() &&
                        tail[i + 3] == 0x06.toByte()
                    ) {
                        val commentLen = tailBuf.getShort(i + 20).toInt() and 0xFFFF
                        if (i + 22 + commentLen == searchLen) {
                            eocdOffset = i
                            break
                        }
                    }
                }
                if (eocdOffset < 0) return if (allowMissingEocd) null else "${subject}压缩包损坏"
                val diskNum = tailBuf.getShort(eocdOffset + 4).toInt() and 0xFFFF
                val cdStartDisk = tailBuf.getShort(eocdOffset + 6).toInt() and 0xFFFF
                val entriesOnDisk = tailBuf.getShort(eocdOffset + 8).toInt() and 0xFFFF
                val totalEntries = tailBuf.getShort(eocdOffset + 10).toInt() and 0xFFFF
                val cdSize = tailBuf.getInt(eocdOffset + 12).toLong() and 0xFFFFFFFFL
                val cdOffset = tailBuf.getInt(eocdOffset + 16).toLong() and 0xFFFFFFFFL
                if (diskNum != 0 || cdStartDisk != 0 ||
                    entriesOnDisk == 0xFFFF || totalEntries == 0xFFFF ||
                    cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL
                ) {
                    return "${subject}不支持 ZIP64 或分卷格式，无法安全校验"
                }
                if (totalEntries > MAX_TOTAL_ENTRIES) {
                    return "${subject}条目数量异常（超过 $MAX_TOTAL_ENTRIES 项）"
                }
                if (cdSize > MAX_CENTRAL_DIR_SCAN_BYTES) {
                    return "${subject}中央目录体积超出安全上限（8 MiB）"
                }
                val eocdFileOffset = fileLen - searchLen + eocdOffset
                if (cdSize == 0L) {
                    return if (totalEntries > 0) "${subject}中央目录异常" else null
                }
                if (cdOffset + cdSize > eocdFileOffset || cdOffset + cdSize > fileLen) {
                    return "${subject}中央目录边界异常"
                }
                val cd = ByteArray(cdSize.toInt())
                raf.seek(cdOffset)
                raf.readFully(cd)
                val cdBuf = ByteBuffer.wrap(cd).order(ByteOrder.LITTLE_ENDIAN)
                var pos = 0
                var count = 0
                while (pos < cd.size) {
                    if (pos + 46 > cd.size || cdBuf.getInt(pos) != 0x02014B50) {
                        return "${subject}中央目录结构异常"
                    }
                    if (++count > MAX_TOTAL_ENTRIES) {
                        return "${subject}条目数量异常（超过 $MAX_TOTAL_ENTRIES 项）"
                    }
                    val flags = cdBuf.getShort(pos + 8).toInt() and 0xFFFF
                    if ((flags and 0x0001) != 0) {
                        return "${subject}包含加密条目，无法解析"
                    }
                    val nameLen = cdBuf.getShort(pos + 28).toInt() and 0xFFFF
                    val extraLen = cdBuf.getShort(pos + 30).toInt() and 0xFFFF
                    val commentLen = cdBuf.getShort(pos + 32).toInt() and 0xFFFF
                    val nextPos = pos + 46 + nameLen + extraLen + commentLen
                    if (nextPos > cd.size) {
                        return "${subject}中央目录条目越界"
                    }
                    pos = nextPos
                }
                if (count != totalEntries) {
                    return "${subject}中央目录条目数不一致"
                }
                null
            }
        } catch (t: Throwable) {
            "${subject}中央目录校验失败：${t.message ?: t.javaClass.simpleName}"
        }
    }

    internal fun hasEncryptedCentralDirectoryEntry(file: File): Boolean {
        return checkCentralDirectorySecurity(file) != null
    }

    private fun scanNestedNpTcViolations(
        nestedZipFile: File,
        nestedLabel: String,
        violations: MutableList<String>,
        budget: ByteBudget,
    ) {
        checkCentralDirectorySecurity(nestedZipFile, "嵌套包 $nestedLabel")?.let { err ->
            if (err.contains("加密条目")) throw ZipException("encrypted ZIP entry not supported")
            throw IllegalArgumentException(err)
        }
        try {
            ZipFile(nestedZipFile).use { nested ->
                val entries = nested.entries()
                var count = 0
                while (entries.hasMoreElements()) {
                    val inner = entries.nextElement()
                    if (++count > MAX_NESTED_ENTRIES) {
                        throw IllegalArgumentException("嵌套包 $nestedLabel 条目数量异常（超过 $MAX_NESTED_ENTRIES 项）")
                    }
                    if (inner.isDirectory) continue
                    val innerName = inner.name
                    if (!isSafeZipPath(innerName)) continue
                    val innerLower = ItzEntryClassifier.normalize(innerName)
                    if (!innerLower.endsWith(".9.png")) continue
                    if (inner.size > MAX_NESTED_ENTRY_BYTES) continue
                    val bytes = readBounded(nested.getInputStream(inner), MAX_NESTED_ENTRY_BYTES, budget) ?: continue
                    if (hasBinaryNpTcChunk(bytes)) {
                        val cleanInner = innerName.replace('\\', '/').trimStart('/')
                        violations += "$nestedLabel/$cleanInner"
                    }
                }
            }
        } catch (t: Throwable) {
            if (isEncryptedZipError(t) || t is IllegalArgumentException) throw t
            // Ignore non-ZIP dummy nested blobs (e.g. minimal fixtures).
        }
    }

    private fun validateIconSizeXml(zip: ZipFile, entry: ZipEntry, budget: ByteBudget): String? {
        if (entry.size > MAX_ICONSIZE_XML_BYTES) {
            return "launcher/iconsize.xml 体积异常，已跳过校验"
        }
        val bytes = readBounded(zip.getInputStream(entry), MAX_ICONSIZE_XML_BYTES, budget)
            ?: return "launcher/iconsize.xml 体积异常，已跳过校验"
        return try {
            val doc = newSecureDocumentBuilder().parse(ByteArrayInputStream(stripUtf8Bom(bytes)))
            val root = doc.documentElement ?: return "launcher/iconsize.xml 图标宽高不一致或无效，可能导致桌面图标缩放异常"
            val widthText = findXmlDimValue(root, "width")
            val heightText = findXmlDimValue(root, "height")
            if (widthText == null && heightText == null) return null
            val width = widthText?.toIntOrNull()
            val height = heightText?.toIntOrNull()
            if (width == null || height == null || width <= 0 || height <= 0 || width != height) {
                "launcher/iconsize.xml 图标宽高不一致或无效，可能导致桌面图标缩放异常"
            } else {
                null
            }
        } catch (_: Throwable) {
            "launcher/iconsize.xml 解析失败，可能导致桌面图标缩放异常"
        }
    }

    private fun findXmlDimValue(root: org.w3c.dom.Element, key: String): String? {
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is org.w3c.dom.Element && node.tagName.equals(key, ignoreCase = true)) {
                return node.textContent?.trim().orEmpty()
            }
        }
        val attrs = root.attributes ?: return null
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i) ?: continue
            if (attr.nodeName.equals(key, ignoreCase = true)) {
                return attr.nodeValue?.trim().orEmpty()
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

    private fun newSecureDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isExpandEntityReferences = false
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
    }.newDocumentBuilder().apply {
        setEntityResolver(EntityResolver { _, _ -> InputSource(StringReader("")) })
    }

    internal fun stripUtf8Bom(bytes: ByteArray): ByteArray =
        com.alice.tusi.deploy.ZipSecurity.stripUtf8Bom(bytes)

    private fun parseDescriptionXml(bytes: ByteArray): ItzMetadata {
        return runCatching {
            val doc = newSecureDocumentBuilder().parse(ByteArrayInputStream(stripUtf8Bom(bytes)))
            fun textOf(tag: String): String {
                val nodes = doc.getElementsByTagName(tag)
                if (nodes.length == 0) return ""
                var zhFallback: String? = null
                var firstNonEmpty: String? = null
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) ?: continue
                    val text = node.textContent?.trim().orEmpty()
                    if (text.isEmpty()) continue
                    if (firstNonEmpty == null) firstNonEmpty = text
                    val locale = node.attributes?.getNamedItem("locale")?.nodeValue?.trim().orEmpty()
                    if (locale.equals("zh_CN", ignoreCase = true) || locale.equals("zh-CN", ignoreCase = true)) {
                        return text
                    }
                    if (zhFallback == null && locale.startsWith("zh", ignoreCase = true)) {
                        zhFallback = text
                    }
                }
                return zhFallback ?: firstNonEmpty.orEmpty()
            }
            ItzMetadata(
                id = textOf("id"),
                title = textOf("title"),
                author = textOf("author"),
                designer = textOf("designer"),
                version = textOf("version"),
                edition = textOf("edition"),
                sysRomVer = textOf("sysromver"),
            )
        }.getOrDefault(ItzMetadata())
    }
}
