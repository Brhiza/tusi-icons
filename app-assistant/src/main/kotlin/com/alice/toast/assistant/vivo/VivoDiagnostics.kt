package com.alice.toast.assistant.vivo

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.alice.toast.assistant.privilege.PrivilegeManager
import com.alice.toast.assistant.privilege.ShellEscaping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class VivoOsProfile(
    val label: String,
    val preferBbkCore: Boolean,
    val dynamicIconsDefault: Boolean,
) {
    ORIGIN_OS_7_PLUS("OriginOS 7", preferBbkCore = true, dynamicIconsDefault = true),
    ORIGIN_OS_6("OriginOS 6", preferBbkCore = true, dynamicIconsDefault = true),
    ORIGIN_OS_5("OriginOS 5", preferBbkCore = true, dynamicIconsDefault = true),
    ORIGIN_OS_4("OriginOS 4", preferBbkCore = true, dynamicIconsDefault = true),
    ORIGIN_OS_LEGACY("OriginOS 旧版 / Funtouch", preferBbkCore = false, dynamicIconsDefault = false),
    FUNTOUCH_GLOBAL("Funtouch OS 海外版", preferBbkCore = false, dynamicIconsDefault = false),
    UNKNOWN("通用 vivo 兼容", preferBbkCore = true, dynamicIconsDefault = false),
}

internal fun classifyVivoOsProfile(
    displayId: String,
    romVersion: String,
    isOverseas: Boolean,
    sdkInt: Int,
): VivoOsProfile {
    if (isOverseas) return VivoOsProfile.FUNTOUCH_GLOBAL
    val romMajor = Regex("""(\d+(?:\.\d+)?)""")
        .find(romVersion.trim())
        ?.groupValues
        ?.getOrNull(1)
        ?.toFloatOrNull()
    val originMajor = Regex("""OriginOS\s*(\d+)""", RegexOption.IGNORE_CASE)
        .find(displayId)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
    return when {
        (romMajor != null && romMajor >= 17f) || (originMajor != null && originMajor >= 7) || sdkInt >= 37 -> VivoOsProfile.ORIGIN_OS_7_PLUS
        (romMajor != null && romMajor >= 16f) || originMajor == 6 || sdkInt >= 36 -> VivoOsProfile.ORIGIN_OS_6
        (romMajor != null && romMajor >= 15f) || originMajor == 5 || sdkInt >= 35 -> VivoOsProfile.ORIGIN_OS_5
        (romMajor != null && romMajor >= 14f) || originMajor == 4 || sdkInt == 34 -> VivoOsProfile.ORIGIN_OS_4
        displayId.contains("Origin", ignoreCase = true) ||
            displayId.contains("Funtouch", ignoreCase = true) ||
            sdkInt in 29..33 -> VivoOsProfile.ORIGIN_OS_LEGACY
        else -> VivoOsProfile.UNKNOWN
    }
}

data class RemoteItzEntry(
    val fileName: String,
    val sizeBytes: Long,
    val modifiedEpochSec: Long = 0L,
    val remoteDir: String = VivoPaths.BBKCORE_DWD_THEME_DIR,
) {
    val fullPath: String get() = "${remoteDir.trimEnd('/')}/$fileName"
}

enum class PlaceholderStatus {
    READY,
    PROBE_ERROR,
    SELINUX_BLOCKED,
    WRONG_CATEGORY_ONLY,
    EMPTY,
}

enum class WorkspaceCapability {
    PROBING,
    FULL_REPLACE,
    EXPORT_ONLY,
    CHANNEL_ERROR,
}

