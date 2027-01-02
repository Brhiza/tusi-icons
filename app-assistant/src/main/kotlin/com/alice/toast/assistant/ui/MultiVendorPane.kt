package com.alice.toast.assistant.ui

import com.alice.tusi.design.RefreshIcon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.assistant.itz.ToastApkSynthesizer
import com.alice.toast.assistant.vendor.ColorOsHelper
import com.alice.toast.assistant.vendor.HwHonorDeployer
import com.alice.toast.assistant.vendor.VendorId
import com.alice.toast.assistant.vendor.VendorRegistry
import com.alice.toast.assistant.vivo.InstalledToastPack
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeCenteredContent
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar

@Composable
internal fun MultiVendorWorkbench(
    state: AssistantState,
    onPickSafTree: (VendorId) -> Unit,
    onPickVendorArchive: (VendorId, Boolean) -> Unit,
    onCreateColorTheme: (InstalledToastPack) -> Unit,
    onRequestDirectStorage: () -> Unit = { state.openDirectStorageSettings() },
) {
    val colors = OrangeTheme.colors
    val vendorId = state.selectedVendorId
    val hMargin = OrangeSpacing.CardHorizontalMargin

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "吐司主题助手",
            compact = true,
            applyStatusBarsPadding = false,
            actions = {
                OrangeTag(
                    text = vendorId.label,
                    tone = OrangeTagTone.Primary,
                    modifier = Modifier.clickable { state.showVendorSheet = true },
                )
                OrangeIconButton(onClick = { state.refreshAll() }, size = 34.dp) {
                    RefreshIcon(tint = colors.textPrimary, size = 16.dp)
                }
            },
        )

        OrangeCenteredContent(maxWidth = 600.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll()
                    .padding(horizontal = hMargin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.busy) {
                    OrangeCard(contentPadding = PaddingValues(14.dp)) {
                        OrangeText(state.busyMessage, fontSize = 12.sp, color = colors.textSecondary)
                        Spacer(Modifier.height(6.dp))
                        OrangeLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                when {
                    vendorId == VendorId.HUAWEI && state.detectedVendor.isHarmonyNext ->
                        HarmonyNextBlockedCard(state)
                    vendorId == VendorId.OPPO ->
                        ColorOsSection(state = state, onCreateColorTheme = onCreateColorTheme)
                    vendorId == VendorId.HUAWEI || vendorId == VendorId.HONOR ->
                        HwHonorSection(
                            state = state,
                            vendorId = vendorId,
                            onPickSafTree = onPickSafTree,
                            onPickVendorArchive = onPickVendorArchive,
                            onRequestDirectStorage = onRequestDirectStorage,
                        )
                    else ->
                        PlannedVendorCard(state = state)
                }

                if (state.lastVendorExportMessage.isNotBlank()) {
                    OrangeCard(contentPadding = PaddingValues(12.dp)) {
                        OrangeText(
                            text = state.lastVendorExportMessage,
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HarmonyNextBlockedCard(state: AssistantState) {
    val colors = OrangeTheme.colors
    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("HarmonyOS 5–6 暂不支持", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                OrangeTag(text = "系统限制", tone = OrangeTagTone.Warning)
            }
            OrangeText(
                text = "当前设备运行纯血鸿蒙 5/6（不支持第三方本地 .hwt 主题导入），无法通过主题包替换桌面图标。你仍可切换其他品牌为其他手机导出。",
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
            OrangeButton(
                text = "切换其他品牌导出",
                style = OrangeButtonStyle.Primary,
                onClick = { state.showVendorSheet = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ColorOsSection(
    state: AssistantState,
    onCreateColorTheme: (InstalledToastPack) -> Unit,
) {
    val colors = OrangeTheme.colors
    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("ColorOS 图标包应用", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                OrangeTag(text = "原生 APK · 零试用", tone = OrangeTagTone.Success)
            }
            OrangeText(
                text = ColorOsHelper.ICON_GUIDE_MESSAGE,
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
            OrangeButton(
                text = "去桌面设置应用图标",
                style = OrangeButtonStyle.Primary,
                onClick = { state.openColorOsIconSettings() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("已装吐司图标包", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                OrangeTag(text = "${state.installedPacks.size} 个", tone = OrangeTagTone.Neutral)
            }
            if (state.installedPacks.isEmpty()) {
                OrangeText("未检测到已安装的吐司图标包", fontSize = 12.sp, color = colors.textSecondary)
            } else {
                state.installedPacks.forEachIndexed { idx, pack ->
                    if (idx > 0) OrangePreferenceDivider()
                    val isAdw = pack.packageName in state.adwCompatiblePacks
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    pack.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isAdw) {
                                    OrangeTag(text = "原生兼容", tone = OrangeTagTone.Success)
                                } else if (pack.isCustomPack) {
                                    OrangeTag(text = "自选包", tone = OrangeTagTone.Neutral)
                                }
                            }
                            OrangeText(
                                "${pack.packageName}${if (pack.versionName.isNotBlank()) " · v${pack.versionName}" else ""}",
                                fontSize = 11.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (pack.canDirectSynthesize) {
                            OrangeButton(
                                text = "导出 .theme",
                                style = OrangeButtonStyle.Secondary,
                                enabled = !state.busy,
                                minHeight = 32.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                onClick = { onCreateColorTheme(pack) },
                            )
                        }
                        OrangeButton(
                            text = "打开",
                            style = OrangeButtonStyle.Secondary,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            onClick = { state.openToastPack(pack.packageName) },
                        )
                    }
                }
                if (state.installedPacks.any { it.canDirectSynthesize }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            ToastApkSynthesizer.OS_TARGET_AUTO to state.detectedColorOsChipLabel,
                            "14000" to "ColorOS 14",
                            "15000" to "15",
                            "16000" to "16",
                            "17000" to "17",
                        ).forEach { (value, label) ->
                            OrangeChip(
                                label = label,
                                selected = state.colorOsTarget == value,
                                minHeight = 28.dp,
                                onClick = { state.selectColorOsTarget(value) },
                            )
                        }
                    }
                }
                OrangeText(
                    text = "注：ColorOS 12–17 仅换图标推荐直接使用原生吐司图标包（零试用）；主题商店 17.27+ 已收紧本地 .theme 导入权限，且部分版本存在 5 分钟试用限制。",
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun HwHonorSection(
    state: AssistantState,
    vendorId: VendorId,
    onPickSafTree: (VendorId) -> Unit,
    onPickVendorArchive: (VendorId, Boolean) -> Unit,
    onRequestDirectStorage: () -> Unit = { state.openDirectStorageSettings() },
) {
    val colors = OrangeTheme.colors
    val isHonor = vendorId == VendorId.HONOR
    val ext = HwHonorDeployer.extensionFor(vendorId)
    val relDir = HwHonorDeployer.relativeDirFor(vendorId)
    val directReady = state.hasDirectStorageAccess
    val safReady = state.safTreeReadyByVendor[vendorId] == true
    val publicReady = directReady || safReady
    val privReady = state.privilegeState.isReady
    var useHonorSandbox by rememberSaveable(vendorId) { mutableStateOf(false) }
    val effectiveSandbox = isHonor && useHonorSandbox

    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("写入目录与权限", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                OrangeTag(
                    text = when {
                        effectiveSandbox && privReady -> "沙盒已就绪"
                        effectiveSandbox -> "需授权通道"
                        directReady -> "直写已就绪"
                        safReady -> "目录已授权"
                        else -> "需开启权限"
                    },
                    tone = if ((effectiveSandbox && privReady) || (!effectiveSandbox && publicReady)) {
                        OrangeTagTone.Success
                    } else {
                        OrangeTagTone.Warning
                    },
                )
            }

            if (isHonor) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrangeChip(
                        label = "公共目录 (免授权)",
                        selected = !useHonorSandbox,
                        onClick = { useHonorSandbox = false },
                    )
                    OrangeChip(
                        label = "Shizuku 沙盒 (可选)",
                        selected = useHonorSandbox,
                        onClick = { useHonorSandbox = true },
                    )
                }
            }

            OrangeText(
                text = if (effectiveSandbox) {
                    "目标：Android/data/.../Download/Honor/Themes/（需 Shizuku / Root / 无线调试）"
                } else {
                    "目标：内部存储 $relDir/（开启文件访问权限可直接写入，也可改用目录授权）"
                },
                fontSize = 12.sp,
                color = colors.textSecondary,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (effectiveSandbox) {
                    OrangeButton(
                        text = if (privReady) "管理授权通道" else "去授权通道",
                        style = if (privReady) OrangeButtonStyle.Secondary else OrangeButtonStyle.Primary,
                        onClick = {
                            if (privReady) state.showConnectionSheet = true else state.openAuthGate()
                        },
                        modifier = Modifier.weight(1f),
                    )
                } else if (!directReady) {
                    OrangeButton(
                        text = "开启文件权限",
                        style = OrangeButtonStyle.Primary,
                        onClick = onRequestDirectStorage,
                        modifier = Modifier.weight(1f),
                    )
                    OrangeButton(
                        text = if (safReady) "更换目录" else "选择目录",
                        style = OrangeButtonStyle.Secondary,
                        onClick = { onPickSafTree(vendorId) },
                        modifier = Modifier.weight(1f),
                    )
                    if (safReady) {
                        OrangeButton(
                            text = "清除授权",
                            style = OrangeButtonStyle.Ghost,
                            onClick = { state.clearSafTree(vendorId) },
                        )
                    }
                } else {
                    OrangeButton(
                        text = "管理权限",
                        style = OrangeButtonStyle.Secondary,
                        onClick = onRequestDirectStorage,
                        modifier = Modifier.weight(1f),
                    )
                    if (safReady) {
                        OrangeButton(
                            text = "更换目录",
                            style = OrangeButtonStyle.Secondary,
                            onClick = { onPickSafTree(vendorId) },
                            modifier = Modifier.weight(1f),
                        )
                        OrangeButton(
                            text = "清除授权",
                            style = OrangeButtonStyle.Ghost,
                            onClick = { state.clearSafTree(vendorId) },
                        )
                    }
                }
            }
        }
    }

    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OrangeText("快捷操作", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OrangeButton(
                    text = "导入 .$ext 并写入",
                    style = OrangeButtonStyle.Primary,
                    enabled = !state.busy && (if (effectiveSandbox) privReady else publicReady),
                    onClick = { onPickVendorArchive(vendorId, effectiveSandbox) },
                    modifier = Modifier.weight(1.3f),
                )
                OrangeButton(
                    text = if (isHonor) "打开荣耀主题" else "打开华为主题",
                    style = OrangeButtonStyle.Secondary,
                    onClick = { state.openHwHonorThemeManager(vendorId) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("从已装吐司主包合成 .$ext", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                OrangeTag(text = "${state.installedPacks.size} 个", tone = OrangeTagTone.Neutral)
            }
            if (state.installedPacks.isEmpty()) {
                OrangeText("未检测到已安装的吐司图标包", fontSize = 12.sp, color = colors.textSecondary)
            } else {
                state.installedPacks.forEachIndexed { idx, pack ->
                    if (idx > 0) OrangePreferenceDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    pack.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (pack.isCustomPack) {
                                    OrangeTag(text = "自选包", tone = OrangeTagTone.Neutral)
                                }
                            }
                            OrangeText(
                                "${pack.packageName}${if (pack.versionName.isNotBlank()) " · v${pack.versionName}" else ""}",
                                fontSize = 11.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (pack.canDirectSynthesize) {
                            OrangeButton(
                                text = "合成并写入",
                                style = OrangeButtonStyle.Primary,
                                enabled = !state.busy && (if (effectiveSandbox) privReady else publicReady),
                                minHeight = 32.dp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                onClick = { state.synthesizeAndDeployHwHonor(pack, vendorId, effectiveSandbox) },
                            )
                        }
                        OrangeButton(
                            text = "打开",
                            style = OrangeButtonStyle.Secondary,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            onClick = { state.openToastPack(pack.packageName) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlannedVendorCard(state: AssistantState) {
    val colors = OrangeTheme.colors
    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText(state.activeVendor.displayName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                OrangeTag(text = "规划中", tone = OrangeTagTone.Neutral)
            }
            OrangeText(state.activeVendor.statusSummary, fontSize = 12.sp, color = colors.textSecondary)
            OrangeButton(
                text = "切换到已支持品牌",
                style = OrangeButtonStyle.Primary,
                onClick = { state.showVendorSheet = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun VendorSwitcherSheet(state: AssistantState) {
    if (!state.showVendorSheet) return
    val colors = OrangeTheme.colors
    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { state.showVendorSheet = false },
        title = "切换品牌模式",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VendorRegistry.allAdapters().forEachIndexed { idx, adapter ->
                if (idx > 0) OrangePreferenceDivider()
                val isCurrentDevice = adapter.id == state.detectedVendor.vendorId
                val isSelected = adapter.id == state.selectedVendorId
                val isHarmonyNext = adapter.id == VendorId.HUAWEI && state.detectedVendor.isHarmonyNext
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { state.switchVendor(adapter.id) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OrangeText(
                                text = adapter.id.label,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSelected) colors.primary else colors.textPrimary,
                            )
                            if (isCurrentDevice) {
                                OrangeTag(text = "本机", tone = OrangeTagTone.Neutral)
                            }
                            OrangeTag(
                                text = when {
                                    isHarmonyNext -> "不支持"
                                    adapter.implemented -> "已支持"
                                    else -> "计划中"
                                },
                                tone = when {
                                    isHarmonyNext -> OrangeTagTone.Warning
                                    adapter.implemented -> OrangeTagTone.Success
                                    else -> OrangeTagTone.Neutral
                                },
                            )
                        }
                        OrangeText(
                            text = if (isHarmonyNext) "纯血鸿蒙 5/6 暂不支持本地 .hwt 主题包" else adapter.statusSummary,
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                        )
                    }
                    if (isSelected) {
                        OrangeTag(text = "当前", tone = OrangeTagTone.Primary)
                    }
                }
            }
        }
    }
}
