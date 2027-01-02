package com.alice.toast.assistant.itz

import iconkit.ThemeVendorRules

enum class ItzModule(val label: String) {
    ICONS("图标"),
    HOME_WALLPAPER("桌面壁纸"),
    LOCK_WALLPAPER("锁屏壁纸"),
    STATUS_BAR("状态栏图标"),
    LOCKSCREEN("锁屏"),
    LAUNCHER("桌面样式"),
    SYSTEM_UI("系统与界面"),
    FONTS("字体"),
}

enum class ItzEntryCategory {
    SKELETON,
    CONFLICT_STYLE,
    THEME_ICON_NESTED,
    PREVIEW,
    MODULE,
}

data class ItzClassifiedEntry(
    val category: ItzEntryCategory,
    val module: ItzModule? = null,
)

data class ItzMergeOptions(
    val selectedModules: Set<ItzModule> = ItzModule.entries.toSet() - ItzModule.STATUS_BAR,
    val includeDynamicIcons: Boolean = false,
    val installedPackages: Set<String>? = null,
    val preserveDarkIcons: Boolean = true,
    val cloneBadgeMode: CloneBadgeMode = CloneBadgeMode.OFFICIAL,
    val customCloneBadgeOverlays: Map<String, ByteArray> = emptyMap(),
    val stripVivoModule: Boolean = true,
) {
    val applyIcons: Boolean get() = ItzModule.ICONS in selectedModules

    fun effectiveModules(sourceModules: Set<ItzModule>): Set<ItzModule> {
        val selected = if (ItzModule.SYSTEM_UI in selectedModules && ItzModule.STATUS_BAR in selectedModules) {
            selectedModules - ItzModule.STATUS_BAR
        } else {
            selectedModules
        }
        return sourceModules intersect selected
    }
}

object ItzEntryClassifier {
    private const val STYLE_ICONS_PREFIX = "style/1/icons/"
    private const val STYLE_LAUNCHER_PREFIX = "style/1/launcher/"
    private val DYNAMIC_ICON_TONES = setOf("cold", "neutral", "warm", "monster")
    private val DYNAMIC_COMPONENT_ALIASES: Map<String, Set<String>> = mapOf(
        "com.android.dialer.twelvekeydialer" to setOf("com.android.dialer", "com.android.contacts"),
    )
    private val SIZE_VARIANT_SUFFIXES = listOf(
        "_b_s0_2x1",
        "_b_s0_1x2",
        "_b_s0_2x2",
        "_single_1x1",
        "_single_2x1",
        "_single_1x2",
        "_single_2x2",
        "_single",
        "_1x1_0",
        "_1x1_1",
        "_1x2_0",
        "_1x2_1",
        "_1x1",
        "_2x1",
        "_1x2",
        "_2x2",
    )

    val STANDARD_BACKDROP_ENTRIES: List<String> = listOf(
        "launcher/icon_bg_default.png",
        "launcher/icon_bg_one.png",
        "launcher/icon_bg_two.png",
        "launcher/icon_bg_three.png",
        "launcher/icon_bg_four.png",
        "launcher/icon_bg_five.png",
        "launcher/icon_bg_six.png",
        "launcher/icon_bg_seven.png",
        "launcher/icon_border.png",
        "launcher/icon_border_two.png",
        "launcher/icon_cover.png",
    )

    private val ICON_LAUNCHER_PREFIXES = listOf(
        "icon_mask",
        "icon_bg",
        "icon_border",
        "icon_cover",
        "icon_mix",
    )

    private val BACKDROP_PREFIXES = listOf(
        "icon_bg",
        "icon_border",
        "icon_cover",
        "icon_mix",
    )

    fun expandInstalledAliases(installedLower: Set<String>): Set<String> =
        ThemeVendorRules.expandInstalledPackagesLower(installedLower)

    fun expandInstalledAliasesPreservingCase(installed: Set<String>): Set<String> =
        ThemeVendorRules.expandInstalledPackages(installed)

    fun normalize(entryName: String): String = entryName.replace('\\', '/').lowercase()

