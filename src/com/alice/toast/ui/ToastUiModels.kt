package com.alice.toast

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Immutable
import java.io.File

const val TOAST_ALL = "全部"
const val TOAST_NO_LAUNCHER = "无独立入口"
val TOAST_COPYRIGHT: String
    get() = Product.ORIGINALS_COPYRIGHT

internal enum class WorkbenchView(val label: String) {
    MY_APPS("应用"),
    LIBRARY("图库"),
    SERIES("系列"),
    COMMUNITY("社区"),
}

internal enum class AppsFilter(val label: String) {
    ALL("全部"),
    PENDING("待适配"),
    CUSTOM("已自选"),
}

internal enum class LibraryMode(private val rawLabel: String) {
    ORIGINAL("原创"),
    GENERIC("通用"),
    SMARTISAN("原版"),
    FAVORITES("收藏");

    val label: String
        get() = if (this == SMARTISAN) Product.ORIGINALS_LABEL else rawLabel
}

private val SHORT_LABELS = mapOf(
    "Google Play 游戏" to "Play 游戏",
    "Google 云端硬盘" to "Google 云盘",
)

@Immutable
data class ToastIconEntry(
    val id: String,
    val name: String,
    val nameLower: String,
    val section: String,
    val packages: String,
    val original: String,
    val keywords: String,
    val launcherNote: String,
    val officialOnly: Boolean,
) {
    val shortLabel: String get() = SHORT_LABELS[name] ?: name
    fun matchesSection(type: String): Boolean =
        type == TOAST_ALL || section == type || (type == TOAST_NO_LAUNCHER && launcherNote.isNotEmpty())
    fun searchRank(q: String): Int = when {
        nameLower == q -> 0
        nameLower.startsWith(q) -> 1
        nameLower.contains(q) -> 2
        else -> 3
    }
    fun replaced(enabled: Boolean): Boolean = enabled && original.isNotEmpty()
    fun key(enabled: Boolean): String = if (replaced(enabled)) "s/$original" else "t/$id"
}

data class SingleToneTarget(val key: String, val label: String)
data class AssignIconTarget(val iconKey: String, val iconLabel: String)
data class RedrawTarget(val iconId: String, val iconName: String, val component: String, val appLabel: String)

@Immutable
internal data class IconVariantOption(val key: String, val label: String)

internal data class FeedbackSession(
    val redrawOnly: Boolean,
    val focusedAppId: String? = null,
    val preselectedAppIds: Set<String> = emptySet(),
    val extraApps: List<CustomUiApps.Entry> = emptyList(),
)

internal sealed class AppSubPage {
    data class Feedback(val session: FeedbackSession) : AppSubPage()
    data class InstalledPackPicker(val target: CustomUiApps.Entry) : AppSubPage()
    data class SystemPackages(val initialQuery: String = "") : AppSubPage()
    data class CommunitySubmit(
        val initialItems: List<Pair<CustomUiApps.Entry, String>> = emptyList(),
    ) : AppSubPage()
    data object About : AppSubPage()
    data class AppearanceStudio(val initialTab: Int = 0) : AppSubPage()
    data class SingleIconStudio(val target: SingleToneTarget) : AppSubPage()
    data object ExportCenter : AppSubPage()
    data object SeriesCenter : AppSubPage()
}

data class LocalConfirmState(val bitmap: Bitmap, val entryId: String, val entryLabel: String)

data class ExportResultState(
    val failed: Boolean,
    val message: String,
    val installApkFile: File? = null,
    val needsInstallPermission: Boolean = false,
    val needsUninstallConflict: Boolean = false,
    val isFeedbackZip: Boolean = false,
    val savedUri: Uri? = null,
    val savedMime: String? = null,
    val isVivoItz: Boolean = false,
    val sentRedrawKeys: List<String> = emptyList(),
)
