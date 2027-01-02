package com.alice.toast.assistant.vendor

import android.content.Context
import com.alice.toast.assistant.privilege.PrivilegeManager
import com.alice.toast.assistant.privilege.ShellEscaping
import com.alice.toast.assistant.vivo.VivoPaths
import com.alice.tusi.deploy.DirectStorageDeployer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class VendorDeployResult(
    val ok: Boolean,
    val targetName: String,
    val writtenBytes: Long,
    val message: String,
)

object HwHonorDeployer {
    const val HUAWEI_THEME_PKG = DirectStorageDeployer.HUAWEI_THEME_PKG
    const val HONOR_THEME_PKG = DirectStorageDeployer.HONOR_THEME_PKG
    const val HUAWEI_RELATIVE_DIR = DirectStorageDeployer.HUAWEI_THEMES_DIR
    const val HONOR_RELATIVE_DIR = DirectStorageDeployer.HONOR_THEMES_DIR
    const val HONOR_SANDBOX_DIR = "/sdcard/Android/data/com.hihonor.android.thememanager/files/Download/Honor/Themes"

    fun relativeDirFor(vendorId: VendorId): String = when (vendorId) {
        VendorId.HONOR -> HONOR_RELATIVE_DIR
        else -> HUAWEI_RELATIVE_DIR
    }

    fun extensionFor(vendorId: VendorId): String = when (vendorId) {
        VendorId.HONOR -> "hnt"
        else -> "hwt"
    }

    fun themePackageFor(vendorId: VendorId): String = when (vendorId) {
        VendorId.HONOR -> HONOR_THEME_PKG
        else -> HUAWEI_THEME_PKG
    }

    fun hasDirectStorageAccess(context: Context): Boolean =
        DirectStorageDeployer.hasDirectStorageAccess(context)

    fun requiresManageAllFilesSettings(): Boolean =
        DirectStorageDeployer.requiresManageAllFilesSettings()

    fun openManageAllFilesSettings(context: Context): Boolean =
        DirectStorageDeployer.openManageAllFilesSettings(context)

    internal fun writeFileToDirectDirectory(
        storageRoot: File,
        relativeDir: String,
        sourceFile: File,
        rawFileName: String,
        extension: String,
    ): Result<String> {
        val res = DirectStorageDeployer.writeFileToDirectDirectory(
            storageRoot = storageRoot,
            relativeDir = relativeDir,
            sourceFile = sourceFile,
            rawFileName = rawFileName,
            extension = extension,
            asciiOnly = true,
        )
        return if (res.ok) Result.success(res.fileName) else Result.failure(IllegalStateException(res.message))
    }

    suspend fun deployDirectToStorage(
        context: Context,
        vendorId: VendorId,
        sourceFile: File,
        rawFileName: String,
        privilegeManager: PrivilegeManager? = null,
    ): VendorDeployResult = withContext(Dispatchers.IO) {
        val ext = extensionFor(vendorId)
        val expectedFormat = if (vendorId == VendorId.HONOR) VendorArchiveFormat.HNT else VendorArchiveFormat.HWT
        val report = VendorThemeArchiveInspector.inspect(sourceFile, expectedFormat)
        if (report.hasFatalError) {
            return@withContext VendorDeployResult(
                ok = false,
                targetName = rawFileName,
                writtenBytes = 0L,
                message = report.issues.firstOrNull()?.message ?: "主题包校验未通过",
            )
        }
        if (!hasDirectStorageAccess(context)) {
            return@withContext VendorDeployResult(
                ok = false,
                targetName = rawFileName,
                writtenBytes = 0L,
                message = "尚未开启「所有文件访问权限」，请先开启权限或改用目录授权",
            )
        }
        val relDir = relativeDirFor(vendorId)
        val writeRes = DirectStorageDeployer.writeToExternalStorage(
            context = context,
            relativeDir = relDir,
            sourceFile = sourceFile,
            rawFileName = rawFileName,
            extension = ext,
            mimeType = "application/octet-stream",
            asciiOnly = true,
        )
        if (writeRes.ok) {
            val executor = privilegeManager?.activeExecutor()
            if (executor != null) {
                runCatching { executor.exec("am force-stop ${themePackageFor(vendorId)}") }
            }
            val sizeLabel = VivoPaths.formatBytes(sourceFile.length())
            val warnNote = report.issues.firstOrNull()?.let { " · 注意：${it.message}" }.orEmpty()
            VendorDeployResult(
                ok = true,
                targetName = writeRes.fileName,
                writtenBytes = sourceFile.length(),
                message = "已直写 $relDir/${writeRes.fileName}（$sizeLabel），请打开「主题 → 我的」应用或混搭图标$warnNote",
            )
        } else {
            VendorDeployResult(
                ok = false,
                targetName = sanitizeExportFileName(rawFileName, ext, asciiOnly = true),
                writtenBytes = 0L,
                message = "直写失败：${writeRes.message}",
            )
        }
    }

    suspend fun deployPublicDirectory(
        context: Context,
        vendorId: VendorId,
        sourceFile: File,
        rawFileName: String,
        safStore: SafDirectoryStore,
        privilegeManager: PrivilegeManager? = null,
    ): VendorDeployResult {
        return when {
            hasDirectStorageAccess(context) ->
                deployDirectToStorage(context, vendorId, sourceFile, rawFileName, privilegeManager)
            safStore.getPersistedTreeUri(vendorId) != null ->
                deployViaSaf(context, vendorId, sourceFile, rawFileName, safStore, privilegeManager)
            else ->
                VendorDeployResult(
                    ok = false,
                    targetName = rawFileName,
                    writtenBytes = 0L,
                    message = "请先开启「所有文件访问权限」或授权 ${relativeDirFor(vendorId)}/ 目录后再写入",
                )
        }
    }