    fun classify(entryName: String): ItzClassifiedEntry {
        val norm = normalize(entryName)
        return when {
            norm == "description.xml" || norm == "key" ->
                ItzClassifiedEntry(ItzEntryCategory.SKELETON)
            norm.startsWith("style/") ->
                ItzClassifiedEntry(ItzEntryCategory.CONFLICT_STYLE)
            norm.startsWith("themeicon/") ->
                ItzClassifiedEntry(ItzEntryCategory.THEME_ICON_NESTED)
            norm.startsWith("icons/") ->
                ItzClassifiedEntry(ItzEntryCategory.MODULE, ItzModule.ICONS)
            norm.startsWith("launcher/") -> {
                val fileName = norm.substringAfterLast('/')
                val isIconResource = fileName == "iconsize.xml" ||
                    fileName.startsWith("clone_flag_") ||
                    ICON_LAUNCHER_PREFIXES.any { fileName.startsWith(it) }
                ItzClassifiedEntry(
                    ItzEntryCategory.MODULE,
                    if (isIconResource) ItzModule.ICONS else ItzModule.LAUNCHER,
                )
            }
            norm.startsWith("wallpaper/") || norm.startsWith("wallpapers/") -> {
                val fileName = norm.substringAfterLast('/')
                val module = if (fileName.startsWith("default_lock_wallpaper.")) {
                    ItzModule.LOCK_WALLPAPER
                } else {
                    ItzModule.HOME_WALLPAPER
                }
                ItzClassifiedEntry(ItzEntryCategory.MODULE, module)
            }
            isPreviewEntry(norm) ->
                ItzClassifiedEntry(ItzEntryCategory.PREVIEW)
            norm == "lockscreen" || norm.startsWith("lockscreen/") ||
                norm == "com.android.keyguard" || norm.startsWith("com.android.keyguard/") ||
                norm.startsWith("lock_screen/") ||
                norm == "aod" || norm.startsWith("aod/") ||
                norm.startsWith("fingerprint/") || norm.startsWith("charging/") ->
                ItzClassifiedEntry(ItzEntryCategory.MODULE, ItzModule.LOCKSCREEN)
            norm == "com.bbk.launcher2" || norm.startsWith("com.bbk.launcher2/") ->
                ItzClassifiedEntry(ItzEntryCategory.MODULE, ItzModule.LAUNCHER)
            norm.startsWith("fonts/") || norm.startsWith("font/") ->
                ItzClassifiedEntry(ItzEntryCategory.MODULE, ItzModule.FONTS)
            else ->
                ItzClassifiedEntry(ItzEntryCategory.MODULE, ItzModule.SYSTEM_UI)
        }
    }

    fun isStyle1IconEntry(entryName: String): Boolean = promoteStyle1IconPath(entryName) != null

    /**
     * Maps `style/1/icons/<rel>` (case-insensitive prefix) to `icons/<rel>`, preserving original
     * casing of `<rel>`. Returns null for non-matching paths or bare directory entries.
     */
    fun promoteStyle1IconPath(entryName: String): String? {
        val clean = entryName.replace('\\', '/').trimStart('/').trimEnd('/')
        val norm = clean.lowercase()
        if (!norm.startsWith(STYLE_ICONS_PREFIX)) return null
        val rel = clean.substring(STYLE_ICONS_PREFIX.length)
        return if (rel.isEmpty()) null else "icons/$rel"
    }

    /**
     * Maps `style/1/launcher/{iconsize.xml, icon_mask*, clone_flag_*}` (case-insensitive prefix)
     * to `launcher/<fileName>`, preserving original casing of `<fileName>`.
     */
    fun promoteStyle1LauncherPath(entryName: String): String? {
        val clean = entryName.replace('\\', '/').trimStart('/').trimEnd('/')
        val norm = clean.lowercase()
        if (!norm.startsWith(STYLE_LAUNCHER_PREFIX)) return null
        val rel = clean.substring(STYLE_LAUNCHER_PREFIX.length)
        if (rel.isEmpty() || rel.contains('/')) return null
        val fileName = rel.lowercase()
        val promotable = fileName == "iconsize.xml" ||
            fileName.startsWith("icon_mask") ||
            fileName.startsWith("clone_flag_")
        return if (promotable) "launcher/$rel" else null
    }

    fun isDarkIconEntry(entryName: String): Boolean {
        val norm = promoteStyle1IconPath(entryName)?.lowercase() ?: normalize(entryName).trimStart('/')
        if (norm.startsWith("icons/dark/") && norm.removePrefix("icons/dark/").isNotEmpty()) return true
        // OriginOS 7 supports icons/dynamic_icon/<pkg>/dark/* variants.
        if (norm.startsWith("icons/dynamic_icon/")) {
            val rest = norm.removePrefix("icons/dynamic_icon/")
            val segments = rest.split('/')
            return segments.size >= 3 && segments[1] == "dark"
        }
        return false
    }

    fun isSizeVariantIcon(entryName: String): Boolean {
        val norm = promoteStyle1IconPath(entryName)?.lowercase() ?: normalize(entryName).trimStart('/')
        if (!norm.startsWith("icons/") || !norm.endsWith(".png")) return false
        val stem = norm.substringAfterLast('/').removeSuffix(".png")
        return SIZE_VARIANT_SUFFIXES.any { stem.endsWith(it) && stem.length > it.length }
    }

    fun stripSizeVariantSuffix(stem: String): String {
        val lower = stem.lowercase()
        for (suffix in SIZE_VARIANT_SUFFIXES) {
            if (lower.endsWith(suffix) && stem.length > suffix.length) {
                return stem.substring(0, stem.length - suffix.length)
            }
        }
        return stem
    }

