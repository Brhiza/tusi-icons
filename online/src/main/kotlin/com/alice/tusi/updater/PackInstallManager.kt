package com.alice.tusi.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.deploy.DirectStorageDeployer
import com.alice.tusi.deploy.OemBrand
import com.alice.tusi.deploy.OemBrandDetector
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ThemeExportTarget
import com.alice.tusi.provider.ApkInstallProvider
import java.io.File
import java.security.MessageDigest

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

    companion object {
        val PINNED_SIGNER_SHA256: Map<String, String> = mapOf(
            "com.alice.tusi" to "0648c3e5210513dfbd61016e5e912e98610aff8defa63463b15a3622b21d2b1f",
            "com.alice.toast.assistant" to "40c814f498c117a59404cc26a022bc7d9c788eb425b20d7df9a7b0712d750234",
            "com.alice.toast" to "831b809ef3bac51f28bb9f516602402743ca2cc853302056a67c358c23d90db2",
            "com.alice.toast.blackgold" to "31b8c2e2b69647bb0875558c819f61fbdd549f06dfc7c26c5a3b6c02866accbb",
            "com.alice.toast.braun" to "2cfdbeb83c35de375fb0e554a97b887d8edb9af9214838b28b3cc1beb72b1a7a",
            "com.alice.toast.clearvoxel" to "602472785ed1adbcb2325557856189a78d6c67558b976dbcb6113fc9ca3b5b05",
            "com.alice.toast.dotmatrix" to "eede77d93684d358f1cb64b6aba6d73580e4b2a433ba5c26f92292f6b1e20948",
            "com.alice.toast.fangwu" to "55f097e8569335ef11001568384bdb689be1ebde5b22f036f464c7c6e53ce2cb",
            "com.alice.toast.glass" to "ca5013129c21b4a6a39d5941983c0b1d9b8d98a935823a67191d21016a3fc2f7",
            "com.alice.toast.ios6" to "f0c7e520e973588508eeaf1e6a330af1514f05894e3259066e1a5f8a52b2eab1",
            "com.alice.toast.kcute" to "4c5d2a227cfd92ec24595dc9f22f94009e76e4f0d94a63b2b30722edbfd31bf7",
            "com.alice.toast.light" to "efcbacfe6de8220ceeb81774ee66142f19b3ff8edd499ec59eb26093d8067732",
            "com.alice.toast.line" to "62e0aaca01611bb5dfee6f3a2d4c15559135a37ef81cb98f33780c091e3f5cca",
            "com.alice.toast.liuli" to "d85f73cade66bed9f14794f8638d9ffa97a97a067d00549fbc90c5218e585e8a",
            "com.alice.toast.mac84" to "d4bf2be7274f51b0903749ebf21852e088edfd00f3785d6d1c147a9a85b49a30",
            "com.alice.toast.minimal" to "70e302f0e6e0c1eb23e8ba602f3497149573b642df20d89a57a9d2ee099de1b0",
            "com.alice.toast.origami" to "11e99c1eb2d8d3fa4ea5fae61e287710b0b6c3f9abe46e8a49769bde399a304b",
            "com.alice.toast.plush" to "835cb4ef0de9f7b399923eb0430a5b06c38fe4ec3947e9789bb8922287497e2e",
            "com.alice.toast.sketch" to "572bbb600a0c8bf15aee48d6c950beacce75055fe52c7cc00533a0f231b80ab7",
            "com.alice.toast.spatial" to "054059cf437b7e16f84abb8235058ef3bc2f6d8ba9f1b663472d206625f83930",
            "com.alice.toast.sticker" to "a3b9fa85c6465d93b42660e1a252659f84cb011cdf6b32c22502b1b244e0e89a",
            "com.alice.toast.sugar" to "509e722a0ba08f7b735ffed254b04052974a6acff6c22873a0b3333eff2c6ba4",
            "com.alice.toast.voxel" to "6588ae03cdc6633600b8cf3c5c6a32a08bc13eb00398e24908a2b32a4be10844",
            "com.alice.toast.win95" to "88ee10c58f8c3a7583e7082f2403c549d2bf66687843eda652611d798053fe67",
        )

        internal fun verifySignerPin(packageName: String?, certSha256s: List<String>): Boolean {
            if (packageName.isNullOrBlank()) return false
            val expectedPin = PINNED_SIGNER_SHA256[packageName] ?: return false
            return certSha256s.size == 1 && certSha256s[0].equals(expectedPin, ignoreCase = true)
        }

        internal fun verifyArchiveMetadata(
            archivePackageName: String?,
            archiveVersionCode: Long,
            expectedPackageName: String,
            expectedVersionCode: Long?,
            certSha256s: List<String>,
        ): String? {
            if (expectedPackageName.isBlank()) {
                return "安装包期望标识无效，已拒绝安装"
            }
            if (archivePackageName != expectedPackageName) {
                return "安装包标识不匹配（期望 $expectedPackageName，实际 ${archivePackageName ?: "未知"}）"
            }
            if (expectedVersionCode != null && (expectedVersionCode <= 0L || archiveVersionCode != expectedVersionCode)) {
                return "安装包版本不匹配（期望 $expectedVersionCode，实际 $archiveVersionCode）"
            }
            if (!verifySignerPin(archivePackageName, certSha256s)) {
                return "安装包签名校验未通过，非官方发行包或尚未登记签名指纹"
            }
            return null
        }

        internal fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                hex.append("0123456789abcdef"[v ushr 4])
                hex.append("0123456789abcdef"[v and 0x0F])
            }
            return hex.toString()
        }

        internal fun computeFileSha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { ins ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            val digest = md.digest()
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                hex.append("0123456789abcdef"[v ushr 4])
                hex.append("0123456789abcdef"[v and 0x0F])
            }
            return hex.toString()
        }
    }

    fun lastUpdateTimeOf(packageName: String): Long = runCatching {
        appContext.packageManager.getPackageInfo(packageName, 0).lastUpdateTime
    }.getOrDefault(0L)

    fun isPackageInstalled(packageName: String): Boolean = lastUpdateTimeOf(packageName) > 0L

    fun tryOpenApplySettings(target: ThemeExportTarget): Boolean {
        when (target) {
            ThemeExportTarget.HUAWEI_HWT ->
                return DirectStorageDeployer.openThemeManager(appContext, DirectStorageDeployer.HUAWEI_THEME_PKG)
            ThemeExportTarget.HONOR_HNT ->
                return DirectStorageDeployer.openThemeManager(appContext, DirectStorageDeployer.HONOR_THEME_PKG)
            else -> Unit
        }
        val candidates: List<Intent> = when (target) {
            ThemeExportTarget.XIAOMI_MTZ -> listOf(
                Intent().setClassName("com.android.thememanager", "com.android.thememanager.ThemeResourceTabActivity"),
                appContext.packageManager.getLaunchIntentForPackage("com.android.thememanager"),
            ).filterNotNull()
            ThemeExportTarget.VIVO_ITZ -> listOfNotNull(
                appContext.packageManager.getLaunchIntentForPackage("com.bbk.theme"),
            )
            ThemeExportTarget.COLOR_THEME -> listOfNotNull(
                appContext.packageManager.getLaunchIntentForPackage("com.heytap.themestore"),
                appContext.packageManager.getLaunchIntentForPackage("com.oplus.themestore"),
            )
            ThemeExportTarget.CUSTOM_APK -> {
                val brand = OemBrandDetector.detectCurrent()
                buildList {
                    if (brand == OemBrand.OPPO) {
                        add(Intent().setClassName("com.oplus.uxdesign", "com.oplus.uxdesign.icon.IconStyleActivity"))
                        add(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                    } else if (brand == OemBrand.VIVO) {
                        add(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                    }
                    add(Intent(Settings.ACTION_SETTINGS))
                }
            }
            else -> emptyList()
        }
        for (intent in candidates) {
            val ok = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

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
    fun inspectAllInstalledCustomPacks(extraKnownPackages: Set<String> = emptySet()): List<InstalledCustomPackInfo> {
        val pm = appContext.packageManager
        val discovered = LinkedHashMap<String, InstalledCustomPackInfo>()

        fun addIfPresent(pkg: String) {
            if (!(CustomApkPacker.isCustomPackPackage(pkg) || pkg in extraKnownPackages) || discovered.containsKey(pkg)) return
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
        extraKnownPackages.forEach { addIfPresent(it) }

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
            return InstallOutcome.Failed("图标包 APK 文件缺失或已损坏")
        }
        if (!canRequestPackageInstalls()) {
            return InstallOutcome.NeedsUnknownSourcePermission("请先开启「允许安装未知应用」权限后再继续")
        }
        return launchInstaller(apkFile)
    }

    @Suppress("DEPRECATION")
    fun installVerifiedApk(
        apkFile: File,
        expectedSha256: String,
        expectedPackageName: String,
        expectedVersionCode: Long? = null,
    ): InstallOutcome {
        val cleanSha = expectedSha256.trim().lowercase()
        val expectedName = "$cleanSha.apk"
        if (!ApkInstallProvider.isAllowedFileName(expectedName) || apkFile.name != expectedName) {
            return InstallOutcome.Failed("安装包校验信息无效")
        }
        if (!apkFile.isFile || apkFile.length() <= 1024L) {
            return InstallOutcome.Failed("安装包文件缺失或已损坏")
        }
        val actualSha = runCatching { computeFileSha256(apkFile) }.getOrNull()
        if (actualSha == null || !actualSha.equals(cleanSha, ignoreCase = true)) {
            return InstallOutcome.Failed("安装包完整性校验失败，请重新下载")
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo = runCatching {
            appContext.packageManager.getPackageArchiveInfo(apkFile.path, flags)
        }.getOrNull() ?: return InstallOutcome.Failed("无法解析安装包信息，已拒绝安装")
        val certDigests = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.signingInfo?.apkContentsSigners?.map { sha256Hex(it.toByteArray()) }.orEmpty()
        } else {
            archiveInfo.signatures?.map { sha256Hex(it.toByteArray()) }.orEmpty()
        }
        verifyArchiveMetadata(
            archivePackageName = archiveInfo.packageName,
            archiveVersionCode = versionCodeOf(archiveInfo),
            expectedPackageName = expectedPackageName,
            expectedVersionCode = expectedVersionCode,
            certSha256s = certDigests,
        )?.let { return InstallOutcome.Failed(it) }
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
