package com.alice.tusi.ui

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.MappingBundle
import java.io.InputStream

/**
 * Runtime shell configuration driven by explicit capability flags, shared by
 * `tusi-app` (online 4-step wizard) and bundled offline icon packs (3-step wizard).
 */
data class AppShellConfig(
    val isOfflinePack: Boolean = false,
    val appTitle: String = "吐司图标",
    val fixedStyleId: String? = null,
    val fixedStyleHasBackdrop: Boolean = false,
    val updateAppId: String = "tusi-app",
    val canSwitchStyle: Boolean = !isOfflinePack && fixedStyleId == null,
    val showStyleSelectStep: Boolean = canSwitchStyle,
    val showOfflinePacksManager: Boolean = !isOfflinePack,
    val showOnlineRefresh: Boolean = !isOfflinePack,
    val useLocalAssetsOnly: Boolean = isOfflinePack,
    val localCatalogLoader: ((Context) -> Pair<CatalogData, MappingBundle>)? = null,
)

internal fun readAppVersionInfo(context: Context): Pair<String, Long> = try {
    val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(0),
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    val versionName = pi.versionName?.takeIf { it.isNotBlank() } ?: "1.0.0"
    val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        pi.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        pi.versionCode.toLong()
    }
    versionName to versionCode
} catch (_: Exception) {
    "1.0.0" to 1L
}

internal fun openRewardQrStream(context: Context): InputStream? {
    val resId = context.resources.getIdentifier("reward_qr", "raw", context.packageName)
    if (resId == 0) return null
    return runCatching { context.resources.openRawResource(resId) }.getOrNull()
}
