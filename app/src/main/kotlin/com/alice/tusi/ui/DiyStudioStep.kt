package com.alice.tusi.ui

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
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.DIY_LOOK_PRESETS
import com.alice.tusi.studio.DIY_SWATCH_COLORS
import com.alice.tusi.studio.DiyPresetCategory
import com.alice.tusi.studio.HARMONY_SWATCH_DOTS
import com.alice.tusi.studio.PlateVisualCategory
import com.alice.tusi.studio.StudioAssetsStore
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioBackdropPreset
import com.alice.tusi.studio.StudioColorHarmony
import com.alice.tusi.studio.StudioFgEffect
import com.alice.tusi.studio.StudioPlateOverlay
import com.alice.tusi.studio.StudioPlateShape
import com.alice.tusi.studio.StudioToneConfig
import com.alice.tusi.studio.generateRandomLook
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeSpacing
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.preference.OrangePreferenceCategory
import com.orange.preference.OrangePreferenceDivider
import com.orange.preference.OrangeSwitchPreference
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeSlider
import com.orange.ui.OrangeText
import kotlin.math.roundToInt

private val DIY_TABS = listOf("预设", "底板", "调色", "光效")
private val PLATE_MODES = listOf("实拍材质 53", "程序底板")

private enum class DiyStageMode(val label: String) {
    LIGHT("浅底"),
    DARK("深底"),
    WALLPAPER("壁纸"),
    SPLIT("分屏"),
}

private val WALLPAPER_STAGE_BRUSH = Brush.linearGradient(
    colors = listOf(Color(0xFF1F3B5C), Color(0xFF4B3869), Color(0xFF9E5A5E)),
)
private val LIGHT_STAGE_BRUSH = Brush.linearGradient(
    colors = listOf(Color(0xFFF6F7FA), Color(0xFFECEFF4)),
)
private val DARK_STAGE_BRUSH = Brush.linearGradient(
    colors = listOf(Color(0xFF13161C), Color(0xFF1E222B)),
)

private data class DiyPreviewEntry(
    val label: String,
    val styleId: String?,
    val iconId: String?,
    val kind: IconAssetKind,
    val localFile: String?,
    val brandHex: String?,
    val regionBadge: String?,
)

