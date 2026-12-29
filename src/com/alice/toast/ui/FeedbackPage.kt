package com.alice.toast

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeCheckbox
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeSearchBar
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeText
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
internal fun copyFeedbackEmail(ctx: Context, state: ToastAppState, notify: Boolean = true) {
    copyToClipboard(
        ctx = ctx,
        label = "反馈邮箱",
        text = Feedback.EMAIL,
        state = state,
        toastMessage = if (notify) "已复制邮箱 ${Feedback.EMAIL}" else null,
    )
}

@Composable
internal fun FeedbackPage(
    state: ToastAppState,
    session: FeedbackSession,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRequestSaveZip: (File) -> Unit,
) {
    val colors = OrangeTheme.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(session) { state.ensureAppsLoaded() }

    val allApps = remember(state.apps, session.extraApps) {
        val base = state.apps?.entries?.filter { !state.apps!!.stale.contains(it.id) }.orEmpty()
        if (session.extraApps.isEmpty()) base
        else {
            val map = LinkedHashMap<String, CustomUiApps.Entry>()
            base.forEach { map[it.id] = it }
            session.extraApps.forEach { map.putIfAbsent(it.id, it) }
            ArrayList(map.values)
        }
    }
    val allRedraws = state.redrawItems

    var selectedApps by remember(session) { mutableStateOf<Set<String>>(emptySet()) }
    var selectedRedraws by remember(session) {
        mutableStateOf<Set<String>>(allRedraws.mapTo(HashSet()) { it.key() })
    }
    var initialized by remember(session) { mutableStateOf(false) }
    var filter by remember(session) {
        mutableIntStateOf(
            when {
                session.redrawOnly -> 2
                session.preselectedAppIds.isNotEmpty() -> 3
                else -> 0
            },
        )
    }
    LaunchedEffect(session, state.apps) {
        if (initialized || state.apps == null) return@LaunchedEffect
        initialized = true
        val preselected = session.preselectedAppIds
        val focused = session.focusedAppId
        selectedApps = when {
            preselected.isNotEmpty() -> allApps.mapNotNullTo(HashSet()) { if (it.id in preselected) it.id else null }
            focused != null -> if (allApps.any { it.id == focused }) setOf(focused) else emptySet()
            !session.redrawOnly -> allApps.mapNotNullTo(HashSet()) { if (it.auto || it.toast == null) it.id else null }
            else -> emptySet()
        }
        val focusedApp = focused?.let { id -> allApps.firstOrNull { it.id == id } }
        filter = when {
            session.redrawOnly -> 2
            session.extraApps.isNotEmpty() -> 3
            preselected.isNotEmpty() -> {
                val preselectedEntries = allApps.filter { it.id in preselected }
                when {
                    preselectedEntries.isNotEmpty() && preselectedEntries.all { it.toast == null } -> 0
                    preselectedEntries.isNotEmpty() && preselectedEntries.all { it.auto } -> 1
                    else -> 3
                }
            }
            focusedApp != null -> when {
                focusedApp.toast == null -> 0
                focusedApp.auto -> 1
                else -> 3
            }
            allApps.any { it.toast == null } -> 0
            allRedraws.isNotEmpty() -> 2
            else -> 3
        }
    }
    var query by remember { mutableStateOf("") }
    var previewDisplay by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var recentSentRedrawKeys by remember(session) { mutableStateOf<List<String>>(emptyList()) }

    BackHandler(enabled = previewDisplay != null) { previewDisplay = null }

    val missingCount = remember(allApps) { allApps.count { it.toast == null } }
    val autoCount = remember(allApps) { allApps.count { it.auto } }
    val q = query.trim().lowercase(Locale.ROOT)
    val tabs = listOf("待适配 $missingCount", "模糊 $autoCount", "重绘 ${allRedraws.size}", "全部 ${allApps.size}")
    val totalSelected = selectedApps.size + selectedRedraws.size
    val shownRedraws = remember(allRedraws, q) {
        allRedraws.filter {
            ("${it.iconName} ${it.appLabel} ${it.iconId} ${it.component} ${it.summaryText()}").lowercase(Locale.ROOT).contains(q)
        }
    }
    val shownApps = remember(allApps, filter, q) {
        allApps.filter {
            val match = filter == 3 || (if (filter == 1) it.auto else it.toast == null)
            match && it.keywords.contains(q)
        }
    }
    val visibleKeys = if (filter == 2) shownRedraws.map { it.key() } else shownApps.map { it.id }
    val allVisibleSelected = visibleKeys.isNotEmpty() && if (filter == 2) {
        visibleKeys.all { it in selectedRedraws }
    } else {
        visibleKeys.all { it in selectedApps }
    }
    val pendingClearRedraws = recentSentRedrawKeys.filter { k -> allRedraws.any { it.key() == k } }

    fun sendFeedback(asZip: Boolean) {
        if (totalSelected == 0 || busy) return
        busy = true
        val appsSnap = allApps.filter { it.id in selectedApps }
        val redrawSnap = allRedraws.filter { it.key() in selectedRedraws }
        val redrawKeySnap = redrawSnap.map { it.key() }
        val choicesSnap = state.choices.toMap()
        val preferSnap = Product.SMARTISAN && state.preferOriginals
        val enabledSeriesSnap = state.enabledSeries.toSet()
        scope.launch {
            try {
                val packed = withContext(Dispatchers.IO) {
                    val report = Feedback.buildReportJson(ctx, appsSnap, redrawSnap, choicesSnap, preferSnap, enabledSeriesSnap)
                    Feedback.packZip(ctx, report)
                }
                busy = false
                if (packed.missingIcons > 0) state.toast("${packed.missingIcons} 个入口的原图标读取失败")
                if (asZip) {
                    state.pendingFeedbackRedrawKeys = redrawKeySnap
                    onRequestSaveZip(packed.file)
                } else {
                    copyFeedbackEmail(ctx, state, notify = false)
                    val intent = Feedback.buildMailIntent(ctx, packed.file, appsSnap.size, redrawSnap.size)
                    try {
                        val sizeToast = if (Feedback.isLargeAttachment(packed.sizeBytes)) {
                            "附件较大（约 ${"%.1f".format(Locale.ROOT, packed.sizeBytes / (1024.0 * 1024.0))} MB），请确认邮箱已带上 .zip，否则请点「导出 ZIP」手动发送"
                        } else {
                            "已复制邮箱 ${Feedback.EMAIL}，发件前请确认附件栏含 .zip"
                        }
                        state.toast(sizeToast)
                        ctx.startActivity(intent)
                        if (redrawKeySnap.isNotEmpty()) {
                            recentSentRedrawKeys = redrawKeySnap
                        }
                    } catch (_: Exception) {
                        state.toast("未找到邮箱应用，已复制邮箱 ${Feedback.EMAIL}，请保存 ZIP 后手动发送")
                        state.pendingFeedbackRedrawKeys = redrawKeySnap
                        onRequestSaveZip(packed.file)
                    }
                }
            } catch (_: Exception) {
                busy = false
                state.toast("反馈打包失败，请检查存储空间")
            }
        }
    }

    SubPageScaffold(
        title = if (previewDisplay != null) "发送内容预览" else if (session.redrawOnly) "重绘建议" else "反馈中心",
        contentPadding = contentPadding,
        onBack = {
            if (previewDisplay != null) previewDisplay = null
            else if (!busy) onBack()
        },
        trailing = {
            OrangeChip(
                label = if (previewDisplay != null) "返回编辑" else "预览",
                enabled = !busy && (previewDisplay != null || totalSelected > 0),
                minHeight = UiHeight.Chip,
                onClick = {
                    if (previewDisplay != null) {
                        previewDisplay = null
                    } else {
                        busy = true
                        val appsSnap = allApps.filter { it.id in selectedApps }
                        val redrawSnap = allRedraws.filter { it.key() in selectedRedraws }
                        val choicesSnap = state.choices.toMap()
                        val preferSnap = Product.SMARTISAN && state.preferOriginals
                        val enabledSeriesSnap = state.enabledSeries.toSet()
                        scope.launch {
                            try {
                                previewDisplay = withContext(Dispatchers.IO) {
                                    val report = Feedback.buildReportJson(ctx, appsSnap, redrawSnap, choicesSnap, preferSnap, enabledSeriesSnap)
                                    Feedback.buildPreviewText(report)
                                }
                            } catch (_: Exception) {
                                state.toast("生成预览失败，请重试")
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            )
        },
    ) {
        val activePreview = previewDisplay
        if (activePreview != null) {
            OrangeText(
                "离线 ZIP，仅含所选入口、重绘原因与对应原图标，不含账号或设备标识。",
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 16.dp)
                    .clip(G2RoundedCornerShape(UiRadius.Card))
                    .background(colors.buttonGrayFill)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                OrangeText(activePreview, fontSize = 11.sp, color = colors.textPrimary)
            }
        } else {
            OrangeCard(
                containerColor = colors.primary.copy(alpha = 0.08f),
                contentPadding = UiSpace.BannerPadding,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        OrangeText(
                            text = Feedback.EMAIL,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        OrangeText(
                            text = "发件前请确认邮箱已附带 .zip；未自动附带请先「导出 ZIP」后手动添加",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                        )
                    }
                    OrangeChip(
                        label = "复制邮箱",
                        minHeight = UiHeight.ChipCompact,
                        onClick = { copyFeedbackEmail(ctx, state) },
                    )
                }
            }
            if (totalSelected > Feedback.RECOMMENDED_MAX_ENTRIES) {
                Spacer(Modifier.height(8.dp))
                OrangeCard(
                    containerColor = colors.cardSurface,
                    contentPadding = UiSpace.BannerPadding,
                ) {
                    OrangeText(
                        text = "已选 $totalSelected 项（超过建议单次 ${Feedback.RECOMMENDED_MAX_ENTRIES} 项），部分邮箱可能拦截或丢弃大附件，建议分批发送或改用「导出 ZIP」手动发送。",
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            if (pendingClearRedraws.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                OrangeCard(
                    containerColor = colors.cardSurface,
                    contentPadding = UiSpace.BannerPadding,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeText(
                            text = "已调起邮箱发送 ${pendingClearRedraws.size} 条重绘建议，发完可清空避免重复提交",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        OrangeChip(
                            label = "清空已发重绘",
                            minHeight = UiHeight.ChipCompact,
                            onClick = {
                                state.removeRedraws(pendingClearRedraws)
                                selectedRedraws = selectedRedraws - pendingClearRedraws.toSet()
                                recentSentRedrawKeys = emptyList()
                                state.toast("已清空 ${pendingClearRedraws.size} 条已发重绘记录")
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OrangeSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索应用、包名或图标名",
                useGlass = false,
            )
            Spacer(Modifier.height(8.dp))
            OrangeSegmentedTabRow(
                tabs = tabs,
                selectedIndex = filter,
                onTabSelected = { filter = it },
                height = UiHeight.SegmentedTab,
                cornerRadius = UiRadius.Card,
                accentSelected = true,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val countSummary = if (selectedApps.isNotEmpty() && selectedRedraws.isNotEmpty()) {
                    "已选 $totalSelected 项（应用 ${selectedApps.size} · 重绘 ${selectedRedraws.size}）"
                } else {
                    "已选 $totalSelected 项"
                }
                OrangeText(
                    text = countSummary,
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OrangeChip(
                    label = "系统包",
                    minHeight = UiHeight.ChipCompact,
                    onClick = { state.openSystemPackages(query) },
                )
                OrangeChip(
                    label = if (allVisibleSelected) "清空本页" else "全选本页",
                    minHeight = UiHeight.ChipCompact,
                    enabled = visibleKeys.isNotEmpty(),
                    onClick = {
                        if (filter == 2) {
                            selectedRedraws = if (allVisibleSelected) {
                                selectedRedraws - visibleKeys.toSet()
                            } else {
                                selectedRedraws + visibleKeys
                            }
                        } else {
                            selectedApps = if (allVisibleSelected) {
                                selectedApps - visibleKeys.toSet()
                            } else {
                                selectedApps + visibleKeys
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(6.dp))

            if (filter != 2 && state.apps == null && state.appsLoading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    OrangeText("正在读取手机应用…", fontSize = 14.sp, color = colors.textSecondary)
                }
            } else if (filter == 2 && shownRedraws.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    OrangeEmptyState(
                        title = "暂无待重绘图标",
                        description = if (q.isNotEmpty()) "试试其他关键词。" else "点开已适配图标即可提交重绘建议。",
                        icon = { ToastRedrawIcon(size = 28.dp, tint = colors.textTertiary) },
                    )
                }
            } else if (filter != 2 && shownApps.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    OrangeEmptyState(
                        title = if (filter == 0) "全部应用已适配" else "没有符合条件的应用",
                        description = if (q.isNotEmpty()) "试试其他关键词，或去系统包查找。" else "切换上方标签查看更多条目。",
                        icon = { ToastAppsIcon(size = 28.dp, tint = colors.textTertiary) },
                        actionText = if (q.isNotEmpty()) "去系统包查找" else null,
                        onAction = if (q.isNotEmpty()) ({ state.openSystemPackages(query) }) else null,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f).orangeOverScroll(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (filter == 2) {
                        items(shownRedraws, key = { it.key() }) { item ->
                            val checked = item.key() in selectedRedraws
                            OrangeCard(
                                containerColor = if (checked) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                onClick = { selectedRedraws = if (checked) selectedRedraws - item.key() else selectedRedraws + item.key() },
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ToastIconImage(state.iconLoader, "t/${item.iconId}", null, 36.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        OrangeText(item.iconName + if (item.appLabel.isEmpty()) "" else " · ${item.appLabel}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                        OrangeText(item.summaryText(), fontSize = 11.sp, color = colors.primary)
                                    }
                                    OrangeCheckbox(checked = checked, onCheckedChange = {
                                        selectedRedraws = if (it) selectedRedraws + item.key() else selectedRedraws - item.key()
                                    })
                                }
                            }
                        }
                    } else {
                        items(shownApps, key = { it.id }) { app ->
                            val checked = app.id in selectedApps
                            OrangeCard(
                                containerColor = if (checked) colors.primary.copy(alpha = 0.08f) else colors.cardSurface,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                onClick = { selectedApps = if (checked) selectedApps - app.id else selectedApps + app.id },
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val iconKey = state.choices[app.id] ?: app.key(Product.SMARTISAN && state.preferOriginals, state.enabledSeries)
                                    if (iconKey != null) {
                                        ToastIconImage(state.iconLoader, iconKey, null, 36.dp)
                                    } else {
                                        LauncherDrawableImage(app.id, 36.dp, loader = state.iconLoader)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        OrangeText(app.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                        OrangeText(
                                            Feedback.entryStatus(app),
                                            fontSize = 11.sp,
                                            color = if (app.toast == null) colors.destructive else colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    OrangeCheckbox(checked = checked, onCheckedChange = {
                                        selectedApps = if (it) selectedApps + app.id else selectedApps - app.id
                                    })
                                }
                            }
                        }
                    }
                }
            }

            OrangeDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OrangeButton(
                    onClick = { sendFeedback(asZip = true) },
                    enabled = totalSelected > 0 && !busy,
                    style = OrangeButtonStyle.Secondary,
                    cornerRadius = UiRadius.Inner,
                    modifier = Modifier.weight(1f),
                ) {
                    OrangeText("导出 ZIP", color = colors.buttonGrayText, fontWeight = FontWeight.SemiBold)
                }
                OrangeButton(
                    onClick = { sendFeedback(asZip = false) },
                    enabled = totalSelected > 0 && !busy,
                    style = OrangeButtonStyle.Primary,
                    cornerRadius = UiRadius.Inner,
                    modifier = Modifier.weight(1.3f),
                ) {
                    OrangeText(
                        when {
                            busy -> "打包中…"
                            totalSelected == 0 -> "请先勾选条目"
                            else -> "一键反馈 ($totalSelected)"
                        },
                        color = colors.onPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