data class VivoDiagnosticReport(
    val manufacturer: String = Build.MANUFACTURER.orEmpty(),
    val model: String = Build.MODEL.orEmpty(),
    val androidVersion: String = Build.VERSION.RELEASE.orEmpty(),
    val sdkInt: Int = Build.VERSION.SDK_INT,
    val originOsVersion: String = "",
    val romVersion: String = "",
    val isOverseas: Boolean = false,
    val osProfile: VivoOsProfile = VivoOsProfile.UNKNOWN,
    val iThemeInstalled: Boolean = false,
    val iThemeVersion: String = "",
    val activeDwdDir: String = VivoPaths.BBKCORE_DWD_THEME_DIR,
    val dwdExists: Boolean = false,
    val dwdReadable: Boolean = false,
    val dwdWritable: Boolean = false,
    val dwdAccessDenied: Boolean = false,
    val detectedOfficialThemeCount: Int = 0,
    val detectedIconPackCount: Int = 0,
    val userId: Int = 0,
    val dwdEntries: List<RemoteItzEntry> = emptyList(),
    val checkError: String? = null,
    val checkedWithChannel: String = "",
    val hasProbed: Boolean = false,
) {
    val placeholderStatus: PlaceholderStatus
        get() = when {
            dwdEntries.isNotEmpty() -> PlaceholderStatus.READY
            !checkError.isNullOrBlank() -> PlaceholderStatus.PROBE_ERROR
            dwdAccessDenied || (dwdExists && !dwdWritable) -> PlaceholderStatus.SELINUX_BLOCKED
            detectedOfficialThemeCount > 0 || detectedIconPackCount > 0 -> PlaceholderStatus.WRONG_CATEGORY_ONLY
            else -> PlaceholderStatus.EMPTY
        }

    val capability: WorkspaceCapability
        get() = when {
            !hasProbed -> WorkspaceCapability.PROBING
            !checkError.isNullOrBlank() -> WorkspaceCapability.CHANNEL_ERROR
            placeholderStatus == PlaceholderStatus.SELINUX_BLOCKED -> WorkspaceCapability.EXPORT_ONLY
            else -> WorkspaceCapability.FULL_REPLACE
        }

    val canReplacePlaceholder: Boolean get() = capability == WorkspaceCapability.FULL_REPLACE
    val isExportOnlyMode: Boolean get() = capability == WorkspaceCapability.EXPORT_ONLY

    val isVivoFamily: Boolean
        get() {
            val m = manufacturer.lowercase()
            return m.contains("vivo") || m.contains("iqoo")
        }
}

internal data class ParsedDiagnosticsProbe(
    val displayId: String,
    val romVersion: String,
    val isOverseas: Boolean,
    val existingDirs: Set<String>,
    val writableDirs: Set<String>,
    val dwdEntries: List<RemoteItzEntry>,
    val readableDirs: Set<String> = emptySet(),
    val deniedDirs: Set<String> = emptySet(),
    val officialHintCount: Int = 0,
    val iconPackHintCount: Int = 0,
)

internal fun isValidDwdItzFileName(fileName: String): Boolean {
    if (fileName.isEmpty()) return false
    if (fileName.any {
            it == '/' || it == '\\' || it == '|' || it == '\r' || it == '\n' ||
                it == '\u0000' || it.code < 0x20 || it.code == 0x7F
        }
    ) {
        return false
    }
    val name = fileName.trim()
    if (name.isEmpty() || name != fileName || name.startsWith(".") || name.contains("..")) return false
    val lower = name.lowercase()
    if (!lower.endsWith(".itz")) return false
    if (lower.endsWith(".bak.itz") ||
        lower.endsWith(".tmp.itz") ||
        lower.contains(".__toast_tmp__") ||
        lower.contains(".__toast_") ||
        lower.contains(".__tmp__")
    ) {
        return false
    }
    return true
}