    suspend fun deployViaSaf(
        context: Context,
        vendorId: VendorId,
        sourceFile: File,
        rawFileName: String,
        safStore: SafDirectoryStore,
        privilegeManager: PrivilegeManager? = null,
    ): VendorDeployResult = withContext(Dispatchers.IO) {
        val ext = extensionFor(vendorId)
        val expectedFormat = if (vendorId == VendorId.HONOR) VendorArchiveFormat.HNT else VendorArchiveFormat.HWT
        val report = VendorThemeArchiveInspector.inspect(sourceFile, expectedFormat)
        if (report.hasFatalError) {
            return@withContext VendorDeployResult(
                ok = false,
                targetName = rawFileName,
                writtenBytes = 0L,
                message = report.issues.firstOrNull()?.message ?: "主题包校验未通过",
            )
        }
        val treeUri = safStore.getPersistedTreeUri(vendorId)
            ?: return@withContext VendorDeployResult(
                ok = false,
                targetName = rawFileName,
                writtenBytes = 0L,
                message = "请先授权 ${relativeDirFor(vendorId)}/ 目录后再写入",
            )
        val targetName = sanitizeExportFileName(rawFileName, ext, asciiOnly = true)
        val writeRes = safStore.writeFileToTree(treeUri, sourceFile, targetName)
        writeRes.fold(
            onSuccess = { savedName ->
                val executor = privilegeManager?.activeExecutor()
                if (executor != null) {
                    runCatching { executor.exec("am force-stop ${themePackageFor(vendorId)}") }
                }
                val sizeLabel = VivoPaths.formatBytes(sourceFile.length())
                val warnNote = report.issues.firstOrNull()?.let { " · 注意：${it.message}" }.orEmpty()
                VendorDeployResult(
                    ok = true,
                    targetName = savedName,
                    writtenBytes = sourceFile.length(),
                    message = "已写入 ${relativeDirFor(vendorId)}/$savedName（$sizeLabel），请打开「主题 → 我的」应用或混搭图标$warnNote",
                )
            },
            onFailure = { err ->
                VendorDeployResult(
                    ok = false,
                    targetName = targetName,
                    writtenBytes = 0L,
                    message = "写入失败：${err.message ?: err.javaClass.simpleName}",
                )
            },
        )
    }

    suspend fun deployHonorViaPrivilege(
        sourceFile: File,
        rawFileName: String,
        privilegeManager: PrivilegeManager,
    ): VendorDeployResult = withContext(Dispatchers.IO) {
        val report = VendorThemeArchiveInspector.inspect(sourceFile, VendorArchiveFormat.HNT)
        if (report.hasFatalError) {
            return@withContext VendorDeployResult(
                ok = false,
                targetName = rawFileName,
                writtenBytes = 0L,
                message = report.issues.firstOrNull()?.message ?: "荣耀主题包校验未通过",
            )
        }
        val executor = privilegeManager.activeExecutor()
            ?: return@withContext VendorDeployResult(
                ok = false,
                targetName = rawFileName,
                writtenBytes = 0L,
                message = "尚未连接 Shizuku / Root / 无线调试，请先授权或改用公共目录写入",
            )
        val targetName = sanitizeExportFileName(rawFileName, "hnt", asciiOnly = true)
        val remotePath = "$HONOR_SANDBOX_DIR/$targetName"
        val quotedDir = ShellEscaping.singleQuote(HONOR_SANDBOX_DIR)
        val quotedRemote = ShellEscaping.singleQuote(remotePath)

        val mk = executor.exec("mkdir -p $quotedDir")
        if (!mk.ok) {
            return@withContext VendorDeployResult(
                ok = false,
                targetName = targetName,
                writtenBytes = 0L,
                message = "无法创建荣耀主题沙盒目录：${mk.bestMessage()}",
            )
        }
        val push = executor.pushFile(sourceFile, remotePath)
        if (!push.ok) {
            return@withContext VendorDeployResult(
                ok = false,
                targetName = targetName,
                writtenBytes = 0L,
                message = "写入荣耀沙盒目录失败：${push.bestMessage()}",
            )
        }
        runCatching { executor.exec("chmod 666 $quotedRemote") }
        val verify = executor.exec("wc -c < $quotedRemote")
        val remoteSize = verify.stdout.trim().toLongOrNull() ?: -1L
        val localSize = sourceFile.length()
        if (!verify.ok || remoteSize != localSize) {
            return@withContext VendorDeployResult(
                ok = false,
                targetName = targetName,
                writtenBytes = remoteSize,
                message = "写入校验不一致（本地 $localSize B，远端 $remoteSize B）",
            )
        }
        runCatching { executor.exec("am force-stop $HONOR_THEME_PKG") }
        VendorDeployResult(
            ok = true,
            targetName = targetName,
            writtenBytes = localSize,
            message = "已写入荣耀沙盒目录 $targetName（${VivoPaths.formatBytes(localSize)}），请打开「主题 → 我的」应用",
        )
    }

    fun openThemeManager(context: Context, vendorId: VendorId): Boolean =
        DirectStorageDeployer.openThemeManager(context, themePackageFor(vendorId))
}
