package com.alice.tusi.deploy

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

enum class ArchiveIssueSeverity { INFO, WARNING, ERROR }

enum class VendorThemeFormat(val ext: String, val label: String) {
    HWT("hwt", "华为主题 (.hwt)"),
    HNT("hnt", "荣耀主题 (.hnt)"),
    COLOR_THEME("theme", "ColorOS 主题 (.theme)"),
    UNKNOWN("", "未知格式"),
}

data class VendorThemeIssue(
    val severity: ArchiveIssueSeverity,
    val message: String,
)

data class VendorThemeReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val format: VendorThemeFormat,
    val displayTitle: String,
    val version: String,
    val iconCount: Int,
    val editorVersion: String = "",
    val issues: List<VendorThemeIssue>,
) {
    val hasFatalError: Boolean get() = issues.any { it.severity == ArchiveIssueSeverity.ERROR }
}

/**
 * Shared validator for Huawei (.hwt), Honor (.hnt), and ColorOS (.theme) archives.
 */
object ThemeArchiveValidator {
    private const val MAX_TOTAL_ENTRIES = 12_000
    private const val MAX_XML_BYTES = 512 * 1024
    private const val MAX_NESTED_ICONS_BYTES = 256L * 1024 * 1024
    private const val HWT_MAX_BYTES = 192L * 1024 * 1024
    private const val HNT_SOFT_MAX_BYTES = 96L * 1024 * 1024
    private const val COLOR_MAX_BYTES = 240L * 1024 * 1024

