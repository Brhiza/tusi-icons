package com.alice.toast.assistant.ui

import com.alice.tusi.design.BackIcon
import com.alice.tusi.design.RefreshIcon
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.toast.assistant.itz.CloneBadgeMode
import com.alice.toast.assistant.itz.CloneBadgeRenderer
import com.alice.toast.assistant.itz.ItzIssueSeverity
import com.alice.toast.assistant.itz.ItzMergeOptions
import com.alice.toast.assistant.itz.ItzModule
import com.alice.toast.assistant.itz.ToastApkSynthesizer
import com.alice.toast.assistant.vivo.LibraryThemeItem
import com.alice.toast.assistant.vivo.PlaceholderStatus
import com.alice.toast.assistant.vivo.VivoDiagnosticReport
import com.alice.toast.assistant.vivo.VivoPaths
import com.alice.toast.assistant.vivo.WorkspaceCapability
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.LocalOrangeTwoPaneCanSplit
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeKeyValueRow
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun WorkbenchScreen(
    state: AssistantState,
    onPickItz: () -> Unit,
    onExportItz: (String) -> Unit,
    onPickCloneBadge: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<LibraryThemeItem?>(null) }

    OrangeTwoPaneLayout(
        showDetailOnCompact = state.showDetailOnCompact && state.selectedTheme != null,
        onCompactBack = { state.showDetailOnCompact = false },
        masterPane = {
            WorkbenchMasterPane(
                state = state,
                onPickItz = onPickItz,
                onSelectTheme = { item ->
                    state.selectTheme(item, openDetail = true)
                },
            )
        },
        detailPane = {
            ThemeDetailPane(
                state = state,
                onBackCompact = { state.showDetailOnCompact = false },
                onExportItz = onExportItz,
                onPickCloneBadge = onPickCloneBadge,
                onDeleteRequest = { pendingDelete = it },
            )
        },
    )

    pendingDelete?.let { target ->
        OrangeDialog(
            visible = true,
            onDismissRequest = { pendingDelete = null },
            title = "移除主题",
            confirmText = "移除",
            dismissText = "取消",
            destructiveConfirm = true,
            onConfirm = {
                state.deleteTheme(target)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        ) {
            OrangeText(
                text = "移除「${target.report.displayTitle}」？（不影响已写入系统的文件）",
                fontSize = 14.sp,
                color = OrangeTheme.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun WorkbenchMasterPane(
    state: AssistantState,
    onPickItz: () -> Unit,
    onSelectTheme: (LibraryThemeItem) -> Unit,
) {
    val colors = OrangeTheme.colors
    val canSplit = LocalOrangeTwoPaneCanSplit.current ?: OrangeTheme.windowInfo.useHorizontalTwoPane
    val hMargin = OrangeSpacing.CardHorizontalMargin
    val channel = state.privilegeState.activeChannel
    val capability = state.diagnostics.capability
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "吐司主题助手",
            compact = true,
            applyStatusBarsPadding = false,
            actions = {
                val (tagText, tagTone) = when (capability) {
                    WorkspaceCapability.FULL_REPLACE -> channel.label to OrangeTagTone.Success
                    WorkspaceCapability.EXPORT_ONLY -> "${channel.label} · 仅导出" to OrangeTagTone.Neutral
                    WorkspaceCapability.CHANNEL_ERROR -> "${channel.label} · 异常" to OrangeTagTone.Warning
                    WorkspaceCapability.PROBING -> "${channel.label} · 检测中" to OrangeTagTone.Neutral
                }
                OrangeTag(
                    text = tagText,
                    tone = tagTone,
                    modifier = Modifier.clickable { state.showConnectionSheet = true },
                )
                OrangeIconButton(onClick = { state.refreshAll() }, size = 34.dp) {
                    RefreshIcon(tint = colors.textPrimary, size = 16.dp)
                }
            },
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = hMargin, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OrangeButton(
                text = "导入 .itz",
                onClick = onPickItz,
                style = OrangeButtonStyle.Primary,
                modifier = Modifier.weight(1f),
            )
            when (capability) {
                WorkspaceCapability.FULL_REPLACE -> {
                    OrangeButton(
                        text = "打开 i主题",
                        onClick = { state.openIThemeLocalThemes() },
                        style = OrangeButtonStyle.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                }
                WorkspaceCapability.CHANNEL_ERROR -> {
                    OrangeButton(
                        text = "重试检测",
                        onClick = {
                            state.refreshDiagnostics(force = true)
                            state.showMessage("正在重试检测占位目录…")
                        },
                        style = OrangeButtonStyle.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                }
                WorkspaceCapability.EXPORT_ONLY,
                WorkspaceCapability.PROBING -> Unit
            }
        }

        if (state.busy) {
            Column(modifier = Modifier.padding(horizontal = hMargin, vertical = 6.dp)) {
                OrangeText(state.busyMessage, fontSize = 12.sp, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                OrangeLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .orangeOverScroll(),
            contentPadding = PaddingValues(start = hMargin, end = hMargin, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "dwd_status") {
                val diag = state.diagnostics
                val dwdEntries = diag.dwdEntries
                val firstItzName = dwdEntries.firstOrNull { it.fileName.lowercase().endsWith(".itz") }?.fileName
                    ?: dwdEntries.firstOrNull()?.fileName
                when (capability) {
                    WorkspaceCapability.PROBING -> {
                        OrangeCard(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrangeTag(text = "检测中", tone = OrangeTagTone.Neutral)
                                OrangeText(
                                    text = "正在检测当前通道权限…",
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    WorkspaceCapability.EXPORT_ONLY -> {
                        OrangeCard(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { state.showConnectionSheet = true },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrangeTag(text = "仅导出", tone = OrangeTagTone.Neutral)
                                OrangeText(
                                    text = "免 Root 仅导出模式：导出 .itz 后请自行找第三方导入工具或降级方式导入",
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeTag(text = "切通道", tone = OrangeTagTone.Primary)
                            }
                        }
                    }

                    WorkspaceCapability.CHANNEL_ERROR -> {
                        OrangeCard(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                state.refreshDiagnostics(force = true)
                                state.showMessage("正在重试检测占位目录…")
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrangeTag(text = "读取异常", tone = OrangeTagTone.Warning)
                                OrangeText(
                                    text = diag.checkError ?: "读取占位目录失败，请重试",
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeTag(text = "重试", tone = OrangeTagTone.Primary)
                            }
                        }
                    }

                    WorkspaceCapability.FULL_REPLACE -> when (diag.placeholderStatus) {
                        PlaceholderStatus.READY -> {
                            val sanitizedTarget = VivoPaths.sanitizeItzFileName(state.targetFileName)
                            val activeName = dwdEntries.firstOrNull { it.fileName == sanitizedTarget }?.fileName
                                ?: firstItzName.orEmpty()
                            val displayName = activeName.removeSuffix(".itz").removeSuffix(".ITZ")
                            val summary = if (dwdEntries.size == 1) {
                                displayName
                            } else {
                                "$displayName 等 ${dwdEntries.size} 个"
                            }
                            OrangeCard(
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (firstItzName != null &&
                                        dwdEntries.none { it.fileName == VivoPaths.sanitizeItzFileName(state.targetFileName) }
                                    ) {
                                        state.targetFileName = firstItzName
                                    }
                                    state.showConnectionSheet = true
                                },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OrangeTag(text = "占位就绪", tone = OrangeTagTone.Success)
                                    OrangeText(
                                        text = summary,
                                        fontSize = 13.sp,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OrangeTag(
                                        text = "换占位",
                                        tone = OrangeTagTone.Primary,
                                        modifier = Modifier.clickable { state.showFreeThemesSheet = true },
                                    )
                                }
                            }
                        }

                        PlaceholderStatus.WRONG_CATEGORY_ONLY -> {
                            OrangeCard(
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { state.showFreeThemesSheet = true },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OrangeTag(text = "类型不符", tone = OrangeTagTone.Warning)
                                    OrangeText(
                                        text = wrongCategoryHint(diag),
                                        fontSize = 12.sp,
                                        color = colors.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OrangeTag(text = "去下载", tone = OrangeTagTone.Primary)
                                }
                            }
                        }

                        else -> {
                            OrangeCard(
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { state.showFreeThemesSheet = true },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OrangeTag(text = "暂无占位", tone = OrangeTagTone.Warning)
                                    OrangeText(
                                        text = "先在 i主题下载免费整套主题占位",
                                        fontSize = 12.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OrangeTag(
                                        text = "刷新",
                                        tone = OrangeTagTone.Neutral,
                                        modifier = Modifier.clickable {
                                            state.refreshDiagnostics(force = true)
                                            state.showMessage("正在刷新占位列表…")
                                        },
                                    )
                                    OrangeTag(text = "去下载", tone = OrangeTagTone.Primary)
                                }
                            }
                        }
                    }
                }
            }

            if (state.libraryThemes.isEmpty()) {
                item(key = "themes_empty") {
                    OrangeCard(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 18.dp),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onPickItz,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText("暂无 .itz 主题", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                Spacer(Modifier.height(2.dp))
                                OrangeText("点击导入本地 .itz 或从吐司图标包导出", fontSize = 12.sp, color = colors.textSecondary)
                            }
                            OrangeTag(text = "导入", tone = OrangeTagTone.Primary)
                        }
                    }
                }
            } else {
                items(state.libraryThemes, key = { it.id }) { item ->
                    ThemeLibraryCard(
                        item = item,
                        selected = canSplit && item.id == state.selectedThemeId,
                        onClick = { onSelectTheme(item) },
                    )
                }
            }

            if (state.installedPacks.isNotEmpty()) {
                item(key = "toast_packs") {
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
                                            text = "一键合成",
                                            style = OrangeButtonStyle.Primary,
                                            enabled = !state.busy,
                                            minHeight = 32.dp,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            onClick = { state.synthesizeFromToastPack(pack) },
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
                                var showOsTargetOptions by remember { mutableStateOf(false) }
                                val activeOsLabel = when (state.vivoOsTarget) {
                                    ToastApkSynthesizer.VIVO_OS_LEGACY -> "OriginOS 4–6"
                                    ToastApkSynthesizer.VIVO_OS_7 -> "OriginOS 7+"
                                    else -> state.detectedVivoOsChipLabel
                                }
                                val isVivoOs7 = state.vivoOsTarget == ToastApkSynthesizer.VIVO_OS_7 ||
                                    (state.vivoOsTarget == ToastApkSynthesizer.OS_TARGET_AUTO && state.detectedVivoOsChipLabel.contains("7"))
                                OrangePreferenceDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showOsTargetOptions = !showOsTargetOptions }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OrangeText(
                                        text = "目标系统 · $activeOsLabel",
                                        fontSize = 12.sp,
                                        color = colors.textSecondary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OrangeText(
                                        text = if (showOsTargetOptions) "收起" else "调整",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.primary,
                                    )
                                }
                                if (showOsTargetOptions) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        listOf(
                                            ToastApkSynthesizer.OS_TARGET_AUTO to state.detectedVivoOsChipLabel,
                                            ToastApkSynthesizer.VIVO_OS_LEGACY to "OriginOS 4–6",
                                            ToastApkSynthesizer.VIVO_OS_7 to "OriginOS 7+",
                                        ).forEach { (value, label) ->
                                            OrangeChip(
                                                label = label,
                                                selected = state.vivoOsTarget == value,
                                                minHeight = 28.dp,
                                                onClick = { state.selectVivoOsTarget(value) },
                                            )
                                        }
                                    }
                                    if (isVivoOs7) {
                                        OrangeText(
                                            text = "OriginOS 7 仅支持动态日历，时钟与天气保持静态主题图标（需动态请用系统原版）",
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                            color = colors.textTertiary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (capability == WorkspaceCapability.FULL_REPLACE && state.backups.isNotEmpty()) {
                item(key = "backups") {
                    OrangeCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                OrangeText("原始备份与还原", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                OrangeTag(text = "${state.backups.size} 份", tone = OrangeTagTone.Neutral)
                            }
                            state.backups.forEachIndexed { idx, rec ->
                                if (idx > 0) OrangePreferenceDivider()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        OrangeText(rec.targetFileName, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                                        OrangeText(
                                            buildString {
                                                append(if (rec.existedBefore) "覆盖前备份 · ${VivoPaths.formatBytes(rec.originalBytes)}" else "助手新建（还原即删除）")
                                                if (rec.lastDeployedTitle.isNotBlank()) append(" · 当前：${rec.lastDeployedTitle}")
                                                if (rec.createdAtMs > 0) append(" · ${dateFmt.format(Date(rec.createdAtMs))}")
                                            },
                                            fontSize = 11.sp,
                                            color = colors.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    OrangeButton(
                                        text = if (rec.existedBefore) "还原" else "移除",
                                        style = OrangeButtonStyle.Secondary,
                                        enabled = !state.busy,
                                        minHeight = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        onClick = { state.restoreBackup(rec) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "nav_spacer") {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeLibraryCard(
    item: LibraryThemeItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val borderColor = if (selected) colors.primary else colors.divider

    OrangeCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        border = BorderStroke(width = if (selected) 1.5.dp else 0.5.dp, color = borderColor),
        contentPadding = PaddingValues(12.dp),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThemePreviewThumb(
                previewFile = item.previewFile,
                title = item.report.displayTitle,
                contentScale = ContentScale.Crop,
                maxDecodePx = 192,
                modifier = Modifier
                    .size(56.dp)
                    .clip(G2RoundedCornerShape(12.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                OrangeText(
                    text = item.report.displayTitle,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (item.report.isFullTheme) {
                        OrangeTag(text = "完整主题", tone = OrangeTagTone.Primary)
                    }
                    if (item.report.isStandaloneIconPack) {
                        OrangeTag(text = "独立图标包", tone = OrangeTagTone.Neutral)
                    }
                    OrangeTag(
                        text = "${item.report.iconCount} 枚",
                        tone = OrangeTagTone.Neutral,
                    )
                    if (item.report.iconCount > 0) {
                        OrangeTag(text = item.report.sizeSpecLabel, tone = OrangeTagTone.Primary)
                    }
                    if (item.report.issues.any { it.severity == ItzIssueSeverity.WARNING }) {
                        OrangeTag(text = "有告警", tone = OrangeTagTone.Warning)
                    }
                }
            }
            OrangeText(
                text = VivoPaths.formatBytes(item.report.fileSizeBytes),
                fontSize = 11.sp,
                color = colors.textSecondary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeDetailPane(
    state: AssistantState,
    onBackCompact: () -> Unit,
    onExportItz: (String) -> Unit,
    onPickCloneBadge: () -> Unit,
    onDeleteRequest: (LibraryThemeItem) -> Unit,
) {
    val colors = OrangeTheme.colors
    val canSplit = LocalOrangeTwoPaneCanSplit.current ?: OrangeTheme.windowInfo.useHorizontalTwoPane
    val item = state.selectedTheme
    if (item == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            OrangeEmptyState(title = "选择一套主题查看详情")
        }
        return
    }

    val report = item.report
    val detailScrollState = key(item.id) { rememberScrollState() }
    val sourceModules = report.modules.ifEmpty { setOf(ItzModule.ICONS) }
    val orderedModules = ItzModule.entries.filter { it in sourceModules }
    val effectiveModules = ItzMergeOptions(selectedModules = state.selectedModules)
        .effectiveModules(sourceModules)
    val hasCustomSelection = state.hasCustomApplyOptions(item)
    val hasStatusBarAndSystemUi = ItzModule.STATUS_BAR in sourceModules && ItzModule.SYSTEM_UI in sourceModules
    val targetSanitized = VivoPaths.sanitizeItzFileName(state.targetFileName)
    val missingPlaceholder = state.diagnostics.dwdEntries.none { it.fileName == targetSanitized }
    val blocked = report.hasFatalError
    val canDeploy = !state.busy && !blocked && effectiveModules.isNotEmpty()
    val capability = state.diagnostics.capability

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = report.displayTitle,
            compact = true,
            applyStatusBarsPadding = false,
            navigationIcon = if (!canSplit && state.showDetailOnCompact) {
                {
                    OrangeIconButton(onClick = onBackCompact, size = 36.dp) {
                        BackIcon(tint = colors.textPrimary)
                    }
                }
            } else {
                null
            },
            actions = {
                if (capability != WorkspaceCapability.EXPORT_ONLY) {
                    OrangeButton(
                        text = "导出",
                        style = OrangeButtonStyle.Ghost,
                        enabled = canDeploy,
                        minHeight = 36.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        onClick = { onExportItz(state.suggestedExportFileName()) },
                    )
                }
                OrangeButton(
                    text = "移除",
                    style = OrangeButtonStyle.Ghost,
                    contentColor = colors.destructive,
                    enabled = !state.busy,
                    minHeight = 36.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    onClick = { onDeleteRequest(item) },
                )
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(detailScrollState)
                .orangeOverScroll()
                .padding(horizontal = OrangeSpacing.CardHorizontalMargin, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Card 1: Theme info
            OrangeCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ThemePreviewThumb(
                            previewFile = item.previewFile,
                            title = report.displayTitle,
                            contentScale = ContentScale.Fit,
                            maxDecodePx = 512,
                            modifier = Modifier
                                .width(88.dp)
                                .aspectRatio(9f / 16f)
                                .clip(G2RoundedCornerShape(12.dp)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            SingleLineKeyValueRow(label = "文件", value = report.fileName)
                            OrangeKeyValueRow(label = "体积", value = VivoPaths.formatBytes(report.fileSizeBytes))
                            OrangeKeyValueRow(
                                label = "图标",
                                value = "${report.iconCount} 枚 / ${report.sizeSpecLabel}",
                            )
                            if (report.meta.version.isNotBlank()) {
                                OrangeKeyValueRow(label = "版本", value = report.meta.version)
                            }
                            if (report.meta.author.isNotBlank()) {
                                OrangeKeyValueRow(label = "作者", value = report.meta.author)
                            }
                            if (report.meta.sysRomVer.isNotBlank()) {
                                SingleLineKeyValueRow(label = "适配系统", value = report.meta.sysRomVer)
                            }
                        }
                    }
                    if (report.isStandaloneIconPack || report.hasStyleIcons || report.hasDarkIcons || report.hasStatusBarIcons) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (report.isStandaloneIconPack) {
                                OrangeTag(text = "独立图标包", tone = OrangeTagTone.Neutral)
                            }
                            if (report.hasStyleIcons) {
                                OrangeTag(text = "style/1/icons 规范化", tone = OrangeTagTone.Neutral)
                            }
                            if (report.hasDarkIcons) {
                                OrangeTag(text = "深色图标", tone = OrangeTagTone.Neutral)
                            }
                            if (report.hasStatusBarIcons) {
                                OrangeTag(text = "状态栏图标", tone = OrangeTagTone.Neutral)
                            }
                        }
                    }
                }
            }

            if (report.issues.isNotEmpty()) {
                OrangeCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OrangeText("校验提示", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        report.issues.forEach { issue ->
                            val tone = when (issue.severity) {
                                ItzIssueSeverity.ERROR -> OrangeTagTone.Destructive
                                ItzIssueSeverity.WARNING -> OrangeTagTone.Warning
                                ItzIssueSeverity.INFO -> OrangeTagTone.Neutral
                            }
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrangeTag(
                                    text = when (issue.severity) {
                                        ItzIssueSeverity.ERROR -> "错误"
                                        ItzIssueSeverity.WARNING -> "注意"
                                        ItzIssueSeverity.INFO -> "提示"
                                    },
                                    tone = tone,
                                )
                                OrangeText(
                                    text = issue.message,
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // Card 2: Apply content + placeholder target
            OrangeCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OrangeText(
                            if (capability == WorkspaceCapability.EXPORT_ONLY) "导出内容" else "应用内容",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        if (hasCustomSelection) {
                            OrangeButton(
                                text = "重置",
                                style = OrangeButtonStyle.Ghost,
                                minHeight = 28.dp,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                onClick = { state.resetApplyOptionsForSelected() },
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        orderedModules.forEach { module ->
                            OrangeChip(
                                label = module.label,
                                selected = module in state.selectedModules,
                                onClick = { state.toggleModule(module) },
                            )
                        }
                        if (report.hasDynamicIcons && ItzModule.ICONS in state.selectedModules) {
                            OrangeChip(
                                label = "动态图标",
                                selected = state.includeDynamicIcons,
                                onClick = { state.toggleDynamicIcons() },
                            )
                        }
                        if (report.hasDarkIcons && ItzModule.ICONS in state.selectedModules) {
                            OrangeChip(
                                label = "保留深色图标",
                                selected = state.preserveDarkIcons,
                                onClick = { state.togglePreserveDarkIcons() },
                            )
                        }
                    }

                    if (hasStatusBarAndSystemUi) {
                        OrangeText(
                            text = "状态栏图标与完整系统界面互斥",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (report.hasDynamicIcons && ItzModule.ICONS in state.selectedModules) {
                        OrangeText(
                            text = if (state.includeDynamicIcons) {
                                "将写入主题内置动态图标"
                            } else {
                                "未勾选将跳过动态日历/时钟/天气（OriginOS 4+ 可开启）"
                            },
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                        )
                    }

                    if (report.hasDarkIcons && ItzModule.ICONS in state.selectedModules) {
                        OrangeText(
                            text = if (state.preserveDarkIcons) {
                                "将保留深色图标（OriginOS 7 原生支持）"
                            } else {
                                "未勾选将剥离深色图标"
                            },
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (ItzModule.ICONS in state.selectedModules) {
                        OrangePreferenceDivider()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OrangeText(
                                "分身角标",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                maxLines = 1,
                            )
                            if (state.cloneBadgeMode == CloneBadgeMode.CUSTOM) {
                                OrangeButton(
                                    text = "换图",
                                    style = OrangeButtonStyle.Ghost,
                                    enabled = !state.busy,
                                    minHeight = 28.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    onClick = onPickCloneBadge,
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CloneBadgeMode.entries.chunked(3).forEach { rowModes ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    rowModes.forEach { mode ->
                                        CloneBadgePreviewCard(
                                            mode = mode,
                                            selected = state.cloneBadgeMode == mode,
                                            customPreviewFile = state.customCloneBadgePreviewFile,
                                            onClick = {
                                                if (mode == CloneBadgeMode.CUSTOM && state.customCloneBadgePreviewFile == null) {
                                                    onPickCloneBadge()
                                                } else {
                                                    state.selectCloneBadgeMode(mode)
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(3 - rowModes.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        if (state.cloneBadgeMode == CloneBadgeMode.HIDDEN) {
                            OrangeText(
                                text = "将用透明图隐藏应用分身角标",
                                fontSize = 11.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    when (capability) {
                        WorkspaceCapability.FULL_REPLACE -> {
                            OrangePreferenceDivider()

                            val selectedBackup = state.backupForSelectedTarget
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                OrangeText(
                                    "占位主题",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    OrangeButton(
                                        text = "免费占位",
                                        style = OrangeButtonStyle.Ghost,
                                        minHeight = 28.dp,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        onClick = { state.showFreeThemesSheet = true },
                                    )
                                    OrangeButton(
                                        text = "刷新",
                                        style = OrangeButtonStyle.Ghost,
                                        minHeight = 28.dp,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        onClick = {
                                            state.refreshDiagnostics(force = true)
                                            state.showMessage("正在刷新占位列表…")
                                        },
                                    )
                                }
                            }

                            if (!missingPlaceholder) {
                                val deployedTitle = selectedBackup?.lastDeployedTitle.orEmpty()
                                val backupLabel = when {
                                    deployedTitle.isNotBlank() -> "已写入：$deployedTitle"
                                    selectedBackup != null -> "已留备份"
                                    else -> "未留备份"
                                }
                                OrangeTag(
                                    text = backupLabel,
                                    tone = if (selectedBackup != null) OrangeTagTone.Success else OrangeTagTone.Neutral,
                                )
                            }

                            val diag = state.diagnostics
                            if (diag.dwdEntries.isNotEmpty()) {
                                val visibleEntries = buildList {
                                    addAll(diag.dwdEntries.take(8))
                                    diag.dwdEntries
                                        .firstOrNull { it.fileName == targetSanitized }
                                        ?.let { add(it) }
                                }.distinctBy { it.fileName }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    visibleEntries.forEach { entry ->
                                        OrangeChip(
                                            label = entry.fileName.removeSuffix(".itz").removeSuffix(".ITZ"),
                                            selected = state.targetFileName == entry.fileName,
                                            onClick = { state.targetFileName = entry.fileName },
                                        )
                                    }
                                }
                            } else {
                                val (tagText, hintText) = when (diag.placeholderStatus) {
                                    PlaceholderStatus.WRONG_CATEGORY_ONLY -> "类型不符" to wrongCategoryHint(diag)
                                    else -> "未检测到占位" to "点击上方「免费占位」下载免费整套主题后自动识别"
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OrangeTag(text = tagText, tone = OrangeTagTone.Warning)
                                    OrangeText(
                                        text = hintText,
                                        fontSize = 12.sp,
                                        color = colors.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        WorkspaceCapability.CHANNEL_ERROR -> {
                            OrangePreferenceDivider()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrangeTag(text = "读取异常", tone = OrangeTagTone.Warning)
                                OrangeText(
                                    text = state.diagnostics.checkError ?: "读取占位目录失败，请重新检测",
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        WorkspaceCapability.EXPORT_ONLY,
                        WorkspaceCapability.PROBING -> Unit
                    }
                }
            }

            if (state.busy) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrangeText(state.busyMessage, fontSize = 12.sp, color = colors.textSecondary)
                    OrangeLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            if (capability == WorkspaceCapability.EXPORT_ONLY) {
                OrangeText(
                    text = "导出后请自行通过第三方主题导入工具或降级方案导入应用（本工具不内置降级或绕过功能）",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (capability) {
                    WorkspaceCapability.EXPORT_ONLY,
                    WorkspaceCapability.PROBING -> {
                        OrangeButton(
                            text = "导出精简 .itz",
                            style = OrangeButtonStyle.Primary,
                            enabled = canDeploy,
                            onClick = { onExportItz(state.suggestedExportFileName()) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    WorkspaceCapability.CHANNEL_ERROR -> {
                        OrangeButton(
                            text = "查看通道",
                            style = OrangeButtonStyle.Secondary,
                            enabled = !state.busy,
                            onClick = { state.showConnectionSheet = true },
                            modifier = Modifier.weight(1f),
                        )
                        OrangeButton(
                            text = "重新检测",
                            style = OrangeButtonStyle.Primary,
                            enabled = !state.busy,
                            onClick = {
                                state.refreshDiagnostics(force = true)
                                state.showMessage("正在重新检测占位目录…")
                            },
                            modifier = Modifier.weight(1.4f),
                        )
                    }

                    WorkspaceCapability.FULL_REPLACE -> {
                        if (missingPlaceholder && !blocked) {
                            OrangeButton(
                                text = "刷新",
                                style = OrangeButtonStyle.Secondary,
                                enabled = !state.busy,
                                onClick = {
                                    state.refreshDiagnostics(force = true)
                                    state.showMessage("正在刷新占位列表…")
                                },
                                modifier = Modifier.weight(1f),
                            )
                            OrangeButton(
                                text = "去下载免费占位",
                                style = OrangeButtonStyle.Primary,
                                enabled = !state.busy,
                                onClick = { state.showFreeThemesSheet = true },
                                modifier = Modifier.weight(1.4f),
                            )
                        } else {
                            OrangeButton(
                                text = "仅替换",
                                style = OrangeButtonStyle.Secondary,
                                enabled = canDeploy,
                                onClick = { state.deploySelectedTheme(openIThemeAfter = false) },
                                modifier = Modifier.weight(1f),
                            )
                            OrangeButton(
                                text = "替换并打开 i主题",
                                style = OrangeButtonStyle.Primary,
                                enabled = canDeploy,
                                onClick = { state.deploySelectedTheme(openIThemeAfter = true) },
                                modifier = Modifier.weight(1.4f),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SingleLineKeyValueRow(
    label: String,
    value: String,
) {
    val colors = OrangeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        OrangeText(
            text = label,
            fontSize = 14.sp,
            color = colors.textSecondary,
            maxLines = 1,
        )
        Spacer(Modifier.width(12.dp))
        OrangeText(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

private val cloneBadgePreviewCache = LruCache<CloneBadgeMode, ImageBitmap>(6)

@Composable
private fun CloneBadgePreviewCard(
    mode: CloneBadgeMode,
    selected: Boolean,
    customPreviewFile: File?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val isDark = OrangeTheme.isDark
    val cardShape = remember { G2RoundedCornerShape(14.dp) }
    val iconShape = remember { G2RoundedCornerShape(12.dp) }
    val bgColor = if (selected) {
        colors.primary.copy(alpha = 0.08f)
    } else {
        colors.buttonGrayFill
    }
    val border = if (selected) {
        BorderStroke(1.5.dp, colors.primary)
    } else {
        BorderStroke(0.5.dp, colors.divider)
    }
    val hasBuiltInOverlay = mode == CloneBadgeMode.OFFICIAL ||
        mode == CloneBadgeMode.TOAST_ORANGE ||
        mode == CloneBadgeMode.FROSTED_WHITE
    val builtInBitmap by produceState<ImageBitmap?>(
        initialValue = if (hasBuiltInOverlay) cloneBadgePreviewCache.get(mode) else null,
        mode,
        hasBuiltInOverlay,
    ) {
        if (!hasBuiltInOverlay) {
            value = null
            return@produceState
        }
        val cached = cloneBadgePreviewCache.get(mode)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val bytes = CloneBadgeRenderer.renderBadgePreviewPng(mode, 96) ?: return@withContext null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.also {
                cloneBadgePreviewCache.put(mode, it)
            }
        }
    }

    val iconTopColor = if (isDark) Color(0xFF565A64) else Color(0xFFDCD5CC)
    val iconBottomColor = if (isDark) Color(0xFF3E414A) else Color(0xFFC5BDB2)
    val glyphColor = Color.White.copy(alpha = if (isDark) 0.24f else 0.58f)
    val glyphHighlight = Color.White.copy(alpha = if (isDark) 0.14f else 0.36f)
    val iconBorderColor = Color.White.copy(alpha = if (isDark) 0.16f else 0.45f)
    val dashedRingColor = if (isDark) {
        Color.White.copy(alpha = 0.65f)
    } else {
        Color(0xFF475569).copy(alpha = 0.65f)
    }

    Column(
        modifier = modifier
            .clip(cardShape)
            .background(bgColor)
            .border(border, cardShape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(iconShape)
                .background(Brush.verticalGradient(listOf(iconTopColor, iconBottomColor)))
                .border(0.5.dp, iconBorderColor, iconShape),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    color = glyphHighlight,
                    topLeft = Offset(w * 0.20f, h * 0.20f),
                    size = Size(w * 0.40f, h * 0.40f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                )
                drawCircle(
                    color = glyphColor,
                    radius = w * 0.19f,
                    center = Offset(w * 0.48f, h * 0.48f),
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 3.dp, bottom = 3.dp)
                    .size(17.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    hasBuiltInOverlay -> {
                        val bmp = builtInBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    mode == CloneBadgeMode.FOLLOW_THEME -> {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeW = 1.4.dp.toPx()
                            drawCircle(
                                color = Color.White.copy(alpha = if (isDark) 0.10f else 0.30f),
                                radius = (size.minDimension - strokeW) / 2f,
                            )
                            drawCircle(
                                color = dashedRingColor,
                                radius = (size.minDimension - strokeW) / 2f,
                                style = Stroke(
                                    width = strokeW,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f),
                                    cap = StrokeCap.Round,
                                ),
                            )
                        }
                    }
                    mode == CloneBadgeMode.CUSTOM -> {
                        if (customPreviewFile != null) {
                            ThemePreviewThumb(
                                previewFile = customPreviewFile,
                                title = mode.label,
                                contentScale = ContentScale.Crop,
                                maxDecodePx = 96,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape),
                            )
                        } else {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokeW = 1.3.dp.toPx()
                                val radius = (size.minDimension - strokeW) / 2f
                                drawCircle(
                                    color = Color.White.copy(alpha = if (isDark) 0.12f else 0.36f),
                                    radius = radius,
                                )
                                drawCircle(
                                    color = dashedRingColor,
                                    radius = radius,
                                    style = Stroke(
                                        width = strokeW,
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f),
                                        cap = StrokeCap.Round,
                                    ),
                                )
                                val halfArm = size.minDimension * 0.22f
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                drawLine(
                                    color = dashedRingColor,
                                    start = Offset(cx - halfArm, cy),
                                    end = Offset(cx + halfArm, cy),
                                    strokeWidth = strokeW,
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    color = dashedRingColor,
                                    start = Offset(cx, cy - halfArm),
                                    end = Offset(cx, cy + halfArm),
                                    strokeWidth = strokeW,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                    mode == CloneBadgeMode.HIDDEN -> Unit
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        OrangeText(
            text = mode.label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.primary else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val previewBitmapCache = LruCache<String, ImageBitmap>(24)

private fun calculateSampleSize(rawWidth: Int, rawHeight: Int, maxDecodePx: Int): Int {
    if (rawWidth <= 0 || rawHeight <= 0 || maxDecodePx <= 0) return 1
    var sample = 1
    var maxSide = maxOf(rawWidth, rawHeight)
    while (maxSide / 2 >= maxDecodePx) {
        sample *= 2
        maxSide /= 2
    }
    return sample
}

@Composable
private fun ThemePreviewThumb(
    previewFile: File?,
    title: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    maxDecodePx: Int = 256,
) {
    val colors = OrangeTheme.colors
    val cacheKey = previewFile?.let { "${it.absolutePath}:${it.lastModified()}:${it.length()}:$maxDecodePx" }
    val bitmap by produceState<ImageBitmap?>(initialValue = cacheKey?.let { previewBitmapCache.get(it) }, cacheKey) {
        if (previewFile == null || cacheKey == null || !previewFile.exists()) {
            value = null
            return@produceState
        }
        val cached = previewBitmapCache.get(cacheKey)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(previewFile.absolutePath, bounds)
                val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxDecodePx)
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(previewFile.absolutePath, decodeOpts)?.asImageBitmap()?.also {
                    previewBitmapCache.put(cacheKey, it)
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier.background(colors.buttonGrayFill),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = title,
                contentScale = contentScale,
                modifier = if (contentScale == ContentScale.Fit) {
                    Modifier.fillMaxSize().padding(2.dp)
                } else {
                    Modifier.fillMaxSize()
                },
            )
        } else {
            OrangeText(
                text = title.take(1).ifEmpty { "吐" },
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colors.primary,
            )
        }
    }
}

private fun wrongCategoryHint(diag: VivoDiagnosticReport): String {
    val found = buildList {
        if (diag.detectedOfficialThemeCount > 0) add("官方主题")
        if (diag.detectedIconPackCount > 0) add("独立图标")
    }.joinToString("/")
    return if (found.isNotEmpty()) {
        "检测到${found}，请下载免费整套主题占位"
    } else {
        "请下载免费整套主题占位"
    }
}
