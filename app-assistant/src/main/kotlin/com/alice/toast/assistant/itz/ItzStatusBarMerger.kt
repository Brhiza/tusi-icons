package com.alice.toast.assistant.itz

import iconkit.ThemeZip
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource

data class StatusBarMergeResult(
    val outputFile: File,
    val outputBytes: Long,
    val imageCount: Int,
    val valueKeyCount: Int,
)

object ItzStatusBarMerger {
    const val SYSTEM_UI_ENTRY = "com.android.systemui"
    private const val THEME_VALUES_ENTRY = "theme_values.xml"
    private const val THEME_VALUES_ROOT = "vivo_theme_values"
    private const val MAX_ARCHIVE_BYTES = 64L * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 16L * 1024 * 1024
    private const val MAX_XML_BYTES = 4 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
    private const val MAX_ENTRIES = 20_000

    fun isStatusBarImage(path: String): Boolean {
        val name = path.replace('\\', '/').substringAfterLast('/').lowercase(Locale.ROOT)
        if (!name.endsWith(".png")) return false
        return name.startsWith("vivo_battery_") ||
            name.startsWith("vivo_save_mode_battery_") ||
            name.startsWith("vivo_superx_battery_") ||
            name.startsWith("vivo_vertical_battery_") ||
            name.startsWith("vivo_wifi_") ||
            name.startsWith("vivo_double_wifi_") ||
            name.startsWith("vivo_triple_wifi_") ||
            name.startsWith("vivo_triple_merge_wifi_") ||
            name.startsWith("vivo_unavailable_wifi_") ||
            name.startsWith("vivo_digital_wifi_") ||
            name.startsWith("vivo_deputy_wifi_") ||
            name.startsWith("vivo_deputy_merge_wifi_") ||
            name.startsWith("vivo_vowifi") ||
            name.startsWith("vivo_signal_") ||
            name.startsWith("vivo_virtual_signal_") ||
            name.startsWith("stat_sys_") ||
            name.startsWith("vivo_stat_sys_") ||
            ((name.startsWith("ic_") || name.startsWith("vivo_ic_")) && name.contains("mobiledata"))
    }

    fun isStatusBarValueKey(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.startsWith("vivo_battery_") ||
            lower.startsWith("vivo_statusbar_battery_") ||
            lower.startsWith("vivo_status_bar_icon_size")
    }

    /**
     * Checks whether a nested `com.android.systemui` entry inside [outerZip] contains at least one
     * recognized status bar icon PNG or status bar `theme_values.xml` key. Uses a bounded temp file
     * so large System UI archives are never buffered completely in memory.
     */
    fun hasStatusBarContent(outerZip: ZipFile, systemUiEntry: ZipEntry, tempDir: File?): Boolean {
        if (systemUiEntry.isDirectory) return false
        val tmp = createTempFile("sb-probe-", tempDir)
        return try {
            val copied = copyEntryToFile(outerZip, systemUiEntry, tmp, MAX_ARCHIVE_BYTES)
            if (!copied) return false
            hasStatusBarContent(tmp)
        } catch (_: Throwable) {
            false
        } finally {
            tmp.delete()
        }
    }

