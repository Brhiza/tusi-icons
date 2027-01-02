package com.alice.tusi.deploy

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

data class DirectDeployWriteResult(
    val ok: Boolean,
    val fileName: String,
    val relativePath: String,
    val writtenBytes: Long,
    val message: String,
    val writtenFile: File? = null,
)

/**
 * Shared direct public-directory deployment helper for OEM theme directories
 * (Huawei/Themes and Honor/Themes) and theme manager launching.
 * Zero SystemProperties reflection.
 */
object DirectStorageDeployer {
    const val HUAWEI_THEMES_DIR = "Huawei/Themes"
    const val HONOR_THEMES_DIR = "Honor/Themes"
    const val HUAWEI_THEME_PKG = "com.huawei.android.thememanager"
    const val HONOR_THEME_PKG = "com.hihonor.android.thememanager"

    fun hasDirectStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun requiresManageAllFilesSettings(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun openManageAllFilesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val appIntent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", context.packageName, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(appIntent) }.isSuccess) return true
        val fallbackIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(fallbackIntent) }.isSuccess
    }

    fun sanitizeFileName(
        rawName: String,
        extension: String,
        asciiOnly: Boolean = true,
    ): String {
        val cleanExt = extension.trim().trimStart('.').lowercase(Locale.ROOT).ifBlank { "zip" }
        val trimmed = rawName.trim()
        val stemInput = if (trimmed.lowercase(Locale.ROOT).endsWith(".$cleanExt")) {
            trimmed.dropLast(cleanExt.length + 1)
        } else {
            trimmed
        }
        val stem = if (asciiOnly) {
            stemInput
                .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                .replace(Regex("\\.{2,}"), ".")
                .replace(Regex("_+"), "_")
                .trim('_', '.', '-')
                .ifBlank { "toast_theme" }
        } else {
            stemInput
                .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
                .replace(Regex("\\.{2,}"), ".")
                .trim('.', ' ')
                .ifBlank { "toast_theme" }
        }
        return "$stem.$cleanExt"
    }

    fun writeFileToDirectDirectory(
        storageRoot: File,
        relativeDir: String,
        sourceFile: File,
        rawFileName: String,
        extension: String,
        asciiOnly: Boolean = true,
    ): DirectDeployWriteResult {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return DirectDeployWriteResult(false, rawFileName, "", 0L, "待写入文件不存在")
        }
        val cleanRelDir = relativeDir.trim().trim('/').replace('\\', '/')
        val segments = cleanRelDir.split('/')
        if (cleanRelDir.isEmpty() || segments.any { it.isBlank() || it == "." || it == ".." }) {
            return DirectDeployWriteResult(false, rawFileName, cleanRelDir, 0L, "目标目录无效")
        }

        val rootCanonical = runCatching { storageRoot.canonicalFile }.getOrElse {
            return DirectDeployWriteResult(false, rawFileName, cleanRelDir, 0L, "无法解析存储根目录")
        }
        val targetDir = File(storageRoot, cleanRelDir)
        if ((!targetDir.exists() && !targetDir.mkdirs()) || !targetDir.isDirectory) {
            return DirectDeployWriteResult(false, rawFileName, cleanRelDir, 0L, "无法创建目录 $cleanRelDir")
        }
        val targetCanonical = runCatching { targetDir.canonicalFile }.getOrElse {
            return DirectDeployWriteResult(false, rawFileName, cleanRelDir, 0L, "无法解析目标目录")
        }
        val rootPrefix = if (rootCanonical.path.endsWith(File.separator)) {
            rootCanonical.path
        } else {
            rootCanonical.path + File.separator
        }
        if (!targetCanonical.path.startsWith(rootPrefix)) {
            return DirectDeployWriteResult(false, rawFileName, cleanRelDir, 0L, "目标目录越界")
        }

        val safeName = sanitizeFileName(rawFileName, extension, asciiOnly = asciiOnly)
        val destFile = File(targetCanonical, safeName)
        val destCanonical = runCatching { destFile.canonicalFile }.getOrElse {
            return DirectDeployWriteResult(false, safeName, "$cleanRelDir/$safeName", 0L, "无法解析目标文件路径")
        }
        if (destCanonical.parentFile != targetCanonical) {
            return DirectDeployWriteResult(false, safeName, "$cleanRelDir/$safeName", 0L, "目标文件路径越界")
        }

        val expectedBytes = sourceFile.length()
        val tmpFile = File(targetCanonical, ".tmp_${System.nanoTime()}_$safeName")
        return try {
            val written = copyFileWithSync(sourceFile, tmpFile)
            if (written != expectedBytes) {
                return DirectDeployWriteResult(
                    false,
                    safeName,
                    "$cleanRelDir/$safeName",
                    written,
                    "写入字节数不一致（期望 $expectedBytes B，实际 $written B）",
                )
            }
            var replaced = tmpFile.renameTo(destCanonical)
            if (!replaced) {
                if (destCanonical.exists()) {
                    destCanonical.delete()
                }
                replaced = tmpFile.renameTo(destCanonical)
            }
            if (!replaced) {
                val fallbackBytes = copyFileWithSync(tmpFile, destCanonical)
                if (fallbackBytes != expectedBytes || destCanonical.length() != expectedBytes) {
                    return DirectDeployWriteResult(
                        false,
                        safeName,
                        "$cleanRelDir/$safeName",
                        fallbackBytes,
                        "写入目标文件校验不一致（期望 $expectedBytes B，实际 ${destCanonical.length()} B）",
                    )
                }
            }
            val relPath = "$cleanRelDir/$safeName"
            DirectDeployWriteResult(
                ok = true,
                fileName = safeName,
                relativePath = relPath,
                writtenBytes = expectedBytes,
                message = "已写入 $relPath",
                writtenFile = destCanonical,
            )
        } catch (t: Throwable) {
            DirectDeployWriteResult(
                ok = false,
                fileName = safeName,
                relativePath = "$cleanRelDir/$safeName",
                writtenBytes = 0L,
                message = t.message ?: t.javaClass.simpleName,
            )
        } finally {
            if (tmpFile.exists()) {
                runCatching { tmpFile.delete() }
            }
        }
    }

    fun writeToExternalStorage(
        context: Context,
        relativeDir: String,
        sourceFile: File,
        rawFileName: String,
        extension: String,
        mimeType: String = "application/octet-stream",
        asciiOnly: Boolean = true,
    ): DirectDeployWriteResult {
        if (!hasDirectStorageAccess(context)) {
            return DirectDeployWriteResult(false, rawFileName, relativeDir, 0L, "未授予文件访问权限")
        }
        val result = writeFileToDirectDirectory(
            storageRoot = Environment.getExternalStorageDirectory(),
            relativeDir = relativeDir,
            sourceFile = sourceFile,
            rawFileName = rawFileName,
            extension = extension,
            asciiOnly = asciiOnly,
        )
        if (result.ok && result.writtenFile != null) {
            runCatching {
                MediaScannerConnection.scanFile(
                    context.applicationContext,
                    arrayOf(result.writtenFile.absolutePath),
                    arrayOf(mimeType),
                    null,
                )
            }
        }
        return result
    }

    fun openThemeManager(
        context: Context,
        packageName: String,
        fallbackActivityClass: String? = "$packageName.mvp.view.activity.onlinebase.PageActivity",
    ): Boolean {
        val launch = runCatching { context.packageManager.getLaunchIntentForPackage(packageName) }.getOrNull()
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(launch) }.isSuccess) return true
        }
        if (!fallbackActivityClass.isNullOrBlank()) {
            val explicit = Intent(Intent.ACTION_MAIN).apply {
                component = ComponentName(packageName, fallbackActivityClass)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(explicit) }.isSuccess) return true
        }
        return false
    }

    private fun copyFileWithSync(src: File, dest: File): Long {
        var written = 0L
        FileInputStream(src).use { input ->
            FileOutputStream(dest, false).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    written += n
                }
                out.flush()
                runCatching { out.fd.sync() }
            }
        }
        return written
    }
}
