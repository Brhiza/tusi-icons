package com.alice.tusi.packer

import android.content.Context
import com.alice.tusi.deploy.DirectDeployWriteResult
import com.alice.tusi.deploy.DirectStorageDeployer
import java.io.File

data class DirectWriteResult(
    val ok: Boolean,
    val fileName: String,
    val relativePath: String,
    val writtenBytes: Long,
    val message: String,
    val writtenFile: File? = null,
)

/**
 * Thin adapter delegating Huawei/Honor direct-directory theme export
 * to the shared `:core-deploy` [DirectStorageDeployer].
 */
object DirectThemeDirectoryWriter {
    const val HUAWEI_THEMES_DIR = DirectStorageDeployer.HUAWEI_THEMES_DIR
    const val HONOR_THEMES_DIR = DirectStorageDeployer.HONOR_THEMES_DIR

    fun directRelativeDirFor(target: ThemeExportTarget): String? = when (target) {
        ThemeExportTarget.HUAWEI_HWT -> HUAWEI_THEMES_DIR
        ThemeExportTarget.HONOR_HNT -> HONOR_THEMES_DIR
        else -> null
    }

    fun supportsDirectDirectoryExport(target: ThemeExportTarget): Boolean =
        directRelativeDirFor(target) != null

    fun hasDirectStorageAccess(context: Context): Boolean =
        DirectStorageDeployer.hasDirectStorageAccess(context)

    fun requiresManageAllFilesSettings(): Boolean =
        DirectStorageDeployer.requiresManageAllFilesSettings()

    fun openManageAllFilesSettings(context: Context): Boolean =
        DirectStorageDeployer.openManageAllFilesSettings(context)

    fun sanitizeDirectFileName(rawName: String, extension: String): String =
        DirectStorageDeployer.sanitizeFileName(rawName, extension, asciiOnly = true)

    internal fun writeFileToDirectDirectory(
        storageRoot: File,
        relativeDir: String,
        sourceFile: File,
        rawFileName: String,
        extension: String,
    ): DirectWriteResult = DirectStorageDeployer.writeFileToDirectDirectory(
        storageRoot = storageRoot,
        relativeDir = relativeDir,
        sourceFile = sourceFile,
        rawFileName = rawFileName,
        extension = extension,
        asciiOnly = true,
    ).toDirectWriteResult()

    fun writeToExternalStorage(
        context: Context,
        target: ThemeExportTarget,
        sourceFile: File,
        rawFileName: String,
    ): DirectWriteResult {
        val relDir = directRelativeDirFor(target)
            ?: return DirectWriteResult(false, rawFileName, "", 0L, "该格式不支持直出指定目录")
        return DirectStorageDeployer.writeToExternalStorage(
            context = context,
            relativeDir = relDir,
            sourceFile = sourceFile,
            rawFileName = rawFileName,
            extension = target.extension,
            mimeType = target.mimeType,
            asciiOnly = true,
        ).toDirectWriteResult()
    }

    private fun DirectDeployWriteResult.toDirectWriteResult(): DirectWriteResult =
        DirectWriteResult(
            ok = ok,
            fileName = fileName,
            relativePath = relativePath,
            writtenBytes = writtenBytes,
            message = message,
            writtenFile = writtenFile,
        )
}