internal fun parseDiagnosticsProbeOutput(
    stdout: String,
    fallbackDisplayId: String = "",
    fallbackRomVersion: String = "",
    fallbackOverseas: Boolean = false,
    allowedDirs: Set<String> = VivoPaths.candidateDwdDirsFor(preferBbkCore = true, userId = 0).toSet(),
): ParsedDiagnosticsProbe {
    val normalizedAllowed = allowedDirs.mapNotNull { VivoPaths.normalizePosixPath(it) }.toSet()
    var shellDisplay = fallbackDisplayId
    var shellRom = fallbackRomVersion
    var shellOverseas = fallbackOverseas
    val existingDirs = LinkedHashSet<String>()
    val readableDirs = LinkedHashSet<String>()
    val deniedDirs = LinkedHashSet<String>()
    val writableDirs = LinkedHashSet<String>()
    var officialHintCount = 0
    var iconPackHintCount = 0
    val entries = mutableListOf<RemoteItzEntry>()
    for (line in stdout.lines()) {
        val trimmed = line.trim()
        when {
            trimmed.startsWith("__DISPLAY__|") -> {
                val v = trimmed.removePrefix("__DISPLAY__|").trim()
                if (v.isNotEmpty()) shellDisplay = v
            }
            trimmed.startsWith("__ROM__|") -> {
                val v = trimmed.removePrefix("__ROM__|").trim()
                if (v.isNotEmpty()) shellRom = v
            }
            trimmed.startsWith("__OVERSEAS__|") -> {
                val v = trimmed.removePrefix("__OVERSEAS__|").trim()
                if (v.isNotEmpty()) shellOverseas = v.equals("yes", ignoreCase = true)
            }
            trimmed.startsWith("__DIR__|") -> {
                val parts = trimmed.split('|', limit = 3)
                if (parts.size == 3) {
                    val dir = VivoPaths.normalizePosixPath(parts[1].trim())
                    if (dir != null && dir in normalizedAllowed) {
                        when (parts[2].trim()) {
                            "EXISTS" -> existingDirs += dir
                            "READABLE" -> readableDirs += dir
                            "DENIED" -> deniedDirs += dir
                            "WRITABLE" -> writableDirs += dir
                        }
                    }
                }
            }
            trimmed.startsWith("__HINT__|") -> {
                val parts = trimmed.split('|', limit = 3)
                if (parts.size == 3) {
                    val count = parts[2].trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
                    when (parts[1].trim()) {
                        "OFFICIAL" -> officialHintCount += count
                        "ICONS" -> iconPackHintCount += count
                    }
                }
            }
            trimmed.startsWith("__FILE__|") -> {
                val parts = trimmed.split('|', limit = 5)
                if (parts.size == 5) {
                    val dir = VivoPaths.normalizePosixPath(parts[1].trim())
                    val size = parts[2].trim().toLongOrNull() ?: -1L
                    val modified = parts[3].trim().toLongOrNull() ?: -1L
                    val name = parts[4].trim()
                    if (dir != null && dir in normalizedAllowed && size >= 0L && modified >= 0L && isValidDwdItzFileName(name)) {
                        entries += RemoteItzEntry(
                            fileName = name,
                            sizeBytes = size,
                            modifiedEpochSec = modified,
                            remoteDir = dir,
                        )
                    }
                }
            }
        }
    }
    return ParsedDiagnosticsProbe(
        displayId = shellDisplay,
        romVersion = shellRom,
        isOverseas = shellOverseas,
        existingDirs = existingDirs,
        writableDirs = writableDirs,
        dwdEntries = entries.sortedWith(
            compareByDescending<RemoteItzEntry> { it.modifiedEpochSec }
                .thenBy { it.fileName.lowercase() },
        ),
        readableDirs = readableDirs,
        deniedDirs = deniedDirs,
        officialHintCount = officialHintCount,
        iconPackHintCount = iconPackHintCount,
    )
}

