package com.alice.toast

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeListItem
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun CommunityBitmapImage(
    relPath: String,
    size: Dp,
    modifier: Modifier = Modifier,
    circular: Boolean = false,
    fallbackText: String = "",
) {
    val ctx = LocalContext.current
    val colors = OrangeTheme.colors
    val targetPx = with(LocalDensity.current) { size.roundToPx().coerceIn(48, 384) }
    val bmp by produceState<Bitmap?>(initialValue = null, relPath, targetPx) {
        value = if (relPath.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                CommunityStore.loadBitmap(ctx, relPath, targetPx)
            }
        }
    }
    val shape = if (circular) CircleShape else null
    Box(
        modifier = modifier
            .size(size)
            .then(if (shape != null) Modifier.clip(shape) else Modifier)
            .then(if (circular) Modifier.background(colors.primary.copy(alpha = 0.14f)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val image = bmp
        if (image != null && !image.isRecycled) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = if (circular) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (circular) {
            val initial = fallbackText.trim().take(1)
            if (initial.isNotEmpty()) {
                OrangeText(
                    text = initial,
                    fontSize = (size.value * 0.42f).sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                )
            } else {
                ToastPersonIcon(size = size * 0.56f, tint = colors.primary)
            }
        } else {
            ToastGridIcon(size = size * 0.45f, tint = colors.textTertiary)
        }
    }
}

internal fun communityStyleOptions(catalog: CommunityStore.Catalog): List<Pair<String?, String>> {
    val items = mutableListOf<Pair<String?, String>>()
    items.add(Product.STYLE to Product.NAME)
    items.add(null to "全部风格")
    val extra = linkedMapOf<String, String>()
    catalog.icons.forEach { icon ->
        if (icon.style != Product.STYLE) {
            extra.putIfAbsent(icon.style, catalog.styles[icon.style] ?: icon.styleLabel)
        }
    }
    extra.forEach { (k, v) -> items.add(k to v) }
    return items
}

@Composable
internal fun CommunityContent(
    state: ToastAppState,
    contentPadding: PaddingValues,
    isExpanded: Boolean,
    onQuickUploadLocal: (List<Pair<CustomUiApps.Entry, String>>) -> Unit,
    onIconClick: (CommunityStore.IconEntry) -> Unit,
) {
    val colors = OrangeTheme.colors
    val catalog = state.communityCatalog

    LaunchedEffect(Unit) {
        state.ensureCommunityLoaded()
        state.ensureAppsLoaded()
    }

    val localUploadPairs = remember(state.apps, state.choices) {
        val loaded = state.apps ?: return@remember emptyList()
        loaded.entries
            .filter { !loaded.stale.contains(it.id) }
            .mapNotNull { app ->
                val k = state.choices[app.id]
                if (k != null && k.startsWith("u/")) app to k else null
            }
    }

    val authorFilter = state.communityAuthorFilterId
    val filteredIcons = remember(catalog, state.communityStyleFilter, authorFilter, state.communityQuery) {
        val q = state.communityQuery.trim().lowercase(Locale.ROOT)
        catalog.icons.filter { icon ->
            (state.communityStyleFilter == null || icon.style == state.communityStyleFilter) &&
                (authorFilter == null || icon.authorId == authorFilter) &&
                (q.isEmpty() || icon.searchBlob().contains(q))
        }.sortedWith(
            compareByDescending<CommunityStore.IconEntry> { it.featured }
                .thenByDescending { it.approvedAt }
                .thenByDescending { it.popularity },
        )
    }

    val activeAuthor = remember(catalog, authorFilter) {
        if (authorFilter == null) null
        else {
            catalog.authors[authorFilter]
                ?: catalog.icons.firstOrNull { it.authorId == authorFilter }?.let {
                    CommunityStore.Author(it.authorId, it.authorName, it.authorAvatar, "", "", 0, 0, "")
                }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        when {
            state.communityLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    OrangeText("正在读取社区图标…", color = colors.textSecondary, fontSize = 14.sp)
                }
            }
            filteredIcons.isEmpty() -> {
                val ctx = LocalContext.current
                val syncedOnce = remember(catalog, state.communityRefreshing) {
                    CommunityStore.hasSyncedOnce(ctx)
                }
                val needsInitialSync = catalog.icons.isEmpty() && !syncedOnce
                val emptyTitle = when {
                    needsInitialSync -> "尚未同步社区广场"
                    catalog.icons.isEmpty() -> "暂无审核收录的社区图标"
                    state.communityQuery.isNotBlank() -> "没有匹配的社区图标"
                    else -> "当前筛选暂无图标"
                }
                val emptyDesc = when {
                    needsInitialSync -> "联网加载创作者上传的社区图标与榜单（已缓存图片支持离线查看）。"
                    catalog.icons.isEmpty() -> "选择相册图标或导入压缩包，发邮件上传后展示在此处。"
                    else -> "可切换为「全部风格」或清空搜索词。"
                }
                val actionLabel = when {
                    needsInitialSync -> if (state.communityRefreshing) "正在同步…" else "联网加载广场"
                    catalog.icons.isEmpty() -> "上传图标"
                    else -> "查看全部风格"
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    OrangeEmptyState(
                        title = emptyTitle,
                        description = emptyDesc,
                        icon = { ToastUploadIcon(size = 28.dp, tint = colors.textTertiary) },
                        actionText = actionLabel,
                        onAction = {
                            when {
                                needsInitialSync -> {
                                    if (!state.communityRefreshing) {
                                        state.refreshCommunityRemote()
                                    }
                                }
                                catalog.icons.isEmpty() -> state.openCommunitySubmit()
                                else -> {
                                    state.communityStyleFilter = null
                                    state.communityAuthorFilterId = null
                                    state.communityQuery = ""
                                }
                            }
                        },
                    )
                }
            }
            else -> {
                val showStyleTag = state.communityStyleFilter == null
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 78.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .orangeOverScroll(),
                    contentPadding = PaddingValues(
                        top = 10.dp,
                        bottom = contentPadding.calculateBottomPadding() + 20.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (localUploadPairs.isNotEmpty()) {
                        item(key = "local_upload_banner", span = { GridItemSpan(maxLineSpan) }) {
                            OrangeCard(
                                containerColor = colors.primary.copy(alpha = 0.08f),
                                contentPadding = UiSpace.BannerPadding,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    OrangeText(
                                        text = "已替换 ${localUploadPairs.size} 枚本地图标",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    ) {
                                        OrangeChip(
                                            label = "挑选",
                                            minHeight = UiHeight.ChipCompact,
                                            onClick = { state.openCommunitySubmit(localUploadPairs) },
                                        )
                                        OrangeButton(
                                            onClick = { onQuickUploadLocal(localUploadPairs) },
                                            enabled = !state.communityQuickUploadBusy,
                                            style = OrangeButtonStyle.Primary,
                                            minHeight = UiHeight.ChipCompact,
                                            cornerRadius = UiRadius.Inner,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            ToastUploadIcon(size = 13.dp, tint = colors.onPrimary)
                                            Spacer(Modifier.width(3.dp))
                                            OrangeText("一键上传", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onPrimary, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (activeAuthor != null) {
                        item(key = "active_author_banner", span = { GridItemSpan(maxLineSpan) }) {
                            OrangeCard(
                                containerColor = colors.primary.copy(alpha = 0.08f),
                                contentPadding = UiSpace.BannerPadding,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CommunityBitmapImage(relPath = activeAuthor.avatarPath, size = 32.dp, circular = true, fallbackText = activeAuthor.name)
                                        Column(modifier = Modifier.weight(1f)) {
                                            OrangeText(activeAuthor.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val sub = listOfNotNull("${filteredIcons.size} 枚", activeAuthor.bio.takeIf { it.isNotEmpty() }).joinToString(" · ")
                                            OrangeText(sub, fontSize = 11.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                    ) {
                                        OrangeChip(label = "套用本机", minHeight = UiHeight.ChipCompact, onClick = { state.applyAuthorIconsToInstalled(activeAuthor.id) })
                                        OrangeChip(label = "清除", minHeight = UiHeight.ChipCompact, onClick = { state.communityAuthorFilterId = null })
                                    }
                                }
                            }
                        }
                    }

                    items(filteredIcons, key = { it.id }) { icon ->
                        val isSelected = isExpanded && state.selectedCommunityIcon?.id == icon.id
                        Column(
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(UiRadius.Card))
                                .background(if (isSelected) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { onIconClick(icon) }
                                .padding(horizontal = 4.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(modifier = Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                                CommunityBitmapImage(
                                    relPath = icon.iconPath,
                                    size = 54.dp,
                                )
                                if (icon.featured) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(colors.primary)
                                            .border(1.dp, Color.White.copy(alpha = 0.75f), CircleShape),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            OrangeText(
                                text = icon.appName,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OrangeText(
                                text = if (showStyleTag) "${icon.authorName} · ${icon.styleLabel.removePrefix("吐司")}" else icon.authorName,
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommunityIconDetailPanel(
    state: ToastAppState,
    icon: CommunityStore.IconEntry,
    onDismiss: (() -> Unit)?,
    onCloseDetail: (() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors
    val ctx = LocalContext.current
    val author = state.communityCatalog.authors[icon.authorId]
    val matchedApp = remember(icon.id, state.apps) { state.matchedAppForCommunityIcon(icon) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (onCloseDetail != null) {
            Row(
                modifier = Modifier.fillMaxWidth().height(UiHeight.TopBar).padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeText(
                    text = icon.appName,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FlushIconButton(onClick = onCloseDetail, size = 34.dp) {
                    ToastCloseIcon(size = 15.dp, tint = colors.textPrimary)
                }
            }
        }

        val useGlassHero = state.effectiveShowcaseActive() && icon.style == Product.STYLE
        DetailHeroStage(state = state, useDark = useGlassHero) {
            CommunityBitmapImage(relPath = icon.iconPath, size = 112.dp)
        }

        if (onDismiss == null && onCloseDetail == null) {
            Spacer(Modifier.height(12.dp))
            OrangeText(
                text = icon.appName,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OrangeTag(text = icon.styleLabel, tone = OrangeTagTone.Primary)
            if (icon.featured) OrangeTag(text = "精选", tone = OrangeTagTone.Success)
            if (icon.popularity > 0) OrangeTag(text = "热度 ${icon.popularity}", tone = OrangeTagTone.Neutral)
        }

        if (icon.note.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            OrangeText(
                text = icon.note,
                fontSize = 12.sp,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(12.dp))
        OrangeCard(
            contentPadding = UiSpace.CardPadding,
            onClick = {
                state.communityAuthorFilterId = icon.authorId
                onDismiss?.invoke()
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CommunityBitmapImage(
                    relPath = author?.avatarPath ?: icon.authorAvatar,
                    size = 38.dp,
                    circular = true,
                    fallbackText = icon.authorName,
                )
                Column(modifier = Modifier.weight(1f)) {
                    OrangeText(
                        text = author?.name ?: icon.authorName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!author?.bio.isNullOrEmpty()) {
                        OrangeText(
                            text = author?.bio.orEmpty(),
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                OrangeText("筛选作品", fontSize = 11.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
        }

        if (matchedApp != null) {
            Spacer(Modifier.height(12.dp))
            OrangeButton(
                onClick = {
                    state.applyCommunityIconToApp(icon, matchedApp)
                    onDismiss?.invoke()
                },
                style = OrangeButtonStyle.Primary,
                cornerRadius = UiRadius.Inner,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OrangeText(
                    text = "设为「${matchedApp.label}」的图标",
                    color = colors.onPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        OrangeCard(contentPadding = PaddingValues(vertical = 4.dp)) {
            OrangeListItem(
                title = "指派给本机应用",
                leading = { ToastAppsIcon(size = 20.dp, tint = colors.primary) },
                showChevron = true,
                onClick = {
                    onDismiss?.invoke()
                    state.ensureAppsLoaded()
                    state.assignCommunityTarget = icon
                    state.assignIconTarget = AssignIconTarget("community/${icon.id}", icon.appName)
                },
            )
        }

        Spacer(Modifier.height(10.dp))
        val targetId = icon.component.ifEmpty { icon.packageName }
        if (targetId.isNotEmpty()) {
            OrangeText(
                text = "$targetId · 复制",
                fontSize = 11.sp,
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(G2RoundedCornerShape(UiRadius.Compact))
                    .clickable {
                        copyToClipboard(ctx, "community_id", targetId, state, "已复制应用标识")
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(4.dp))
        }
        OrangeText(
            text = "作品版权归作者「${icon.authorName}」所有 · 开源项目免费分发 · 侵权或撤稿联系 ${Feedback.EMAIL}",
            fontSize = 11.sp,
            color = colors.textTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun CommunityLeaderboardSheet(state: ToastAppState) {
    if (!state.showCommunityLeaderboardSheet) return
    val colors = OrangeTheme.colors
    val scopeLabel = state.communityStyleFilter?.let { state.communityCatalog.styles[it] ?: Product.NAME } ?: "全部风格"
    val leaderboard = remember(state.communityCatalog, state.communityStyleFilter, state.communityRankMode) {
        CommunityStore.buildLeaderboard(state.communityCatalog, state.communityStyleFilter, state.communityRankMode)
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { state.showCommunityLeaderboardSheet = false },
        title = "创作者榜单 · $scopeLabel",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OrangeChip(
                label = CommunityPolicy.RankMode.CONTRIBUTION.label,
                selected = state.communityRankMode == CommunityPolicy.RankMode.CONTRIBUTION,
                minHeight = UiHeight.Chip,
                onClick = { state.communityRankMode = CommunityPolicy.RankMode.CONTRIBUTION },
            )
            OrangeChip(
                label = CommunityPolicy.RankMode.POPULARITY.label,
                selected = state.communityRankMode == CommunityPolicy.RankMode.POPULARITY,
                minHeight = UiHeight.Chip,
                onClick = { state.communityRankMode = CommunityPolicy.RankMode.POPULARITY },
            )
        }

        if (leaderboard.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                OrangeText("当前范围暂无上榜创作者", fontSize = 13.sp, color = colors.textSecondary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                itemsIndexed(leaderboard, key = { _, it -> it.authorId }) { idx, rank ->
                    OrangeCard(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        onClick = {
                            state.communityAuthorFilterId = rank.authorId
                            state.showCommunityLeaderboardSheet = false
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeText(
                                text = "#${idx + 1}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (idx < 3) colors.primary else colors.textSecondary,
                                modifier = Modifier.width(28.dp),
                            )
                            CommunityBitmapImage(
                                relPath = rank.avatarPath,
                                size = 38.dp,
                                circular = true,
                                fallbackText = rank.name,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                OrangeText(
                                    text = rank.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val detail = buildList {
                                    add("${rank.iconCount} 枚")
                                    if (rank.styleCount > 1) add("${rank.styleCount} 套风格")
                                    if (rank.featuredCount > 0) add("精选 ${rank.featuredCount}")
                                    if (rank.bio.isNotEmpty()) add(rank.bio)
                                }.joinToString(" · ")
                                OrangeText(
                                    text = detail,
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OrangeTag(
                                text = if (state.communityRankMode == CommunityPolicy.RankMode.CONTRIBUTION) {
                                    "${rank.iconCount} 枚"
                                } else {
                                    "热度 ${rank.popularityScore}"
                                },
                                tone = if (idx == 0) OrangeTagTone.Primary else OrangeTagTone.Neutral,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        OrangeText(
            text = "开源共创（github.com/Brhiza/tusi-icons）· 审核收录即上榜 · 版权归原作者所有",
            fontSize = 11.sp,
            color = colors.textTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
