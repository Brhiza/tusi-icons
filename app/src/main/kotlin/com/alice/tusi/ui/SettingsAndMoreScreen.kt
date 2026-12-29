package com.alice.tusi.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.BuildConfig
import com.alice.tusi.feedback.AppAdaptBucket
import com.alice.tusi.updater.PackInstallStatus
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeCenteredContent
import com.orange.preference.OrangePreferenceCategory
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeKeyValueRow
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import com.orange.ui.OrangeTopAppBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsAndMoreScreen(
    hub: HubState,
    contentPadding: PaddingValues,
    onExportRecipe: (String) -> Unit,
    onImportRecipe: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val recipe = hub.activeRecipe
    var showNewRecipeDialog by remember { mutableStateOf(false) }
    var newRecipeName by remember { mutableStateOf("") }

    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "更多",
            compact = true,
            applyStatusBarsPadding = false,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(
                    start = startPad,
                    end = endPad,
                    top = 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 20.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OrangeCenteredContent(maxWidth = 620.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Mix recipes
                    OrangePreferenceCategory(title = "方案") {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            hub.recipes.forEach { item ->
                                OrangeChip(
                                    label = item.name,
                                    selected = item.id == recipe.id,
                                    minHeight = 32.dp,
                                    onClick = { hub.selectRecipe(item.id) },
                                )
                            }
                        }
                        OrangePreferenceDivider()
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OrangeChip(label = "新建", minHeight = 32.dp, onClick = { showNewRecipeDialog = true })
                            OrangeChip(label = "导入 JSON", minHeight = 32.dp, onClick = onImportRecipe)
                            OrangeChip(
                                label = "导出 JSON",
                                minHeight = 32.dp,
                                onClick = { onExportRecipe("tusi-recipe-${recipe.primaryStyleId}.json") },
                            )
                            if (hub.recipes.size > 1) {
                                OrangeChip(
                                    label = "删除当前",
                                    minHeight = 32.dp,
                                    onClick = { hub.deleteRecipe(recipe.id) },
                                )
                            }
                        }
                    }

                    // Adaptation feedback
                    val rows = remember(hub.installedApps, recipe.primaryStyleId, hub.catalogData, hub.mappingBundle) {
                        hub.classifyForFeedback()
                    }
                    val unadaptedAll = rows.count { it.bucket == AppAdaptBucket.UNADAPTED_ALL }
                    val missingCur = rows.count { it.bucket == AppAdaptBucket.MISSING_IN_CURRENT_STYLE }
                    OrangePreferenceCategory(title = "适配反馈") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeKeyValueRow(label = "全系列未适配", value = "$unadaptedAll")
                            OrangeKeyValueRow(label = "当前风格缺图", value = "$missingCur")
                            OrangeButton(
                                text = "提交适配反馈",
                                style = OrangeButtonStyle.Secondary,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { hub.showFeedbackSheet = true },
                            )
                        }
                    }

                    if (hub.waitlist.isNotEmpty()) {
                        OrangePreferenceCategory(title = "等待清单（${hub.waitlist.size}）") {
                            hub.waitlist.take(15).forEachIndexed { idx, w ->
                                if (idx > 0) OrangePreferenceDivider()
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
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
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        onClick = { hub.removeWaitlistItem(w.packageName) },
                                    )
                                }
                            }
                        }
                    }

                    // Offline full packs & cache
                    OrangePreferenceCategory(title = "离线包与存储") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeKeyValueRow(label = "图标缓存", value = HubState.formatBytes(hub.iconCacheBytes))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrangeButton(
                                    text = "离线整包",
                                    style = OrangeButtonStyle.Secondary,
                                    modifier = Modifier.weight(1f),
                                    onClick = { hub.showOfflinePacksSheet = true },
                                )
                                OrangeButton(
                                    text = "清理缓存",
                                    style = OrangeButtonStyle.Ghost,
                                    modifier = Modifier.weight(1f),
                                    onClick = { hub.clearIconCache() },
                                )
                            }
                        }
                    }

                    // About
                    OrangePreferenceCategory(title = "关于") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeKeyValueRow(label = "吐司图标", value = "v${BuildConfig.VERSION_NAME}")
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
                                    text = "tusi.cc",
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
        }
    }

    if (hub.showFeedbackSheet) {
        FeedbackPickerSheet(hub = hub)
    }

    if (hub.showOfflinePacksSheet) {
        OfflinePacksSheet(hub = hub)
    }

    OrangeDialog(
        visible = showNewRecipeDialog,
        onDismissRequest = { showNewRecipeDialog = false },
        title = "新建方案",
        confirmText = "创建",
        dismissText = "取消",
        onConfirm = {
            hub.createRecipe(newRecipeName.ifBlank { "方案 ${hub.recipes.size + 1}" }, copyCurrent = true)
            newRecipeName = ""
            showNewRecipeDialog = false
        },
        onDismiss = {
            newRecipeName = ""
            showNewRecipeDialog = false
        },
    ) {
        OrangeTextField(
            value = newRecipeName,
            onValueChange = { newRecipeName = it },
            placeholder = "方案名称",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun OfflinePacksSheet(hub: HubState) {
    val colors = OrangeTheme.colors
    val packs = hub.remoteIndex?.packs.orEmpty()

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.showOfflinePacksSheet = false },
        title = "全部离线整包",
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(packs, key = { it.id }) { pack ->
                val snap = hub.installStatusById[pack.id]
                OrangeCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RemoteUrlImage(
                            url = pack.iconUrl,
                            contentDescription = pack.name,
                            maxPx = 112,
                            modifier = Modifier.size(44.dp).clip(G2RoundedCornerShape(10.dp)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            OrangeText(text = pack.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            OrangeText(
                                text = "v${pack.version} · ${HubState.formatBytes(pack.apkSize)}",
                                fontSize = 11.5.sp,
                                color = colors.textSecondary,
                            )
                        }
                        OrangeButton(
                            text = if (snap?.status == PackInstallStatus.UPDATE_AVAILABLE) "更新" else "下载",
                            style = OrangeButtonStyle.Secondary,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                            onClick = { hub.openPackDownloadPage(pack.id) },
                        )
                    }
                }
            }
        }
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
                    text = "暂无未适配应用",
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
                        text = "前 50",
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
                    text = "发送反馈（${selected.size}）",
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
