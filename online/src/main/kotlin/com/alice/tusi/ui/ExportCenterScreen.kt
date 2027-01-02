package com.alice.tusi.ui

import com.alice.tusi.design.CheckIcon
import com.alice.tusi.design.PackageIcon
import com.alice.tusi.design.ThemeFileIcon
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.ToastAppearanceBridge
import com.alice.toast.UnifiedBottomStepBar
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.DirectThemeDirectoryWriter
import com.alice.tusi.packer.OnlineThemeExporter
import com.alice.tusi.packer.ThemeExportTarget
import com.alice.tusi.studio.IconTransformEngine
import com.alice.tusi.studio.MixRecipe
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeCenteredContent
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeSwitch
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField

/**
 * Step 4: Device-aware Export Center with pinned completion banner & verified "去启用" CTA.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExportCenterScreen(
    hub: HubState,
    contentPadding: PaddingValues,
    onPrev: () -> Unit,
    onExportThemeFile: (ThemeExportTarget, String) -> Unit,
    onExportPngZip: (String) -> Unit,
    onDirectExportVendorTheme: (ThemeExportTarget) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val recipe = hub.activeRecipe
    val primaryMeta = hub.catalogData?.packById?.get(recipe.primaryStyleId)
    val cov = hub.coverageByStyle[recipe.primaryStyleId]
    val deviceTarget = remember { OnlineThemeExporter.detectDeviceTarget() }
    val knownVendor = remember { OnlineThemeExporter.isKnownVendorDevice() }
    val recommendedTarget = remember { OnlineThemeExporter.defaultExportTargetForDevice() }
    val isApkRecommended = recommendedTarget == ThemeExportTarget.CUSTOM_APK
    val selected = hub.selectedExportTarget
    val completion = hub.exportCompletion
    var showIdentityDialog by remember { mutableStateOf(false) }
    var showThemeNameDialog by remember { mutableStateOf(false) }
    val resolvedThemeTitle = remember(recipe, hub.catalogData) {
        OnlineThemeExporter.resolveThemeTitle(recipe, hub.catalogData)
    }

    val vendorTargets = remember(deviceTarget, knownVendor) {
        val base = listOf(
            ThemeExportTarget.VIVO_ITZ,
            ThemeExportTarget.XIAOMI_MTZ,
            ThemeExportTarget.HUAWEI_HWT,
            ThemeExportTarget.HONOR_HNT,
            ThemeExportTarget.COLOR_THEME,
        )
        if (knownVendor && deviceTarget in base) {
            listOf(deviceTarget) + base.filter { it != deviceTarget }
        } else {
            base
        }
    }
    val extraTargets = listOf(
        ThemeExportTarget.MAGISK,
        ThemeExportTarget.PNG_ZIP,
    )

    val startPad = contentPadding.calculateStartPadding(layoutDir) + 12.dp
    val endPad = contentPadding.calculateEndPadding(layoutDir) + 12.dp

    fun targetSubtitle(t: ThemeExportTarget): String = when (t) {
        ThemeExportTarget.VIVO_ITZ -> ".itz · ${if (hub.vivoCompat192) "192 px" else "320 px"} · 导入需自行查找第三方主题教程"
        ThemeExportTarget.XIAOMI_MTZ -> ".mtz · ${if (hub.miuiUiVersion < 15) "MIUI 12–14" else if (hub.miuiUiVersion >= 17) "澎湃 3–4" else "澎湃 1–2"} · 导入需自行查找第三方主题教程"
        ThemeExportTarget.HUAWEI_HWT -> ".hwt · EMUI / 鸿蒙 2–4 · 直出 Huawei/Themes"
        ThemeExportTarget.HONOR_HNT -> ".hnt · MagicOS 7–11 · 直出 Honor/Themes"
        ThemeExportTarget.COLOR_THEME -> ".theme · ColorOS ${hub.colorEditorVersion.take(2)} · 建议优先使用图标包 APK"
        ThemeExportTarget.CUSTOM_APK -> "支持 ColorOS（OPPO / 一加 / 真我）、OriginOS 7（vivo / iQOO）、三星 One UI 及第三方桌面"
        ThemeExportTarget.MAGISK -> "模块 ZIP"
        ThemeExportTarget.PNG_ZIP -> "透明 PNG ZIP"
    }

    fun executePrimary() {
        when {
            selected == ThemeExportTarget.CUSTOM_APK -> hub.buildAndInstallCustomApk()
            selected == ThemeExportTarget.PNG_ZIP -> onExportPngZip(selected.suggestedFileName(recipe))
            DirectThemeDirectoryWriter.supportsDirectDirectoryExport(selected) -> onDirectExportVendorTheme(selected)
            else -> onExportThemeFile(selected, selected.suggestedFileName(recipe))
        }
    }

    val isVerifiedApkDone = completion?.verifiedInstalled == true &&
        completion.target == ThemeExportTarget.CUSTOM_APK &&
        selected == ThemeExportTarget.CUSTOM_APK

    val primaryButtonLabel = when {
        isVerifiedApkDone -> "去启用"
        selected == ThemeExportTarget.CUSTOM_APK ->
            if (hub.pendingRefreshAppsCount > 0) "增量打包并安装 APK" else "打包并安装 APK"
        selected == ThemeExportTarget.MAGISK -> "导出 Magisk 模块"
        selected == ThemeExportTarget.PNG_ZIP -> "导出透明 PNG ZIP"
        DirectThemeDirectoryWriter.supportsDirectDirectoryExport(selected) -> "直出 .${selected.extension} 主题"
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
        if (recipe.unadaptedMaskFor()) {
            append(" · 遮罩开")
        }
        if ((selected.isVendorTheme || selected == ThemeExportTarget.MAGISK) && hub.includeDynamicIcons) {
            append(" · 动态开")
        }
    }

    val apkCard: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OrangeText(
                text = if (isApkRecommended) "图标包 APK（推荐）" else "图标包 APK",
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
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 9.dp),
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
                                if (isApkRecommended) {
                                    OrangeTag(text = "推荐", tone = OrangeTagTone.Primary)
                                }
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
                        visible = isApkSelected,
                        enter = expandVertically(),
                        exit = shrinkVertically(),
                    ) {
                        val currentPkg = hub.activeTargetPackageName
                        val resolvedLabel = remember(recipe, hub.catalogData) {
                            val cat = hub.catalogData
                            if (cat != null) {
                                CustomApkPacker.resolveCustomAppLabel(recipe, cat)
                            } else {
                                recipe.exportAppLabel.trim().ifEmpty { "吐司图标 · 自选" }
                            }
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            OrangeDivider(modifier = Modifier.padding(vertical = 8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    OrangeText(
                                        text = "应用名称：$resolvedLabel",
                                        fontSize = 11.5.sp,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    OrangeText(
                                        text = "包名：$currentPkg",
                                        fontSize = 11.sp,
                                        color = colors.textTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OrangeChip(
                                    label = "改名/包名",
                                    minHeight = 30.dp,
                                    cornerRadius = 8.dp,
                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                                    onClick = { showIdentityDialog = true },
                                )
                            }
                            OrangeText(
                                text = if (isApkRecommended) {
                                    "纯资源无代码、不同包名可多开共存，安装后在桌面设置 → 图标风格 / 图标包中启用。"
                                } else {
                                    "注意：本机系统桌面可能不支持第三方图标包，建议优先使用上方推荐的厂商主题文件（或改用第三方桌面）。"
                                },
                                fontSize = 11.5.sp,
                                color = if (isApkRecommended) colors.textTertiary else colors.primary,
                            )
                            if (hub.installedCustomPacks.isNotEmpty()) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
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
                                            minHeight = 32.dp,
                                            cornerRadius = 8.dp,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.sizeIn(minHeight = 36.dp),
                                            onClick = { hub.installManager.openAppDetails(pack.packageName) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val vendorSection: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(modifier = Modifier.padding(top = 4.dp, start = 2.dp)) {
                OrangeText(
                    text = if (isApkRecommended) "厂商主题文件" else "厂商主题文件（本机推荐）",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textSecondary,
                )
                OrangeText(
                    text = "桌面不支持图标包时使用；除华为 / 荣耀外，导入第三方主题需自行查找对应系统教程",
                    fontSize = 11.sp,
                    color = colors.textTertiary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            vendorTargets.forEach { t ->
                val isSelected = selected == t
                val isDevice = knownVendor && t == deviceTarget
                val isRec = t == recommendedTarget
                OrangeCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isSelected) Modifier.border(1.5.dp, colors.primary, G2RoundedCornerShape(16.dp))
                            else Modifier,
                        ),
                    containerColor = if (isSelected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                    contentPadding = PaddingValues(horizontal = 11.dp, vertical = 9.dp),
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
                                    if (isRec) {
                                        OrangeTag(text = "推荐", tone = OrangeTagTone.Primary)
                                    }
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
                        AnimatedVisibility(
                            visible = isSelected,
                            enter = expandVertically(),
                            exit = shrinkVertically(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeDivider(modifier = Modifier.padding(top = 8.dp, bottom = 1.dp))
                                val displayThemeFile = if (DirectThemeDirectoryWriter.supportsDirectDirectoryExport(t)) {
                                    DirectThemeDirectoryWriter.sanitizeDirectFileName(t.suggestedFileName(recipe), t.extension)
                                } else {
                                    t.suggestedFileName(recipe)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        OrangeText(
                                            text = "主题名称：$resolvedThemeTitle",
                                            fontSize = 11.5.sp,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        OrangeText(
                                            text = "文件名：$displayThemeFile",
                                            fontSize = 11.sp,
                                            color = colors.textTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    OrangeChip(
                                        label = "改名",
                                        minHeight = 30.dp,
                                        cornerRadius = 8.dp,
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                                        onClick = { showThemeNameDialog = true },
                                    )
                                }
                                when (t) {
                                    ThemeExportTarget.VIVO_ITZ -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .sizeIn(minHeight = 44.dp)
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
                                        OrangeText(
                                            text = "提示：vivo / iQOO 仅最新版 OriginOS 7 支持直接替换图标包（优先用「图标包 APK」）；旧版 OriginOS 导入 .itz 需自行查找第三方主题教程。",
                                            fontSize = 11.5.sp,
                                            color = colors.textTertiary,
                                        )
                                    }
                                    ThemeExportTarget.XIAOMI_MTZ -> {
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
                                                    minHeight = 32.dp,
                                                    onClick = { hub.miuiUiVersion = ver },
                                                )
                                            }
                                        }
                                        OrangeText(
                                            text = "提示：导入第三方 .mtz 需自行查找对应系统版本教程，在主题混搭中只勾选「图标」。",
                                            fontSize = 11.5.sp,
                                            color = colors.textTertiary,
                                        )
                                    }
                                    ThemeExportTarget.HUAWEI_HWT -> {
                                        OrangeText(
                                            text = "导出将直接写入内部存储 Huawei/Themes/（首次需授权文件访问，也可点「另存为」）；完成后打开系统「主题」→ 我的 → 混搭 → 图标应用（未出现时彻底关闭主题 App 重开）。",
                                            fontSize = 11.5.sp,
                                            color = colors.textSecondary,
                                        )
                                    }
                                    ThemeExportTarget.HONOR_HNT -> {
                                        OrangeText(
                                            text = "导出将直接写入内部存储 Honor/Themes/（首次需授权文件访问，也可点「另存为」）；完成后打开系统「主题」→ 我的 → 混搭 → 图标应用（部分新版 MagicOS 仅认沙盒目录时可配合主题助手写入）。",
                                            fontSize = 11.5.sp,
                                            color = colors.textSecondary,
                                        )
                                    }
                                    ThemeExportTarget.COLOR_THEME -> {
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
                                                    minHeight = 32.dp,
                                                    onClick = { hub.colorEditorVersion = ver },
                                                )
                                            }
                                        }
                                        OrangeText(
                                            text = "建议：ColorOS（OPPO / 一加 / 真我）原生支持图标包，优先使用「图标包 APK」（无需折腾主题试用期）；若使用 .theme，需自行查找第三方主题导入教程。",
                                            fontSize = 11.5.sp,
                                            color = colors.textTertiary,
                                        )
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            }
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

                    if (hub.config.isOfflinePack) {
                        val scopeCountHint = when {
                            !hub.offlineExportFullCatalog -> "本机 + 常用"
                            selected == ThemeExportTarget.VIVO_ITZ -> "上限 2,000 枚"
                            else -> {
                                val mainCount = primaryMeta?.mainCount ?: 0
                                if (mainCount > 0) "约 $mainCount 枚" else "全部图标"
                            }
                        }
                        OrangeCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    OrangeText(
                                        text = "导出范围",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                    )
                                    OrangeText(
                                        text = scopeCountHint,
                                        fontSize = 11.5.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OrangeChip(
                                        label = "全部",
                                        selected = hub.offlineExportFullCatalog,
                                        minHeight = 32.dp,
                                        cornerRadius = 9.dp,
                                        onClick = { hub.updateOfflineExportFullCatalog(true) },
                                    )
                                    OrangeChip(
                                        label = "常用",
                                        selected = !hub.offlineExportFullCatalog,
                                        minHeight = 32.dp,
                                        cornerRadius = 9.dp,
                                        onClick = { hub.updateOfflineExportFullCatalog(false) },
                                    )
                                }
                            }
                        }
                    }

                    val ctx = LocalContext.current
                    val maskEnabled = recipe.unadaptedMaskFor()
                    val effAppearance = recipe.appearanceCodeFor()
                    val maskSamples by produceState(
                        initialValue = emptyList<Bitmap>(),
                        maskEnabled,
                        recipe.primaryStyleId,
                        effAppearance,
                    ) {
                        if (!maskEnabled) {
                            value = emptyList()
                            return@produceState
                        }
                        val styleId = recipe.primaryStyleId
                        val code = effAppearance
                        value = withContext(Dispatchers.Default) {
                            runCatching {
                                ToastAppearanceBridge.init(ctx)
                                IconTransformEngine.renderMaskPreviewSamples(styleId, code, 72)
                            }.getOrDefault(emptyList())
                        }
                    }
                    OrangeCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .sizeIn(minHeight = 40.dp)
                                    .clickable { hub.updateUnadaptedMask(!maskEnabled) },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(
                                        text = "未适配图标遮罩",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                    )
                                    OrangeText(
                                        text = if (maskEnabled) "自动风格化未适配应用，并写入桌面与主题遮罩" else "开启后自动为未适配与新装应用套用当前风格遮罩",
                                        fontSize = 11.5.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                                OrangeSwitch(
                                    checked = maskEnabled,
                                    onCheckedChange = { hub.updateUnadaptedMask(it) },
                                )
                            }
                            AnimatedVisibility(
                                visible = maskEnabled && maskSamples.isNotEmpty(),
                                enter = expandVertically(),
                                exit = shrinkVertically(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OrangeText(
                                        text = "当前风格遮罩效果",
                                        fontSize = 11.5.sp,
                                        color = colors.textSecondary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    maskSamples.forEach { bmp ->
                                        if (!bmp.isRecycled) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = null,
                                                modifier = Modifier.size(28.dp),
                                                contentScale = ContentScale.Fit,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = selected.isVendorTheme || selected == ThemeExportTarget.MAGISK,
                        enter = expandVertically(),
                        exit = shrinkVertically(),
                    ) {
                        OrangeCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .sizeIn(minHeight = 40.dp)
                                    .clickable { hub.updateIncludeDynamicIcons(!hub.includeDynamicIcons) },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(
                                        text = "动态图标",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                    )
                                    OrangeText(
                                        text = if (hub.includeDynamicIcons) "包含动态日历、时钟与天气（已手选替换或保留原标的项自动跳过）" else "关闭后仅导出静态图标",
                                        fontSize = 11.5.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                                OrangeSwitch(
                                    checked = hub.includeDynamicIcons,
                                    onCheckedChange = { hub.updateIncludeDynamicIcons(it) },
                                )
                            }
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
                                        minHeight = 36.dp,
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

                    // Place the device-recommended section at the top.
                    if (isApkRecommended) {
                        apkCard()
                        vendorSection()
                    } else {
                        vendorSection()
                        apkCard()
                    }

                    OrangeText(
                        text = "其他导出",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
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
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 9.dp),
                            onClick = { hub.selectedExportTarget = t },
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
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
                                if (t == ThemeExportTarget.MAGISK) {
                                    AnimatedVisibility(
                                        visible = isSelected,
                                        enter = expandVertically(),
                                        exit = shrinkVertically(),
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            OrangeDivider(modifier = Modifier.padding(vertical = 8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                                    OrangeText(
                                                        text = "模块名称：$resolvedThemeTitle",
                                                        fontSize = 11.5.sp,
                                                        color = colors.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    OrangeText(
                                                        text = "文件名：${t.suggestedFileName(recipe)}",
                                                        fontSize = 11.sp,
                                                        color = colors.textTertiary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                OrangeChip(
                                                    label = "改名",
                                                    minHeight = 30.dp,
                                                    cornerRadius = 8.dp,
                                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                                                    onClick = { showThemeNameDialog = true },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Pinned post-export completion banner (never scrolls off-screen)
        if (completion != null) {
            OrangeCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPad, end = endPad, top = 4.dp),
                containerColor = colors.primary.copy(alpha = 0.11f),
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        OrangeText(
                            text = completion.message,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        OrangeText(
                            text = completion.guideHint,
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                        )
                    }
                    if (completion.directWrittenPath != null) {
                        OrangeChip(
                            label = "打开主题",
                            minHeight = 32.dp,
                            onClick = { hub.openApplySettingsForLastExport() },
                        )
                    }
                    OrangeChip(
                        label = "关闭",
                        minHeight = 32.dp,
                        onClick = { hub.clearExportCompletion() },
                    )
                }
            }
        }

        UnifiedBottomStepBar(
            prevLabel = "上一步",
            onPrev = onPrev,
            nextLabel = if (hub.packingBusy) "导出中…" else primaryButtonLabel,
            nextEnabled = !hub.packingBusy,
            onNext = {
                if (isVerifiedApkDone) hub.openApplySettingsForLastExport() else executePrimary()
            },
            extraLabel = when {
                isVerifiedApkDone -> "重打"
                DirectThemeDirectoryWriter.supportsDirectDirectoryExport(selected) -> "另存为"
                selected == ThemeExportTarget.VIVO_ITZ && hub.isThemeAssistantInstalled -> "助手导入"
                else -> null
            },
            extraEnabled = !hub.packingBusy,
            onExtra = {
                when {
                    isVerifiedApkDone -> executePrimary()
                    DirectThemeDirectoryWriter.supportsDirectDirectoryExport(selected) ->
                        onExportThemeFile(selected, selected.suggestedFileName(recipe))
                    else -> hub.exportOnlineTheme(ThemeExportTarget.VIVO_ITZ, sendToAssistant = true)
                }
            },
            contentPadding = PaddingValues(
                start = startPad,
                end = endPad,
                top = 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 8.dp,
            ),
        )
    }

    if (showIdentityDialog) {
        RecipeExportIdentityDialog(
            hub = hub,
            recipe = recipe,
            onDismiss = { showIdentityDialog = false },
        )
    }
    if (showThemeNameDialog) {
        RecipeExportIdentityDialog(
            hub = hub,
            recipe = recipe,
            themeOnly = true,
            previewTarget = selected,
            onDismiss = { showThemeNameDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecipeExportIdentityDialog(
    hub: HubState,
    recipe: MixRecipe,
    themeOnly: Boolean = false,
    previewTarget: ThemeExportTarget? = null,
    onDismiss: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val defaultPkg = remember(recipe.primaryStyleId) {
        CustomApkPacker.customPackageNameForStyle(recipe.primaryStyleId)
    }
    val defaultLabel = remember(recipe.primaryStyleId, hub.catalogData) {
        val cat = hub.catalogData
        if (cat != null) {
            CustomApkPacker.resolveCustomAppLabel(recipe.copy(exportAppLabel = ""), cat)
        } else {
            "吐司图标 · 自选"
        }
    }
    val defaultThemeTitle = remember(recipe, hub.catalogData) {
        OnlineThemeExporter.resolveThemeTitle(recipe.copy(exportAppLabel = ""), hub.catalogData)
    }
    var appLabel by remember(recipe.id, themeOnly) { mutableStateOf(recipe.exportAppLabel) }
    var packageName by remember(recipe.id, themeOnly) { mutableStateOf(recipe.exportPackageName) }
    val pkgError = remember(packageName, themeOnly) {
        if (themeOnly) null else hub.validateExportPackage(packageName)
    }
    val effectivePkg = packageName.trim().ifEmpty { defaultPkg }
    val duplicateRecipe = remember(effectivePkg, hub.recipes, recipe.id, themeOnly) {
        if (themeOnly) null
        else hub.recipes.firstOrNull { it.id != recipe.id && hub.targetPackageNameFor(it).equals(effectivePkg, ignoreCase = true) }
    }
    val previewFileName = remember(previewTarget, recipe, appLabel) {
        val t = previewTarget ?: return@remember null
        val previewRecipe = recipe.copy(exportAppLabel = appLabel)
        if (DirectThemeDirectoryWriter.supportsDirectDirectoryExport(t)) {
            DirectThemeDirectoryWriter.sanitizeDirectFileName(t.suggestedFileName(previewRecipe), t.extension)
        } else {
            t.suggestedFileName(previewRecipe)
        }
    }

    OrangeDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = if (themeOnly) "修改主题名称" else "导出名称与包名",
        confirmText = "保存",
        dismissText = "取消",
        onConfirm = {
            val targetPkg = if (themeOnly) recipe.exportPackageName else packageName
            val err = hub.updateRecipeExportIdentity(recipe.id, appLabel, targetPkg)
            if (err != null) {
                hub.toast(err)
            } else {
                hub.toast(if (themeOnly) "已保存主题名称" else "已保存导出名称与包名")
                onDismiss()
            }
        },
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (themeOnly) {
                OrangeTextField(
                    value = appLabel,
                    onValueChange = { appLabel = it },
                    placeholder = "主题名称（留空默认：$defaultThemeTitle）",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (previewFileName != null) {
                    OrangeText(
                        text = "导出文件：$previewFileName",
                        fontSize = 11.5.sp,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OrangeChip(
                    label = "恢复默认",
                    minHeight = 30.dp,
                    onClick = { appLabel = "" },
                )
            } else {
                OrangeTextField(
                    value = appLabel,
                    onValueChange = { appLabel = it },
                    placeholder = "应用 / 主题名称（留空默认：$defaultLabel）",
                    modifier = Modifier.fillMaxWidth(),
                )
                OrangeTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    placeholder = "包名（留空默认：$defaultPkg）",
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OrangeChip(
                        label = "生成共存包名",
                        minHeight = 30.dp,
                        onClick = { packageName = hub.suggestCoexistPackageFor(recipe) },
                    )
                    OrangeChip(
                        label = "恢复默认",
                        minHeight = 30.dp,
                        onClick = {
                            appLabel = ""
                            packageName = ""
                        },
                    )
                }
                if (pkgError != null) {
                    OrangeText(
                        text = pkgError,
                        fontSize = 11.5.sp,
                        color = Color(0xFFD93025),
                    )
                } else if (duplicateRecipe != null) {
                    OrangeText(
                        text = "与方案「${duplicateRecipe.name}」包名相同，导出会覆盖它",
                        fontSize = 11.5.sp,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}
