package com.alice.toast.assistant.vendor

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import iconkit.ThemeArchive

data class ColorOsOpenResult(
    val opened: Boolean,
    val guideMessage: String,
)

object ColorOsHelper {
    const val ICON_GUIDE_MESSAGE =
        "请长按桌面空白处 → 图标，或前往 设置 → 壁纸与个性化 → 图标 选择已装吐司图标包"

    internal fun resolveColorOsEditorVersion(
        themeVer: String?,
        oplusRom: String?,
        oppoRom: String?,
        isOplusDevice: Boolean,
        sdkInt: Int,
    ): String = ThemeArchive.detectColorOsEditorVersion(
        themeVer.orEmpty(),
        oplusRom.orEmpty(),
        oppoRom.orEmpty(),
        isOplusDevice,
        sdkInt,
    )

    fun readColorOsEditorVersion(shellProp: String? = null): String {
        if (shellProp != null) {
            return resolveColorOsEditorVersion(
                themeVer = shellProp,
                oplusRom = "",
                oppoRom = "",
                isOplusDevice = false,
                sdkInt = 0,
            )
        }
        val brand = runCatching { Build.BRAND.orEmpty() }.getOrDefault("").lowercase()
        val manufacturer = runCatching { Build.MANUFACTURER.orEmpty() }.getOrDefault("").lowercase()
        val isOplus = listOf("oppo", "oneplus", "realme", "oplus").any {
            brand.contains(it) || manufacturer.contains(it)
        }
        return resolveColorOsEditorVersion(
            themeVer = readSystemProp("ro.oplus.theme.version"),
            oplusRom = readSystemProp("ro.build.version.oplusrom"),
            oppoRom = readSystemProp("ro.build.version.opporom"),
            isOplusDevice = isOplus,
            sdkInt = Build.VERSION.SDK_INT,
        )
    }

    private fun readSystemProp(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java, String::class.java)
        (get.invoke(null, key, "") as? String)?.trim().orEmpty()
    }.getOrDefault("")

    fun detectAdwCompatiblePackages(context: Context, packages: List<String>): Set<String> {
        if (packages.isEmpty()) return emptySet()
        val wanted = packages.toSet()
        return runCatching {
            val intent = Intent("org.adw.launcher.THEMES")
            context.packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .filter { it in wanted }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun openIconCustomizationSettings(context: Context): ColorOsOpenResult {
        val candidates = listOf(
            Intent(Settings.ACTION_HOME_SETTINGS),
            Intent(Intent.ACTION_SET_WALLPAPER),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val canResolve = runCatching {
                intent.resolveActivity(context.packageManager) != null
            }.getOrDefault(false)
            if (canResolve && runCatching { context.startActivity(intent) }.isSuccess) {
                return ColorOsOpenResult(opened = true, guideMessage = ICON_GUIDE_MESSAGE)
            }
        }
        return ColorOsOpenResult(opened = false, guideMessage = ICON_GUIDE_MESSAGE)
    }
}