    fun hasStatusBarContent(systemUiZip: File): Boolean {
        if (!systemUiZip.exists() || !systemUiZip.isFile || systemUiZip.length() > MAX_ARCHIVE_BYTES) {
            return false
        }
        return runCatching {
            if (ItzInspector.checkCentralDirectorySecurity(systemUiZip, "状态栏资源") != null) {
                return@runCatching false
            }
            ZipFile(systemUiZip).use { zip ->
                var xmlEntry: ZipEntry? = null
                var count = 0
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (++count > MAX_ENTRIES) return@use false
                    if (!ItzInspector.isSafeZipPath(entry.name)) return@use false
                    if (entry.isDirectory) continue
                    if (isStatusBarImage(entry.name)) return@use true
                    if (entry.name.equals(THEME_VALUES_ENTRY, ignoreCase = true)) {
                        xmlEntry = entry
                    }
                }
                val valuesEntry = xmlEntry ?: return@use false
                val xmlBytes = zip.getInputStream(valuesEntry).use { readBounded(it, MAX_XML_BYTES, THEME_VALUES_ENTRY) }
                val root = parseThemeValues(xmlBytes)
                var child = root.firstChild
                while (child != null) {
                    if (child is Element && isStatusBarValueKey(child.getAttribute("name"))) {
                        return@use true
                    }
                    child = child.nextSibling
                }
                false
            }
        }.getOrDefault(false)
    }

    /**
     * Streams non-status-bar members from [currentSystemUiZip] (if provided) and overlays
     * status bar PNGs and matching `theme_values.xml` keys from [sourceSystemUiZip] into
     * [outputSystemUiZip] using [ThemeZip].
     */
    fun merge(
        sourceSystemUiZip: File,
        currentSystemUiZip: File?,
        outputSystemUiZip: File,
        requireArtwork: Boolean = true,
    ): StatusBarMergeResult {
        validateArchiveFile(sourceSystemUiZip, "源主题状态栏资源")
        if (currentSystemUiZip != null && currentSystemUiZip.exists()) {
            validateArchiveFile(currentSystemUiZip, "底包状态栏资源")
        }
        val parentDir = outputSystemUiZip.parentFile
        parentDir?.mkdirs()

        var imageCount = 0
        var valueKeyCount = 0
        var totalWrittenBytes = 0L
        var entryCount = 0
        val writtenLower = HashSet<String>()
        var succeeded = false

        val sourceXmlBytes: ByteArray?
        val currentXmlBytes: ByteArray?

        try {
            ZipFile(sourceSystemUiZip).use { zSource ->
                sourceXmlBytes = readThemeValuesBytes(zSource, "源主题状态栏资源")

                val zCurrent = if (currentSystemUiZip != null && currentSystemUiZip.exists()) {
                    try {
                        ZipFile(currentSystemUiZip)
                    } catch (t: Throwable) {
                        throw IOException("底包状态栏压缩包已损坏或格式不支持：${t.message ?: t.javaClass.simpleName}", t)
                    }
                } else {
                    null
                }

                try {
                    currentXmlBytes = zCurrent?.let { readThemeValuesBytes(it, "底包状态栏资源") }
                    val mergedXml = mergeThemeValuesXml(currentXmlBytes, sourceXmlBytes)
                    valueKeyCount = mergedXml.valueKeyCount

                    val zOut = ThemeZip(FileOutputStream(outputSystemUiZip))
                    try {
                        zOut.setLimits(MAX_ENTRIES, MAX_ARCHIVE_BYTES)

                        // 1. Copy non-status-bar entries from base/current System UI archive.
                        if (zCurrent != null) {
                            val seenCurrent = HashSet<String>()
                            var scanned = 0
                            val curEntries = zCurrent.entries()
                            while (curEntries.hasMoreElements()) {
                                val entry = curEntries.nextElement()
                                if (++scanned > MAX_ENTRIES) {
                                    throw IllegalArgumentException("底包状态栏条目数量超出上限（$MAX_ENTRIES）")
                                }
                                if (!ItzInspector.isSafeZipPath(entry.name)) {
                                    throw IllegalArgumentException("底包状态栏包含不安全路径：${entry.name}")
                                }
                                if (entry.isDirectory) continue
                                val cleanName = cleanEntryPath(entry.name)
                                if (cleanName.isEmpty()) continue
                                val lower = cleanName.lowercase(Locale.ROOT)
                                if (!seenCurrent.add(lower)) {
                                    throw IllegalArgumentException("底包状态栏包含重复条目：$cleanName")
                                }
                                if (isStatusBarImage(cleanName) || lower == THEME_VALUES_ENTRY) continue
                                if (!writtenLower.add(lower)) continue
                                val actualBytes = writeStreamedEntry(
                                    zip = zCurrent,
                                    entry = entry,
                                    targetName = cleanName,
                                    zOut = zOut,
                                    tempDir = parentDir,
                                    remainingTotalBytes = MAX_TOTAL_BYTES - totalWrittenBytes,
                                    label = "底包状态栏资源",
                                )
                                totalWrittenBytes += actualBytes
                                entryCount++
                            }
                        }

                        // 2. Overlay status bar PNGs from source System UI archive.
                        val seenSource = HashSet<String>()
                        var scannedSource = 0
                        val srcEntries = zSource.entries()
                        while (srcEntries.hasMoreElements()) {
                            val entry = srcEntries.nextElement()
                            if (++scannedSource > MAX_ENTRIES) {
                                throw IllegalArgumentException("源主题状态栏条目数量超出上限（$MAX_ENTRIES）")
                            }
                            if (!ItzInspector.isSafeZipPath(entry.name)) {
                                throw IllegalArgumentException("源主题状态栏包含不安全路径：${entry.name}")
                            }
                            if (entry.isDirectory) continue
                            val cleanName = cleanEntryPath(entry.name)
                            if (cleanName.isEmpty()) continue
                            val lower = cleanName.lowercase(Locale.ROOT)
                            if (!seenSource.add(lower)) {
                                throw IllegalArgumentException("源主题状态栏包含重复条目：$cleanName")
                            }
                            if (!isStatusBarImage(cleanName)) continue
                            if (!writtenLower.add(lower)) continue
                            val actualBytes = writeStreamedEntry(
                                zip = zSource,
                                entry = entry,
                                targetName = cleanName,
                                zOut = zOut,
                                tempDir = parentDir,
                                remainingTotalBytes = MAX_TOTAL_BYTES - totalWrittenBytes,
                                label = "源主题状态栏资源",
                            )
                            totalWrittenBytes += actualBytes
                            imageCount++
                            entryCount++
                        }

                        if (requireArtwork && imageCount == 0 && valueKeyCount == 0) {
                            throw IllegalArgumentException("当前主题未包含可提取的状态栏电池、网络图标或样式参数")
                        }

                        // 3. Write merged theme_values.xml with only matched status bar keys replaced.
                        val xmlBytes = mergedXml.bytes
                        if (totalWrittenBytes + xmlBytes.size > MAX_TOTAL_BYTES) {
                            throw IllegalArgumentException("状态栏资源解压总体积超出上限（128 MiB）")
                        }
                        if (!zOut.putBytes(THEME_VALUES_ENTRY, xmlBytes, ThemeZip.shouldDeflate(THEME_VALUES_ENTRY))) {
                            throw IllegalStateException("合并后的状态栏资源超出 64 MiB 体积上限")
                        }
                        entryCount++
                        zOut.finish()
                    } catch (t: Throwable) {
                        zOut.abort()
                        throw t
                    } finally {
                        zOut.close()
                    }
                } finally {
                    zCurrent?.close()
                }
            }
            succeeded = true
            return StatusBarMergeResult(
                outputFile = outputSystemUiZip,
                outputBytes = outputSystemUiZip.length(),
                imageCount = imageCount,
                valueKeyCount = valueKeyCount,
            )
        } finally {
            if (!succeeded && outputSystemUiZip.exists()) {
                outputSystemUiZip.delete()
            }
        }
    }

    internal fun copyEntryToFile(zip: ZipFile, entry: ZipEntry, target: File, maxBytes: Long): Boolean {
        if (entry.isDirectory) return false
        if (entry.size > maxBytes) {
            throw IllegalArgumentException("状态栏资源压缩包超出 64 MiB 体积上限")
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
                        total += n
                        if (total > maxBytes) {
                            throw IllegalArgumentException("状态栏资源压缩包超出 64 MiB 体积上限")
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

    private fun createTempFile(prefix: String, tempDir: File?): File {
        return if (tempDir != null && tempDir.isDirectory) {
            File.createTempFile(prefix, ".zip", tempDir)
        } else {
            File.createTempFile(prefix, ".zip")
        }
    }

    private fun validateArchiveFile(file: File, label: String) {
        if (!file.exists() || !file.isFile) {
            throw IllegalArgumentException("$label 不存在或无法读取")
        }
        if (file.length() > MAX_ARCHIVE_BYTES) {
            throw IllegalArgumentException("$label 超过 64 MiB 体积上限")
        }
        ItzInspector.checkCentralDirectorySecurity(file, label)?.let { err ->
            throw IllegalArgumentException(err)
        }
    }

    private fun cleanEntryPath(rawName: String): String =
        rawName.replace('\\', '/').trimStart('/').trimEnd('/')

    private fun writeStreamedEntry(
        zip: ZipFile,
        entry: ZipEntry,
        targetName: String,
        zOut: ThemeZip,
        tempDir: File?,
        remainingTotalBytes: Long,
        label: String,
    ): Long {
        if (remainingTotalBytes <= 0L) {
            throw IllegalArgumentException("$label 解压总体积超出上限（128 MiB）")
        }
        val limit = minOf(MAX_ENTRY_BYTES, remainingTotalBytes)
        if (entry.size > limit) {
            throw IllegalArgumentException("$label 中单项体积超限：$targetName")
        }
        var counted = 0L
        zip.getInputStream(entry).use { raw ->
            val counting = object : InputStream() {
                override fun read(): Int {
                    val b = raw.read()
                    if (b >= 0) {
                        counted++
                        if (counted > limit) {
                            throw IllegalArgumentException("$label 解压体积超出安全上限：$targetName")
                        }
                    }
                    return b
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = raw.read(b, off, len)
                    if (n > 0) {
                        counted += n
                        if (counted > limit) {
                            throw IllegalArgumentException("$label 解压体积超出安全上限：$targetName")
                        }
                    }
                    return n
                }
            }
            val ok = zOut.putInputStream(
                targetName,
                counting,
                limit,
                tempDir,
                ThemeZip.shouldDeflate(targetName),
            )
            if (!ok) {
                throw IllegalStateException("合并后的状态栏资源超出 64 MiB 或 $MAX_ENTRIES 条目上限")
            }
        }
        return counted
    }

    private fun readThemeValuesBytes(zip: ZipFile, label: String): ByteArray? {
        var found: ZipEntry? = null
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory) continue
            if (!ItzInspector.isSafeZipPath(entry.name)) {
                throw IllegalArgumentException("$label 包含不安全路径：${entry.name}")
            }
            if (entry.name.replace('\\', '/').trimStart('/').equals(THEME_VALUES_ENTRY, ignoreCase = true)) {
                found = entry
                break
            }
        }
        val xmlEntry = found ?: return null
        if (xmlEntry.size > MAX_XML_BYTES) {
            throw IllegalArgumentException("$label 的 theme_values.xml 超过 4 MiB 上限")
        }
        return zip.getInputStream(xmlEntry).use { readBounded(it, MAX_XML_BYTES, "$label/theme_values.xml") }
    }

    private data class MergedThemeValues(
        val bytes: ByteArray,
        val valueKeyCount: Int,
    )

    private fun mergeThemeValuesXml(currentBytes: ByteArray?, sourceBytes: ByteArray?): MergedThemeValues {
        val doc: Document = if (currentBytes != null) {
            parseThemeValues(currentBytes).ownerDocument
        } else {
            newSecureDocumentBuilder().newDocument().apply {
                appendChild(createElement(THEME_VALUES_ROOT))
            }
        }
        val root = doc.documentElement ?: doc.createElement(THEME_VALUES_ROOT).also { doc.appendChild(it) }

        var node: Node? = root.firstChild
        while (node != null) {
            val next = node.nextSibling
            if (node is Element && isStatusBarValueKey(node.getAttribute("name"))) {
                root.removeChild(node)
            }
            node = next
        }

        var valueKeyCount = 0
        if (sourceBytes != null) {
            val srcRoot = parseThemeValues(sourceBytes)
            var srcNode: Node? = srcRoot.firstChild
            while (srcNode != null) {
                if (srcNode is Element && isStatusBarValueKey(srcNode.getAttribute("name"))) {
                    root.appendChild(doc.importNode(srcNode, true))
                    valueKeyCount++
                }
                srcNode = srcNode.nextSibling
            }
        }

        val factory = TransformerFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            // Android SDK stubs omit JAXP 1.5 ACCESS_EXTERNAL_* constants; apply via URI strings where supported.
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalStylesheet", "") }
        }
        val transformer = factory.newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        }
        val out = ByteArrayOutputStream()
        transformer.transform(DOMSource(doc), StreamResult(out))
        return MergedThemeValues(bytes = out.toByteArray(), valueKeyCount = valueKeyCount)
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

    private fun parseThemeValues(bytes: ByteArray): Element {
        val doc = try {
            newSecureDocumentBuilder().parse(ByteArrayInputStream(ItzInspector.stripUtf8Bom(bytes)))
        } catch (t: Throwable) {
            throw IllegalArgumentException("theme_values.xml 解析失败：${t.message ?: t.javaClass.simpleName}", t)
        }
        // vivo-framework VivoThemeValues.parseThemeValues() parses any root element and reads child elements' name attributes.
        return doc.documentElement
            ?: throw IllegalArgumentException("theme_values.xml 缺少根节点")
    }

    private fun readBounded(input: InputStream, maxBytes: Int, label: String): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (n == 0) continue
            total += n
            if (total > maxBytes) {
                throw IllegalArgumentException("$label 体积超出安全上限（${maxBytes / (1024 * 1024)} MiB）")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
