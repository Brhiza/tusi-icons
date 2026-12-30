package com.alice.toast

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeEdgeFade
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeCenteredContent
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.preference.OrangePreferenceCategory
import com.orange.preference.OrangePreferenceDivider
import com.orange.preference.OrangeSwitchPreference
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText

@Composable
private fun OsVersionChipRow(
    options: List<Pair<String, String>>,
    selected: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .orangeEdgeFade(
                fadeStart = scroll.canScrollBackward,
                fadeEnd = scroll.canScrollForward,
                fadeWidth = 18.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (key, label) ->
            OrangeChip(
                label = label,
                selected = key == selected,
                minHeight = UiHeight.ChipCompact,
                enabled = enabled,
                onClick = { onSelect(key) },
            )
        }
        trailing?.invoke()
    }
}

/**
 * Dedicated full-screen export & install center replacing the overloaded `ExportSheet`.
 * Clearly separates selecting a format/options from executing export or installation.
 */
@Composable
internal fun ExportCenterPage(
    state: ToastAppState,
    contentPadding: PaddingValues,
    onInstallApk: (Boolean) -> Unit,
    onExportFile: (ExportDialog, Boolean) -> Unit,
    onUninstallCustomPack: () -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) {
        state.refreshInstalledCustomPack()
    }
    val ctx = LocalContext.current
    val colors = OrangeTheme.colors
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val deviceOnly = state.preferredExportDeviceOnly
    val compat192 = state.vivoCompat192
    val selectedFormat = state.preferredExportFormat

    var vivoOsTarget by remember { mutableStateOf(ThemeExport.getVivoOsTarget(ctx)) }
    var miuiOsTarget by remember { mutableStateOf(ThemeExport.getMiuiOsTarget(ctx)) }
    var colorOsTarget by remember { mutableStateOf(ThemeExport.getColorOsTarget(ctx)) }
    var showCompat by remember { mutableStateOf(false) }

    val vivoDetected = remember { ThemeExport.detectedVivoOsLabel() }
    val miuiDetected = remember { ThemeExport.detectedMiuiOsLabel() }
    val miuiDetectedUi = remember { ThemeExport.detectedMiuiUiVersion() }
    val colorDetected = remember { ThemeExport.detectedColorOsLabel() }
    val honorDetected = remember { ThemeExport.detectedHonorOsLabel() }
    val huaweiDetected = remember { ThemeExport.detectedHuaweiOsLabel() }
    val vivoTargetLabel = when (vivoOsTarget) {
        "legacy" -> "OriginOS 4–6"
        "os7" -> "OriginOS 7+"
        else -> vivoDetected
    }
    val miuiTargetLabel = when (miuiOsTarget) {
        "14" -> "MIUI 12–14"
        "15" -> "澎湃 1–2"
        "17" -> "澎湃 3–4"
        else -> miuiDetected
    }
    val miuiTargetUi = when (miuiOsTarget) {
        "14" -> 14
        "15" -> 15
        "17" -> 17
        else -> miuiDetectedUi
    }
    val colorTargetLabel = when (colorOsTarget) {
        "14000" -> "ColorOS 14"
        "15000" -> "ColorOS 15"
        "16000" -> "ColorOS 16"
        "17000" -> "ColorOS 17"
        else -> colorDetected
    }
    val isVivoOs7 = vivoOsTarget == "os7" || (vivoOsTarget == "auto" && vivoDetected.contains("7"))
    val isFull = state.fullThemeSupport.available && state.exportFullTheme
    val isVendorTheme = selectedFormat in listOf(
        ExportDialog.VIVO,
        ExportDialog.COMPAT,
        ExportDialog.HUAWEI,
        ExportDialog.HONOR,
        ExportDialog.XIAOMI,
        ExportDialog.OPPO,
    )

    fun selectFormat(base: ExportDialog) {
        state.rememberExportPreference(base, deviceOnly)
    }

    fun executePrimary() {
        state.rememberExportPreference(selectedFormat, deviceOnly)
        if (selectedFormat == ExportDialog.APK) {
            onInstallApk(deviceOnly)
        } else {
            onExportFile(state.resolvedExportFormat(selectedFormat), deviceOnly)
        }
        onBack()
    }

    fun themeSummary(fmt: ExportDialog): String = when (fmt) {
        ExportDialog.VIVO -> when {
            isFull -> "$vivoTargetLabel · 完整主题${if (compat192) " · 192 px" else ""}"
            compat192 -> "$vivoTargetLabel · 仅图标 · 192 px 兼容"
            else -> "$vivoTargetLabel · 仅图标 · 240 px"
        }
        ExportDialog.HUAWEI -> {
            val osTag = if (huaweiDetected.isNotEmpty()) "$huaweiDetected · " else ""
            if (isFull) "${osTag}完整主题" else "${osTag}仅图标 · 需混搭应用"
        }
        ExportDialog.HONOR -> {
            val osTag = if (honorDetected.isNotEmpty()) "$honorDetected · " else ""
            if (isFull) "${osTag}完整主题" else "${osTag}仅图标"
        }
        ExportDialog.XIAOMI -> if (isFull) "$miuiTargetLabel · 完整主题" else "$miuiTargetLabel · 仅图标"
        ExportDialog.OPPO -> if (isFull) "$colorTargetLabel · 完整主题" else "$colorTargetLabel · 推荐用 APK"
        ExportDialog.MAGISK -> "KernelSU / APatch / Magisk 模块"
        ExportDialog.PNG -> "192 px 透明 PNG 压缩包"
        else -> if (deviceOnly) "仅打包已装应用与自选图，自动安装" else "打包完整图库，安装「${Product.CUSTOM}」"
    }

    val formatsPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OrangeCard(
                containerColor = colors.primary.copy(alpha = 0.08f),
                contentPadding = UiSpace.BannerPadding,
            ) {
                OrangeText(
                    text = state.exportSummary(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OrangeSegmentedTabRow(
                tabs = listOf("仅本机应用（推荐）", "完整图库"),
                selectedIndex = if (deviceOnly) 0 else 1,
                onTabSelected = { state.setPreferredExportDeviceOnlyValue(it == 0) },
                accentSelected = true,
                height = UiHeight.SegmentedTab,
                cornerRadius = UiRadius.Card,
            )

            val allFormats = listOf(
                ExportDialog.APK to "推荐",
                ExportDialog.VIVO to null,
                ExportDialog.HUAWEI to null,
                ExportDialog.HONOR to null,
                ExportDialog.XIAOMI to null,
                ExportDialog.OPPO to null,
                ExportDialog.MAGISK to null,
                ExportDialog.PNG to null,
            )
            allFormats.forEach { (fmt, badge) ->
                val isSelected = selectedFormat == fmt || (fmt == ExportDialog.VIVO && selectedFormat == ExportDialog.COMPAT)
                OrangeCard(
                    modifier = if (isSelected) {
                        Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(UiRadius.Card))
                    } else {
                        Modifier
                    },
                    containerColor = if (isSelected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                    contentPadding = UiSpace.CardPadding,
                    onClick = { selectFormat(fmt) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ToastExportIcon(
                            size = 20.dp,
                            tint = if (isSelected) colors.primary else colors.textSecondary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    text = fmt.label,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isSelected) colors.primary else colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (badge != null) {
                                    OrangeTag(badge, tone = OrangeTagTone.Primary)
                                }
                            }
                            OrangeText(
                                text = themeSummary(fmt),
                                fontSize = 11.5.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isSelected) {
                            ToastCheckIcon(size = 18.dp, tint = colors.primary)
                        }
                    }
                }
            }
        }
    }

    val optionsPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (selectedFormat == ExportDialog.APK) {
                OrangePreferenceCategory(title = "个性版 APK 选项") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeText(
                            text = "导出后直接唤起系统安装，也可以仅保存 APK 文件。",
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OrangePreferenceDivider()
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrangeChip(
                            label = "仅另存 APK",
                            minHeight = UiHeight.Chip,
                            enabled = !state.exportBusy,
                            onClick = {
                                onExportFile(ExportDialog.APK, deviceOnly)
                                onBack()
                            },
                        )
                        state.installedCustomPack?.let { installed ->
                            val hasConflict = installed.conflict != CustomPack.Conflict.NONE
                            OrangeChip(
                                label = if (hasConflict) "卸载旧个性版（冲突）" else "卸载已装个性版",
                                selected = hasConflict,
                                minHeight = UiHeight.Chip,
                                enabled = !state.exportBusy,
                                onClick = onUninstallCustomPack,
                            )
                        }
                    }
                }
            } else if (isVendorTheme) {
                val vendorFooter = when (selectedFormat) {
                    ExportDialog.XIAOMI -> if (isFull) {
                        "小米大陆稳定版需通过设计师账号或第三方工具导入，可整包应用或在「混搭」中按需勾选；第三方主题可能触发系统校验或试用限制。"
                    } else {
                        "小米大陆稳定版需通过设计师账号或第三方工具导入，导入后在「混搭 → 图标」中应用；第三方主题可能触发系统校验或试用限制。"
                    }
                    ExportDialog.VIVO, ExportDialog.COMPAT -> if (isFull) {
                        "OriginOS 7 仅换图标可直接安装个性版 APK；应用完整主题推荐配合「吐司图标助手」按模块替换。"
                    } else {
                        "OriginOS 7（2026-12 更新起）支持原生安装个性版 APK（设置 → 桌面、锁屏与壁纸 → 图标 → 已下载）；旧版 OriginOS 4–6 请导出 .itz 配合助手或 VFont 应用。"
                    }
                    ExportDialog.OPPO -> "仅换图标建议优先安装个性版 APK（无试用限制）；主题商店 17.27+ 已收紧本地 .theme 导入，完整主题请配合兼容工具使用。"
                    ExportDialog.HUAWEI -> "适配 EMUI 10–12 / 鸿蒙 2–4（含折叠屏/平板预览与播控中心）；纯血鸿蒙 5/6 暂不支持本地 .hwt 导入。"
                    ExportDialog.HONOR -> "适配 MagicOS 7–11（控容 ≤96 MB）；混搭应用状态栏时建议同步勾选控制中心。"
                    else -> "第三方主题包可能触发系统校验或试用限制，并非图标包本身问题；可搜索对应机型的导入方法。"
                }
                OrangePreferenceCategory(
                    title = "${selectedFormat.shortTitle(compat192)} 选项",
                    footer = vendorFooter,
                ) {
                    if (state.fullThemeSupport.available) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 10.dp),
                        ) {
                            OrangeSegmentedTabRow(
                                tabs = listOf("完整风格主题", "仅图标（混搭）"),
                                selectedIndex = if (state.exportFullTheme) 0 else 1,
                                onTabSelected = { state.setExportFullThemeValue(it == 0) },
                                accentSelected = true,
                                height = UiHeight.SegmentedTab,
                                cornerRadius = UiRadius.Card,
                            )
                        }
                        OrangePreferenceDivider()
                    }
                    OrangeSwitchPreference(
                        title = "包含动态图标",
                        summary = state.dynamicSupport.summary(),
                        checked = state.exportDynamicIcons,
                        onCheckedChange = { state.setExportDynamicIconsValue(it) },
                    )
                    if (selectedFormat in listOf(ExportDialog.VIVO, ExportDialog.COMPAT, ExportDialog.XIAOMI, ExportDialog.OPPO)) {
                        OrangePreferenceDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCompat = !showCompat }
                                .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText(
                                    text = "系统版本与兼容模式",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                )
                                OrangeText(
                                    text = when (selectedFormat) {
                                        ExportDialog.XIAOMI -> "小米 $miuiTargetLabel"
                                        ExportDialog.OPPO -> colorTargetLabel
                                        else -> "vivo $vivoTargetLabel${if (compat192) " · 192 px" else " · 240 px"}"
                                    },
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                )
                            }
                            if (showCompat) {
                                ToastChevronUpIcon(size = 16.dp, tint = colors.primary)
                            } else {
                                ToastChevronDownIcon(size = 16.dp, tint = colors.textSecondary)
                            }
                        }
                        if (showCompat) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = UiSpace.ScreenHorizontal, end = UiSpace.ScreenHorizontal, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                when (selectedFormat) {
                                    ExportDialog.XIAOMI -> {
                                        OsVersionChipRow(
                                            options = listOf("auto" to "自动（$miuiDetected）", "14" to "MIUI 12–14", "15" to "澎湃 1–2", "17" to "澎湃 3–4"),
                                            selected = miuiOsTarget,
                                            enabled = !state.exportBusy,
                                            onSelect = {
                                                miuiOsTarget = it
                                                ThemeExport.setMiuiOsTarget(ctx, it)
                                            },
                                        )
                                        if (miuiTargetUi == 14) {
                                            OrangeText(
                                                text = "经典 MIUI 兼容模式，不适用于澎湃系统。",
                                                fontSize = 11.sp,
                                                color = colors.textTertiary,
                                            )
                                        } else if (miuiTargetUi >= 17) {
                                            OrangeText(
                                                text = "按澎湃 3–4 规范生成，精简桌面配置避免闪退。",
                                                fontSize = 11.sp,
                                                color = colors.textTertiary,
                                            )
                                        }
                                    }
                                    ExportDialog.OPPO -> OsVersionChipRow(
                                        options = listOf("auto" to "自动（$colorDetected）", "14000" to "ColorOS 14", "15000" to "ColorOS 15", "16000" to "ColorOS 16", "17000" to "ColorOS 17"),
                                        selected = colorOsTarget,
                                        enabled = !state.exportBusy,
                                        onSelect = {
                                            colorOsTarget = it
                                            ThemeExport.setColorOsTarget(ctx, it)
                                        },
                                    )
                                    else -> {
                                        OsVersionChipRow(
                                            options = listOf("auto" to "自动（$vivoDetected）", "legacy" to "OriginOS 4–6", "os7" to "OriginOS 7+"),
                                            selected = vivoOsTarget,
                                            enabled = !state.exportBusy,
                                            onSelect = {
                                                vivoOsTarget = it
                                                ThemeExport.setVivoOsTarget(ctx, it)
                                            },
                                            trailing = {
                                                OrangeChip(
                                                    label = "192 px 兼容",
                                                    selected = compat192,
                                                    minHeight = UiHeight.ChipCompact,
                                                    enabled = !state.exportBusy,
                                                    onClick = { state.setVivoCompat192Value(!compat192) },
                                                )
                                            },
                                        )
                                        if (isVivoOs7) {
                                            OrangeText(
                                                text = "OriginOS 7 仅支持动态日历，时钟与天气保持静态主题图标。",
                                                fontSize = 11.sp,
                                                color = colors.textTertiary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (selectedFormat == ExportDialog.MAGISK) {
                OrangePreferenceCategory(title = "模块选项") {
                    OrangeSwitchPreference(
                        title = "包含动态图标",
                        summary = state.dynamicSupport.summary(),
                        checked = state.exportDynamicIcons,
                        onCheckedChange = { state.setExportDynamicIconsValue(it) },
                    )
                    OrangePreferenceDivider()
                    OrangeText(
                        text = "适用于 Magisk / KernelSU / APatch，自动识别 MIUI、澎湃与 OriginOS，刷入重启生效并自动清理图标缓存；卸载模块即可恢复原图标。",
                        fontSize = 12.5.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = UiSpace.ScreenHorizontal, vertical = 12.dp),
                    )
                }
            } else if (selectedFormat == ExportDialog.PNG) {
                OrangePreferenceCategory(title = "图片包说明") {
                    OrangeText(
                        text = "导出 192 px 透明 PNG 压缩包，当前外观与微调效果都会烘焙进图片，方便用于桌面小部件或手动替换。",
                        fontSize = 12.5.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = UiSpace.ScreenHorizontal, vertical = 12.dp),
                    )
                }
            }

            OrangePreferenceCategory(title = "未适配图标遮罩") {
                OrangeSwitchPreference(
                    title = "未适配图标遮罩",
                    summary = "默认关闭，开启后柔化未适配图标",
                    checked = state.exportUnadaptedMask,
                    onCheckedChange = { state.setExportUnadaptedMaskValue(it) },
                )
                if (state.exportUnadaptedMask) {
                    val maskModes = listOf(
                        UnadaptedIconMask.Mode.BOTH to "融合（推荐）",
                        UnadaptedIconMask.Mode.LOCAL_ONLY to "仅本机精修",
                        UnadaptedIconMask.Mode.STATIC_ONLY to "仅桌面遮罩",
                    )
                    if (selectedFormat != ExportDialog.PNG) {
                        OrangePreferenceDivider()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 10.dp),
                        ) {
                            OrangeSegmentedTabRow(
                                tabs = maskModes.map { it.second },
                                selectedIndex = maskModes.indexOfFirst { it.first == state.exportUnadaptedMaskMode }.coerceAtLeast(0),
                                onTabSelected = { idx -> state.setExportUnadaptedMaskModeValue(maskModes[idx].first) },
                                accentSelected = true,
                                height = UiHeight.SegmentedTab,
                                cornerRadius = UiRadius.Card,
                            )
                        }
                    }
                    OrangePreferenceDivider()
                    val previewBg = if (state.hasBackdropStudio) state.effectiveBackdrop() else null
                    val previewTone = state.effectiveGlobalTone()
                    val samples = remember(Product.STYLE, previewBg, previewTone) {
                        UnadaptedIconMask.renderPreviewSamples(ctx, Product.STYLE, previewBg, previewTone, 0, 96)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        samples.forEach { pair ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Image(
                                    bitmap = pair.first.asImageBitmap(),
                                    contentDescription = "原标示例",
                                    modifier = Modifier.size(34.dp),
                                    contentScale = ContentScale.Fit,
                                )
                                OrangeText(
                                    text = "→",
                                    fontSize = 12.sp,
                                    color = colors.textTertiary,
                                )
                                Image(
                                    bitmap = pair.second.asImageBitmap(),
                                    contentDescription = "遮罩后示例",
                                    modifier = Modifier.size(34.dp),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val primaryButtonLabel = if (selectedFormat == ExportDialog.APK) {
        "导出并安装（个性版 APK）"
    } else {
        "一键导出 ${selectedFormat.shortTitle(compat192)}"
    }

    FullWidthSubPageScaffold(
        title = "导出与安装",
        contentPadding = contentPadding,
        onBack = onBack,
    ) {
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = UiSpace.TwoPaneMasterWidth,
                masterPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(start = UiSpace.ScreenHorizontal, end = 12.dp, top = 8.dp, bottom = 16.dp),
                    ) {
                        formatsPane()
                    }
                },
                detailPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 8.dp, end = UiSpace.ScreenHorizontal, top = 8.dp, bottom = 16.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .orangeOverScroll(),
                        ) {
                            optionsPane()
                        }
                        OrangeDivider()
                        Spacer(Modifier.height(10.dp))
                        OrangeButton(
                            onClick = ::executePrimary,
                            enabled = !state.exportBusy,
                            style = OrangeButtonStyle.Primary,
                            cornerRadius = UiRadius.Inner,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OrangeText(if (state.exportBusy) "导出中…" else primaryButtonLabel, color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
            )
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                OrangeCenteredContent(maxWidth = UiSpace.SubPageMaxWidth) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        formatsPane()
                        optionsPane()
                    }
                }
            }
            OrangeDivider()
            Box(modifier = Modifier.fillMaxWidth()) {
                OrangeCenteredContent(maxWidth = UiSpace.SubPageMaxWidth) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = UiSpace.ScreenHorizontal, vertical = 10.dp),
                    ) {
                        OrangeButton(
                            onClick = ::executePrimary,
                            enabled = !state.exportBusy,
                            style = OrangeButtonStyle.Primary,
                            cornerRadius = UiRadius.Inner,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OrangeText(if (state.exportBusy) "导出中…" else primaryButtonLabel, color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