/**
 * Step 3: Pinned live preview stage + full visual 3-column thumbnail pickers for
 * presets, 53 real WebP texture backplates (+ custom upload), 12 procedural plates,
 * 10 color harmonies with 3-dot palette swatches, 13 optical overlays, and 8 foreground crafts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiyStudioStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onPickBackdropImage: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe

    var stageMode by remember { mutableStateOf(DiyStageMode.LIGHT) }
    var compareOriginal by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) }
    var presetCat by remember { mutableStateOf(DiyPresetCategory.ALL) }
    var plateMode by remember {
        mutableIntStateOf(if (recipe.backdrop.preset == StudioBackdropPreset.IMAGE_PLATE || recipe.backdrop.preset == StudioBackdropPreset.NONE) 0 else 1)
    }
    var plateCat by remember { mutableStateOf(PlateVisualCategory.RECOMMENDED) }

    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val targetPreviewCount = if (useTwoPane) 12 else 10
    val previewCols = if (useTwoPane) 4 else 5
    val stageIconSize = if (useTwoPane) 46.dp else 40.dp

    val previewEntries = remember(hub.installedApps, recipe, catalog, mapping, targetPreviewCount) {
        if (catalog == null || mapping == null) {
            emptyList()
        } else {
            val fromApps = hub.installedApps.mapNotNull { app ->
                when (val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)) {
                    is ResolvedIconSource.RemoteAsset -> DiyPreviewEntry(
                        label = app.label,
                        styleId = src.key.styleId,
                        iconId = src.key.iconId,
                        kind = src.key.kind,
                        localFile = null,
                        brandHex = src.brandHex,
                        regionBadge = src.regionBadge,
                    )
                    is ResolvedIconSource.LocalFile -> DiyPreviewEntry(
                        label = app.label,
                        styleId = null,
                        iconId = null,
                        kind = IconAssetKind.MAIN,
                        localFile = src.fileName,
                        brandHex = src.brandHex,
                        regionBadge = src.regionBadge,
                    )
                    else -> null
                }
            }.distinctBy { "${it.styleId}:${it.iconId}:${it.localFile}" }.take(targetPreviewCount)

            if (fromApps.size >= targetPreviewCount) fromApps
            else {
                val used = fromApps.mapNotNull { it.iconId }.toSet()
                val primaryBit = catalog.packBitIndex(recipe.primaryStyleId)
                val extras = catalog.items.asSequence()
                    .filter { !it.isGeneric && it.hasMainIn(primaryBit) && it.id !in used }
                    .take(targetPreviewCount - fromApps.size)
                    .map { item ->
                        DiyPreviewEntry(
                            label = item.name,
                            styleId = recipe.primaryStyleId,
                            iconId = item.id,
                            kind = IconAssetKind.MAIN,
                            localFile = null,
                            brandHex = mapping.brandColors[item.id],
                            regionBadge = null,
                        )
                    }.toList()
                fromApps + extras
            }
        }
    }

    val effectiveTone = if (compareOriginal) StudioToneConfig() else recipe.tone
    val effectiveBackdrop = if (compareOriginal) StudioBackdropConfig() else recipe.backdrop
    val sampleEntry = previewEntries.firstOrNull()

    val previewStageCard: @Composable () -> Unit = {
        OrangeCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(DiyStageMode.entries) { m ->
                            OrangeChip(label = m.label, selected = stageMode == m, minHeight = 28.dp, onClick = { stageMode = m })
                        }
                    }
                    OrangeChip(
                        label = if (compareOriginal) "看效果" else "对比",
                        selected = compareOriginal,
                        minHeight = 28.dp,
                        onClick = { compareOriginal = !compareOriginal },
                    )
                    if (!recipe.tone.isIdentity || recipe.backdrop.hasVisualEffect) {
                        OrangeChip(
                            label = "重置",
                            minHeight = 28.dp,
                            onClick = {
                                compareOriginal = false
                                hub.updateActiveRecipe { it.copy(tone = StudioToneConfig(), backdrop = StudioBackdropConfig()) }
                            },
                        )
                    }
                }

                val shape = G2RoundedCornerShape(14.dp)
                if (stageMode == DiyStageMode.SPLIT) {
                    val leftList = previewEntries.take(if (useTwoPane) 6 else 4)
                    val rightList = previewEntries.drop(leftList.size).take(leftList.size).ifEmpty { leftList }
                    Row(modifier = Modifier.fillMaxWidth().clip(shape).border(0.5.dp, colors.divider, shape)) {
                        Column(
                            modifier = Modifier.weight(1f).background(LIGHT_STAGE_BRUSH).padding(horizontal = 6.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            leftList.chunked(2).forEach { row ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    row.forEach { e -> DiyPreviewCell(hub, e, effectiveTone, effectiveBackdrop, darkText = true, iconSize = stageIconSize, modifier = Modifier.weight(1f)) }
                                    repeat((2 - row.size).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
                                }
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f).background(DARK_STAGE_BRUSH).padding(horizontal = 6.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rightList.chunked(2).forEach { row ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    row.forEach { e -> DiyPreviewCell(hub, e, effectiveTone, effectiveBackdrop, darkText = false, iconSize = stageIconSize, modifier = Modifier.weight(1f)) }
                                    repeat((2 - row.size).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                } else {
                    val brush = when (stageMode) {
                        DiyStageMode.LIGHT -> LIGHT_STAGE_BRUSH
                        DiyStageMode.DARK -> DARK_STAGE_BRUSH
                        DiyStageMode.WALLPAPER -> WALLPAPER_STAGE_BRUSH
                        DiyStageMode.SPLIT -> LIGHT_STAGE_BRUSH
                    }
                    val darkText = stageMode == DiyStageMode.LIGHT
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(shape).background(brush).padding(horizontal = 6.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        previewEntries.chunked(previewCols).forEach { row ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                row.forEach { e -> DiyPreviewCell(hub, e, effectiveTone, effectiveBackdrop, darkText = darkText, iconSize = stageIconSize, modifier = Modifier.weight(1f)) }
                                repeat((previewCols - row.size).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }

    val controlsPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OrangeSegmentedTabRow(
                tabs = DIY_TABS,
                selectedIndex = activeTab,
                onTabSelected = { activeTab = it },
                accentSelected = true,
                height = 36.dp,
                cornerRadius = 11.dp,
                modifier = Modifier.fillMaxWidth(),
            )

            when (activeTab) {
                0 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(DiyPresetCategory.entries) { cat ->
                                OrangeChip(label = cat.label, selected = presetCat == cat, minHeight = 28.dp, onClick = { presetCat = cat })
                            }
                        }
                        OrangeButton(
                            text = "随机灵感",
                            style = OrangeButtonStyle.Secondary,
                            minHeight = 28.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            onClick = {
                                compareOriginal = false
                                val look = generateRandomLook()
                                if (look.preferDarkStage && stageMode == DiyStageMode.LIGHT) stageMode = DiyStageMode.DARK
                                hub.updateActiveRecipe { it.copy(tone = look.tone, backdrop = look.backdrop) }
                                hub.toast("已切换「${look.name}」")
                            },
                        )
                    }
                    val shownPresets = remember(presetCat) {
                        if (presetCat == DiyPresetCategory.ALL) DIY_LOOK_PRESETS
                        else DIY_LOOK_PRESETS.filter { it.category == presetCat }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        shownPresets.chunked(3).forEach { row ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { preset ->
                                    val isCurrent = recipe.tone == preset.tone && recipe.backdrop == preset.backdrop
                                    VisualMiniCard(
                                        label = preset.name,
                                        selected = isCurrent,
                                        darkStage = preset.preferDarkStage,
                                        onClick = {
                                            compareOriginal = false
                                            if (preset.preferDarkStage && stageMode == DiyStageMode.LIGHT) stageMode = DiyStageMode.DARK
                                            else if (!preset.preferDarkStage && preset.id == "default") stageMode = DiyStageMode.LIGHT
                                            hub.updateActiveRecipe { it.copy(tone = preset.tone, backdrop = preset.backdrop) }
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        if (sampleEntry != null) {
                                            TransformedPreviewIcon(
                                                assetStore = hub.assetStore,
                                                studioRepo = hub.studioRepo,
                                                styleId = sampleEntry.styleId,
                                                iconId = sampleEntry.iconId,
                                                kind = sampleEntry.kind,
                                                localFileName = sampleEntry.localFile,
                                                tone = preset.tone,
                                                backdrop = preset.backdrop,
                                                brandHex = sampleEntry.brandHex,
                                                size = 44.dp,
                                                outputSize = 96,
                                                fallbackText = preset.name,
                                            )
                                        }
                                    }
                                }
                                repeat((3 - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                1 -> {
                    OrangeSegmentedTabRow(
                        tabs = PLATE_MODES,
                        selectedIndex = plateMode,
                        onTabSelected = { plateMode = it },
                        accentSelected = true,
                        height = 32.dp,
                        cornerRadius = 10.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (plateMode == 0) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(PlateVisualCategory.entries) { cat ->
                                OrangeChip(label = cat.label, selected = plateCat == cat, minHeight = 28.dp, onClick = { plateCat = cat })
                            }
                        }
                        val plates = remember(plateCat) { StudioAssetsStore.platesForCategory(plateCat) }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            plates.chunked(3).forEach { row ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { spec ->
                                        val isSel = recipe.backdrop.preset == StudioBackdropPreset.IMAGE_PLATE && recipe.backdrop.plateAssetId == spec.id
                                        VisualMiniCard(
                                            label = spec.label,
                                            selected = isSel,
                                            darkStage = spec.defaultDark,
                                            onClick = {
                                                compareOriginal = false
                                                if (spec.defaultDark && stageMode == DiyStageMode.LIGHT) stageMode = DiyStageMode.DARK
                                                hub.updateBackdrop(
                                                    recipe.backdrop.copy(
                                                        preset = StudioBackdropPreset.IMAGE_PLATE,
                                                        plateAssetId = spec.id,
                                                        foregroundScalePercent = recipe.backdrop.foregroundScalePercent.coerceAtMost(76),
                                                    ),
                                                )
                                            },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            BuiltinPlateThumbImage(spec.id, spec.label, size = 44.dp)
                                        }
                                    }
                                    repeat((3 - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            hub.customBackdropIds.forEachIndexed { idx, cid ->
                                OrangeChip(
                                    label = "自定义 ${idx + 1}",
                                    selected = recipe.backdrop.preset == StudioBackdropPreset.IMAGE_PLATE && recipe.backdrop.plateAssetId == cid,
                                    minHeight = 30.dp,
                                    onClick = {
                                        hub.updateBackdrop(recipe.backdrop.copy(preset = StudioBackdropPreset.IMAGE_PLATE, plateAssetId = cid))
                                    },
                                )
                            }
                            OrangeChip(label = "+ 上传底板", minHeight = 30.dp, onClick = onPickBackdropImage)
                            if (recipe.backdrop.isEnabled) {
                                OrangeChip(
                                    label = "关闭底板",
                                    minHeight = 30.dp,
                                    onClick = { hub.updateBackdrop(recipe.backdrop.copy(preset = StudioBackdropPreset.NONE, plateAssetId = "")) },
                                )
                            }
                        }
                    } else {
                        val procedural = remember { StudioBackdropPreset.entries.filter { it != StudioBackdropPreset.IMAGE_PLATE } }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            procedural.chunked(3).forEach { row ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { preset ->
                                        val isSel = recipe.backdrop.preset == preset
                                        val previewBd = recipe.backdrop.copy(preset = preset)
                                        val isDark = preset in setOf(
                                            StudioBackdropPreset.DARK_CHARCOAL,
                                            StudioBackdropPreset.OBSIDIAN_GOLD,
                                            StudioBackdropPreset.KEYCAP,
                                            StudioBackdropPreset.OUTLINE_NEON,
                                            StudioBackdropPreset.LIQUID_GLASS,
                                            StudioBackdropPreset.GRADIENT_AURORA,
                                        )
                                        VisualMiniCard(
                                            label = preset.label,
                                            selected = isSel,
                                            darkStage = isDark,
                                            onClick = {
                                                compareOriginal = false
                                                hub.updateBackdrop(recipe.backdrop.copy(preset = preset))
                                            },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            if (sampleEntry != null) {
                                                TransformedPreviewIcon(
                                                    assetStore = hub.assetStore,
                                                    studioRepo = hub.studioRepo,
                                                    styleId = sampleEntry.styleId,
                                                    iconId = sampleEntry.iconId,
                                                    kind = sampleEntry.kind,
                                                    localFileName = sampleEntry.localFile,
                                                    tone = StudioToneConfig(),
                                                    backdrop = previewBd,
                                                    brandHex = sampleEntry.brandHex,
                                                    size = 42.dp,
                                                    outputSize = 96,
                                                    fallbackText = preset.label,
                                                )
                                            }
                                        }
                                    }
                                    repeat((3 - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                        if (recipe.backdrop.preset == StudioBackdropPreset.CUSTOM_COLOR) {
                            OrangePreferenceCategory(title = "自定义底色") {
                                ColorSwatchRow(
                                    selected = recipe.backdrop.customColorArgb,
                                    onSelect = { c -> hub.updateBackdrop(recipe.backdrop.copy(customColorArgb = c)) },
                                )
                            }
                        }
                    }

                    OrangePreferenceCategory(title = "形状与比例") {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            StudioPlateShape.entries.forEach { shape ->
                                OrangeChip(
                                    label = shape.label,
                                    selected = recipe.backdrop.shape == shape,
                                    minHeight = 30.dp,
                                    onClick = { hub.updateBackdrop(recipe.backdrop.copy(shape = shape)) },
                                )
                            }
                        }
                        OrangePreferenceDivider()
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            OrangeText("圆角 ${recipe.backdrop.cornerPercent}%", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.backdrop.cornerPercent.toFloat(), valueRange = 8f..50f, onValueChange = { hub.updateBackdrop(recipe.backdrop.copy(cornerPercent = it.roundToInt())) })
                            OrangeText("前景比例 ${recipe.backdrop.foregroundScalePercent}%", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.backdrop.foregroundScalePercent.toFloat(), valueRange = 55f..100f, onValueChange = { hub.updateBackdrop(recipe.backdrop.copy(foregroundScalePercent = it.roundToInt())) })
                        }
                    }
                }
                2 -> {
                    // Visual 3-column Color Harmony grid with 3-dot palette swatches
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioColorHarmony.entries.chunked(3).forEach { row ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { h ->
                                    val isSel = recipe.tone.harmony == h
                                    val dots = HARMONY_SWATCH_DOTS[h].orEmpty()
                                    val dark = h in setOf(StudioColorHarmony.NOTHING_RED, StudioColorHarmony.VAPOR, StudioColorHarmony.CYBER)
                                    VisualMiniCard(
                                        label = h.label,
                                        selected = isSel,
                                        darkStage = dark,
                                        swatchDots = dots,
                                        onClick = { hub.updateTone(recipe.tone.copy(harmony = h)) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        if (sampleEntry != null) {
                                            TransformedPreviewIcon(
                                                assetStore = hub.assetStore,
                                                studioRepo = hub.studioRepo,
                                                styleId = sampleEntry.styleId,
                                                iconId = sampleEntry.iconId,
                                                kind = sampleEntry.kind,
                                                localFileName = sampleEntry.localFile,
                                                tone = StudioToneConfig(harmony = h, harmonyStrength = if (h == StudioColorHarmony.NONE) 0 else 76),
                                                backdrop = StudioBackdropConfig(),
                                                brandHex = sampleEntry.brandHex,
                                                size = 40.dp,
                                                outputSize = 96,
                                                fallbackText = h.label,
                                            )
                                        }
                                    }
                                }
                                repeat((3 - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (recipe.tone.harmony != StudioColorHarmony.NONE) {
                        OrangePreferenceCategory(title = "滤镜强度") {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                                OrangeText("${recipe.tone.harmonyStrength}%", fontSize = 12.sp, color = colors.textSecondary)
                                OrangeSlider(value = recipe.tone.harmonyStrength.toFloat(), valueRange = 0f..100f, onValueChange = { hub.updateTone(recipe.tone.copy(harmonyStrength = it.roundToInt())) })
                            }
                        }
                    }
                    OrangePreferenceCategory(title = "基础调色与尺寸") {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                OrangeText("缩放 ${recipe.tone.scalePercent}%", fontSize = 12.sp, color = colors.textSecondary)
                                OrangeButton(
                                    text = "重置调色",
                                    style = OrangeButtonStyle.Ghost,
                                    minHeight = 26.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    onClick = {
                                        hub.updateTone(recipe.tone.copy(scalePercent = 100, brightness = 0, contrast = 0, saturation = 100, warmth = 0, hueShift = 0, harmony = StudioColorHarmony.NONE))
                                    },
                                )
                            }
                            OrangeSlider(value = recipe.tone.scalePercent.toFloat(), valueRange = 70f..120f, onValueChange = { hub.updateTone(recipe.tone.copy(scalePercent = it.roundToInt())) })
                            OrangeText("亮度 ${recipe.tone.brightness}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.brightness.toFloat(), valueRange = -40f..40f, bipolarCenter = 0f, onValueChange = { hub.updateTone(recipe.tone.copy(brightness = it.roundToInt())) })
                            OrangeText("对比度 ${recipe.tone.contrast}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.contrast.toFloat(), valueRange = -30f..30f, bipolarCenter = 0f, onValueChange = { hub.updateTone(recipe.tone.copy(contrast = it.roundToInt())) })
                            OrangeText("饱和度 ${recipe.tone.saturation}%", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.saturation.toFloat(), valueRange = 0f..160f, onValueChange = { hub.updateTone(recipe.tone.copy(saturation = it.roundToInt())) })
                            OrangeText("冷暖 ${recipe.tone.warmth}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.warmth.toFloat(), valueRange = -30f..30f, bipolarCenter = 0f, onValueChange = { hub.updateTone(recipe.tone.copy(warmth = it.roundToInt())) })
                            OrangeText("色相偏移 ${recipe.tone.hueShift}°", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.hueShift.toFloat(), valueRange = -180f..180f, bipolarCenter = 0f, onValueChange = { hub.updateTone(recipe.tone.copy(hueShift = it.roundToInt())) })
                        }
                    }
                }
                else -> {
                    // Visual 3-column Real Optical Overlays (10 migrated WebPs + 2 procedural + none)
                    OrangeText("光学上层（12 款）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary, modifier = Modifier.padding(start = 2.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioPlateOverlay.entries.chunked(3).forEach { row ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { ov ->
                                    val isSel = recipe.backdrop.overlay == ov
                                    val previewBd = recipe.backdrop.copy(
                                        overlay = ov,
                                        overlayStrength = if (ov == StudioPlateOverlay.NONE) 0 else 86,
                                    )
                                    val dark = ov in setOf(
                                        StudioPlateOverlay.PRISM,
                                        StudioPlateOverlay.LIQUID_CHROME,
                                        StudioPlateOverlay.AMBER_CAUSTIC,
                                        StudioPlateOverlay.GOLD_FLAKES,
                                        StudioPlateOverlay.RAINDROPS,
                                    )
                                    VisualMiniCard(
                                        label = ov.label,
                                        selected = isSel,
                                        darkStage = dark,
                                        onClick = { hub.updateBackdrop(recipe.backdrop.copy(overlay = ov)) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        if (sampleEntry != null) {
                                            TransformedPreviewIcon(
                                                assetStore = hub.assetStore,
                                                studioRepo = hub.studioRepo,
                                                styleId = sampleEntry.styleId,
                                                iconId = sampleEntry.iconId,
                                                kind = sampleEntry.kind,
                                                localFileName = sampleEntry.localFile,
                                                tone = StudioToneConfig(),
                                                backdrop = if (previewBd.isEnabled) previewBd else previewBd.copy(preset = StudioBackdropPreset.DARK_CHARCOAL, foregroundScalePercent = 76),
                                                brandHex = sampleEntry.brandHex,
                                                size = 42.dp,
                                                outputSize = 96,
                                                fallbackText = ov.label,
                                            )
                                        }
                                    }
                                }
                                repeat((3 - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (recipe.backdrop.overlay != StudioPlateOverlay.NONE) {
                        OrangePreferenceCategory(title = "叠加强度") {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                                OrangeText("${recipe.backdrop.overlayStrength}%", fontSize = 12.sp, color = colors.textSecondary)
                                OrangeSlider(value = recipe.backdrop.overlayStrength.toFloat(), valueRange = 0f..100f, onValueChange = { hub.updateBackdrop(recipe.backdrop.copy(overlayStrength = it.roundToInt())) })
                            }
                        }
                    }

                    // Visual 3-column Foreground Craft grid
                    OrangeText("前景质感（8 款）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary, modifier = Modifier.padding(start = 2.dp, top = 4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioFgEffect.entries.chunked(3).forEach { row ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { fx ->
                                    val isSel = recipe.tone.fgEffect == fx
                                    val dark = fx in setOf(StudioFgEffect.MONO_WHITE, StudioFgEffect.DUOTONE_GOLD, StudioFgEffect.DUOTONE_CHROME, StudioFgEffect.STICKER)
                                    VisualMiniCard(
                                        label = fx.label,
                                        selected = isSel,
                                        darkStage = dark,
                                        onClick = { hub.updateTone(recipe.tone.copy(fgEffect = fx)) },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        if (sampleEntry != null) {
                                            TransformedPreviewIcon(
                                                assetStore = hub.assetStore,
                                                studioRepo = hub.studioRepo,
                                                styleId = sampleEntry.styleId,
                                                iconId = sampleEntry.iconId,
                                                kind = sampleEntry.kind,
                                                localFileName = sampleEntry.localFile,
                                                tone = StudioToneConfig(fgEffect = fx, fgAccentArgb = recipe.tone.fgAccentArgb, emboss = if (fx == StudioFgEffect.DUOTONE_GOLD || fx == StudioFgEffect.DUOTONE_CHROME) 34 else 0),
                                                backdrop = StudioBackdropConfig(),
                                                brandHex = sampleEntry.brandHex,
                                                size = 42.dp,
                                                outputSize = 96,
                                                fallbackText = fx.label,
                                            )
                                        }
                                    }
                                }
                                repeat((3 - row.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    if (recipe.tone.fgEffect == StudioFgEffect.MONO_CUSTOM) {
                        OrangePreferenceCategory(title = "质感色板") {
                            ColorSwatchRow(
                                selected = recipe.tone.fgAccentArgb,
                                onSelect = { c -> hub.updateTone(recipe.tone.copy(fgAccentArgb = c)) },
                            )
                        }
                    }

                    OrangePreferenceCategory(title = "光影与透明") {
                        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            OrangeText("立体浮雕 ${recipe.tone.emboss}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.emboss.toFloat(), valueRange = 0f..100f, onValueChange = { hub.updateTone(recipe.tone.copy(emboss = it.roundToInt())) })
                            OrangeText("霓虹辉光 ${recipe.tone.glow}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.glow.toFloat(), valueRange = 0f..100f, onValueChange = { hub.updateTone(recipe.tone.copy(glow = it.roundToInt())) })
                            OrangeText("前景阴影 ${recipe.tone.shadow}", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.shadow.toFloat(), valueRange = 0f..100f, onValueChange = { hub.updateTone(recipe.tone.copy(shadow = it.roundToInt())) })
                            OrangeText("不透明度 ${recipe.tone.opacityPercent}%", fontSize = 12.sp, color = colors.textSecondary)
                            OrangeSlider(value = recipe.tone.opacityPercent.toFloat(), valueRange = 40f..100f, onValueChange = { hub.updateTone(recipe.tone.copy(opacityPercent = it.roundToInt())) })
                        }
                    }

                    OrangePreferenceCategory(title = "兜底策略") {
                        OrangeSwitchPreference(
                            title = "未适配自动遮罩",
                            summary = "导出时给未收录应用套用本风格遮罩",
                            checked = recipe.unadaptedMask,
                            onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(unadaptedMask = on) } },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = 370.dp,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                masterPane = {
                    Box(modifier = Modifier.fillMaxSize().padding(start = startPad, end = 10.dp, top = 12.dp, bottom = 12.dp)) {
                        previewStageCard()
                    }
                },
                detailPane = {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).orangeOverScroll()
                            .padding(start = 6.dp, end = endPad, top = 12.dp, bottom = 12.dp),
                    ) { controlsPane() }
                },
            )
        } else {
            Box(modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad, top = 10.dp, bottom = 8.dp)) {
                previewStageCard()
            }
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).orangeOverScroll()
                    .padding(start = startPad, end = endPad, top = 2.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { controlsPane() }
        }

        OrangeDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad, top = 10.dp, bottom = contentPadding.calculateBottomPadding() + 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(text = "上一步", style = OrangeButtonStyle.Secondary, onClick = onPrev)
            OrangeButton(text = "下一步：导出", modifier = Modifier.weight(1f), onClick = onNext)
        }
    }
}

@Composable
private fun VisualMiniCard(
    label: String,
    selected: Boolean,
    darkStage: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    swatchDots: List<Int> = emptyList(),
    preview: @Composable () -> Unit,
) {
    val colors = OrangeTheme.colors
    val cardShape = G2RoundedCornerShape(14.dp)
    val stageShape = G2RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(cardShape)
            .background(if (selected) colors.primary.copy(alpha = 0.10f) else colors.cardSurface)
            .border(if (selected) 1.5.dp else 0.75.dp, if (selected) colors.primary else colors.divider, cardShape)
            .clickable(onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(stageShape)
                .background(if (darkStage) DARK_STAGE_BRUSH else LIGHT_STAGE_BRUSH),
            contentAlignment = Alignment.Center,
        ) {
            preview()
        }
        if (swatchDots.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                swatchDots.forEach { argb ->
                    Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(Color(argb)))
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        OrangeText(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.primary else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DiyPreviewCell(
    hub: HubState,
    entry: DiyPreviewEntry,
    tone: StudioToneConfig,
    backdrop: StudioBackdropConfig,
    darkText: Boolean,
    iconSize: Dp = 46.dp,
    modifier: Modifier = Modifier,
) {
    val labelColor = if (darkText) Color(0xFF1F2937) else Color(0xFFF3F4F6)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        TransformedPreviewIcon(
            assetStore = hub.assetStore,
            studioRepo = hub.studioRepo,
            styleId = entry.styleId,
            iconId = entry.iconId,
            kind = entry.kind,
            localFileName = entry.localFile,
            tone = tone,
            backdrop = backdrop,
            brandHex = entry.brandHex,
            regionBadge = entry.regionBadge,
            size = iconSize,
            outputSize = 128,
            fallbackText = entry.label,
            darkPlate = false,
        )
        OrangeText(
            text = entry.label,
            fontSize = 9.5.sp,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 1.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorSwatchRow(
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = OrangeTheme.colors
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DIY_SWATCH_COLORS.forEach { argb ->
            val isSel = (argb and 0x00FFFFFF) == (selected and 0x00FFFFFF)
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (isSel) 2.5.dp else 1.dp,
                        color = if (isSel) colors.primary else colors.divider,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) },
            )
        }
    }
}
