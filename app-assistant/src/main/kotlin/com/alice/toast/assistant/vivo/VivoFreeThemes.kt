package com.alice.toast.assistant.vivo

data class FreeThemePreset(
    val name: String,
    val resId: String,
    val tag: String,
) {
    val expectedFileName: String get() = "$name.itz"
}

object VivoFreeThemes {
    val PRESETS: List<FreeThemePreset> = listOf(
        FreeThemePreset("冰凉的雪夜", "100257215", "免费 · 44万下载"),
        FreeThemePreset("OS 忧郁小猫", "100366472", "免费 · 热门"),
        FreeThemePreset("OS 给你想要的自由", "100312868", "免费 · 热门"),
        FreeThemePreset("风里自由", "100333301", "免费 · 简约"),
    )

    fun buildDetailUri(resId: String, callerPackage: String): String {
        return "newthemedetail://newthemehost?id=$resId&restype=1&pkg=$callerPackage"
    }

    fun buildLegacyDetailUri(resId: String, callerPackage: String): String {
        return "resdetail://resdetailhost?id=$resId&restype=1&pkg=$callerPackage"
    }

    fun buildLocalThemesUri(callerPackage: String): String {
        return "thememain://themehost?restype=1003&pkg=$callerPackage"
    }

    /** OriginOS 7 BBKTheme (24.2.2.2+) permissionless deep link directly into local themes. */
    fun buildDirectLocalThemesUri(callerPackage: String): String {
        return "themelocal://themehost?restype=1&pkg=$callerPackage"
    }
}
