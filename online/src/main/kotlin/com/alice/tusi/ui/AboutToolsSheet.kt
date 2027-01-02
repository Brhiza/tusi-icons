package com.alice.tusi.ui

import com.alice.tusi.design.BackIcon
import com.alice.tusi.design.RefreshIcon
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.ToastAppearanceBridge
import com.alice.tusi.catalog.OriginalsCatalogStore
import com.alice.tusi.catalog.styleOrderIndex
import com.alice.tusi.feedback.AppAdaptBucket
import com.alice.tusi.feedback.UnifiedFeedbackManager
import com.alice.tusi.updater.PackInstallStatus
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import com.orange.ui.OrangeTopAppBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val AUTHOR_SITE_URL = "https://lk.sydf.cc"
private const val AUTHOR_COOLAPK_URL = "https://www.coolapk.com/u/813779"
private const val AUTHOR_REPO_URL = "https://github.com/Brhiza/tusi-icons"
private const val REWARD_QR_FILE_NAME = "toast-reward-qr.png"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AboutToolsSheet(
    hub: HubState,
    onExportRecipe: (String) -> Unit,
    onImportRecipe: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val recipe = hub.activeRecipe
    var showNewRecipeDialog by remember { mutableStateOf(false) }
    var pendingDeleteRecipe by remember { mutableStateOf<com.alice.tusi.studio.MixRecipe?>(null) }
    var editingIdentityRecipe by remember { mutableStateOf<com.alice.tusi.studio.MixRecipe?>(null) }
    var newRecipeName by remember { mutableStateOf("") }
    var expandedSteps by remember { mutableStateOf(emptySet<Int>()) }

    fun toggleStep(step: Int) {
        expandedSteps = if (step in expandedSteps) expandedSteps - step else expandedSteps + step
    }

    val rows = remember(hub.installedApps, recipe.primaryStyleId, hub.catalogData, hub.mappingBundle) {
        hub.classifyForFeedback()
    }
    val unadaptedAll = rows.count { it.bucket == AppAdaptBucket.UNADAPTED_ALL }
    val missingCur = rows.count { it.bucket == AppAdaptBucket.MISSING_IN_CURRENT_STYLE }
    val origCopyright = OriginalsCatalogStore.originalsCopyrightForStyle(recipe.primaryStyleId)

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.showAboutSheet = false },
        title = "关于与工具",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // 1. Compact brand & update bar
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OrangeText(
                        text = hub.config.appTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    OrangeTag(text = "v${hub.appVersionName}", tone = OrangeTagTone.Neutral)
                    Box(modifier = Modifier.weight(1f))
                    val selfUpd = hub.selfUpdate
                    OrangeChip(
                        label = if (selfUpd != null) "更新 v${selfUpd.version}" else "检查更新",
                        selected = selfUpd != null,
                        minHeight = 25.dp,
                        onClick = {
                            if (selfUpd != null) {
                                hub.showAboutSheet = false
                                hub.showSelfUpdateSheet = true
                            } else {
                                hub.checkSelfUpdateManually()
                            }
                        },
                    )
                }
            }

            // 2. Compact 2-column quick link grid (no duplicate sponsor links)
            val linkRows = listOf(
                ("官网" to "tusi.cc") to ("酷安 @吃饭没" to "coolapk.com/u/813779"),
                ("反馈邮箱" to UnifiedFeedbackManager.FEEDBACK_EMAIL) to ("开源仓库" to "Brhiza/tusi-icons · MIT"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                linkRows.forEachIndexed { rIdx, (left, right) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        QuickLinkTile(
                            title = left.first,
                            subtitle = left.second,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when (rIdx) {
                                    0 -> hub.openExternalUrl("https://tusi.cc/")
                                    else -> hub.copyText(
                                        "反馈邮箱",
                                        UnifiedFeedbackManager.FEEDBACK_EMAIL,
                                        "已复制 ${UnifiedFeedbackManager.FEEDBACK_EMAIL}",
                                    )
                                }
                            },
                        )
                        QuickLinkTile(
                            title = right.first,
                            subtitle = right.second,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when (rIdx) {
                                    0 -> hub.openExternalUrl(AUTHOR_COOLAPK_URL)
                                    else -> hub.openExternalUrl(AUTHOR_REPO_URL)
                                }
                            },
                        )
                    }
                }
            }

            // 3. Collapsible usage guide synced with current unified 4-step / 3-step UI
            val guideItems = remember(hub.config.isOfflinePack) {
                buildList {
                    if (!hub.config.isOfflinePack) {
                        add(
                            "选风格与在线缓存" to
                                "· 顶部实时预览本机应用，支持切换全系列风格并按需云端缓存。\n· 已装离线整包时优先零流量直读；右上角「离线版」可集中安装与更新整包。",
                        )
                    }
                    add(
                        "替换、系列与社区" to
                            "· 应用：未适配支持一键补齐（自动匹配并统一底板）、选通用/图库/相册图片或保留原标。\n· 系列：把银行、地图等同类应用统一成一套造型，支持整组开关、单独选和地区铭牌；拟物/轻拟物支持锤子原版，水晶支持 iOS 6 原版。\n· 社区：有可用社区图标时自动显示，点选即可套用到指定应用。",
                    )
                    add(
                        "DIY 外观" to
                            "· 顶部两行实时预览，支持浅底/深底/壁纸切换、原图对比、撤销、外观码与重置。\n· 下方按风格精简为「风格预设 / 底板 / 微调」（纯色风格为「风格预设 / 微调」），支持上传自定义底板，导出效果与预览一致。",
                    )
                    add(
                        "导出与生效" to
                            "· 系统桌面支持图标包时优先用「图标包 APK」（纯资源无代码、各风格可共存），涵盖 ColorOS（OPPO / 一加 / 真我）、OriginOS 7（vivo / iQOO）、三星 One UI 及第三方桌面；小米 / 华为 / 荣耀默认推荐对应主题文件。\n· 厂商主题：华为 / 荣耀复制到 Huawei/Themes 或 Honor/Themes 后在系统主题混搭中只勾「图标」；ColorOS 建议优先用图标包 APK；小米 / 旧版 OriginOS 导入第三方主题需自行查找对应系统教程。\n· 另支持 Magisk 模块与透明 PNG 包。",
                    )
                    add(
                        "反馈、方案与常见问题" to
                            "· 缺图可点下方「提交反馈」打包发送至 ${UnifiedFeedbackManager.FEEDBACK_EMAIL}，打包即记入等待清单。\n· 下方「方案管理」支持新建多套配置，导出为包含本地图片的 ZIP 压缩包（同时兼容旧版 JSON 导入）。\n· 安装图标包 APK 如遇签名冲突，先卸载旧包即可。",
                    )
                }
            }
            OrangeCard(contentPadding = PaddingValues(0.dp)) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OrangeText(
                        text = "使用说明",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                    guideItems.forEachIndexed { idx, (title, detail) ->
                        val stepNum = idx + 1
                        OrangePreferenceDivider()
                        CompactGuideRow(
                            step = stepNum,
                            title = title,
                            detail = detail,
                            expanded = stepNum in expandedSteps,
                            onToggle = { toggleStep(stepNum) },
                        )
                    }
                }
            }

            // 4. Clean row-based recipe management
            OrangeCard(contentPadding = PaddingValues(0.dp)) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText(
                            text = "方案管理（${hub.recipes.size}）",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            OrangeChip(label = "新建", minHeight = 24.dp, onClick = { showNewRecipeDialog = true })
                            OrangeChip(label = "导入", minHeight = 24.dp, onClick = onImportRecipe)
                        }
                    }
                    hub.recipes.forEach { item ->
                        val isActive = item.id == recipe.id
                        val ovCnt = item.overridesFor(item.primaryStyleId).size
                        val serCnt = item.enabledSeriesFor(item.primaryStyleId).size
                        val hasDiy = !ToastAppearanceBridge.isDefaultAppearance(item.appearanceCode)
                        val summary = buildList {
                            if (ovCnt > 0) add("替换 $ovCnt")
                            if (serCnt > 0) add("系列 $serCnt")
                            if (hasDiy) add("已 DIY")
                            if (item.exportAppLabel.isNotBlank()) add("名称:${item.exportAppLabel}")
                            if (item.exportPackageName.isNotBlank()) {
                                add("包:${item.exportPackageName.substringAfterLast('.')}")
                            }
                        }.joinToString(" · ").ifEmpty { "默认配置" }
                        OrangePreferenceDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isActive) colors.primary.copy(alpha = 0.06f) else Color.Transparent)
                                .clickable { hub.selectRecipe(item.id) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    OrangeText(
                                        text = item.name,
                                        fontSize = 13.sp,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isActive) colors.primary else colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isActive) {
                                        OrangeTag(text = "当前", tone = OrangeTagTone.Primary)
                                    }
                                }
                                OrangeText(
                                    text = summary,
                                    fontSize = 11.sp,
                                    color = colors.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isActive) {
                                    OrangeChip(
                                        label = "包名",
                                        minHeight = 32.dp,
                                        onClick = { editingIdentityRecipe = item },
                                    )
                                    OrangeChip(
                                        label = "导出",
                                        minHeight = 32.dp,
                                        onClick = { onExportRecipe("tusi-recipe-${item.primaryStyleId}.zip") },
                                    )
                                }
                                if (hub.recipes.size > 1) {
                                    OrangeChip(
                                        label = "删除",
                                        minHeight = 32.dp,
                                        onClick = { pendingDeleteRecipe = item },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Compact feedback & storage
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrangeText(
                            text = if (hub.catalogData == null || hub.mappingBundle == null) {
                                "图库加载中…"
                            } else {
                                "全系列未适配 $unadaptedAll · 缺图 $missingCur"
                            },
                            fontSize = 11.5.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        OrangeChip(
                            label = "提交反馈",
                            minHeight = 24.dp,
                            onClick = {
                                hub.showAboutSheet = false
                                hub.showFeedbackSheet = true
                            },
                        )
                    }
                    if (!hub.config.isOfflinePack) {
                        OrangePreferenceDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OrangeText(
                                text = "缓存 ${HubState.formatBytes(hub.iconCacheBytes)}",
                                fontSize = 11.5.sp,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            val packUpdateCount = hub.updatablePacks.size
                            OrangeChip(
                                label = if (packUpdateCount > 0) "离线整包 · $packUpdateCount 可更新" else "离线整包",
                                selected = packUpdateCount > 0,
                                minHeight = 24.dp,
                                onClick = {
                                    hub.showAboutSheet = false
                                    hub.showOfflinePacksSheet = true
                                },
                            )
                            OrangeChip(
                                label = "清理",
                                minHeight = 24.dp,
                                onClick = { hub.clearIconCache() },
                            )
                        }
                    }
                }
            }

            if (hub.waitlist.isNotEmpty()) {
                OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OrangeText(
                            text = if (hub.arrivedWaitlistCount > 0) {
                                "等待清单（${hub.waitlist.size} · 已收录 ${hub.arrivedWaitlistCount}）"
                            } else {
                                "等待清单（${hub.waitlist.size}）"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hub.arrivedWaitlistCount > 0) colors.primary else colors.textSecondary,
                        )
                        hub.waitlist.take(10).forEach { w ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    text = w.label,
                                    fontSize = 12.sp,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeTag(
                                    text = if (w.arrived) "已适配" else "等待中",
                                    tone = if (w.arrived) OrangeTagTone.Success else OrangeTagTone.Neutral,
                                )
                                OrangeText(
                                    text = "移除",
                                    fontSize = 11.sp,
                                    color = colors.textTertiary,
                                    modifier = Modifier.clickable { hub.removeWaitlistItem(w.packageName, w.activityName) },
                                )
                            }
                        }
                        val remainingWaitlist = hub.waitlist.size - 10
                        if (remainingWaitlist > 0) {
                            OrangeText(
                                text = "还有 $remainingWaitlist 项未展开",
                                fontSize = 11.sp,
                                color = colors.textTertiary,
                            )
                        }
                    }
                }
            }

            // 6. Copyright footer
            OrangeText(
                text = buildString {
                    append("框架代码 MIT 开源 · 社区投稿图标版权归原作者所有 · 各应用商标归各自权利人所有")
                    if (!origCopyright.isNullOrBlank()) {
                        append('\n')
                        append(origCopyright)
                    }
                },
                fontSize = 10.sp,
                color = colors.textTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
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

    val identityTarget = editingIdentityRecipe
    if (identityTarget != null) {
        RecipeExportIdentityDialog(
            hub = hub,
            recipe = identityTarget,
            onDismiss = { editingIdentityRecipe = null },
        )
    }

    val deleteTarget = pendingDeleteRecipe
    OrangeDialog(
        visible = deleteTarget != null,
        onDismissRequest = { pendingDeleteRecipe = null },
        title = "删除方案",
        confirmText = "删除",
        dismissText = "取消",
        onConfirm = {
            val target = deleteTarget
            pendingDeleteRecipe = null
            if (target != null) hub.deleteRecipe(target.id)
        },
        onDismiss = { pendingDeleteRecipe = null },
    ) {
        if (deleteTarget != null) {
            val ovCnt = deleteTarget.overridesFor(deleteTarget.primaryStyleId).size
            val hasDiy = !ToastAppearanceBridge.isDefaultAppearance(deleteTarget.appearanceCode)
            val details = buildList {
                if (ovCnt > 0) add("替换 $ovCnt 项")
                if (hasDiy) add("DIY 外观设置")
            }.joinToString("、").ifEmpty { "默认配置" }
            OrangeText(
                text = "确定删除「${deleteTarget.name}」吗？（包含 $details，删除后可点提示条撤销）",
                color = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun QuickLinkTile(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    OrangeCard(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
        onClick = onClick,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            OrangeText(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            OrangeText(
                text = subtitle,
                fontSize = 10.sp,
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompactGuideRow(
    step: Int,
    title: String,
    detail: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = OrangeTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(colors.primary),
                contentAlignment = Alignment.Center,
            ) {
                OrangeText("$step", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            OrangeText(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            OrangeText(
                text = if (expanded) "收起" else "展开",
                fontSize = 10.5.sp,
                color = colors.textTertiary,
            )
        }
        AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
            OrangeText(
                text = detail,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = colors.textSecondary,
                modifier = Modifier.fillMaxWidth().padding(start = 36.dp, end = 10.dp, bottom = 7.dp),
            )
        }
    }
}

@Composable
internal fun SponsorSheet(hub: HubState) {
    val colors = OrangeTheme.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var qrLoadFailed by remember { mutableStateOf(false) }

    val qrBitmap by produceState<Bitmap?>(initialValue = null) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                openRewardQrStream(ctx)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        qrLoadFailed = loaded == null
        value = loaded
    }

    val saveDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = ctx.contentResolver.openOutputStream(uri) ?: error("无法写入")
                    out.use { dest ->
                        val src = openRewardQrStream(ctx) ?: error("未找到赞赏码")
                        src.use { it.copyTo(dest) }
                    }
                    true
                }.getOrDefault(false)
            }
            saving = false
            hub.toast(if (ok) "赞赏码已保存" else "保存失败，请截屏")
        }
    }

    fun saveRewardQr() {
        if (saving) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saving = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    val resolver = ctx.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, REWARD_QR_FILE_NAME)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/吐司图标包")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
                    runCatching {
                        val out = resolver.openOutputStream(uri) ?: error("无法写入")
                        out.use { dest ->
                            val src = openRewardQrStream(ctx) ?: error("未找到赞赏码")
                            src.use { it.copyTo(dest) }
                        }
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        true
                    }.getOrElse {
                        resolver.delete(uri, null, null)
                        false
                    }
                }
                saving = false
                hub.toast(if (ok) "已保存到相册" else "保存失败，请截屏")
            }
        } else {
            runCatching { saveDocLauncher.launch(REWARD_QR_FILE_NAME) }
                .onFailure { hub.toast("保存失败，请截屏") }
        }
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.showSponsorSheet = false },
        title = "赞赏支持",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(G2RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.dp, colors.divider, G2RoundedCornerShape(14.dp))
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = qrBitmap
                if (bmp != null) {
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = "微信赞赏码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(196.dp),
                    )
                } else {
                    Box(modifier = Modifier.size(196.dp), contentAlignment = Alignment.Center) {
                        OrangeText(
                            text = if (qrLoadFailed) "赞赏码不可用" else "加载中…",
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                        )
                    }
                }
            }
            OrangeCard(
                containerColor = colors.primary.copy(alpha = 0.08f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OrangeText(
                    text = "所有赞赏全额捐赠国内公益，捐赠记录与赞赏名单在 lk.sydf.cc 公开可查",
                    fontSize = 11.5.sp,
                    color = colors.primary,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OrangeText(
                text = "保存图片或截屏，微信扫一扫从相册识别",
                fontSize = 11.sp,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            OrangeButton(
                text = if (saving) "保存中…" else "保存赞赏码",
                minHeight = 36.dp,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
                onClick = { saveRewardQr() },
            )
            OrangeButton(
                text = "公益与赞赏名单",
                style = OrangeButtonStyle.Secondary,
                minHeight = 34.dp,
                modifier = Modifier.fillMaxWidth(),
                onClick = { hub.openExternalUrl(AUTHOR_SITE_URL) },
            )
        }
    }
}

@Composable
internal fun OfflinePacksPage(
    hub: HubState,
    onBack: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val rawPacks = hub.remoteIndex?.packs.orEmpty()
    val packs = remember(rawPacks) { rawPacks.sortedBy { styleOrderIndex(it.styleId) } }
    val installedCount = remember(packs, hub.installStatusById) {
        packs.count {
            val st = hub.installStatusById[it.id]?.status
            st == PackInstallStatus.UP_TO_DATE || st == PackInstallStatus.UPDATE_AVAILABLE
        }
    }
    val updatableCount = hub.updatablePacks.size

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.pageBackground),
    ) {
        OrangeTopAppBar(
            title = "离线版整包",
            compact = true,
            applyStatusBarsPadding = false,
            navigationIcon = {
                OrangeIconButton(onClick = onBack, size = 36.dp, useGlass = false) {
                    BackIcon(tint = colors.textPrimary, size = 18.dp)
                }
            },
            actions = {
                OrangeIconButton(onClick = { hub.refreshAll(forceRemote = true) }, size = 36.dp, useGlass = false) {
                    RefreshIcon(
                        tint = if (hub.refreshing) colors.primary else colors.textSecondary,
                        size = 16.dp,
                    )
                }
            },
        )
        if (hub.refreshing) {
            OrangeLinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )
            Spacer(Modifier.height(6.dp))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        ) {
            val batch = hub.batchUpdate
            OrangeCard(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                containerColor = colors.primary.copy(alpha = 0.08f),
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(
                        text = if (batch.active) {
                            buildString {
                                append("全部更新 ${batch.currentIndex}/${batch.total}")
                                val short = batch.current?.shortName?.takeIf { it.isNotBlank() }
                                if (short != null) append(" · $short")
                                if (batch.awaitingInstall) append(" · 等待安装")
                            }
                        } else {
                            buildString {
                                append("共 ${packs.size} 套离线整包")
                                if (installedCount > 0) append(" · 已装 $installedCount")
                                if (updatableCount > 0) append(" · 可更新 $updatableCount")
                            }
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (batch.active) {
                        OrangeButton(
                            text = "停止",
                            style = OrangeButtonStyle.Ghost,
                            minHeight = 28.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            onClick = { hub.cancelBatchUpdate() },
                        )
                    } else if (updatableCount > 0 && hub.activeDownloadArtifactId == null) {
                        OrangeButton(
                            text = "全部更新",
                            style = OrangeButtonStyle.Primary,
                            minHeight = 28.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            onClick = { hub.startBatchUpdateAllPacks() },
                        )
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 300.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gridItems(packs, key = { it.id }) { pack ->
                    val snap = hub.installStatusById[pack.id]
                    val isDownloading = hub.activeDownloadArtifactId == pack.id
                    val isAwaitingInstall = batch.active && batch.awaitingInstall && batch.current?.id == pack.id
                    val isQueued = batch.active && pack.id in batch.pendingIds
                    val isOtherDownloading = (hub.activeDownloadArtifactId != null && !isDownloading) || (batch.active && !isDownloading)
                    val isFailed = hub.failedDownloadArtifactId == pack.id && hub.downloadError != null
                    OrangeCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RemoteUrlImage(
                                    url = pack.iconUrl,
                                    contentDescription = pack.name,
                                    maxPx = 112,
                                    modifier = Modifier.size(40.dp).clip(G2RoundedCornerShape(10.dp)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        OrangeText(
                                            text = pack.name,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        when {
                                            isQueued -> OrangeTag(text = "排队中", tone = OrangeTagTone.Neutral)
                                            snap?.status == PackInstallStatus.UP_TO_DATE -> OrangeTag(text = "已装", tone = OrangeTagTone.Success)
                                            snap?.status == PackInstallStatus.UPDATE_AVAILABLE -> OrangeTag(text = "可更新", tone = OrangeTagTone.Warning)
                                            else -> Unit
                                        }
                                    }
                                    OrangeText(
                                        text = when {
                                            isDownloading -> {
                                                val routeSuffix = hub.downloadRouteLabel.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                                                "${hub.downloadPercent}% · ${HubState.formatBytes(hub.downloadBytesDone)} / ${HubState.formatBytes(hub.downloadBytesTotal.takeIf { it > 0L } ?: pack.apkSize)}$routeSuffix"
                                            }
                                            isAwaitingInstall -> "请在系统安装器中确认更新"
                                            else -> "v${pack.version} · ${HubState.formatBytes(pack.apkSize)}"
                                        },
                                        fontSize = 11.5.sp,
                                        color = if (isDownloading || isAwaitingInstall) colors.primary else colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val isPackUpd = snap?.status == PackInstallStatus.UPDATE_AVAILABLE
                                OrangeButton(
                                    text = when {
                                        isDownloading -> "取消"
                                        isAwaitingInstall -> "等待安装"
                                        isQueued -> "排队中"
                                        isPackUpd -> "更新"
                                        else -> "下载"
                                    },
                                    style = when {
                                        isDownloading -> OrangeButtonStyle.Ghost
                                        isAwaitingInstall || isQueued -> OrangeButtonStyle.Secondary
                                        isPackUpd -> OrangeButtonStyle.Primary
                                        else -> OrangeButtonStyle.Secondary
                                    },
                                    enabled = !isOtherDownloading,
                                    minHeight = 34.dp,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    onClick = {
                                        if (isDownloading) hub.cancelArtifactDownload()
                                        else hub.startInAppArtifactUpdate(pack)
                                    },
                                )
                            }
                            if (isDownloading) {
                                OrangeLinearProgressIndicator(
                                    progress = hub.downloadPercent / 100f,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else if (isFailed) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    OrangeText(
                                        text = hub.downloadError.orEmpty(),
                                        fontSize = 11.sp,
                                        color = colors.destructive,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OrangeButton(
                                        text = "浏览器下载",
                                        style = OrangeButtonStyle.Ghost,
                                        minHeight = 28.dp,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        onClick = { hub.openPackDownloadPage(pack.id) },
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

@Composable
internal fun SelfUpdateSheet(hub: HubState) {
    val colors = OrangeTheme.colors
    val artifact = hub.selfUpdate ?: return
    val isDownloading = hub.activeDownloadArtifactId == artifact.id
    val isFailed = hub.failedDownloadArtifactId == artifact.id && hub.downloadError != null
    val totalBytes = hub.downloadBytesTotal.takeIf { it > 0L } ?: artifact.apkSize

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.dismissSelfUpdateSheet() },
        title = "发现新版本",
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrangeText(
                            text = "v${hub.appVersionName} → v${artifact.version}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                        Box(modifier = Modifier.weight(1f))
                        if (artifact.date.isNotBlank()) {
                            OrangeText(
                                text = artifact.date,
                                fontSize = 11.5.sp,
                                color = colors.textTertiary,
                            )
                        }
                    }
                    OrangeText(
                        text = "${artifact.name} · ${HubState.formatBytes(artifact.apkSize)}",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }

            if (artifact.releaseNotes.isNotBlank()) {
                OrangeCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OrangeText(
                            text = "更新内容",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textSecondary,
                        )
                        OrangeText(
                            text = artifact.releaseNotes,
                            fontSize = 12.5.sp,
                            color = colors.textPrimary,
                            lineHeight = 19.sp,
                        )
                    }
                }
            }

            if (isDownloading) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText(
                            text = buildString {
                                append("正在下载 ${hub.downloadPercent}%")
                                if (hub.downloadRouteLabel.isNotBlank()) append(" · ${hub.downloadRouteLabel}")
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                        )
                        OrangeText(
                            text = "${HubState.formatBytes(hub.downloadBytesDone)} / ${HubState.formatBytes(totalBytes)}",
                            fontSize = 11.5.sp,
                            color = colors.textSecondary,
                        )
                    }
                    OrangeLinearProgressIndicator(
                        progress = hub.downloadPercent / 100f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (isFailed) {
                OrangeText(
                    text = hub.downloadError.orEmpty(),
                    fontSize = 12.sp,
                    color = colors.destructive,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    isDownloading -> {
                        OrangeButton(
                            text = "取消下载",
                            style = OrangeButtonStyle.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { hub.cancelArtifactDownload() },
                        )
                    }
                    isFailed -> {
                        OrangeButton(
                            text = "浏览器下载",
                            style = OrangeButtonStyle.Secondary,
                            modifier = Modifier.weight(1f),
                            onClick = { hub.openPackDownloadPage(artifact.id) },
                        )
                        OrangeButton(
                            text = "重试",
                            style = OrangeButtonStyle.Primary,
                            modifier = Modifier.weight(1f),
                            onClick = { hub.startInAppArtifactUpdate(artifact) },
                        )
                    }
                    else -> {
                        OrangeButton(
                            text = "稍后",
                            style = OrangeButtonStyle.Secondary,
                            modifier = Modifier.weight(1f),
                            onClick = { hub.dismissSelfUpdateSheet() },
                        )
                        OrangeButton(
                            text = "立即更新",
                            style = OrangeButtonStyle.Primary,
                            modifier = Modifier.weight(1f),
                            onClick = { hub.startInAppArtifactUpdate(artifact) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun FeedbackPickerSheet(hub: HubState) {
    val colors = OrangeTheme.colors
    val catalogReady = hub.catalogData != null && hub.mappingBundle != null
    val maxItems = UnifiedFeedbackManager.MAX_REPORT_ITEMS
    val rows = remember(hub.installedApps, hub.activeRecipe.primaryStyleId, hub.catalogData, hub.mappingBundle) {
        hub.classifyForFeedback().filter { it.bucket != AppAdaptBucket.ADAPTED }
    }
    var initializedSelection by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(catalogReady, rows) {
        if (catalogReady && rows.isNotEmpty() && !initializedSelection) {
            selected = rows.take(UnifiedFeedbackManager.RECOMMENDED_MAX_ENTRIES)
                .map { it.app.flatComponent }
                .toSet()
            initializedSelection = true
        }
    }
    val activeSelected = remember(selected, rows) {
        rows.filter { it.app.flatComponent in selected }.map { it.app }
    }
    val sending = hub.feedbackSending

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.showFeedbackSheet = false },
        title = if (catalogReady) "选择未适配应用（${activeSelected.size}/$maxItems）" else "选择未适配应用",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!catalogReady) {
                OrangeText(
                    text = "加载中…",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else if (rows.isEmpty()) {
                OrangeText(
                    text = "暂无未适配应用",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OrangeButton(
                        text = "前 50",
                        style = OrangeButtonStyle.Ghost,
                        minHeight = 26.dp,
                        enabled = !sending,
                        onClick = {
                            initializedSelection = true
                            selected = rows.take(UnifiedFeedbackManager.RECOMMENDED_MAX_ENTRIES)
                                .map { it.app.flatComponent }
                                .toSet()
                        },
                    )
                    OrangeButton(
                        text = "清空",
                        style = OrangeButtonStyle.Ghost,
                        minHeight = 26.dp,
                        enabled = !sending,
                        onClick = {
                            initializedSelection = true
                            selected = emptySet()
                        },
                    )
                    Box(modifier = Modifier.weight(1f))
                    OrangeText(
                        text = "打包即记入等待清单",
                        fontSize = 11.sp,
                        color = colors.textTertiary,
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(rows, key = { it.app.flatComponent }) { row ->
                        val isSel = row.app.flatComponent in selected
                        OrangeCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !sending) {
                                    initializedSelection = true
                                    selected = when {
                                        isSel -> selected - row.app.flatComponent
                                        activeSelected.size >= maxItems -> {
                                            hub.toast("单次最多选择 $maxItems 项，请分批提交")
                                            selected
                                        }
                                        else -> selected + row.app.flatComponent
                                    }
                                },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SystemAppIconImage(row.app.packageName, 32.dp)
                                OrangeText(
                                    text = row.app.label,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeTag(
                                    text = if (isSel) "已选" else if (row.bucket == AppAdaptBucket.UNADAPTED_ALL) "未适配" else "缺图",
                                    tone = if (isSel) OrangeTagTone.Primary else OrangeTagTone.Warning,
                                )
                            }
                        }
                    }
                }
                OrangeButton(
                    text = if (sending) "打包中…" else "发送反馈（${activeSelected.size}）",
                    minHeight = 36.dp,
                    enabled = !sending && activeSelected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { hub.sendFeedbackZip(activeSelected) },
                )
            }
        }
    }
}
