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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.RemoteArtifactInfo
import com.alice.tusi.updater.PackInstallStatus
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTopAppBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HubPacksScreen(
    hub: HubState,
    contentPadding: PaddingValues,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val packs = hub.remoteIndex?.packs.orEmpty()
    val updatable = hub.updatablePacks
    val selfUpdate = hub.selfUpdate
    val arrivedCount = hub.arrivedWaitlistCount

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "吐司图标",
            compact = true,
            applyStatusBarsPadding = false,
            actions = {
                OrangeIconButton(
                    onClick = { hub.refreshAll(forceRemote = true) },
                    size = 36.dp,
                ) {
                    RefreshIcon(tint = colors.textPrimary)
                }
            },
        )

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 166.dp),
            modifier = Modifier
                .fillMaxSize()
                .orangeOverScroll(),
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin,
                end = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin,
                top = 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 18.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hub.refreshing && packs.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    OrangeLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            if (hub.lastError != null && packs.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    OrangeEmptyState(
                        title = "暂未连上云端索引",
                        description = hub.lastError ?: "请检查网络后重试",
                        actionText = "重新同步",
                        onAction = { hub.refreshAll(forceRemote = true) },
                    )
                }
            }

            if (selfUpdate != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    OrangeCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                OrangeText(
                                    text = "新版本 v${selfUpdate.version}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                OrangeText(
                                    text = HubState.formatBytes(selfUpdate.apkSize),
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                )
                            }
                            OrangeButton(
                                text = "浏览器更新",
                                minHeight = 36.dp,
                                onClick = { hub.openPackDownloadPage(selfUpdate.id) },
                            )
                        }
                    }
                }
            }

            if (updatable.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    OrangeCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                OrangeText(
                                    text = "${updatable.size} 套离线包可更新",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                OrangeText(
                                    text = updatable.joinToString("、") { it.shortName },
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OrangeButton(
                                text = "去官网",
                                minHeight = 36.dp,
                                onClick = { hub.openPackDownloadPage(updatable.first().id) },
                            )
                        }
                    }
                }
            }

            if (arrivedCount > 0) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    OrangeCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { hub.selectedTab = 2 },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeTag(text = "已适配", tone = OrangeTagTone.Success)
                            OrangeText(
                                text = "等待清单中有 $arrivedCount 个应用已收录",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            OrangeText(
                                text = "去打包",
                                fontSize = 13.sp,
                                color = colors.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            if (packs.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val installedCount = hub.installStatusById.values.count {
                            it.status != PackInstallStatus.NOT_INSTALLED
                        }
                        OrangeTag(text = "共 ${packs.size} 套", tone = OrangeTagTone.Neutral)
                        OrangeTag(text = "已装 $installedCount", tone = OrangeTagTone.Primary)
                        OrangeTag(text = "本机 ${hub.installedApps.size} 应用", tone = OrangeTagTone.Neutral)
                        val primaryName = hub.catalogData?.packById?.get(hub.activeRecipe.primaryStyleId)?.shortName
                            ?: hub.activeRecipe.primaryStyleId
                        OrangeTag(text = "主风格 · $primaryName", tone = OrangeTagTone.Success)
                    }
                }
            }

            items(packs, key = { it.id }) { pack ->
                PackGridCard(
                    hub = hub,
                    pack = pack,
                    onClick = { hub.pendingPackDetail = pack },
                )
            }
        }
    }

    hub.pendingPackDetail?.let { pack ->
        PackDetailSheet(hub = hub, pack = pack)
    }
}

