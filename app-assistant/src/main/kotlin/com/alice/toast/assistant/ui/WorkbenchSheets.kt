package com.alice.toast.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.assistant.privilege.ChannelKind
import com.alice.toast.assistant.vivo.PlaceholderStatus
import com.alice.toast.assistant.vivo.VivoFreeThemes
import com.alice.toast.assistant.vivo.VivoOsProfile
import com.alice.toast.assistant.vivo.VivoPaths
import com.alice.toast.assistant.vivo.WorkspaceCapability
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeKeyValueRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConnectionSheet(state: AssistantState) {
    if (!state.showConnectionSheet) return
    val colors = OrangeTheme.colors
    val context = LocalContext.current
    val pState = state.privilegeState
    val root = pState.root
    val shizuku = pState.shizuku
    val adb = pState.wirelessAdb
    val diag = state.diagnostics

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { state.showConnectionSheet = false },
        title = "通道与环境体检",
        headerTrailing = {
            OrangeButton(
                text = "刷新",
                style = OrangeButtonStyle.Ghost,
                minHeight = 32.dp,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                onClick = { state.refreshDiagnostics(force = true) },
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OrangeCard(contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText("当前执行通道", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        OrangeTag(
                            text = pState.activeChannel.label,
                            tone = when (diag.capability) {
                                WorkspaceCapability.FULL_REPLACE -> OrangeTagTone.Success
                                WorkspaceCapability.CHANNEL_ERROR -> OrangeTagTone.Warning
                                else -> OrangeTagTone.Neutral
                            },
                        )
                    }
                    OrangeText(
                        text = when (diag.capability) {
                            WorkspaceCapability.FULL_REPLACE -> "当前模式：完整替换与导出"
                            WorkspaceCapability.EXPORT_ONLY -> "当前模式：仅导出精简 .itz"
                            WorkspaceCapability.CHANNEL_ERROR -> "当前模式：读取异常"
                            WorkspaceCapability.PROBING -> "当前模式：检测中"
                        },
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (root.granted && pState.activeChannel != ChannelKind.ROOT) {
                            OrangeButton(
                                text = "切到 Root",
                                style = OrangeButtonStyle.Secondary,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = {
                                    state.privilegeManager.setPreferredChannel(ChannelKind.ROOT)
                                    state.refreshDiagnostics(force = true)
                                    state.showMessage("已切换为 Root 通道")
                                },
                            )
                        }
                        if (root.granted) {
                            OrangeButton(
                                text = "断开 Root",
                                style = OrangeButtonStyle.Destructive,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = {
                                    state.showConnectionSheet = false
                                    state.disconnectRoot()
                                },
                            )
                        } else if (root.suAvailable) {
                            OrangeButton(
                                text = "授权 Root",
                                style = OrangeButtonStyle.Secondary,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = { state.requestRootAccess() },
                            )
                        } else {
                            OrangeButton(
                                text = "尝试授权 Root",
                                style = OrangeButtonStyle.Ghost,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = { state.requestRootAccess() },
                            )
                        }
                        if (shizuku.binderAlive && shizuku.permissionGranted && pState.activeChannel != ChannelKind.SHIZUKU) {
                            OrangeButton(
                                text = "切到 Shizuku",
                                style = OrangeButtonStyle.Secondary,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = {
                                    state.privilegeManager.setPreferredChannel(ChannelKind.SHIZUKU)
                                    state.refreshDiagnostics(force = true)
                                    state.showMessage("已切换为 Shizuku 通道")
                                },
                            )
                        } else if (shizuku.binderAlive && !shizuku.permissionGranted) {
                            OrangeButton(
                                text = "授权 Shizuku",
                                style = OrangeButtonStyle.Secondary,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = { state.requestShizukuPermission() },
                            )
                        }
                        if (adb.connected && pState.activeChannel != ChannelKind.WIRELESS_ADB) {
                            OrangeButton(
                                text = "切到无线调试",
                                style = OrangeButtonStyle.Secondary,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = {
                                    state.privilegeManager.setPreferredChannel(ChannelKind.WIRELESS_ADB)
                                    state.refreshDiagnostics(force = true)
                                    state.showMessage("已切换为无线调试通道")
                                },
                            )
                        }
                        if (adb.connected) {
                            OrangeButton(
                                text = "断开无线调试",
                                style = OrangeButtonStyle.Destructive,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = {
                                    state.showConnectionSheet = false
                                    state.disconnectWirelessAdb()
                                },
                            )
                        } else {
                            OrangeButton(
                                text = "连接无线调试",
                                style = OrangeButtonStyle.Secondary,
                                minHeight = 34.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                onClick = { state.autoConnectWirelessAdb() },
                            )
                        }
                    }
                    if (shizuku.installed) {
                        OrangeButton(
                            text = "Shizuku 后台保活设置",
                            style = OrangeButtonStyle.Ghost,
                            minHeight = 34.dp,
                            onClick = { state.openShizukuBatterySettings() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            OrangeCard(contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText("vivo 环境体检", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        OrangeTag(
                            text = if (diag.isVivoFamily) "vivo / iQOO" else diag.manufacturer.ifBlank { "未知品牌" },
                            tone = if (diag.isVivoFamily) OrangeTagTone.Success else OrangeTagTone.Neutral,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    OrangeKeyValueRow(label = "机型", value = diag.model.ifBlank { "未知" })
                    OrangeKeyValueRow(label = "系统", value = "Android ${diag.androidVersion} (API ${diag.sdkInt})")
                    if (diag.originOsVersion.isNotBlank()) {
                        OrangeKeyValueRow(label = "OriginOS", value = diag.originOsVersion)
                    }
                    OrangeKeyValueRow(label = "系统适配", value = diag.osProfile.label)
                    OrangeKeyValueRow(
                        label = "i主题",
                        value = if (diag.iThemeInstalled) diag.iThemeVersion else "未检测到",
                        valueColor = if (diag.iThemeInstalled) colors.textPrimary else colors.destructive,
                    )
                    OrangeKeyValueRow(
                        label = ".dwd 目录",
                        value = when {
                            diag.checkError != null -> "读取异常"
                            diag.dwdAccessDenied -> "系统限制（需 Root）"
                            diag.dwdWritable -> "可写（${diag.dwdEntries.size} 项）"
                            diag.dwdExists -> "存在但不可写"
                            else -> "未生成"
                        },
                        valueColor = when {
                            diag.dwdWritable -> colors.primary
                            diag.checkError != null || diag.dwdAccessDenied -> colors.destructive
                            else -> colors.textSecondary
                        },
                    )
                    if (diag.checkError == null) {
                        OrangeKeyValueRow(
                            label = "命中路径",
                            value = VivoPaths.shortDwdDirLabel(diag.activeDwdDir),
                        )
                    }
                    if (diag.checkError != null) {
                        OrangeText(diag.checkError, fontSize = 12.sp, color = colors.destructive)
                    }
                    if (diag.dwdAccessDenied) {
                        OrangeText(
                            text = "OriginOS 4–7 受 SELinux 保护，Shizuku / 无线调试无权直接写入占位目录；替换占位需切换 Root，免 Root 请导出精简 .itz 后自行找第三方导入工具或降级方式导入",
                            fontSize = 12.sp,
                            color = colors.destructive,
                        )
                        if (state.backups.isNotEmpty()) {
                            OrangeText(
                                text = "另有 ${state.backups.size} 份历史占位备份，切回 Root 后可还原",
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                            )
                        }
                    } else if (diag.placeholderStatus == PlaceholderStatus.WRONG_CATEGORY_ONLY) {
                        OrangeText(
                            text = "检测到官方主题或独立图标缓存（非 T/ 整套主题），无法作为占位",
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                        )
                    }
                    if (diag.dwdEntries.isNotEmpty()) {
                        OrangePreferenceDivider(modifier = Modifier.padding(vertical = 6.dp))
                        OrangeText("现有文件（点击设为写入目标）", fontSize = 12.sp, color = colors.textSecondary)
                        diag.dwdEntries.forEach { entry ->
                            val backup = state.backupForRemotePath(entry.fullPath)
                            val statusText = when {
                                backup == null -> null
                                backup.lastDeployedTitle.isNotBlank() -> "已写入：${backup.lastDeployedTitle}"
                                else -> "已备份"
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable(role = Role.Button) {
                                        state.targetFileName = entry.fileName
                                        state.showConnectionSheet = false
                                        state.showMessage("已选定目标：${entry.fileName}")
                                    }
                                    .padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    OrangeText(
                                        text = entry.fileName,
                                        fontSize = 14.sp,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OrangeText(
                                        text = VivoPaths.formatBytes(entry.sizeBytes),
                                        fontSize = 13.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                    )
                                }
                                if (statusText != null) {
                                    OrangeText(
                                        text = statusText,
                                        fontSize = 11.sp,
                                        color = if (backup?.lastDeployedTitle.orEmpty().isNotBlank()) {
                                            colors.primary
                                        } else {
                                            colors.textSecondary
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    OrangePreferenceDivider(modifier = Modifier.padding(vertical = 6.dp))
                    OrangeButton(
                        text = "复制体检信息",
                        style = OrangeButtonStyle.Ghost,
                        minHeight = 34.dp,
                        onClick = {
                            val summary = state.buildDiagnosticSummaryText()
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            state.showConnectionSheet = false
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("吐司主题助手环境体检", summary))
                                state.showMessage("已复制环境体检信息（不含隐私）")
                            } else {
                                state.showMessage("无法访问系统剪贴板")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
internal fun FreePlaceholdersSheet(state: AssistantState) {
    if (!state.showFreeThemesSheet) return
    val colors = OrangeTheme.colors

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { state.showFreeThemesSheet = false },
        title = "免费占位主题",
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
            if (state.diagnostics.placeholderStatus == PlaceholderStatus.SELINUX_BLOCKED) {
                OrangeCard(contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OrangeText(
                            text = "当前通道受系统 SELinux 限制，下载后无法读取 bbkcore 占位；请先切换 Root，或免 Root 直接使用主题详情「导出」",
                            fontSize = 12.sp,
                            color = colors.destructive,
                        )
                        OrangeButton(
                            text = "查看通道",
                            style = OrangeButtonStyle.Secondary,
                            minHeight = 32.dp,
                            onClick = {
                                state.showFreeThemesSheet = false
                                state.showConnectionSheet = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            OrangeText(
                text = "请下载下方免费整套主题（勿选官方/百变主题或独立图标），仅下载勿应用",
                fontSize = 12.sp,
                color = colors.textSecondary,
                maxLines = 2,
            )

            VivoFreeThemes.PRESETS.forEachIndexed { idx, preset ->
                if (idx > 0) OrangePreferenceDivider()
                val downloaded = state.diagnostics.dwdEntries.any {
                    it.fileName.equals(preset.expectedFileName, ignoreCase = true)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OrangeText(
                                text = preset.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                            )
                            if (downloaded) {
                                OrangeTag(text = "已下载", tone = OrangeTagTone.Success)
                            }
                        }
                        OrangeText(
                            text = preset.tag,
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                        )
                    }
                    if (downloaded) {
                        OrangeButton(
                            text = "选用",
                            style = OrangeButtonStyle.Primary,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            onClick = { state.selectFreeThemePreset(preset) },
                        )
                    } else {
                        OrangeButton(
                            text = "去下载",
                            style = OrangeButtonStyle.Secondary,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            onClick = { state.openFreeThemePreset(preset) },
                        )
                    }
                }
            }

            if (state.diagnostics.osProfile == VivoOsProfile.FUNTOUCH_GLOBAL) {
                OrangeText(
                    text = "海外版 Funtouch OS 建议直接点下方搜索免费主题",
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                )
            }

            OrangeButton(
                text = "在 i主题搜索更多免费主题",
                style = OrangeButtonStyle.Ghost,
                minHeight = 36.dp,
                onClick = { state.openIThemeFreeSearch() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