    fun detectFormat(fileName: String): VendorThemeFormat {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".hwt") -> VendorThemeFormat.HWT
            lower.endsWith(".hnt") -> VendorThemeFormat.HNT
            lower.endsWith(".theme") -> VendorThemeFormat.COLOR_THEME
            else -> VendorThemeFormat.UNKNOWN
        }
    }

    fun inspect(file: File, expectedFormat: VendorThemeFormat? = null): VendorThemeReport {
        val format = expectedFormat ?: detectFormat(file.name)
        val issues = mutableListOf<VendorThemeIssue>()
        if (!file.exists() || !file.isFile) {
            return VendorThemeReport(
                fileName = file.name,
                fileSizeBytes = 0L,
                format = format,
                displayTitle = file.name,
                version = "",
                iconCount = 0,
                issues = listOf(VendorThemeIssue(ArchiveIssueSeverity.ERROR, "文件不存在或无法读取")),
            )
        }
        val fileSize = file.length()
        if (format == VendorThemeFormat.UNKNOWN) {
            return VendorThemeReport(
                fileName = file.name,
                fileSizeBytes = fileSize,
                format = format,
                displayTitle = file.name,
                version = "",
                iconCount = 0,
                issues = listOf(VendorThemeIssue(ArchiveIssueSeverity.ERROR, "不支持的主题包格式（仅支持 .hwt / .hnt / .theme）")),
            )
        }

        var title = ""
        var version = ""
        var editorVersion = ""
        var iconCount = 0
        var hasIconsArchive = false
        var hasAllAppsXml = false
        var hasMetaXml = false
        var tempIconsZip: File? = null

        try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                var seen = 0
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    seen++
                    if (seen > MAX_TOTAL_ENTRIES) {
                        issues += VendorThemeIssue(ArchiveIssueSeverity.ERROR, "压缩包条目数量异常（超过 $MAX_TOTAL_ENTRIES 项）")
                        break
                    }
                    val name = entry.name
                    if (!ZipSecurity.isSafeZipPath(name)) {
                        issues += VendorThemeIssue(ArchiveIssueSeverity.ERROR, "检测到不安全路径：$name")
                        break
                    }
                    if (entry.isDirectory) continue

                    val lower = name.lowercase(Locale.ROOT)
                    when {
                        (format == VendorThemeFormat.HWT || format == VendorThemeFormat.HNT) &&
                            lower == "description.xml" -> {
                            hasMetaXml = true
                            val bytes = readBounded(zip.getInputStream(entry), MAX_XML_BYTES)
                            if (bytes != null) {
                                val root = parseXmlRoot(bytes)
                                if (root != null) {
                                    if (format == VendorThemeFormat.HWT) {
                                        if (!root.tagName.equals("HwTheme", ignoreCase = true)) {
                                            issues += VendorThemeIssue(
                                                ArchiveIssueSeverity.WARNING,
                                                "description.xml 根节点为 <${root.tagName}>，华为标准应为 <HwTheme>",
                                            )
                                        }
                                        title = firstTagText(root, "title-cn").ifBlank { firstTagText(root, "title") }
                                        version = firstTagText(root, "version")
                                    } else {
                                        if (!root.tagName.equals("HnTheme", ignoreCase = true)) {
                                            issues += VendorThemeIssue(
                                                ArchiveIssueSeverity.WARNING,
                                                "description.xml 根节点为 <${root.tagName}>，荣耀标准应为 <HnTheme>",
                                            )
                                        }
                                        if (root.getElementsByTagName("screen").length > 0) {
                                            issues += VendorThemeIssue(
                                                ArchiveIssueSeverity.WARNING,
                                                "检测到荣耀规范禁用的 <screen> 标签，可能导致 MagicOS 拒收",
                                            )
                                        }
                                        title = firstTagText(root, "title")
                                        version = firstTagText(root, "version")
                                    }
                                } else {
                                    issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "description.xml 解析失败")
                                }
                            }
                        }

                        format == VendorThemeFormat.COLOR_THEME && lower == "themeinfo.xml" -> {
                            hasMetaXml = true
                            val bytes = readBounded(zip.getInputStream(entry), MAX_XML_BYTES)
                            if (bytes != null) {
                                val root = parseXmlRoot(bytes)
                                if (root != null) {
                                    if (!root.tagName.equals("OplusSmartPhoneThemeInfo", ignoreCase = true)) {
                                        issues += VendorThemeIssue(
                                            ArchiveIssueSeverity.WARNING,
                                            "themeInfo.xml 根节点为 <${root.tagName}>，ColorOS 标准应为 <OplusSmartPhoneThemeInfo>",
                                        )
                                    }
                                    title = firstTagText(root, "Description").ifBlank { firstTagText(root, "Summary") }
                                    version = firstTagText(root, "VersionName")
                                    editorVersion = firstTagText(root, "EditorVersion")
                                } else {
                                    issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "themeInfo.xml 解析失败")
                                }
                            }
                        }

                        lower == "icons" -> {
                            hasIconsArchive = true
                            val tmp = File.createTempFile("toast-vendor-icons-", ".zip")
                            tempIconsZip = tmp
                            val copied = copyBounded(zip.getInputStream(entry), tmp, MAX_NESTED_ICONS_BYTES)
                            if (!copied) {
                                issues += VendorThemeIssue(ArchiveIssueSeverity.ERROR, "内嵌 icons 压缩包体积异常超限")
                                break
                            }
                            runCatching {
                                ZipFile(tmp).use { inner ->
                                    val innerEntries = inner.entries()
                                    var innerSeen = 0
                                    while (innerEntries.hasMoreElements()) {
                                        val ie = innerEntries.nextElement()
                                        innerSeen++
                                        if (innerSeen > MAX_TOTAL_ENTRIES) break
                                        if (!ZipSecurity.isSafeZipPath(ie.name)) {
                                            issues += VendorThemeIssue(ArchiveIssueSeverity.ERROR, "内嵌 icons 含不安全路径：${ie.name}")
                                            break
                                        }
                                        if (ie.isDirectory) continue
                                        val ilower = ie.name.lowercase(Locale.ROOT)
                                        if (ilower == "allapps.xml") hasAllAppsXml = true
                                        if (ilower.endsWith(".png")) iconCount++
                                    }
                                }
                            }.onFailure {
                                issues += VendorThemeIssue(ArchiveIssueSeverity.ERROR, "内嵌 icons 压缩包已损坏")
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            return VendorThemeReport(
                fileName = file.name,
                fileSizeBytes = fileSize,
                format = format,
                displayTitle = file.name,
                version = "",
                iconCount = 0,
                issues = listOf(
                    VendorThemeIssue(
                        ArchiveIssueSeverity.ERROR,
                        "压缩包损坏或不是有效 ${format.ext} 文件：${t.message ?: t.javaClass.simpleName}",
                    ),
                ),
            )
        } finally {
            tempIconsZip?.delete()
        }

        if (!hasMetaXml) {
            val expectedMeta = if (format == VendorThemeFormat.COLOR_THEME) "themeInfo.xml" else "description.xml"
            issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "缺少 $expectedMeta，主题管理器可能无法识别")
        }
        if (!hasIconsArchive) {
            issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "未检测到内嵌 icons 图标包")
        }
        if (format == VendorThemeFormat.COLOR_THEME && hasIconsArchive && !hasAllAppsXml) {
            issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "ColorOS icons 包缺少 allApps.xml 索引")
        }
        when (format) {
            VendorThemeFormat.HWT -> if (fileSize > HWT_MAX_BYTES) {
                issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "体积超过华为建议上限 192 MiB")
            }
            VendorThemeFormat.HNT -> if (fileSize > HNT_SOFT_MAX_BYTES) {
                issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "体积超过荣耀建议上限 96 MiB，可能触发拒收")
            }
            VendorThemeFormat.COLOR_THEME -> if (fileSize > COLOR_MAX_BYTES) {
                issues += VendorThemeIssue(ArchiveIssueSeverity.WARNING, "体积超过 240 MiB 上限")
            }
            VendorThemeFormat.UNKNOWN -> Unit
        }

        return VendorThemeReport(
            fileName = file.name,
            fileSizeBytes = fileSize,
            format = format,
            displayTitle = title.ifBlank { file.nameWithoutExtension },
            version = version,
            iconCount = iconCount,
            editorVersion = editorVersion,
            issues = issues,
        )
    }

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray? = input.use { stream ->
        val chunks = ArrayList<ByteArray>()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return@use null
            chunks += buf.copyOf(n)
        }
        val out = ByteArray(total)
        var pos = 0
        for (c in chunks) {
            System.arraycopy(c, 0, out, pos, c.size)
            pos += c.size
        }
        out
    }

    private fun copyBounded(input: InputStream, dest: File, maxBytes: Long): Boolean {
        input.use { src ->
            FileOutputStream(dest, false).use { out ->
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = src.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) return false
                    out.write(buf, 0, n)
                }
                out.flush()
            }
        }
        return true
    }

    private fun parseXmlRoot(bytes: ByteArray): Element? = runCatching {
        val clean = ZipSecurity.stripUtf8Bom(bytes)
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        factory.newDocumentBuilder().parse(ByteArrayInputStream(clean)).documentElement
    }.getOrNull()

    private fun firstTagText(root: Element, tag: String): String {
        val nodes = root.getElementsByTagName(tag)
        if (nodes.length == 0) return ""
        return nodes.item(0)?.textContent?.trim().orEmpty()
    }
}