@Composable
private fun PackGridCard(
    hub: HubState,
    pack: RemoteArtifactInfo,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val snap = hub.installStatusById[pack.id]
    val cov = hub.coverageByStyle[pack.styleId]
    val isPrimary = hub.activeRecipe.primaryStyleId == pack.styleId

    OrangeCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RemoteUrlImage(
                    url = pack.iconUrl,
                    contentDescription = pack.name,
                    maxPx = 128,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(11.dp)),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    OrangeText(
                        text = pack.shortName,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    OrangeText(
                        text = "v${pack.version}",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val covText = if (cov != null && cov.totalApps > 0) {
                    "覆盖 ${cov.percent}%"
                } else {
                    HubState.formatBytes(pack.apkSize)
                }
                OrangeText(text = covText, fontSize = 12.sp, color = colors.textSecondary)

                when {
                    isPrimary -> OrangeTag(text = "主风格", tone = OrangeTagTone.Success)
                    snap?.status == PackInstallStatus.UPDATE_AVAILABLE -> OrangeTag(text = "可更新", tone = OrangeTagTone.Warning)
                    snap?.status == PackInstallStatus.UP_TO_DATE -> OrangeTag(text = "已装", tone = OrangeTagTone.Primary)
                    else -> OrangeText(text = HubState.formatBytes(pack.apkSize), fontSize = 11.sp, color = colors.textTertiary)
                }
            }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val primaryBtnLabel = when (snap?.status) {
                        PackInstallStatus.UPDATE_AVAILABLE -> "浏览器更新"
                        PackInstallStatus.UP_TO_DATE -> if (isPrimary) "已设主" else "设为主"
                        else -> if (isPrimary) "已设主" else "设为主"
                    }
                    OrangeButton(
                        text = primaryBtnLabel,
                        style = if (isPrimary) {
                            OrangeButtonStyle.Secondary
                        } else {
                            OrangeButtonStyle.Primary
                        },
                        minHeight = 32.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            when (snap?.status) {
                                PackInstallStatus.UPDATE_AVAILABLE -> hub.openPackDownloadPage(pack.id)
                                else -> hub.setPrimaryStyle(pack.styleId)
                            }
                        },
                    )
                }
        }
    }
}

@Composable
private fun PackDetailSheet(
    hub: HubState,
    pack: RemoteArtifactInfo,
) {
    val colors = OrangeTheme.colors
    val snap = hub.installStatusById[pack.id]
    val cov = hub.coverageByStyle[pack.styleId]
    val isPrimary = hub.activeRecipe.primaryStyleId == pack.styleId

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.pendingPackDetail = null },
        title = pack.name,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RemoteUrlImage(
                    url = pack.iconUrl,
                    contentDescription = pack.name,
                    maxPx = 160,
                    modifier = Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OrangeText(text = pack.description, fontSize = 13.sp, color = colors.textSecondary)
                    val meta = buildList {
                        add("v${pack.version}")
                        add(HubState.formatBytes(pack.apkSize))
                        if (cov != null && cov.totalApps > 0) add("覆盖 ${cov.adaptedCount}/${cov.totalApps}")
                    }.joinToString(" · ")
                    OrangeText(text = meta, fontSize = 12.sp, color = colors.textTertiary)
                }
            }

            if (pack.showcaseUrl.isNotBlank()) {
                RemoteUrlImage(
                    url = pack.showcaseUrl,
                    contentDescription = pack.name,
                    contentScale = ContentScale.Crop,
                    maxPx = 640,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeButton(
                    text = if (isPrimary) "当前主风格" else "设为混搭主风格",
                    style = if (isPrimary) OrangeButtonStyle.Secondary else OrangeButtonStyle.Primary,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        hub.setPrimaryStyle(pack.styleId)
                        hub.pendingPackDetail = null
                    },
                )
                OrangeButton(
                    text = if (snap?.status == PackInstallStatus.UPDATE_AVAILABLE) "浏览器更新" else "下载整包",
                    style = OrangeButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = { hub.openPackDownloadPage(pack.id) },
                )
            }
            if (snap != null && snap.status != PackInstallStatus.NOT_INSTALLED) {
                OrangeButton(
                    text = "应用详情 / 卸载",
                    style = OrangeButtonStyle.Ghost,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { hub.installManager.openAppDetails(pack.packageName) },
                )
            }

            if (pack.releaseNotes.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OrangeText(text = "更新说明（${pack.date}）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    OrangeText(text = pack.releaseNotes, fontSize = 12.sp, color = colors.textSecondary)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
