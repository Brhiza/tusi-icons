package com.alice.tusi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.BuildConfig
import com.alice.tusi.feedback.AppAdaptBucket
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeKeyValueRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar

@Composable
internal fun HubProfileScreen(
    hub: HubState,
    contentPadding: PaddingValues,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "我的",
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
            // Feedback & arrival tracking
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
                        OrangeText(text = "全机适配体检与反馈", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        if (hub.arrivedWaitlistCount > 0) {
                            OrangeTag(text = "到货 ${hub.arrivedWaitlistCount}", tone = OrangeTagTone.Success)
                        }
                    }
                    val rows = remember(hub.installedApps, hub.activeRecipe.primaryStyleId, hub.catalogData, hub.mappingBundle) {
                        hub.classifyForFeedback()
                    }
                    val unadaptedAll = rows.count { it.bucket == AppAdaptBucket.UNADAPTED_ALL }
                    val missingCur = rows.count { it.bucket == AppAdaptBucket.MISSING_IN_CURRENT_STYLE }
                    OrangeText(
                        text = "全系列未适配 $unadaptedAll 项 · 当前风格缺图 $missingCur 项",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                    OrangeButton(
                        text = "挑选未适配应用并发送反馈",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { hub.showFeedbackSheet = true },
                    )
                }
            }

            if (hub.waitlist.isNotEmpty()) {
                OrangeCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeText(text = "等待适配清单（${hub.waitlist.size}）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        hub.waitlist.take(12).forEach { w ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(text = w.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    OrangeText(text = w.packageName, fontSize = 11.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OrangeTag(
                                    text = if (w.arrived) "已适配" else "等待中",
                                    tone = if (w.arrived) OrangeTagTone.Success else OrangeTagTone.Neutral,
                                )
                                OrangeButton(
                                    text = "移除",
                                    style = OrangeButtonStyle.Ghost,
                                    minHeight = 28.dp,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    onClick = { hub.removeWaitlistItem(w.packageName) },
                                )
                            }
                        }
                    }
                }
            }

            // Storage & cache
            OrangeCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(text = "存储与缓存", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    OrangeKeyValueRow(label = "图标缩略图与离线缓存", value = HubState.formatBytes(hub.iconCacheBytes))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeButton(
                            text = "清理图标缓存",
                            style = OrangeButtonStyle.Ghost,
                            modifier = Modifier.weight(1f),
                            onClick = { hub.clearIconCache() },
                        )
                        if (hub.customPackSnapshot != null) {
                            OrangeButton(
                                text = "自选包详情",
                                style = OrangeButtonStyle.Ghost,
                                onClick = {
                                    hub.customPackSnapshot?.let { hub.installManager.openAppDetails(it.packageName) }
                                },
                            )
                        }
                    }
                }
            }

            // About
            OrangeCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(text = "关于吐司图标", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    OrangeKeyValueRow(label = "当前版本", value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeButton(
                            text = if (hub.selfUpdate != null) "浏览器更新" else "检查更新",
                            style = OrangeButtonStyle.Secondary,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val upd = hub.selfUpdate
                                if (upd != null) hub.openPackDownloadPage(upd.id)
                                else hub.refreshAll(forceRemote = true)
                            },
                        )
                        OrangeButton(
                            text = "官网 tusi.cc",
                            style = OrangeButtonStyle.Ghost,
                            onClick = { hub.openExternalUrl("https://tusi.cc/") },
                        )
                        OrangeButton(
                            text = "酷安",
                            style = OrangeButtonStyle.Ghost,
                            onClick = { hub.openExternalUrl("https://www.coolapk.com/u/813779") },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    if (hub.showFeedbackSheet) {
        FeedbackPickerSheet(hub = hub)
    }
}

@Composable
private fun FeedbackPickerSheet(hub: HubState) {
    val colors = OrangeTheme.colors
    val rows = remember(hub.installedApps, hub.activeRecipe.primaryStyleId, hub.catalogData, hub.mappingBundle) {
        hub.classifyForFeedback().filter { it.bucket != AppAdaptBucket.ADAPTED }
    }
    var selected by remember(rows) {
        mutableStateOf(rows.take(50).map { it.app.flatComponent }.toSet())
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.showFeedbackSheet = false },
        title = "选择未适配应用（${selected.size}）",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (rows.isEmpty()) {
                OrangeText(
                    text = "本机已装应用全部已适配，或尚未完成云端同步。",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeButton(
                        text = "全选前 50",
                        style = OrangeButtonStyle.Ghost,
                        minHeight = 30.dp,
                        onClick = { selected = rows.take(50).map { it.app.flatComponent }.toSet() },
                    )
                    OrangeButton(
                        text = "清空",
                        style = OrangeButtonStyle.Ghost,
                        minHeight = 30.dp,
                        onClick = { selected = emptySet() },
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(rows, key = { it.app.flatComponent }) { row ->
                        val isSel = row.app.flatComponent in selected
                        OrangeCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (isSel) selected - row.app.flatComponent
                                    else selected + row.app.flatComponent
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SystemAppIconImage(row.app.packageName, 36.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(text = row.app.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    OrangeText(text = row.app.packageName, fontSize = 11.sp, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OrangeTag(
                                    text = if (isSel) "已选" else if (row.bucket == AppAdaptBucket.UNADAPTED_ALL) "未适配" else "缺图",
                                    tone = if (isSel) OrangeTagTone.Primary else OrangeTagTone.Warning,
                                )
                            }
                        }
                    }
                }
                OrangeButton(
                    text = "打包并发送反馈 ZIP（${selected.size}）",
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val list = rows.filter { it.app.flatComponent in selected }.map { it.app }
                        hub.sendFeedbackZip(list)
                    },
                )
            }
        }
    }
}