internal fun buildDiagnosticsProbeCommand(
    allDirs: List<String>,
    officialHintDirs: List<String>,
    iconPackHintDirs: List<String>,
): String {
    val quotedAllDirs = allDirs.joinToString(" ") { ShellEscaping.singleQuote(it) }
    val quotedOfficialDirs = officialHintDirs.joinToString(" ") { ShellEscaping.singleQuote(it) }
    val quotedIconDirs = iconPackHintDirs.joinToString(" ") { ShellEscaping.singleQuote(it) }
    return """
        __nl=${'$'}(printf '\nX'); __nl=${'$'}{__nl%X}
        __cr=${'$'}(printf '\r')
        echo "__DISPLAY__|$(getprop ro.vivo.os.build.display.id)"
        echo "__ROM__|$(getprop ro.vivo.os.version)"
        echo "__OVERSEAS__|$(getprop ro.vivo.product.overseas)"
        for d in $quotedAllDirs; do
          if [ -d "${'$'}d" ] && [ ! -L "${'$'}d" ]; then
            echo "__DIR__|${'$'}d|EXISTS"
            if [ -w "${'$'}d" ]; then
              echo "__DIR__|${'$'}d|WRITABLE"
            fi
            if ls "${'$'}d" >/dev/null 2>&1; then
              echo "__DIR__|${'$'}d|READABLE"
              for f in "${'$'}d"/*; do
                [ -f "${'$'}f" ] && [ ! -L "${'$'}f" ] || continue
                nm=${'$'}(basename -- "${'$'}f")
                case "${'$'}nm" in
                  ""|.*|*'/'*|*'..'*|*'\'*|*"|"*|*"${'$'}__cr"*|*"${'$'}__nl"*) continue ;;
                esac
                sz=${'$'}(wc -c < "${'$'}f" 2>/dev/null || echo 0)
                mt=${'$'}(stat -c %Y "${'$'}f" 2>/dev/null || echo 0)
                echo "__FILE__|${'$'}d|${'$'}sz|${'$'}mt|${'$'}nm"
              done
            else
              echo "__DIR__|${'$'}d|DENIED"
            fi
          fi
        done
        for d in $quotedOfficialDirs; do
          if [ -d "${'$'}d" ] && [ ! -L "${'$'}d" ] && ls "${'$'}d" >/dev/null 2>&1; then
            cnt=0
            for f in "${'$'}d"/*; do
              [ -f "${'$'}f" ] && [ ! -L "${'$'}f" ] || continue
              nm=${'$'}(basename -- "${'$'}f")
              case "${'$'}nm" in
                .*|*'/'*|*'..'*|*'\'*|*"|"*|*"${'$'}__cr"*|*"${'$'}__nl"*) ;;
                *.bak.itz|*.tmp.itz|*__toast_tmp__*|*__toast_*|*.__tmp__*) ;;
                *.itz|*.ITZ) cnt=${'$'}((cnt + 1)) ;;
              esac
            done
            if [ "${'$'}cnt" -gt 0 ]; then
              echo "__HINT__|OFFICIAL|${'$'}cnt"
            fi
          fi
        done
        for d in $quotedIconDirs; do
          if [ -d "${'$'}d" ] && [ ! -L "${'$'}d" ] && ls "${'$'}d" >/dev/null 2>&1; then
            cnt=0
            for f in "${'$'}d"/*; do
              [ -f "${'$'}f" ] && [ ! -L "${'$'}f" ] || continue
              nm=${'$'}(basename -- "${'$'}f")
              case "${'$'}nm" in
                .*|*'/'*|*'..'*|*'\'*|*"|"*|*"${'$'}__cr"*|*"${'$'}__nl"*) ;;
                *.bak.itz|*.tmp.itz|*__toast_tmp__*|*__toast_*|*.__tmp__*) ;;
                *.itz|*.ITZ) cnt=${'$'}((cnt + 1)) ;;
              esac
            done
            if [ "${'$'}cnt" -gt 0 ]; then
              echo "__HINT__|ICONS|${'$'}cnt"
            fi
          fi
        done
        true
    """.trimIndent()
}

