package com.alice.toast.assistant.ui

import com.alice.tusi.design.RefreshIcon
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.alice.toast.assistant.privilege.ChannelKind
import com.alice.toast.assistant.privilege.resolveRecommendedChannel
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeCenteredContent
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import com.orange.ui.OrangeTopAppBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AuthGateScreen(state: AssistantState) {
    val colors = OrangeTheme.colors
    val pState = state.privilegeState
    val root = pState.root
    val shizuku = pState.shizuku
    val adb = pState.wirelessAdb
    val diag = state.diagnostics
    val preferRoot = diag.osProfile.preferBbkCore
    val hasRootCandidate = root.suAvailable || root.granted
    val recommended = resolveRecommendedChannel(pState, preferRoot = preferRoot)
    val hMargin = OrangeSpacing.CardHorizontalMargin
    var showPairing by rememberSaveable { mutableStateOf(false) }
    var expandFallbackRoot by rememberSaveable { mutableStateOf(false) }
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Discovery runs regardless of notification permission outcome.
    }
    val pairingExpanded = showPairing ||
        adb.pairingRequired ||
        state.pairingPortInput.isNotBlank() ||
        state.pairingCodeInput.isNotBlank() ||
        state.manualConnectPortInput.isNotBlank() ||
        state.isDiscoveringPairingPort
    val canCollapsePairing = !adb.pairingRequired &&
        state.pairingPortInput.isBlank() &&
        state.pairingCodeInput.isBlank() &&
        state.manualConnectPortInput.isBlank() &&
        !state.isDiscoveringPairingPort

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "吐司主题助手",
            compact = true,
            applyStatusBarsPadding = false,
            actions = {
                OrangeIconButton(onClick = { state.refreshDiagnostics(force = true) }, size = 36.dp) {
                    RefreshIcon(tint = colors.textPrimary)
                }
            },
        )

        OrangeCenteredContent(maxWidth = 540.dp) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll()
                    .padding(horizontal = hMargin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OrangeTag(text = "先授权再进入", tone = OrangeTagTone.Warning)
                    val deviceBrief = listOfNotNull(
                        diag.model.takeIf { it.isNotBlank() },
                        diag.originOsVersion.takeIf { it.isNotBlank() },
                        diag.iThemeVersion.takeIf { it.isNotBlank() }?.let { "i主题 $it" },
                    ).joinToString(" · ").ifBlank { "vivo / iQOO" }
                    OrangeTag(text = deviceBrief, tone = OrangeTagTone.Neutral)
                }

                if (state.busy) {
                    OrangeCard(contentPadding = PaddingValues(14.dp)) {
                        OrangeText(state.busyMessage, fontSize = 12.sp, color = colors.textSecondary)
                        Spacer(Modifier.height(6.dp))
                        OrangeLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                if (hasRootCandidate) {
                    RootChannelCard(
                        state = state,
                        recommended = recommended,
                        preferRoot = preferRoot,
                    )
                    ShizukuChannelCard(
                        state = state,
                        recommended = recommended,
                        preferRoot = preferRoot,
                    )
                    WirelessAdbChannelCard(
                        state = state,
                        recommended = recommended,
                        preferRoot = preferRoot,
                        pairingExpanded = pairingExpanded,
                        canCollapsePairing = canCollapsePairing,
                        onTogglePairing = { showPairing = !pairingExpanded },
                        onRequestNotificationPerm = {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                    )
                } else {
                    ShizukuChannelCard(
                        state = state,
                        recommended = recommended,
                        preferRoot = preferRoot,
                    )
                    WirelessAdbChannelCard(
                        state = state,
                        recommended = recommended,
                        preferRoot = preferRoot,
                        pairingExpanded = pairingExpanded,
                        canCollapsePairing = canCollapsePairing,
                        onTogglePairing = { showPairing = !pairingExpanded },
                        onRequestNotificationPerm = {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                    )
                    CompactRootFallbackCard(
                        state = state,
                        expanded = expandFallbackRoot,
                        onToggleExpanded = { expandFallbackRoot = !expandFallbackRoot },
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ShizukuChannelCard(
    state: AssistantState,
    recommended: ChannelKind,
    preferRoot: Boolean,
) {
    val colors = OrangeTheme.colors
    val shizuku = state.privilegeState.shizuku
    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("Shizuku 通道", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                val versionPrefix = if (shizuku.version > 0) "v${shizuku.version} " else ""
                OrangeTag(
                    text = when {
                        shizuku.binderAlive && shizuku.permissionGranted -> "${versionPrefix}已就绪"
                        shizuku.binderAlive -> "${versionPrefix}待授权"
                        shizuku.installed -> "未启动"
                        else -> "未安装"
                    },
                    tone = when {
                        shizuku.binderAlive && shizuku.permissionGranted -> OrangeTagTone.Success
                        shizuku.binderAlive -> OrangeTagTone.Warning
                        else -> OrangeTagTone.Neutral
                    },
                )
            }
            OrangeText(
                text = if (preferRoot) {
                    "免 Root 可导出精简 .itz（导出后自行找工具或降级导入）"
                } else {
                    "支持占位替换、应用扫描与导出精简 .itz"
                },
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shizuku.binderAlive && !shizuku.permissionGranted) {
                    OrangeButton(
                        text = "授权 Shizuku",
                        style = if (recommended == ChannelKind.SHIZUKU) {
                            OrangeButtonStyle.Primary
                        } else {
                            OrangeButtonStyle.Secondary
                        },
                        onClick = { state.requestShizukuPermission() },
                        modifier = Modifier.weight(1f),
                    )
                } else if (shizuku.installed) {
                    OrangeButton(
                        text = "打开 Shizuku",
                        style = OrangeButtonStyle.Secondary,
                        onClick = { state.openShizuku() },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (shizuku.binderAlive && shizuku.permissionGranted) {
                    OrangeButton(
                        text = "进入工作台",
                        style = if (recommended == ChannelKind.SHIZUKU) {
                            OrangeButtonStyle.Primary
                        } else {
                            OrangeButtonStyle.Secondary
                        },
                        onClick = { state.privilegeManager.setPreferredChannel(ChannelKind.SHIZUKU) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (shizuku.installed) {
                OrangeButton(
                    text = "后台保活设置（防 OriginOS 冻结）",
                    style = OrangeButtonStyle.Ghost,
                    minHeight = 36.dp,
                    onClick = { state.openShizukuBatterySettings() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun WirelessAdbChannelCard(
    state: AssistantState,
    recommended: ChannelKind,
    preferRoot: Boolean,
    pairingExpanded: Boolean,
    canCollapsePairing: Boolean,
    onTogglePairing: () -> Unit,
    onRequestNotificationPerm: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val context = LocalContext.current
    val adb = state.privilegeState.wirelessAdb
    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("内置无线调试", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                OrangeTag(
                    text = when {
                        adb.connected -> "已连接"
                        adb.pairingRequired -> "需配对"
                        state.isDiscoveringPairingPort -> "监听中"
                        else -> "未连接"
                    },
                    tone = when {
                        adb.connected -> OrangeTagTone.Success
                        adb.pairingRequired -> OrangeTagTone.Warning
                        else -> OrangeTagTone.Neutral
                    },
                )
            }
            OrangeText(
                text = if (preferRoot) {
                    "免装 Shizuku，可导出精简 .itz（导出后自行找工具或降级导入）"
                } else {
                    "免装 Shizuku，支持占位替换、应用扫描与导出精简 .itz"
                },
                fontSize = 12.sp,
                color = colors.textSecondary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OrangeButton(
                    text = "自动重连",
                    style = if (recommended == ChannelKind.WIRELESS_ADB) {
                        OrangeButtonStyle.Primary
                    } else {
                        OrangeButtonStyle.Secondary
                    },
                    enabled = !state.busy,
                    onClick = { state.autoConnectWirelessAdb() },
                    modifier = Modifier.weight(1.3f),
                )
                OrangeButton(
                    text = if (pairingExpanded && canCollapsePairing) "收起配对" else "首次配对",
                    style = OrangeButtonStyle.Secondary,
                    enabled = !pairingExpanded || canCollapsePairing,
                    onClick = onTogglePairing,
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = pairingExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OrangeButton(
                            text = "无线调试设置",
                            style = OrangeButtonStyle.Secondary,
                            onClick = { state.openDeveloperSettings() },
                            modifier = Modifier.weight(1f),
                        )
                        OrangeButton(
                            text = if (state.isDiscoveringPairingPort) "停止发现" else "发现配对端口",
                            style = OrangeButtonStyle.Secondary,
                            onClick = {
                                if (!state.isDiscoveringPairingPort &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    onRequestNotificationPerm()
                                }
                                state.togglePairingDiscovery()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OrangeTextField(
                            value = state.pairingPortInput,
                            onValueChange = { state.pairingPortInput = it.filter(Char::isDigit).take(5) },
                            label = "配对端口",
                            placeholder = "如 37123",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OrangeTextField(
                            value = state.pairingCodeInput,
                            onValueChange = { state.pairingCodeInput = it.filter(Char::isDigit).take(6) },
                            label = "6 位配对码",
                            placeholder = "123456",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    OrangeTextField(
                        value = state.manualConnectPortInput,
                        onValueChange = { state.manualConnectPortInput = it.filter(Char::isDigit).take(5) },
                        label = "手动连接端口（选填）",
                        placeholder = "留空自动发现，填写后点「自动重连」使用",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OrangeButton(
                        text = "配对并连接",
                        style = OrangeButtonStyle.Secondary,
                        enabled = !state.busy,
                        onClick = { state.pairWirelessAdb() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun RootChannelCard(
    state: AssistantState,
    recommended: ChannelKind,
    preferRoot: Boolean,
) {
    val colors = OrangeTheme.colors
    val root = state.privilegeState.root
    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OrangeText("Root 通道", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                val rootVersionPrefix = if (root.versionInfo.isNotBlank()) "${root.versionInfo} " else ""
                OrangeTag(
                    text = when {
                        root.granted -> "${rootVersionPrefix}已授权"
                        root.suAvailable -> "已检测到 su"
                        else -> "未检测到 su"
                    },
                    tone = when {
                        root.granted -> OrangeTagTone.Success
                        root.suAvailable -> OrangeTagTone.Warning
                        else -> OrangeTagTone.Neutral
                    },
                )
            }
            OrangeText(
                text = if (preferRoot) {
                    "完整替换 + 导出，OriginOS 4–7 推荐"
                } else {
                    "完整替换 + 导出，支持直接读写 bbkcore 占位目录"
                },
                fontSize = 12.sp,
                color = colors.textSecondary,
            )

            if (root.granted) {
                OrangeButton(
                    text = "进入工作台",
                    style = if (recommended == ChannelKind.ROOT) {
                        OrangeButtonStyle.Primary
                    } else {
                        OrangeButtonStyle.Secondary
                    },
                    enabled = !state.busy,
                    onClick = { state.privilegeManager.setPreferredChannel(ChannelKind.ROOT) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OrangeButton(
                    text = "授权 Root",
                    style = if (recommended == ChannelKind.ROOT) {
                        OrangeButtonStyle.Primary
                    } else {
                        OrangeButtonStyle.Secondary
                    },
                    enabled = !state.busy,
                    onClick = { state.requestRootAccess() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CompactRootFallbackCard(
    state: AssistantState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    val colors = OrangeTheme.colors
    OrangeCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeText(
                    "Root 通道",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                )
                OrangeTag(text = "未检测到 su", tone = OrangeTagTone.Neutral)
                Spacer(Modifier.weight(1f))
                OrangeButton(
                    text = if (expanded) "收起" else "展开",
                    style = OrangeButtonStyle.Ghost,
                    minHeight = 30.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    onClick = onToggleExpanded,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OrangeText(
                        text = "仅已 Root 设备可用（KernelSU / APatch 隐藏 su 可点此尝试）",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                    OrangeButton(
                        text = "尝试授权 Root",
                        style = OrangeButtonStyle.Secondary,
                        enabled = !state.busy,
                        onClick = { state.requestRootAccess() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
