package com.alice.tusi.ui

import com.alice.tusi.design.RefreshIcon
import com.alice.tusi.design.SparkleIcon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.CommunityIconEntry
import com.alice.tusi.catalog.normalizeStyleId
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField

@Composable
internal fun CommunityPlazaTab(
    hub: HubState,
    startPad: Dp,
    endPad: Dp,
) {
    val colors = OrangeTheme.colors
    val comm = hub.communityCatalog
    val singleStyle = hub.catalogData?.packs?.size == 1
    val lockedStyleId = if (singleStyle) normalizeStyleId(hub.activeRecipe.primaryStyleId) else null
    var styleFilter by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    val styleIcons = remember(comm, lockedStyleId) {
        if (lockedStyleId == null) comm.icons
        else comm.icons.filter { normalizeStyleId(it.style) == lockedStyleId }
    }
    val effectiveStyleFilter = lockedStyleId ?: styleFilter
    val filtered = remember(styleIcons, effectiveStyleFilter, query) {
        val q = query.trim().lowercase()
        styleIcons.filter { icon ->
            (effectiveStyleFilter == null || normalizeStyleId(icon.style) == effectiveStyleFilter) &&
                (q.isEmpty() || icon.searchBlob().contains(q))
        }.sortedWith(
            compareByDescending<CommunityIconEntry> { it.featured }
                .thenByDescending { it.approvedAt }
                .thenByDescending { it.popularity },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OrangeTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索社区图标或作者",
                modifier = Modifier.weight(1f),
            )
            OrangeIconButton(
                onClick = { hub.refreshCommunity(force = true) },
                enabled = !hub.communityLoading,
                size = 40.dp,
                modifier = Modifier.size(40.dp),
            ) {
                RefreshIcon(tint = if (hub.communityLoading) colors.primary else colors.textPrimary, size = 18.dp)
            }
        }

        if (!singleStyle && comm.styles.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(start = startPad, end = endPad),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "comm_all") {
                    OrangeChip(
                        label = "全部 ${comm.icons.size}",
                        selected = styleFilter == null,
                        minHeight = 28.dp,
                        cornerRadius = 9.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                        onClick = { styleFilter = null },
                    )
                }
                items(comm.styles.entries.toList(), key = { "cs_${it.key}" }) { (k, label) ->
                    OrangeChip(
                        label = label,
                        selected = styleFilter == k,
                        minHeight = 28.dp,
                        cornerRadius = 9.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                        onClick = { styleFilter = k },
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 32.dp),
                ) {
                    if (hub.communityLoading) {
                        OrangeLinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.55f))
                        OrangeText(
                            text = "正在同步社区广场…",
                            fontSize = 13.sp,
                            color = colors.textSecondary,
                        )
                    } else {
                        OrangeEmptyState(
                            title = if (styleIcons.isEmpty()) "暂无社区图标" else "无匹配结果",
                            actionText = if (styleIcons.isEmpty()) "同步社区" else "查看全部",
                            onAction = {
                                if (styleIcons.isEmpty()) hub.refreshCommunity(force = true)
                                else {
                                    styleFilter = null
                                    query = ""
                                }
                            },
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 74.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, top = 2.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.id }) { entry ->
                    Column(
                        modifier = Modifier
                            .clip(G2RoundedCornerShape(12.dp))
                            .clickable { hub.pendingCommunityApply = entry }
                            .padding(horizontal = 2.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            CommunityIconImage(
                                repo = hub.communityRepo,
                                entry = entry,
                                size = 48.dp,
                            )
                            if (entry.featured) {
                                SparkleIcon(tint = colors.primary, size = 13.dp)
                            }
                        }
                        OrangeText(
                            text = entry.appName,
                            fontSize = 11.5.sp,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OrangeText(
                            text = entry.authorName,
                            fontSize = 9.5.sp,
                            color = colors.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CommunityIconApplySheet(
    hub: HubState,
    entry: CommunityIconEntry,
) {
    val colors = OrangeTheme.colors
    val matchedApp = remember(hub.installedApps, entry) {
        hub.installedApps.firstOrNull { app ->
            (entry.component.isNotEmpty() && app.flatComponent.equals(entry.component, ignoreCase = true)) ||
                (entry.packageName.isNotEmpty() && app.packageName.equals(entry.packageName, ignoreCase = true)) ||
                app.label.equals(entry.appName, ignoreCase = true)
        }
    }
    var appQuery by remember { mutableStateOf("") }
    val filteredApps = remember(hub.installedApps, appQuery) {
        val q = appQuery.trim()
        if (q.isEmpty()) hub.installedApps.take(40)
        else hub.installedApps.filter {
            it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }.take(40)
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.pendingCommunityApply = null },
        title = entry.appName,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CommunityIconImage(repo = hub.communityRepo, entry = entry, size = 60.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OrangeTag(text = entry.styleLabel, tone = OrangeTagTone.Primary)
                        if (entry.featured) OrangeTag(text = "精选", tone = OrangeTagTone.Success)
                    }
                    OrangeText("作者：${entry.authorName}", fontSize = 12.sp, color = colors.textSecondary)
                    if (entry.note.isNotEmpty()) {
                        OrangeText(entry.note, fontSize = 11.5.sp, color = colors.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (matchedApp != null) {
                OrangeButton(
                    text = "应用到「${matchedApp.label}」",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { hub.applyCommunityIconToApp(entry, matchedApp) },
                )
            }

            OrangeText("替换其他本机应用", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary)
            OrangeTextField(
                value = appQuery,
                onValueChange = { appQuery = it },
                placeholder = "搜索本机应用",
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filteredApps, key = { it.flatComponent }) { app ->
                    OrangeCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = { hub.applyCommunityIconToApp(entry, app) },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SystemAppIconImage(app.packageName, 32.dp)
                            OrangeText(app.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            OrangeText("应用", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