    fun isIconBackdropEntry(entryName: String): Boolean {
        val norm = normalize(entryName)
        if (!norm.startsWith("launcher/")) return false
        val rel = norm.removePrefix("launcher/")
        val fileName = when {
            !rel.contains('/') -> rel
            rel.startsWith("xxxhdpi/") && !rel.removePrefix("xxxhdpi/").contains('/') ->
                rel.removePrefix("xxxhdpi/")
            else -> return false
        }
        return fileName.endsWith(".png") && BACKDROP_PREFIXES.any { fileName.startsWith(it) }
    }

    fun isPreviewEntry(entryName: String): Boolean {
        val norm = normalize(entryName)
        return norm.startsWith("preview/") || norm.startsWith("thumb/") || norm == "thumbnail.png"
    }

    fun isDynamicIconEntry(entryName: String): Boolean = extractDynamicIconPackage(entryName) != null

    fun isStaticIconFile(entryName: String): Boolean {
        val norm = promoteStyle1IconPath(entryName)?.lowercase() ?: normalize(entryName)
        return norm.startsWith("icons/") && !isDynamicIconEntry(norm) && norm.endsWith(".png")
    }

    private fun extractDynamicIconPackage(entryName: String): String? {
        val norm = promoteStyle1IconPath(entryName)?.lowercase() ?: normalize(entryName).trimStart('/')
        if (!norm.startsWith("icons/")) return null
        val rest = norm.removePrefix("icons/")
        val dynamicTail = when {
            rest.startsWith("dynamic_icon/") -> rest.removePrefix("dynamic_icon/")
            else -> {
                val tone = rest.substringBefore('/', missingDelimiterValue = "")
                val afterTone = rest.substringAfter('/', missingDelimiterValue = "")
                if (tone in DYNAMIC_ICON_TONES && afterTone.startsWith("dynamic_icon/")) {
                    afterTone.removePrefix("dynamic_icon/")
                } else {
                    return null
                }
            }
        }
        val pkg = dynamicTail.substringBefore('/')
        return pkg.takeIf { it.isNotEmpty() }
    }

    fun isLauncherIconSupportEntry(entryName: String): Boolean {
        val norm = normalize(entryName)
        if (!norm.startsWith("launcher/")) return false
        val fileName = norm.substringAfterLast('/')
        return fileName == "iconsize.xml" || fileName.startsWith("icon_mask")
    }

    fun isCloneFlagEntry(entryName: String): Boolean {
        val norm = normalize(entryName).trimStart('/')
        if (!norm.startsWith("launcher/") && !norm.startsWith(STYLE_LAUNCHER_PREFIX)) return false
        val fileName = norm.substringAfterLast('/')
        return fileName.startsWith("clone_flag_")
    }

    fun matchesInstalledPackage(entryName: String, installedLower: Set<String>): Boolean {
        return matchesInstalledPackageExpanded(entryName, expandInstalledAliases(installedLower))
    }

    fun matchesInstalledPackageExpanded(entryName: String, expandedLower: Set<String>): Boolean {
        val norm = promoteStyle1IconPath(entryName)?.lowercase() ?: normalize(entryName)
        if (!norm.startsWith("icons/")) return true

        val dynamicPkg = extractDynamicIconPackage(norm)
        if (dynamicPkg != null) {
            if (dynamicPkg in expandedLower) return true
            val aliases = DYNAMIC_COMPONENT_ALIASES[dynamicPkg]
            return aliases != null && aliases.any { it in expandedLower }
        }

        val fileName = norm.removePrefix("icons/").substringAfterLast('/')
        val stem = fileName.substringBeforeLast('.', missingDelimiterValue = fileName)
        if (stem.isEmpty()) return false
        // Keep generic non-package slots untouched.
        if (!stem.contains('.')) return true
        if (stem in expandedLower) return true

        // Strip known vivo size variants (_single_1x1 / _single_2x2 / _1x1) first so packages
        // containing underscores (e.g. com.foo_bar.app_single_1x1.png) stay matched.
        val variantStripped = stripSizeVariantSuffix(stem)
        if (matchesPackageOrParent(variantStripped, expandedLower)) return true

        // Support legacy widget/activity variants like <pkg>_1x2 or <pkg>_<Activity>.
        val baseStem = variantStripped.substringBefore('_')
        if (baseStem != variantStripped && matchesPackageOrParent(baseStem, expandedLower)) {
            return true
        }
        return false
    }

    private fun matchesPackageOrParent(stem: String, expandedLower: Set<String>): Boolean {
        if (stem.isEmpty()) return false
        if (stem in expandedLower) return true
        var candidate = stem
        while (true) {
            val dot = candidate.lastIndexOf('.')
            if (dot <= 0) break
            candidate = candidate.substring(0, dot)
            if (candidate in expandedLower) return true
        }
        return false
    }
}
