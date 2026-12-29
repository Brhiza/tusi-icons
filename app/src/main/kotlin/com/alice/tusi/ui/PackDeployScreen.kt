package com.alice.tusi.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PackDeployScreen(
    hub: HubState,
    contentPadding: PaddingValues,
    onExportCustomApk: (String) -> Unit,
    onExportOnlineItz: (String) -> Unit,
    onExportPngZip: (String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val recipe = hub.activeRecipe
    val primaryMeta = hub.catalogData?.packById?.get(recipe.primaryStyleId)
    val cov = hub.coverageByStyle[recipe.primaryStyleId]
    val customSnap = hub.customPackSnapshot
    val delta = hub.pendingRefreshAppsCount

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "在线导出",
            compact = true,
            applyStatusBarsPadding = false,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(
                    start = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin,
                    end = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin,
                    top = 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 20.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                            OrangeText(text = hub.packingPhase, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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

            // Custom lightweight APK card
            OrangeCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OrangeText(text = "轻量自选图标包 APK", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        if (customSnap != null) {
                            OrangeTag(text = "已安装", tone = OrangeTagTone.Success)
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrangeTag(text = "方案 · ${recipe.name}", tone = OrangeTagTone.Primary)
                        OrangeTag(text = "主风格 · ${primaryMeta?.shortName ?: recipe.primaryStyleId}", tone = OrangeTagTone.Neutral)
                        if (cov != null && cov.totalApps > 0) {
                            OrangeTag(text = "匹配 ${cov.adaptedCount}/${cov.totalApps}", tone = OrangeTagTone.Neutral)
                        }
                        if (recipe.overrides.isNotEmpty()) {
                            OrangeTag(text = "混搭 ${recipe.overrides.size}", tone = OrangeTagTone.Neutral)
                        }
                        if (delta > 0) {
                            OrangeTag(text = "新增可适配 $delta", tone = OrangeTagTone.Warning)
                        }
                    }

                    OrangeText(
                        text = "只打包本机已装应用（上限 1,024 枚），纯资源无代码 APK；支持第三方图标包的桌面直接选用「吐司自选图标包」。",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeButton(
                            text = if (delta > 0) "增量刷新并安装" else "打包并安装 APK",
                            enabled = !hub.packingBusy,
                            modifier = Modifier.weight(1f),
                            onClick = { hub.buildAndInstallCustomApk() },
                        )
                        OrangeButton(
                            text = "另存 APK",
                            style = OrangeButtonStyle.Secondary,
                            enabled = !hub.packingBusy,
                            onClick = { onExportCustomApk("toast-custom-${recipe.primaryStyleId}.apk") },
                        )
                    }
                }
            }

            // vivo .itz online synthesis card
            OrangeCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OrangeText(text = "vivo / iQOO 精简主题（.itz）", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    OrangeText(
                        text = "直接基于当前混搭方案在线合成 .itz，可一键发送到「吐司主题助手」部署。",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeButton(
                            text = "发送到主题助手",
                            style = OrangeButtonStyle.Secondary,
                            enabled = !hub.packingBusy,
                            modifier = Modifier.weight(1f),
                            onClick = { hub.synthesizeOnlineVivoItz(sendToAssistant = true) },
                        )
                        OrangeButton(
                            text = "导出 .itz",
                            style = OrangeButtonStyle.Ghost,
                            enabled = !hub.packingBusy,
                            onClick = { onExportOnlineItz("toast-mix-${recipe.primaryStyleId}.itz") },
                        )
                    }
                }
            }

            // Transparent PNG ZIP card
            OrangeCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        OrangeText(text = "透明 PNG 压缩包", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        OrangeText(text = "按包名导出本机应用透明图标 ZIP", fontSize = 12.sp, color = colors.textSecondary)
                    }
                    OrangeButton(
                        text = "导出 ZIP",
                        style = OrangeButtonStyle.Secondary,
                        enabled = !hub.packingBusy,
                        minHeight = 36.dp,
                        onClick = { onExportPngZip("toast-png-${recipe.primaryStyleId}.zip") },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
