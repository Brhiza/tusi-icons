package com.alice.tusi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.OnlineThemeExporter
import com.alice.tusi.packer.ThemeExportTarget
import com.alice.tusi.updater.PackInstallStatus
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeCenteredContent
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeSwitch
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText

/**
 * Step 4: Export center. Defaults to custom APK, places vendor-specific options directly beneath
 * vendor theme files, and hides Theme Assistant completely unless installed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExportCenterScreen(
    hub: HubState,
    contentPadding: PaddingValues,
    onPrev: () -> Unit,
    onExportThemeFile: (ThemeExportTarget, String) -> Unit,
    onExportPngZip: (String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val recipe = hub.activeRecipe
    val primaryMeta = hub.catalogData?.packById?.get(recipe.primaryStyleId)
    val cov = hub.coverageByStyle[recipe.primaryStyleId]
    val deviceTarget = remember { OnlineThemeExporter.detectDeviceTarget() }
    val selected = hub.selectedExportTarget
    val primaryNorm = normalizeStyleId(recipe.primaryStyleId)
    val currentOfflinePack = hub.remoteIndex?.packs?.firstOrNull { normalizeStyleId(it.styleId) == primaryNorm }
    val currentOfflineSnap = currentOfflinePack?.let { hub.installStatusById[it.id] }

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
        ThemeExportTarget.MAGISK,
        ThemeExportTarget.PNG_ZIP,
    )

    val startPad = contentPadding.calculateStartPadding(layoutDir) + 12.dp
    val endPad = contentPadding.calculateEndPadding(layoutDir) + 12.dp

    fun targetSubtitle(t: ThemeExportTarget): String = when (t) {
        ThemeExportTarget.VIVO_ITZ -> if (hub.vivoCompat192) ".itz · 192 px" else ".itz · 320 px"
        ThemeExportTarget.XIAOMI_MTZ -> ".mtz · ${if (hub.miuiUiVersion < 15) "MIUI 12–14" else if (hub.miuiUiVersion >= 17) "澎湃 3–4" else "澎湃 1–2"}"
        ThemeExportTarget.HUAWEI_HWT -> ".hwt · EMUI / 鸿蒙 2–4"
        ThemeExportTarget.HONOR_HNT -> ".hnt · MagicOS 7–11"
        ThemeExportTarget.COLOR_THEME -> ".theme · ColorOS ${hub.colorEditorVersion.take(2)}"
        ThemeExportTarget.CUSTOM_APK -> "纯资源无代码 APK · 各风格可共存"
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
        val activeOvCount = recipe.overridesFor().size
        if (activeOvCount > 0) {
            append(" · 替换 $activeOvCount")
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(start = startPad, end = endPad, top = 8.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OrangeCenteredContent(maxWidth = 680.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    OrangeCard(
                        containerColor = colors.primary.copy(alpha = 0.08f),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 7.dp),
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

                    val extraCoreCount = remember(
                        hub.catalogData,
                        hub.mappingBundle,
                        hub.installedApps,
                        recipe.primaryStyleId,
                        recipe.enabledSeriesByStyle,
                        recipe.preferOriginalsByStyle,
                    ) {
                        val cat = hub.catalogData ?: return@remember 0
                        val map = hub.mappingBundle ?: return@remember 0
                        CustomApkPacker.resolveCoreExtras(
                            recipe = recipe,
                            catalog = cat,
                            mapping = map,
                            excludedComponents = hub.installedApps.mapTo(HashSet()) { it.flatComponent },
                            excludedPackages = emptySet(),
                        ).count { it.components.isNotEmpty() }
                    }
                    OrangeCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        onClick = { hub.updateIncludeCoreApps(!hub.includeCoreApps) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText(
                                    text = "附带常用图标",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                )
                                OrangeText(
                                    text = if (extraCoreCount > 0) "额外打包 $extraCoreCount 款热门应用，新装常用软件免重打" else "额外打包热门常用应用，减少重新打包频率",
                                    fontSize = 11.5.sp,
                                    color = colors.textSecondary,
                                )
                            }
                            OrangeSwitch(
                                checked = hub.includeCoreApps,
                                onCheckedChange = { hub.updateIncludeCoreApps(it) },
                            )
                        }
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

                    // Section 1: Default Custom APK
                    OrangeText(
                        text = "自选包 APK（默认）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = 2.dp, start = 2.dp),
                    )

                    val isApkSelected = selected == ThemeExportTarget.CUSTOM_APK
                    OrangeCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isApkSelected) Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(16.dp))
                                else Modifier,
                            ),
                        containerColor = if (isApkSelected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        onClick = { hub.selectedExportTarget = ThemeExportTarget.CUSTOM_APK },
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PackageIcon(tint = if (isApkSelected) colors.primary else colors.textSecondary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        OrangeText(
                                            text = ThemeExportTarget.CUSTOM_APK.label,
                                            fontSize = 14.sp,
                                            fontWeight = if (isApkSelected) FontWeight.Bold else FontWeight.SemiBold,
                                            color = if (isApkSelected) colors.primary else colors.textPrimary,
                                        )
                                        OrangeTag(text = "默认", tone = OrangeTagTone.Primary)
                                        if (hub.customPackSnapshot != null) {
                                            OrangeTag(text = "已装", tone = OrangeTagTone.Success)
                                        }
                                    }
                                    OrangeText(
                                        text = targetSubtitle(ThemeExportTarget.CUSTOM_APK),
                                        fontSize = 11.5.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                                if (isApkSelected) CheckIcon(tint = colors.primary)
                            }
                            AnimatedVisibility(
                                visible = isApkSelected && hub.installedCustomPacks.isNotEmpty(),
                                enter = expandVertically(),
                                exit = shrinkVertically(),
                            ) {
                                val currentPkg = CustomApkPacker.customPackageNameForStyle(recipe.primaryStyleId)
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    OrangeDivider(modifier = Modifier.padding(vertical = 8.dp))
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        hub.installedCustomPacks.forEach { pack ->
                                            val isCurrent = pack.packageName == currentPkg
                                            val chipLabel = when {
                                                isCurrent -> "${pack.label} · 详情"
                                                pack.isLegacy -> "${pack.label}（旧版）"
                                                else -> pack.label
                                            }
                                            OrangeChip(
                                                label = chipLabel,
                                                selected = isCurrent,
                                                minHeight = 28.dp,
                                                cornerRadius = 8.dp,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                                modifier = Modifier.height(28.dp),
                                                onClick = { hub.installManager.openAppDetails(pack.packageName) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Section 2: Vendor theme files (selected options expand inline inside the card)
                    OrangeText(
                        text = "厂商主题文件",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                    )

                    vendorTargets.forEach { t ->
                        val isSelected = selected == t
                        val isDevice = t == deviceTarget
                        val hasInlineOptions = t == ThemeExportTarget.VIVO_ITZ ||
                            t == ThemeExportTarget.XIAOMI_MTZ ||
                            t == ThemeExportTarget.COLOR_THEME
                        OrangeCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isSelected) Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(16.dp))
                                    else Modifier,
                                ),
                            containerColor = if (isSelected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                            onClick = { hub.selectedExportTarget = t },
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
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
                                                OrangeTag(text = "本机", tone = OrangeTagTone.Neutral)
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
                                if (hasInlineOptions) {
                                    AnimatedVisibility(
                                        visible = isSelected,
                                        enter = expandVertically(),
                                        exit = shrinkVertically(),
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            OrangeDivider(modifier = Modifier.padding(top = 8.dp, bottom = 7.dp))
                                            when (t) {
                                                ThemeExportTarget.VIVO_ITZ -> {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable { hub.vivoCompat192 = !hub.vivoCompat192 }
                                                            .padding(vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    ) {
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            OrangeText(
                                                                text = "192 px 兼容尺寸",
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.Medium,
                                                                color = colors.textPrimary,
                                                            )
                                                            OrangeText(
                                                                text = "旧机型尺寸异常时开启",
                                                                fontSize = 11.5.sp,
                                                                color = colors.textSecondary,
                                                            )
                                                        }
                                                        OrangeSwitch(
                                                            checked = hub.vivoCompat192,
                                                            onCheckedChange = { hub.vivoCompat192 = it },
                                                        )
                                                    }
                                                }
                                                ThemeExportTarget.XIAOMI_MTZ -> {
                                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        OrangeText(
                                                            text = "系统版本",
                                                            fontSize = 11.5.sp,
                                                            color = colors.textSecondary,
                                                        )
                                                        FlowRow(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                                        ) {
                                                            listOf(14 to "MIUI 12–14", 15 to "澎湃 1–2", 17 to "澎湃 3–4").forEach { (ver, label) ->
                                                                OrangeChip(
                                                                    label = label,
                                                                    selected = hub.miuiUiVersion == ver,
                                                                    minHeight = 30.dp,
                                                                    onClick = { hub.miuiUiVersion = ver },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                ThemeExportTarget.COLOR_THEME -> {
                                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        OrangeText(
                                                            text = "ColorOS 版本",
                                                            fontSize = 11.5.sp,
                                                            color = colors.textSecondary,
                                                        )
                                                        FlowRow(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                                        ) {
                                                            listOf("14000" to "14", "15000" to "15", "16000" to "16", "17000" to "17").forEach { (ver, label) ->
                                                                OrangeChip(
                                                                    label = "ColorOS $label",
                                                                    selected = hub.colorEditorVersion == ver,
                                                                    minHeight = 30.dp,
                                                                    onClick = { hub.colorEditorVersion = ver },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Section 3: Other exports
                    OrangeText(
                        text = "其他导出",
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
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                            onClick = { hub.selectedExportTarget = t },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PackageIcon(tint = if (isSelected) colors.primary else colors.textSecondary)
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(
                                        text = t.label,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSelected) colors.primary else colors.textPrimary,
                                    )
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

                    // Section 4: Full offline icon packs (browser download)
                    OrangeText(
                        text = "全量离线整包",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                    )
                    OrangeCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        onClick = { hub.showOfflinePacksSheet = true },
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PackageIcon(tint = colors.textSecondary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        OrangeText(
                                            text = currentOfflinePack?.name ?: "全部离线整包",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary,
                                        )
                                        when (currentOfflineSnap?.status) {
                                            PackInstallStatus.UP_TO_DATE -> OrangeTag(text = "已装", tone = OrangeTagTone.Success)
                                            PackInstallStatus.UPDATE_AVAILABLE -> OrangeTag(text = "可更新", tone = OrangeTagTone.Warning)
                                            else -> Unit
                                        }
                                    }
                                    OrangeText(
                                        text = if (currentOfflinePack != null) {
                                            "v${currentOfflinePack.version} · ${HubState.formatBytes(currentOfflinePack.apkSize)} · 装新应用自动覆盖"
                                        } else {
                                            "独立全量安装包 · 装新应用自动覆盖"
                                        },
                                        fontSize = 11.5.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                            }
                            OrangeDivider(modifier = Modifier.padding(vertical = 7.dp))
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (currentOfflinePack != null) {
                                    val isUpd = currentOfflineSnap?.status == PackInstallStatus.UPDATE_AVAILABLE
                                    OrangeChip(
                                        label = if (isUpd) "浏览器更新" else "浏览器下载",
                                        selected = isUpd,
                                        minHeight = 28.dp,
                                        cornerRadius = 8.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier.height(28.dp),
                                        onClick = { hub.openPackDownloadPage(currentOfflinePack.id) },
                                    )
                                }
                                val packUpdCount = hub.updatablePacks.size
                                OrangeChip(
                                    label = if (packUpdCount > 0) "全部整包 · $packUpdCount 可更新" else "全部整包",
                                    selected = packUpdCount > 0,
                                    minHeight = 28.dp,
                                    cornerRadius = 8.dp,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp),
                                    onClick = { hub.showOfflinePacksSheet = true },
                                )
                            }
                        }
                    }
                }
            }
        }

        OrangeDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = startPad,
                    end = endPad,
                    top = 6.dp,
                    bottom = contentPadding.calculateBottomPadding() + 8.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(
                text = "上一步",
                style = OrangeButtonStyle.Secondary,
                minHeight = 38.dp,
                modifier = Modifier.height(38.dp),
                onClick = onPrev,
            )
            OrangeButton(
                text = if (hub.packingBusy) "导出中…" else primaryButtonLabel,
                enabled = !hub.packingBusy,
                minHeight = 38.dp,
                modifier = Modifier.weight(1f).height(38.dp),
                onClick = ::executePrimary,
            )
            // Only surface Theme Assistant handoff when the user actually has it installed.
            if (selected == ThemeExportTarget.VIVO_ITZ && hub.isThemeAssistantInstalled) {
                OrangeButton(
                    text = "助手导入",
                    style = OrangeButtonStyle.Secondary,
                    enabled = !hub.packingBusy,
                    minHeight = 38.dp,
                    modifier = Modifier.height(38.dp),
                    onClick = { hub.exportOnlineTheme(ThemeExportTarget.VIVO_ITZ, sendToAssistant = true) },
                )
            }
        }
    }
}
