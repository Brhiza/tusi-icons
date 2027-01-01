package com.alice.tusi.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.provider.ApkInstallProvider
import java.io.File

enum class PackInstallStatus {
    NOT_INSTALLED,
    UPDATE_AVAILABLE,
    UP_TO_DATE,
}

data class InstalledArtifactSnapshot(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val status: PackInstallStatus,
)

data class InstalledCustomPackInfo(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val isLegacy: Boolean,
)

sealed class InstallOutcome {
    data class SystemPromptLaunched(val message: String) : InstallOutcome()
    data class NeedsUnknownSourcePermission(val message: String) : InstallOutcome()
    data class Failed(val message: String) : InstallOutcome()
}

/**
 * Inspects installed Toast icon pack APKs and opens the standard Android package installer
 * exclusively for locally synthesized custom icon pack APKs.
 */
class PackInstallManager(context: Context) {
    private val appContext = context.applicationContext

    fun inspectArtifact(artifact: RemoteArtifactInfo): InstalledArtifactSnapshot {
        return try {
            val info = appContext.packageManager.getPackageInfo(artifact.packageName, 0)
            val code = versionCodeOf(info)
            val name = info.versionName.orEmpty()
            val status = if (code < artifact.versionCode) {
                PackInstallStatus.UPDATE_AVAILABLE
            } else {
                PackInstallStatus.UP_TO_DATE
            }
            InstalledArtifactSnapshot(artifact.packageName, name, code, status)
        } catch (_: PackageManager.NameNotFoundException) {
            InstalledArtifactSnapshot(artifact.packageName, "", 0L, PackInstallStatus.NOT_INSTALLED)
        } catch (_: Exception) {
            InstalledArtifactSnapshot(artifact.packageName, "", 0L, PackInstallStatus.NOT_INSTALLED)
        }
    }

    fun inspectCustomPack(styleId: String? = null): InstalledArtifactSnapshot? {
        val pkg = if (styleId.isNullOrBlank()) {
            CustomApkPacker.TEMPLATE_PACKAGE_NAME
        } else {
            CustomApkPacker.customPackageNameForStyle(styleId)
        }
        return try {
            val info = appContext.packageManager.getPackageInfo(pkg, 0)
            InstalledArtifactSnapshot(pkg, info.versionName.orEmpty(), versionCodeOf(info), PackInstallStatus.UP_TO_DATE)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Discovers all installed coexisting custom packs (com.alice.tusi.custom.* and legacy com.alice.tusi.custom)
     * via the ADW theme intent query so future icon packs are detected automatically without manifest edits.
     */
    fun inspectAllInstalledCustomPacks(): List<InstalledCustomPackInfo> {
        val pm = appContext.packageManager
        val discovered = LinkedHashMap<String, InstalledCustomPackInfo>()

        fun addIfPresent(pkg: String) {
            if (!CustomApkPacker.isCustomPackPackage(pkg) || discovered.containsKey(pkg)) return
            val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return
            val label = runCatching {
                info.applicationInfo?.loadLabel(pm)?.toString()?.trim().orEmpty()
            }.getOrDefault("").ifEmpty { CustomApkPacker.TEMPLATE_APP_LABEL }
            discovered[pkg] = InstalledCustomPackInfo(
                packageName = pkg,
                label = label,
                versionName = info.versionName.orEmpty(),
                versionCode = versionCodeOf(info),
                isLegacy = pkg == CustomApkPacker.TEMPLATE_PACKAGE_NAME,
            )
        }

        runCatching {
            val resolved = pm.queryIntentActivities(Intent("org.adw.launcher.THEMES"), 0)
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                addIfPresent(pkg)
            }
        }
        addIfPresent(CustomApkPacker.TEMPLATE_PACKAGE_NAME)

        return discovered.values.sortedWith(
            compareBy<InstalledCustomPackInfo> { it.isLegacy }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
        )
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownSourceSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    fun openAppDetails(packageName: String) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    fun installCustomApk(apkFile: File): InstallOutcome {
        if (!apkFile.isFile || apkFile.length() <= 1024L) {
            return InstallOutcome.Failed("自选安装包文件缺失或已损坏")
        }
        if (!canRequestPackageInstalls()) {
            return InstallOutcome.NeedsUnknownSourcePermission("请先开启「允许安装未知应用」权限后再继续")
        }
        return launchInstaller(apkFile)
    }

    fun installVerifiedApk(
        apkFile: File,
        expectedSha256: String,
        expectedPackageName: String? = null,
    ): InstallOutcome {
        val cleanSha = expectedSha256.trim().lowercase()
        val expectedName = "$cleanSha.apk"
        if (!ApkInstallProvider.isAllowedFileName(expectedName) || apkFile.name != expectedName) {
            return InstallOutcome.Failed("安装包校验文件名无效")
        }
        if (!apkFile.isFile || apkFile.length() <= 1024L) {
            return InstallOutcome.Failed("安装包文件缺失或已损坏")
        }
        if (!expectedPackageName.isNullOrBlank()) {
            val archivePkg = runCatching {
                appContext.packageManager.getPackageArchiveInfo(apkFile.path, 0)?.packageName
            }.getOrNull()
            if (archivePkg != null && archivePkg != expectedPackageName) {
                return InstallOutcome.Failed("安装包标识不匹配（期望 $expectedPackageName，实际 $archivePkg）")
            }
        }
        if (!canRequestPackageInstalls()) {
            return InstallOutcome.NeedsUnknownSourcePermission("请先开启「允许安装未知应用」权限后再继续")
        }
        return launchInstaller(apkFile)
    }

    private fun launchInstaller(apkFile: File): InstallOutcome {
        return runCatching {
            val uri = ApkInstallProvider.contentUri(appContext, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, ApkInstallProvider.MIME_APK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            InstallOutcome.SystemPromptLaunched("已唤起系统安装器，请按提示确认安装")
        }.getOrElse { e ->
            InstallOutcome.Failed("无法唤起系统安装器：${e.message ?: "未知错误"}")
        }
    }

    @Suppress("DEPRECATION")
    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
}
