package com.alice.tusi.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.packer.OnlineThemeExporter
import com.alice.tusi.packer.ThemeExportTarget
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.preference.OrangePreferenceCategory
import com.orange.preference.OrangePreferenceDivider
import com.orange.preference.OrangeSwitchPreference
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExportCenterScreen(
    hub: HubState,
    contentPadding: PaddingValues,
    onExportThemeFile: (ThemeExportTarget, String) -> Unit,
    onSaveCustomApk: (String) -> Unit,
    onExportPngZip: (String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val recipe = hub.activeRecipe
    val primaryMeta = hub.catalogData?.packById?.get(recipe.primaryStyleId)
    val cov = hub.coverageByStyle[recipe.primaryStyleId]
    val deviceTarget = remember { OnlineThemeExporter.detectDeviceTarget() }
    val selected = hub.selectedExportTarget

    val vendorTargets = remember(deviceTarget) {
        val base = listOf(
            ThemeExportTarget.VIVO_ITZ,
            ThemeExportTarget.XIAOMI_MTZ,
            ThemeExportTarget.HUAWEI_HWT,
            ThemeExportTarget.HONOR_HNT,
            ThemeExportTarget.COLOR_THEME,
        )
        listOf(deviceTarget) + base.filter { it != deviceTarget }
    }
    val extraTargets = listOf(
        ThemeExportTarget.CUSTOM_APK,
        ThemeExportTarget.MAGISK,
        ThemeExportTarget.PNG_ZIP,
    )

    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin

    fun targetSubtitle(t: ThemeExportTarget): String = when (t) {
        ThemeExportTarget.VIVO_ITZ -> if (hub.vivoCompat192) ".itz · 192 px" else ".itz · 320 px"
        ThemeExportTarget.XIAOMI_MTZ -> ".mtz · ${if (hub.miuiUiVersion < 15) "MIUI 12–14" else if (hub.miuiUiVersion >= 17) "澎湃 3" else "澎湃 1–2"}"
        ThemeExportTarget.HUAWEI_HWT -> ".hwt"
        ThemeExportTarget.HONOR_HNT -> ".hnt"
        ThemeExportTarget.COLOR_THEME -> ".theme · ColorOS ${hub.colorEditorVersion.take(2)}"
        ThemeExportTarget.CUSTOM_APK -> "纯资源无代码 APK"
        ThemeExportTarget.MAGISK -> "模块 ZIP"
        ThemeExportTarget.PNG_ZIP -> "透明 PNG ZIP"
    }

    fun executePrimary() {
        when (selected) {
            ThemeExportTarget.CUSTOM_APK -> hub.buildAndInstallCustomApk()
            ThemeExportTarget.PNG_ZIP -> onExportPngZip(selected.suggestedFileName(recipe.primaryStyleId))
            else -> onExportThemeFile(selected, selected.suggestedFileName(recipe.primaryStyleId))
        }
    }

    val primaryButtonLabel = when (selected) {
        ThemeExportTarget.CUSTOM_APK -> if (hub.pendingRefreshAppsCount > 0) "增量打包并安装 APK" else "打包并安装 APK"
        ThemeExportTarget.MAGISK -> "导出 Magisk 模块"
        ThemeExportTarget.PNG_ZIP -> "导出透明 PNG ZIP"
        else -> "导出 .${selected.extension} 主题文件"
    }

    val summaryText = buildString {
        append(primaryMeta?.shortName ?: recipe.primaryStyleId)
        append(" · ")
        append(recipe.name)
        if (cov != null && cov.totalApps > 0) {
            append(" · ${cov.adaptedCount}/${cov.totalApps}")
        }
        if (recipe.overrides.isNotEmpty()) {
            append(" · 替换 ${recipe.overrides.size}")
        }
    }

    val formatsPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OrangeCard(
                containerColor = colors.primary.copy(alpha = 0.08f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                OrangeText(
                    text = summaryText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (hub.packingBusy) {
                OrangeCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OrangeText(text = hub.packingPhase, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            OrangeButton(
                                text = "取消",
                                style = OrangeButtonStyle.Ghost,
                                minHeight = 28.dp,
                                onClick = { hub.cancelPacking() },
                            )
                        }
                        OrangeLinearProgressIndicator(
                            progress = hub.packingPercent / 100f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            OrangeText(
                text = "厂商主题文件",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp),
            )

            vendorTargets.forEach { t ->
                val isSelected = selected == t
                val isDevice = t == deviceTarget
                OrangeCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isSelected) Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(16.dp))
                            else Modifier,
                        ),
                    containerColor = if (isSelected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    onClick = { hub.selectedExportTarget = t },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ThemeFileIcon(tint = if (isSelected) colors.primary else colors.textSecondary)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    text = t.label,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isSelected) colors.primary else colors.textPrimary,
                                )
                                if (isDevice) {
                                    OrangeTag(text = "本机推荐", tone = OrangeTagTone.Primary)
                                }
                            }
                            OrangeText(
                                text = targetSubtitle(t),
                                fontSize = 11.5.sp,
                                color = colors.textSecondary,
                            )
                        }
                        if (isSelected) CheckIcon(tint = colors.primary)
                    }
                }
            }

            OrangeText(
                text = "安装包与通用",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 6.dp, start = 2.dp),
            )

            extraTargets.forEach { t ->
                val isSelected = selected == t
                OrangeCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isSelected) Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(16.dp))
                            else Modifier,
                        ),
                    containerColor = if (isSelected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    onClick = { hub.selectedExportTarget = t },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PackageIcon(tint = if (isSelected) colors.primary else colors.textSecondary)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    text = t.label,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isSelected) colors.primary else colors.textPrimary,
                                )
                                if (t == ThemeExportTarget.CUSTOM_APK && hub.customPackSnapshot != null) {
                                    OrangeTag(text = "已装", tone = OrangeTagTone.Success)
                                }
                            }
                            OrangeText(
                                text = targetSubtitle(t),
                                fontSize = 11.5.sp,
                                color = colors.textSecondary,
                            )
                        }
                        if (isSelected) CheckIcon(tint = colors.primary)
                    }
                }
            }
        }
    }

    val optionsPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (selected) {
                ThemeExportTarget.VIVO_ITZ -> {
                    OrangePreferenceCategory(title = "vivo 主题选项") {
                        OrangeSwitchPreference(
                            title = "192 px 兼容尺寸",
                            summary = "旧机型尺寸异常时开启",
                            checked = hub.vivoCompat192,
                            onCheckedChange = { hub.vivoCompat192 = it },
                        )
                    }
                }
                ThemeExportTarget.XIAOMI_MTZ -> {
                    OrangePreferenceCategory(title = "系统版本") {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(14 to "MIUI 12–14", 15 to "澎湃 1–2", 17 to "澎湃 3").forEach { (ver, label) ->
                                OrangeChip(
                                    label = label,
                                    selected = hub.miuiUiVersion == ver,
                                    minHeight = 32.dp,
                                    onClick = { hub.miuiUiVersion = ver },
                                )
                            }
                        }
                    }
                }
                ThemeExportTarget.COLOR_THEME -> {
                    OrangePreferenceCategory(title = "ColorOS 版本") {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("14000" to "14", "15000" to "15", "16000" to "16", "17000" to "17").forEach { (ver, label) ->
                                OrangeChip(
                                    label = "ColorOS $label",
                                    selected = hub.colorEditorVersion == ver,
                                    minHeight = 32.dp,
                                    onClick = { hub.colorEditorVersion = ver },
                                )
                            }
                        }
                    }
                }
                ThemeExportTarget.CUSTOM_APK -> {
                    OrangePreferenceCategory(title = "自选包操作") {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OrangeChip(
                                label = "仅另存 APK",
                                minHeight = 32.dp,
                                enabled = !hub.packingBusy,
                                onClick = { onSaveCustomApk(selected.suggestedFileName(recipe.primaryStyleId)) },
                            )
                            hub.customPackSnapshot?.let { snap ->
                                OrangeChip(
                                    label = "应用详情 / 卸载",
                                    minHeight = 32.dp,
                                    onClick = { hub.installManager.openAppDetails(snap.packageName) },
                                )
                            }
                        }
                    }
                }
                else -> Unit
            }

            OrangePreferenceCategory(title = "导出开关") {
                OrangeSwitchPreference(
                    title = "地区字铭牌",
                    checked = recipe.enableRegionBadge,
                    onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(enableRegionBadge = on) } },
                )
                OrangePreferenceDivider()
                OrangeSwitchPreference(
                    title = "未适配自动遮罩",
                    checked = recipe.unadaptedMask,
                    onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(unadaptedMask = on) } },
                )
            }
        }
    }

    val actionBar: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(
                text = if (hub.packingBusy) "导出中…" else primaryButtonLabel,
                enabled = !hub.packingBusy,
                modifier = Modifier.weight(1f),
                onClick = ::executePrimary,
            )
            // Only surface Theme Assistant handoff when the user actually has it installed.
            if (selected == ThemeExportTarget.VIVO_ITZ && hub.isThemeAssistantInstalled) {
                OrangeButton(
                    text = "助手导入",
                    style = OrangeButtonStyle.Secondary,
                    enabled = !hub.packingBusy,
                    onClick = { hub.exportOnlineTheme(ThemeExportTarget.VIVO_ITZ, sendToAssistant = true) },
                )
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "导出主题",
            compact = true,
            applyStatusBarsPadding = false,
        )

        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = 340.dp,
                masterPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(
                                start = startPad,
                                end = 12.dp,
                                top = 8.dp,
                                bottom = contentPadding.calculateBottomPadding() + 16.dp,
                            ),
                    ) {
                        formatsPane()
                    }
                },
                detailPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = 8.dp,
                                end = endPad,
                                top = 8.dp,
                                bottom = contentPadding.calculateBottomPadding() + 16.dp,
                            ),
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
                        actionBar()
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll()
                    .padding(start = startPad, end = endPad, top = 8.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                formatsPane()
                optionsPane()
            }
            OrangeDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = startPad,
                        end = endPad,
                        top = 10.dp,
                        bottom = contentPadding.calculateBottomPadding() + 10.dp,
                    ),
            ) {
                actionBar()
            }
        }
    }
}
