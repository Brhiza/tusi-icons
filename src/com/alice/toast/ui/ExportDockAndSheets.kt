package com.alice.toast

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.glass.OrangeGlassLevel
import com.orange.glass.orangeGlass
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeLinearProgressIndicator
import com.orange.ui.OrangeSearchBar
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import java.util.Locale

/** Persistent floating glass export bar at the bottom of the single-canvas workbench. */
@Composable
internal fun ExportActionBar(
    state: ToastAppState,
    startSafePadding: Dp,
    endSafePadding: Dp,
    bottomSafePadding: Dp,
    onOpenSheet: () -> Unit,
    onQuickExport: () -> Unit,
    modifier: Modifier = Modifier,
    endHorizontalPadding: Dp = UiSpace.ScreenHorizontal,
) {
    val colors = OrangeTheme.colors
    val cardRadius = UiRadius.Card
    val shape = G2RoundedCornerShape(cardRadius)
    val preferred = state.preferredExportFormat
    val scopeLabel = if (state.preferredExportDeviceOnly) " · 仅本机" else " · 全量"
    val formatTitle = "${preferred.shortTitle(state.vivoCompat192)}$scopeLabel"
    val summary = state.exportSummary()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = startSafePadding + UiSpace.ScreenHorizontal,
                end = endSafePadding + endHorizontalPadding,
                bottom = bottomSafePadding + 10.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .orangeGlass(
                    level = OrangeGlassLevel.L2,
                    shape = shape,
                    cornerRadius = cardRadius,
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            if (state.exportBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OrangeText(
                        text = state.exportStatus,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    OrangeButton(
                        onClick = { state.cancelExport() },
                        style = OrangeButtonStyle.Destructive,
                        minHeight = UiHeight.ActionButton,
                        cornerRadius = UiRadius.Compact,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        OrangeText("取消", color = colors.destructive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OrangeLinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(G2RoundedCornerShape(UiRadius.Compact))
                            .clickable(onClick = onOpenSheet)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OrangeText(
                                text = formatTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(4.dp))
                            ToastChevronRightIcon(size = 14.dp, tint = colors.primary)
                        }
                        OrangeText(
                            text = if (state.hasPendingChanges) "有新改动 · $summary" else summary,
                            fontSize = 11.sp,
                            fontWeight = if (state.hasPendingChanges) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (state.hasPendingChanges) colors.primary else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OrangeButton(
                        onClick = onQuickExport,
                        style = OrangeButtonStyle.Primary,
                        minHeight = UiHeight.ActionButton,
                        cornerRadius = UiRadius.Compact,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        OrangeText(
                            text = if (preferred == ExportDialog.APK) {
                                if (state.hasPendingChanges) "安装生效" else "导出并安装"
                            } else {
                                if (state.hasPendingChanges) "导出生效" else "一键导出"
                            },
                            color = colors.onPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Inline icon picker bottom sheet: tap any icon to apply immediately without switching tabs. */
@Composable
internal fun QuickIconPickerSheet(state: ToastAppState) {
    val target = state.quickPickerTarget ?: return
    val colors = OrangeTheme.colors
    var query by remember(target.id) { mutableStateOf("") }
    val availableModes = state.availableLibraryModes
    var mode by remember(target.id, state.quickPickerInitialMode) {
        mutableStateOf(
            if (state.quickPickerInitialMode in availableModes) state.quickPickerInitialMode
            else LibraryMode.ORIGINAL,
        )
    }
    val debouncedQuery by produceState(initialValue = query, key1 = query) {
        if (query.isNotEmpty()) delay(150L)
        value = query
    }
    val q = debouncedQuery.trim().lowercase(Locale.ROOT)
    val labelLower = target.label.lowercase(Locale.ROOT)

    val icons by produceState<List<ToastIconEntry>>(
        initialValue = emptyList(),
        state.library,
        mode,
        q,
        state.favVersion,
    ) {
        value = withContext(Dispatchers.Default) {
            val raw = state.library.filter { icon ->
                state.inLibraryMode(icon, mode) && (q.isEmpty() || icon.keywords.contains(q))
            }
            val sorted = if (q.isNotEmpty()) raw.sortedBy { it.searchRank(q) } else raw
            if (mode != LibraryMode.SMARTISAN) sorted else {
                val seen = HashSet<String>()
                sorted.filter { seen.add(it.original) }
            }
        }
    }

    val suggested = remember(state.library, target.id, labelLower, mode, q) {
        if (q.isNotEmpty() || mode == LibraryMode.FAVORITES || labelLower.isEmpty()) emptyList()
        else state.library.asSequence()
            .filter { !it.officialOnly && (it.nameLower == labelLower || it.nameLower.contains(labelLower) || labelLower.contains(it.nameLower)) }
            .sortedBy { it.searchRank(labelLower) }
            .take(6)
            .toList()
    }

    fun pickIcon(icon: ToastIconEntry, forceOriginal: Boolean = false) {
        val key = if (forceOriginal && icon.original.isNotEmpty()) {
            "s/${icon.original}"
        } else {
            val series = if (mode == LibraryMode.GENERIC || state.enabledSeries.isEmpty()) null else {
                state.seriesIcons.entryFor(icon.id)?.takeIf { it.seriesId in state.enabledSeries }
            }
            if (series != null) "r/${series.targetId}" else "t/${icon.id}"
        }
        state.quickPickerTarget = null
        state.quickPickerInitialMode = LibraryMode.ORIGINAL
        state.saveChoice(key, targetOverride = target.id, successMessage = "已替换为「${icon.name}」")
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = {
            state.quickPickerTarget = null
            state.quickPickerInitialMode = LibraryMode.ORIGINAL
        },
        title = "为「${target.label}」选图",
    ) {
        OrangeSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = "搜索图标、分类或包名",
            useGlass = false,
        )
        Spacer(Modifier.height(4.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(availableModes, key = { it.name }) { m ->
                OrangeChip(
                    label = m.label,
                    selected = mode == m,
                    minHeight = UiHeight.ChipCompact,
                    onClick = { mode = m },
                )
            }
        }

        if (suggested.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            OrangeText("可能匹配", fontSize = 11.sp, color = colors.textSecondary, modifier = Modifier.padding(bottom = 6.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(suggested, key = { "sug_${it.id}" }) { icon ->
                    val sugSeries = if (mode == LibraryMode.GENERIC || state.enabledSeries.isEmpty()) null else {
                        state.seriesIcons.entryFor(icon.id)?.takeIf { it.seriesId in state.enabledSeries }
                    }
                    val sugKey = if (sugSeries != null) "r/${sugSeries.targetId}" else "t/${icon.id}"
                    Column(
                        modifier = Modifier
                            .width(66.dp)
                            .clip(G2RoundedCornerShape(UiRadius.Card))
                            .background(colors.primary.copy(alpha = 0.08f))
                            .clickable { pickIcon(icon) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ToastIconShowcaseBox(
                            state = state,
                            key = sugKey,
                            size = 44.dp,
                            iconSize = 38.dp,
                            cornerRadius = UiRadius.Inner,
                            plainBackground = null,
                        )
                        Spacer(Modifier.height(3.dp))
                        OrangeText(
                            text = icon.shortLabel,
                            fontSize = 10.sp,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        val useGlassWall = state.effectiveNeedsDarkPreview() &&
            !(mode == LibraryMode.SMARTISAN && !state.effectiveBackdrop().official && !state.effectiveGlobalTone().official)
        val lightText = useGlassWall && state.previewBackdropMode != PreviewBackdropMode.LIGHT
        val gridShape = G2RoundedCornerShape(UiRadius.Card)

        if (icons.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentAlignment = Alignment.Center,
            ) {
                OrangeText(
                    text = if (mode == LibraryMode.FAVORITES) "还没有收藏图标" else "没有找到匹配图标",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                )
            }
        } else {
            val gridBody: @Composable (Modifier) -> Unit = { mod ->
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 72.dp),
                    modifier = mod
                        .fillMaxWidth()
                        .orangeOverScroll(),
                    contentPadding = PaddingValues(horizontal = if (useGlassWall) 6.dp else 0.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(icons, key = { "pk_${mode}_${it.id}_${it.original}" }) { icon ->
                        val isOrig = state.isOriginalForMode(icon, mode)
                        val series = if (isOrig || mode == LibraryMode.GENERIC || state.enabledSeries.isEmpty()) null else {
                            state.seriesIcons.entryFor(icon.id)?.takeIf { it.seriesId in state.enabledSeries }
                        }
                        val key = when {
                            isOrig && icon.original.isNotEmpty() -> "s/${icon.original}"
                            series != null -> "r/${series.targetId}"
                            else -> "t/${icon.id}"
                        }
                        Column(
                            modifier = Modifier
                                .clip(G2RoundedCornerShape(UiRadius.Card))
                                .clickable { pickIcon(icon, forceOriginal = isOrig) }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ToastIconImage(
                                loader = state.iconLoader,
                                key = key,
                                tone = state.effectiveToneFor(key),
                                size = 46.dp,
                                backdrop = state.effectiveBackdropFor(key),
                            )
                            Spacer(Modifier.height(4.dp))
                            OrangeText(
                                text = icon.shortLabel,
                                fontSize = 10.sp,
                                color = if (lightText) Color.White else colors.textPrimary,
                                style = if (lightText) GlassWallpaperLabelStyle else androidx.compose.ui.text.TextStyle.Default,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            if (useGlassWall) {
                GlassShowcaseSurface(
                    state = state,
                    allowLiveWindow = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .clip(gridShape)
                        .border(1.dp, if (lightText) Color.White.copy(alpha = 0.12f) else colors.divider, gridShape),
                ) {
                    gridBody(Modifier)
                }
            } else {
                gridBody(Modifier.weight(1f, fill = false))
            }
        }
    }
}

/** Reverse picker sheet: assign any library icon directly to an installed app. */
@Composable
internal fun AssignToAppSheet(state: ToastAppState) {
    val target = state.assignIconTarget ?: return
    val communityTarget = state.assignCommunityTarget
    val colors = OrangeTheme.colors
    val prefer = Product.SMARTISAN && state.preferOriginals
    var query by remember(target.iconKey) { mutableStateOf("") }
    var pendingOnly by remember(target.iconKey) { mutableStateOf(false) }

    LaunchedEffect(target.iconKey) { state.ensureAppsLoaded() }

    val debouncedQuery by produceState(initialValue = query, key1 = query) {
        if (query.isNotEmpty()) delay(120L)
        value = query
    }
    val q = debouncedQuery.trim().lowercase(Locale.ROOT)
    val loaded = state.apps
    val apps by produceState<List<CustomUiApps.Entry>>(
        initialValue = emptyList(),
        loaded,
        state.choices,
        prefer,
        pendingOnly,
        q,
    ) {
        value = if (loaded == null) emptyList() else withContext(Dispatchers.Default) {
            loaded.entries.asSequence()
                .filter { !loaded.stale.contains(it.id) }
                .filter { app ->
                    val saved = app.id in state.choices
                    (!pendingOnly || app.needsAdaptation(saved, prefer)) &&
                        (q.isEmpty() || app.keywords.contains(q))
                }
                .sortedBy { app ->
                    val saved = app.id in state.choices
                    if (app.needsAdaptation(saved, prefer)) 0 else 1
                }
                .toList()
        }
    }
    val targetBackdrop = state.effectiveBackdropFor(target.iconKey)
    val targetTone = state.effectiveToneFor(target.iconKey)

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = {
            state.assignIconTarget = null
            state.assignCommunityTarget = null
        },
        title = "指派给本机应用",
    ) {
        OrangeCard(
            containerColor = colors.buttonGrayFill,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (communityTarget != null) {
                    CommunityBitmapImage(relPath = communityTarget.iconPath, size = 42.dp)
                } else {
                    ToastIconShowcaseBox(
                        state = state,
                        key = target.iconKey,
                        size = 44.dp,
                        iconSize = 38.dp,
                        cornerRadius = UiRadius.Inner,
                        tone = targetTone,
                        backdrop = targetBackdrop,
                        plainBackground = null,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    OrangeText(
                        text = target.iconLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    OrangeText(
                        text = "点选下方应用即可替换图标（待适配已置顶）",
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OrangeSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = "搜索应用名或包名",
            useGlass = false,
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OrangeChip(
                label = "全部",
                selected = !pendingOnly,
                minHeight = UiHeight.ChipCompact,
                onClick = { pendingOnly = false },
            )
            OrangeChip(
                label = "仅待适配",
                selected = pendingOnly,
                minHeight = UiHeight.ChipCompact,
                onClick = { pendingOnly = true },
            )
        }
        Spacer(Modifier.height(4.dp))

        when {
            state.appsLoading -> {
                Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    OrangeText("正在读取手机应用…", fontSize = 13.sp, color = colors.textSecondary)
                }
            }
            state.appsError != null -> {
                Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OrangeText(state.appsError.orEmpty(), fontSize = 13.sp, color = colors.textSecondary)
                        OrangeChip(label = "重新扫描", minHeight = 30.dp, onClick = { state.ensureAppsLoaded(force = true) })
                    }
                }
            }
            apps.isEmpty() -> {
                Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    OrangeText(
                        text = if (pendingOnly) "没有待适配应用" else "没有找到匹配应用",
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    items(apps, key = { it.id }) { app ->
                        val saved = app.id in state.choices
                        val currentKey = if (saved) state.choices[app.id] else app.key(prefer, state.enabledSeries)
                        val needs = app.needsAdaptation(saved, prefer)
                        OrangeCard(
                            contentPadding = UiSpace.CardPadding,
                            onClick = {
                                val community = state.assignCommunityTarget
                                state.assignIconTarget = null
                                state.assignCommunityTarget = null
                                if (community != null) {
                                    state.applyCommunityIconToApp(community, app)
                                } else {
                                    state.saveChoice(
                                        key = target.iconKey,
                                        targetOverride = app.id,
                                        successMessage = "已将「${target.iconLabel}」应用到「${app.label}」",
                                    )
                                }
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AppEntryIcon(
                                    state = state,
                                    app = app,
                                    key = currentKey,
                                    tone = state.effectiveToneFor(currentKey),
                                    plainSize = 38.dp,
                                    showcaseSize = 42.dp,
                                    showcaseCorner = UiRadius.Inner,
                                    showcaseIconSize = 34.dp,
                                )
                                OrangeText(
                                    text = app.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                when {
                                    currentKey == target.iconKey -> OrangeTag("当前", tone = OrangeTagTone.Primary)
                                    needs -> OrangeTag("待适配", tone = OrangeTagTone.Destructive)
                                    saved -> OrangeTag("已自选", tone = OrangeTagTone.Primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
