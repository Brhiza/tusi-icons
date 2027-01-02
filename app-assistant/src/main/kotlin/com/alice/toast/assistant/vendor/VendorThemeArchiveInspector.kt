package com.alice.toast.assistant.vendor

import com.alice.toast.assistant.itz.ItzIssueSeverity
import com.alice.tusi.deploy.ArchiveIssueSeverity
import com.alice.tusi.deploy.ThemeArchiveValidator
import com.alice.tusi.deploy.VendorThemeFormat
import java.io.File

enum class VendorArchiveFormat(val ext: String, val label: String) {
    HWT("hwt", "华为主题 (.hwt)"),
    HNT("hnt", "荣耀主题 (.hnt)"),
    COLOR_THEME("theme", "ColorOS 主题 (.theme)"),
    UNKNOWN("", "未知格式"),
}

data class VendorArchiveIssue(
    val severity: ItzIssueSeverity,
    val message: String,
)

data class VendorArchiveReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val format: VendorArchiveFormat,
    val displayTitle: String,
    val version: String,
    val iconCount: Int,
    val editorVersion: String = "",
    val issues: List<VendorArchiveIssue>,
) {
    val hasFatalError: Boolean get() = issues.any { it.severity == ItzIssueSeverity.ERROR }
}

/**
 * Thin assistant adapter over `:core-deploy` [ThemeArchiveValidator].
 */
object VendorThemeArchiveInspector {
    fun detectFormat(fileName: String): VendorArchiveFormat =
        ThemeArchiveValidator.detectFormat(fileName).toAssistantFormat()

    fun inspect(file: File, expectedFormat: VendorArchiveFormat? = null): VendorArchiveReport {
        val report = ThemeArchiveValidator.inspect(file, expectedFormat?.toCoreFormat())
        return VendorArchiveReport(
            fileName = report.fileName,
            fileSizeBytes = report.fileSizeBytes,
            format = report.format.toAssistantFormat(),
            displayTitle = report.displayTitle,
            version = report.version,
            iconCount = report.iconCount,
            editorVersion = report.editorVersion,
            issues = report.issues.map {
                VendorArchiveIssue(it.severity.toItzSeverity(), it.message)
            },
        )
    }

    private fun VendorArchiveFormat.toCoreFormat(): VendorThemeFormat = when (this) {
        VendorArchiveFormat.HWT -> VendorThemeFormat.HWT
        VendorArchiveFormat.HNT -> VendorThemeFormat.HNT
        VendorArchiveFormat.COLOR_THEME -> VendorThemeFormat.COLOR_THEME
        VendorArchiveFormat.UNKNOWN -> VendorThemeFormat.UNKNOWN
    }

    private fun VendorThemeFormat.toAssistantFormat(): VendorArchiveFormat = when (this) {
        VendorThemeFormat.HWT -> VendorArchiveFormat.HWT
        VendorThemeFormat.HNT -> VendorArchiveFormat.HNT
        VendorThemeFormat.COLOR_THEME -> VendorArchiveFormat.COLOR_THEME
        VendorThemeFormat.UNKNOWN -> VendorArchiveFormat.UNKNOWN
    }

    private fun ArchiveIssueSeverity.toItzSeverity(): ItzIssueSeverity = when (this) {
        ArchiveIssueSeverity.INFO -> ItzIssueSeverity.INFO
        ArchiveIssueSeverity.WARNING -> ItzIssueSeverity.WARNING
        ArchiveIssueSeverity.ERROR -> ItzIssueSeverity.ERROR
    }
}