internal fun buildDiagnosticReportFromProbe(
    parsed: ParsedDiagnosticsProbe,
    sdkInt: Int,
    iThemeInstalled: Boolean,
    iThemeVersion: String,
    checkedWithChannel: String,
    userId: Int = 0,
    probeError: String? = null,
): VivoDiagnosticReport {
    val shellOriginOs = parsed.displayId.ifBlank { parsed.romVersion }
    val osProfile = classifyVivoOsProfile(parsed.displayId, parsed.romVersion, parsed.isOverseas, sdkInt)
    if (probeError != null) {
        return VivoDiagnosticReport(
            originOsVersion = shellOriginOs,
            romVersion = parsed.romVersion,
            isOverseas = parsed.isOverseas,
            osProfile = osProfile,
            iThemeInstalled = iThemeInstalled,
            iThemeVersion = iThemeVersion,
            userId = userId,
            checkError = probeError,
            checkedWithChannel = checkedWithChannel,
            hasProbed = true,
        )
    }

    val candidateDirs = VivoPaths.candidateDwdDirsFor(osProfile.preferBbkCore, userId)
    val primaryDir = candidateDirs.first()
    val primaryBlocked = osProfile.preferBbkCore && (
        primaryDir in parsed.deniedDirs ||
            (primaryDir in parsed.existingDirs && primaryDir !in parsed.writableDirs)
        )

    if (parsed.dwdEntries.isEmpty() && primaryBlocked) {
        return VivoDiagnosticReport(
            originOsVersion = shellOriginOs,
            romVersion = parsed.romVersion,
            isOverseas = parsed.isOverseas,
            osProfile = osProfile,
            iThemeInstalled = iThemeInstalled,
            iThemeVersion = iThemeVersion,
            activeDwdDir = primaryDir,
            dwdExists = true,
            dwdReadable = primaryDir in parsed.readableDirs,
            dwdWritable = false,
            dwdAccessDenied = true,
            detectedOfficialThemeCount = parsed.officialHintCount,
            detectedIconPackCount = parsed.iconPackHintCount,
            userId = userId,
            dwdEntries = emptyList(),
            checkedWithChannel = checkedWithChannel,
            hasProbed = true,
        )
    }

    val dirsWithFiles = parsed.dwdEntries.map { it.remoteDir }.toSet()
    val activeDir = candidateDirs.firstOrNull { it in dirsWithFiles }
        ?: candidateDirs.firstOrNull { it in parsed.writableDirs }
        ?: candidateDirs.firstOrNull { it in parsed.existingDirs }
        ?: primaryDir

    val dwdExists = activeDir in parsed.existingDirs
    val dwdReadable = activeDir in parsed.readableDirs
    val dwdWritable = activeDir in parsed.writableDirs
    val dwdAccessDenied = parsed.dwdEntries.isEmpty() && (
        activeDir in parsed.deniedDirs ||
            (activeDir in parsed.existingDirs && activeDir !in parsed.writableDirs)
        )

    return VivoDiagnosticReport(
        originOsVersion = shellOriginOs,
        romVersion = parsed.romVersion,
        isOverseas = parsed.isOverseas,
        osProfile = osProfile,
        iThemeInstalled = iThemeInstalled,
        iThemeVersion = iThemeVersion,
        activeDwdDir = activeDir,
        dwdExists = dwdExists,
        dwdReadable = dwdReadable,
        dwdWritable = dwdWritable,
        dwdAccessDenied = dwdAccessDenied,
        detectedOfficialThemeCount = parsed.officialHintCount,
        detectedIconPackCount = parsed.iconPackHintCount,
        userId = userId,
        dwdEntries = parsed.dwdEntries,
        checkedWithChannel = checkedWithChannel,
        hasProbed = true,
    )
}

