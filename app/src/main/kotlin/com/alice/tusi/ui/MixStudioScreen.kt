package com.alice.tusi.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.StudioBackdropPreset
import com.alice.tusi.studio.StudioToneConfig
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.preference.OrangeSwitchPreference
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeSlider
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import com.orange.ui.OrangeTopAppBar
import kotlin.math.roundToInt

private val MIX_TABS = listOf("本机应用", "系列与视觉", "全库与通用")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MixStudioScreen(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickLocalIcon: () -> Unit,
    onExportRecipe: (String) -> Unit,
    onImportRecipe: () -> Unit,
    onSaveSingleIcon: (String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    var subTab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var darkPreview by remember { mutableStateOf(false) }
    var onlyGeneric by remember { mutableStateOf(true) }
    var showNewRecipeDialog by remember { mutableStateOf(false) }
    var newRecipeName by remember { mutableStateOf("") }

    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe
    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin

    Column(modifier = Modifier.fillMaxSize()) {
        OrangeTopAppBar(
            title = "跨风格混搭",
            compact = true,
            applyStatusBarsPadding = false,
            actions = {
                OrangeButton(
                    text = "新建",
                    style = OrangeButtonStyle.Ghost,
                    minHeight = 32.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    onClick = { showNewRecipeDialog = true },
                )
                OrangeButton(
                    text = "导入",
                    style = OrangeButtonStyle.Ghost,
                    minHeight = 32.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    onClick = onImportRecipe,
                )
                OrangeButton(
                    text = "导出",
                    style = OrangeButtonStyle.Ghost,
                    minHeight = 32.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    onClick = { onExportRecipe("toast-recipe-${recipe.primaryStyleId}.json") },
                )
            },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = OrangeSpacing.CardHorizontalMargin),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Recipe switcher row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(hub.recipes, key = { it.id }) { item ->
                    OrangeChip(
                        label = item.name,
                        selected = item.id == recipe.id,
                        onClick = { hub.selectRecipe(item.id) },
                    )
                }
            }

            // Segmented sub-tabs
            OrangeSegmentedTabRow(
                tabs = MIX_TABS,
                selectedIndex = subTab,
                onTabSelected = { subTab = it },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(8.dp))

        if (catalog == null || mapping == null) {
            OrangeEmptyState(
                title = "尚未加载云端图库",
                description = "联网同步一次即可浏览 12 套风格与 7,000+ 图标",
                actionText = "立即同步",
                onAction = { hub.refreshAll(forceRemote = true) },
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            return@Column
        }

        when (subTab) {
            0 -> {
                val filtered = remember(hub.installedApps, search) {
                    val q = search.trim()
                    if (q.isEmpty()) hub.installedApps
                    else hub.installedApps.filter {
                        it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().orangeOverScroll(),
                    contentPadding = PaddingValues(
                        start = startPad,
                        end = endPad,
                        top = 4.dp,
                        bottom = contentPadding.calculateBottomPadding() + 18.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OrangeTextField(
                                value = search,
                                onValueChange = { search = it },
                                placeholder = "搜索应用名或包名",
                                modifier = Modifier.weight(1f),
                            )
                            OrangeChip(
                                label = if (darkPreview) "深底" else "浅底",
                                selected = darkPreview,
                                onClick = { darkPreview = !darkPreview },
                            )
                        }
                    }

                    // Quick 6-icon live strip preview
                    item {
                        val previewApps = filtered.take(6)
                        if (previewApps.isNotEmpty()) {
                            val bg = if (darkPreview) Color(0xFF171A1F) else colors.buttonGrayFill.copy(alpha = 0.5f)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(bg)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                previewApps.forEach { app ->
                                    val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                                    when (src) {
                                        is ResolvedIconSource.RemoteAsset -> HybridIconImage(
                                            assetStore = hub.assetStore,
                                            styleId = src.key.styleId,
                                            iconId = src.key.iconId,
                                            kind = src.key.kind,
                                            size = 42.dp,
                                            fallbackText = app.label,
                                            darkPlate = darkPreview,
                                        )
                                        is ResolvedIconSource.LocalFile -> LocalCustomIconImage(hub.studioRepo, src.fileName, 42.dp)
                                        else -> SystemAppIconImage(app.packageName, 42.dp)
                                    }
                                }
                            }
                        }
                    }

                    items(filtered, key = { it.flatComponent }) { app ->
                        val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
                        val hasOverride = recipe.overrides.containsKey(app.flatComponent)
                        OrangeCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { hub.pendingCompareApp = app },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                when (src) {
                                    is ResolvedIconSource.RemoteAsset -> HybridIconImage(
                                        assetStore = hub.assetStore,
                                        styleId = src.key.styleId,
                                        iconId = src.key.iconId,
                                        kind = src.key.kind,
                                        size = 44.dp,
                                        fallbackText = app.label,
                                        darkPlate = darkPreview,
                                    )
                                    is ResolvedIconSource.LocalFile -> LocalCustomIconImage(hub.studioRepo, src.fileName, 44.dp)
                                    else -> SystemAppIconImage(app.packageName, 44.dp)
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    OrangeText(
                                        text = app.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = when (src) {
                                        is ResolvedIconSource.RemoteAsset -> {
                                            val styleName = catalog.packById[src.key.styleId]?.shortName ?: src.key.styleId
                                            if (src.key.kind == IconAssetKind.SERIES) "$styleName · 系列" else styleName
                                        }
                                        is ResolvedIconSource.LocalFile -> "自定义图片"
                                        ResolvedIconSource.KeepOriginal -> "保留原标"
                                        ResolvedIconSource.Unadapted -> if (recipe.unadaptedMask) "未适配（底板包裹）" else "未适配"
                                    }
                                    OrangeText(text = sub, fontSize = 12.sp, color = colors.textSecondary)
                                }
                                if (hasOverride) {
                                    OrangeTag(text = "已混搭", tone = OrangeTagTone.Primary)
                                } else if (src is ResolvedIconSource.Unadapted) {
                                    OrangeTag(text = "未适配", tone = OrangeTagTone.Warning)
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(
                            start = startPad,
                            end = endPad,
                            top = 4.dp,
                            bottom = contentPadding.calculateBottomPadding() + 18.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OrangeCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeText(text = "主风格", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                catalog.packs.forEach { p ->
                                    OrangeChip(
                                        label = p.shortName,
                                        selected = recipe.primaryStyleId == p.id,
                                        onClick = { hub.setPrimaryStyle(p.id) },
                                    )
                                }
                            }
                        }
                    }

                    OrangeCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeText(text = "13 大品牌系列", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                catalog.seriesGroups.forEach { g ->
                                    OrangeChip(
                                        label = "${g.name} (${g.count})",
                                        selected = g.id in recipe.enabledSeries,
                                        onClick = { hub.toggleSeriesGroup(g.id) },
                                    )
                                }
                            }
                            OrangeSwitchPreference(
                                title = "地区系列字铭牌",
                                summary = "省移动等共享主图并叠加角标",
                                checked = recipe.enableRegionBadge,
                                onCheckedChange = { checked ->
                                    hub.updateActiveRecipe { it.copy(enableRegionBadge = checked) }
                                },
                            )
                            OrangeSwitchPreference(
                                title = "未适配应用底板包裹",
                                summary = "打包自选 APK 时自动统一外观",
                                checked = recipe.unadaptedMask,
                                onCheckedChange = { checked ->
                                    hub.updateActiveRecipe { it.copy(unadaptedMask = checked) }
                                },
                            )
                        }
                    }

                    OrangeCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeText(text = "统一底板", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StudioBackdropPreset.entries.forEach { preset ->
                                    OrangeChip(
                                        label = preset.label,
                                        selected = recipe.backdrop.preset == preset,
                                        onClick = {
                                            hub.updateBackdrop(recipe.backdrop.copy(preset = preset))
                                        },
                                    )
                                }
                            }
                            if (recipe.backdrop.isEnabled) {
                                OrangeText(
                                    text = "前景比例 ${recipe.backdrop.foregroundScalePercent}%",
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                )
                                OrangeSlider(
                                    value = recipe.backdrop.foregroundScalePercent.toFloat(),
                                    valueRange = 55f..100f,
                                    onValueChange = {
                                        hub.updateBackdrop(recipe.backdrop.copy(foregroundScalePercent = it.roundToInt()))
                                    },
                                )
                            }
                        }
                    }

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
                                OrangeText(text = "全局微调", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                OrangeButton(
                                    text = "重置",
                                    style = OrangeButtonStyle.Ghost,
                                    minHeight = 28.dp,
                                    onClick = { hub.updateTone(StudioToneConfig()) },
                                )
                            }
                            OrangeText("缩放 ${recipe.tone.scalePercent}%", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(
                                value = recipe.tone.scalePercent.toFloat(),
                                valueRange = 70f..120f,
                                onValueChange = { hub.updateTone(recipe.tone.copy(scalePercent = it.roundToInt())) },
                            )
                            OrangeText("亮度 ${recipe.tone.brightness}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(
                                value = recipe.tone.brightness.toFloat(),
                                valueRange = -40f..40f,
                                bipolarCenter = 0f,
                                onValueChange = { hub.updateTone(recipe.tone.copy(brightness = it.roundToInt())) },
                            )
                            OrangeText("饱和度 ${recipe.tone.saturation}%", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(
                                value = recipe.tone.saturation.toFloat(),
                                valueRange = 0f..160f,
                                onValueChange = { hub.updateTone(recipe.tone.copy(saturation = it.roundToInt())) },
                            )
                            OrangeText("冷暖 ${recipe.tone.warmth}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(
                                value = recipe.tone.warmth.toFloat(),
                                valueRange = -30f..30f,
                                bipolarCenter = 0f,
                                onValueChange = { hub.updateTone(recipe.tone.copy(warmth = it.roundToInt())) },
                            )
                        }
                    }

                    if (hub.recipes.size > 1) {
                        OrangeButton(
                            text = "删除当前方案「${recipe.name}」",
                            style = OrangeButtonStyle.Ghost,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { hub.deleteRecipe(recipe.id) },
                        )
                    }
                }
            }

            2 -> {
                val primaryBit = catalog.packBitIndex(recipe.primaryStyleId)
                val displayed = remember(catalog, onlyGeneric, search, recipe.primaryStyleId) {
                    val q = search.trim()
                    catalog.items.filter { item ->
                        (!onlyGeneric || item.isGeneric) &&
                            item.hasMainIn(primaryBit) &&
                            (q.isEmpty() || item.name.contains(q, ignoreCase = true) ||
                                item.id.contains(q, ignoreCase = true) ||
                                item.aliases.any { it.contains(q, ignoreCase = true) })
                    }.take(180)
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = OrangeSpacing.CardHorizontalMargin),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrangeTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = "搜索图标名称或别名",
                            modifier = Modifier.weight(1f),
                        )
                        OrangeChip(
                            label = if (onlyGeneric) "通用 ${catalog.genericItems.size}" else "全部",
                            selected = onlyGeneric,
                            onClick = { onlyGeneric = !onlyGeneric },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 76.dp),
                        modifier = Modifier.fillMaxSize().orangeOverScroll(),
                        contentPadding = PaddingValues(
                            start = startPad,
                            end = endPad,
                            top = 4.dp,
                            bottom = contentPadding.calculateBottomPadding() + 18.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(displayed, key = { it.id }) { item ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        hub.pendingSingleExportIcon = Triple(recipe.primaryStyleId, item.id, IconAssetKind.MAIN)
                                        onSaveSingleIcon("${recipe.primaryStyleId}_${item.id}.png")
                                    }
                                    .padding(4.dp),
                            ) {
                                HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = recipe.primaryStyleId,
                                    iconId = item.id,
                                    size = 52.dp,
                                    fallbackText = item.name,
                                )
                                OrangeText(
                                    text = item.name,
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    hub.pendingCompareApp?.let { app ->
        CrossStyleCompareSheet(
            hub = hub,
            app = app,
            onPickLocalIcon = {
                hub.pendingLocalIconTarget = app
                hub.pendingCompareApp = null
                onPickLocalIcon()
            },
        )
    }

    OrangeDialog(
        visible = showNewRecipeDialog,
        onDismissRequest = { showNewRecipeDialog = false },
        title = "新建混搭方案",
        confirmText = "创建",
        dismissText = "取消",
        onConfirm = {
            hub.createRecipe(newRecipeName.ifBlank { "方案 ${hub.recipes.size + 1}" }, copyCurrent = true)
            newRecipeName = ""
            showNewRecipeDialog = false
        },
        content = {
            OrangeTextField(
                value = newRecipeName,
                onValueChange = { newRecipeName = it },
                placeholder = "例如：工作日拟物、夜间玻璃",
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CrossStyleCompareSheet(
    hub: HubState,
    app: InstalledAppEntry,
    onPickLocalIcon: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val catalog = hub.catalogData ?: return
    val mapping = hub.mappingBundle ?: return
    val drawableId = mapping.resolveDrawable(app.flatComponent, app.packageName)
    val item = drawableId?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { hub.pendingCompareApp = null },
        title = app.label,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OrangeText(text = app.packageName, fontSize = 12.sp, color = colors.textTertiary)

            if (item != null) {
                OrangeText(text = "点选任意风格替换", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    catalog.packs.forEach { p ->
                        val hasMain = item.hasMainIn(p.bitIndex)
                        if (hasMain) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        hub.setAppOverride(
                                            app.flatComponent,
                                            IconOverride.StyleIcon(p.id, item.id, useSeries = false),
                                        )
                                        hub.pendingCompareApp = null
                                    }
                                    .padding(4.dp),
                            ) {
                                HybridIconImage(
                                    assetStore = hub.assetStore,
                                    styleId = p.id,
                                    iconId = item.id,
                                    size = 50.dp,
                                    fallbackText = p.shortName,
                                    darkPlate = p.needsDarkBg,
                                )
                                OrangeText(text = p.shortName, fontSize = 11.sp, color = colors.textSecondary)
                            }
                            if (item.series != null && item.hasSeriesIn(p.bitIndex)) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            hub.setAppOverride(
                                                app.flatComponent,
                                                IconOverride.StyleIcon(p.id, item.id, useSeries = true),
                                            )
                                            hub.pendingCompareApp = null
                                        }
                                        .padding(4.dp),
                                ) {
                                    HybridIconImage(
                                        assetStore = hub.assetStore,
                                        styleId = p.id,
                                        iconId = item.series.stem,
                                        kind = IconAssetKind.SERIES,
                                        size = 50.dp,
                                        fallbackText = p.shortName,
                                        darkPlate = p.needsDarkBg,
                                    )
                                    OrangeText(text = "${p.shortName}·系", fontSize = 11.sp, color = colors.textSecondary)
                                }
                            }
                        }
                    }
                }
            } else {
                OrangeText(text = "官方库暂未收录，可选择本地图片或去「我的 → 统一反馈」提交。", fontSize = 13.sp, color = colors.textSecondary)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeButton(
                    text = "选本地图片",
                    style = OrangeButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onPickLocalIcon,
                )
                OrangeButton(
                    text = "保留原标",
                    style = OrangeButtonStyle.Ghost,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        hub.setAppOverride(app.flatComponent, IconOverride.KeepOriginal)
                        hub.pendingCompareApp = null
                    },
                )
            }
            if (hub.activeRecipe.overrides.containsKey(app.flatComponent)) {
                OrangeButton(
                    text = "恢复跟随主风格",
                    style = OrangeButtonStyle.Ghost,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        hub.setAppOverride(app.flatComponent, null)
                        hub.pendingCompareApp = null
                    },
                )
            }
        }
    }
}