object VivoDiagnostics {
    suspend fun run(
        context: Context,
        privilegeManager: PrivilegeManager,
    ): VivoDiagnosticReport = withContext(Dispatchers.IO) {
        val (iThemeInstalled, iThemeVersion) = runCatching {
            val info = context.packageManager.getPackageInfo(VivoPaths.ITHEME_PACKAGE, 0)
            true to (info.versionName ?: "未知版本")
        }.getOrDefault(false to "")

        val originOs = readSystemPropFallback("ro.vivo.os.build.display.id")
        val fallbackRom = readSystemPropFallback("ro.vivo.os.version")
        val fallbackOverseas = readSystemPropFallback("ro.vivo.product.overseas").equals("yes", ignoreCase = true)
        val fallbackProfile = classifyVivoOsProfile(originOs, fallbackRom, fallbackOverseas, Build.VERSION.SDK_INT)
        val currentUserId = runCatching { Process.myUid() / 100_000 }.getOrDefault(0)
        val executor = privilegeManager.activeExecutor()
        if (executor == null) {
            return@withContext VivoDiagnosticReport(
                originOsVersion = originOs.ifBlank { fallbackRom },
                romVersion = fallbackRom,
                isOverseas = fallbackOverseas,
                osProfile = fallbackProfile,
                iThemeInstalled = iThemeInstalled,
                iThemeVersion = iThemeVersion,
                userId = currentUserId,
                checkedWithChannel = "未授权",
            )
        }

        val allDirs = VivoPaths.candidateDwdDirsFor(preferBbkCore = true, userId = currentUserId)
        val probeCmd = buildDiagnosticsProbeCommand(
            allDirs = allDirs,
            officialHintDirs = VivoPaths.officialHintDirsFor(currentUserId),
            iconPackHintDirs = VivoPaths.iconPackHintDirsFor(currentUserId),
        )

        val probe = executor.exec(probeCmd)
        val parsed = parseDiagnosticsProbeOutput(
            stdout = probe.stdout,
            fallbackDisplayId = originOs,
            fallbackRomVersion = fallbackRom,
            fallbackOverseas = fallbackOverseas,
            allowedDirs = allDirs.toSet(),
        )
        buildDiagnosticReportFromProbe(
            parsed = parsed,
            sdkInt = Build.VERSION.SDK_INT,
            iThemeInstalled = iThemeInstalled,
            iThemeVersion = iThemeVersion,
            checkedWithChannel = executor.channel.label,
            userId = currentUserId,
            probeError = if (!probe.ok) probe.bestMessage("读取 .dwd 目录失败") else null,
        )
    }

    fun formatDiagnosticSummary(
        report: VivoDiagnosticReport,
        appVersion: String,
        channelLabel: String,
        backupCount: Int,
    ): String {
        val brandModel = listOf(report.manufacturer.trim(), report.model.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifBlank { "未知机型" }
        val systemVersion = report.originOsVersion.ifBlank { report.romVersion }.ifBlank { "未知" }
        val iThemeText = if (report.iThemeInstalled) {
            report.iThemeVersion.ifBlank { "已安装" }
        } else {
            "未安装"
        }
        val shortDir = VivoPaths.shortDwdDirLabel(report.activeDwdDir)
            .takeUnless { it.startsWith('/') }
            ?: "自定义 .dwd 目录"
        val dirState = when {
            report.dwdAccessDenied -> "系统限制读写（需 Root）"
            !report.dwdExists -> "不存在"
            report.dwdWritable -> "可写"
            else -> "只读"
        }
        val effectiveChannel = channelLabel.ifBlank { report.checkedWithChannel }.ifBlank { "未授权" }
        val modeLabel = when (report.capability) {
            WorkspaceCapability.FULL_REPLACE -> "完整替换"
            WorkspaceCapability.EXPORT_ONLY -> "仅导出"
            WorkspaceCapability.CHANNEL_ERROR -> "通道异常"
            WorkspaceCapability.PROBING -> "检测中"
        }
        val otherCategoryParts = buildList {
            if (report.detectedOfficialThemeCount > 0) add("官方主题 ${report.detectedOfficialThemeCount}")
            if (report.detectedIconPackCount > 0) add("独立图标 ${report.detectedIconPackCount}")
        }
        return buildString {
            appendLine("吐司主题助手 v${appVersion.ifBlank { "未知" }}")
            appendLine("机型：$brandModel")
            appendLine("Android：${report.androidVersion.ifBlank { "未知" }}（API ${report.sdkInt}）")
            appendLine("系统：$systemVersion / ${report.osProfile.label}")
            appendLine("i主题：$iThemeText")
            appendLine("通道：$effectiveChannel")
            appendLine("模式：$modeLabel")
            appendLine("目录：$shortDir（$dirState）")
            appendLine("占位包：${report.dwdEntries.size} 个 .itz")
            if (report.dwdEntries.isEmpty() && otherCategoryParts.isNotEmpty()) {
                appendLine("其他分类：${otherCategoryParts.joinToString(" / ")}")
            }
            append("备份：${backupCount.coerceAtLeast(0)} 份")
            if (!report.checkError.isNullOrBlank()) {
                append("\n状态：读取存在异常")
            }
        }
    }

    private fun readSystemPropFallback(key: String): String {
        return runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val get = cls.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, key, "") as? String).orEmpty()
        }.getOrDefault("")
    }
}
