package com.alice.tusi.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.StudioBackdropConfig
import com.alice.tusi.studio.StudioBackdropPreset
import com.alice.tusi.studio.StudioToneConfig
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
import com.orange.ui.OrangeSlider
import com.orange.ui.OrangeText
import kotlin.math.roundToInt

/**
 * Step 3: Live DIY studio for backdrop plate, scaling/color tuning, series toggles, and switches.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiyStudioStep(
    hub: HubState,
    contentPadding: PaddingValues,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val catalog = hub.catalogData
    val mapping = hub.mappingBundle
    val recipe = hub.activeRecipe
    var darkPreview by remember { mutableStateOf(false) }

    val startPad = contentPadding.calculateStartPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin
    val endPad = contentPadding.calculateEndPadding(layoutDir) + OrangeSpacing.CardHorizontalMargin

    val previewEntries = remember(hub.installedApps, recipe, catalog, mapping) {
        if (catalog == null || mapping == null) {
            emptyList()
        } else {
            val fromApps = hub.installedApps.mapNotNull { app ->
                when (val src = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)) {
                    is ResolvedIconSource.RemoteAsset -> Triple(app.label, src, null as String?)
                    is ResolvedIconSource.LocalFile -> Triple(app.label, src, src.fileName)
                    else -> null
                }
            }.take(6)
            if (fromApps.isNotEmpty()) fromApps
            else {
                val primaryBit = catalog.packBitIndex(recipe.primaryStyleId)
                catalog.items.filter { it.hasMainIn(primaryBit) }.take(6).map { item ->
                    Triple(
                        item.name,
                        ResolvedIconSource.RemoteAsset(
                            com.alice.tusi.catalog.IconAssetKey(
                                recipe.primaryStyleId,
                                com.alice.tusi.catalog.IconAssetKind.MAIN,
                                item.id,
                            ),
                            mapping.brandColors[item.id],
                            null,
                        ),
                        null,
                    )
                }
            }
        }
    }

    val previewPane: @Composable () -> Unit = {
        OrangeCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OrangeText(
                        text = "实时预览",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OrangeChip(
                            label = if (darkPreview) "深底" else "浅底",
                            selected = darkPreview,
                            minHeight = 28.dp,
                            onClick = { darkPreview = !darkPreview },
                        )
                        if (!recipe.tone.isIdentity || recipe.backdrop.isEnabled) {
                            OrangeChip(
                                label = "重置外观",
                                minHeight = 28.dp,
                                onClick = {
                                    hub.updateActiveRecipe {
                                        it.copy(
                                            tone = StudioToneConfig(),
                                            backdrop = StudioBackdropConfig(),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }

                val plateBg = if (darkPreview) Color(0xFF14171C) else colors.pageBackground
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(G2RoundedCornerShape(14.dp))
                        .background(plateBg)
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                ) {
                    if (previewEntries.isEmpty()) {
                        OrangeText(
                            text = "暂无预览图标",
                            fontSize = 12.sp,
                            color = if (darkPreview) Color(0xFF9AA3B2) else colors.textTertiary,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            previewEntries.take(5).forEach { (label, src, localFile) ->
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    when (src) {
                                        is ResolvedIconSource.RemoteAsset -> TransformedPreviewIcon(
                                            assetStore = hub.assetStore,
                                            studioRepo = hub.studioRepo,
                                            styleId = src.key.styleId,
                                            iconId = src.key.iconId,
                                            kind = src.key.kind,
                                            tone = recipe.tone,
                                            backdrop = recipe.backdrop,
                                            brandHex = src.brandHex,
                                            regionBadge = src.regionBadge,
                                            size = 48.dp,
                                            fallbackText = label,
                                            darkPlate = darkPreview,
                                        )
                                        is ResolvedIconSource.LocalFile -> TransformedPreviewIcon(
                                            assetStore = hub.assetStore,
                                            studioRepo = hub.studioRepo,
                                            styleId = null,
                                            iconId = null,
                                            localFileName = localFile,
                                            tone = recipe.tone,
                                            backdrop = recipe.backdrop,
                                            brandHex = src.brandHex,
                                            regionBadge = src.regionBadge,
                                            size = 48.dp,
                                            fallbackText = label,
                                            darkPlate = darkPreview,
                                        )
                                        else -> Unit
                                    }
                                    OrangeText(
                                        text = label,
                                        fontSize = 10.sp,
                                        color = if (darkPreview) Color(0xFFDDE2EB) else colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val controlsPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OrangePreferenceCategory(title = "底板") {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioBackdropPreset.entries.forEach { preset ->
                        OrangeChip(
                            label = preset.label,
                            selected = recipe.backdrop.preset == preset,
                            minHeight = 32.dp,
                            onClick = { hub.updateBackdrop(recipe.backdrop.copy(preset = preset)) },
                        )
                    }
                }
                if (recipe.backdrop.isEnabled) {
                    OrangePreferenceDivider()
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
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

            OrangePreferenceCategory(title = "调色与尺寸") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OrangeText("缩放 ${recipe.tone.scalePercent}%", fontSize = 12.sp, color = colors.textSecondary)
                        OrangeButton(
                            text = "重置",
                            style = OrangeButtonStyle.Ghost,
                            minHeight = 26.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            onClick = { hub.updateTone(StudioToneConfig()) },
                        )
                    }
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

            if (catalog != null && catalog.seriesGroups.isNotEmpty()) {
                OrangePreferenceCategory(title = "系列图标") {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        catalog.seriesGroups.forEach { group ->
                            OrangeChip(
                                label = group.name,
                                selected = group.id in recipe.enabledSeries,
                                minHeight = 32.dp,
                                onClick = { hub.toggleSeriesGroup(group.id) },
                            )
                        }
                    }
                }
            }

            OrangePreferenceCategory(title = "其他") {
                OrangeSwitchPreference(
                    title = "地区字铭牌",
                    summary = "省移动 / 农信等叠加右下角短字",
                    checked = recipe.enableRegionBadge,
                    onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(enableRegionBadge = on) } },
                )
                OrangePreferenceDivider()
                OrangeSwitchPreference(
                    title = "未适配自动遮罩",
                    summary = "未收录应用套用统一底板",
                    checked = recipe.unadaptedMask,
                    onCheckedChange = { on -> hub.updateActiveRecipe { it.copy(unadaptedMask = on) } },
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = 360.dp,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                masterPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(start = startPad, end = 10.dp, top = 12.dp, bottom = 12.dp),
                    ) {
                        previewPane()
                    }
                },
                detailPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(start = 6.dp, end = endPad, top = 12.dp, bottom = 12.dp),
                    ) {
                        controlsPane()
                    }
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll()
                    .padding(start = startPad, end = endPad, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                previewPane()
                controlsPane()
            }
        }

        OrangeDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = startPad,
                    end = endPad,
                    top = 10.dp,
                    bottom = contentPadding.calculateBottomPadding() + 10.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeButton(
                text = "上一步",
                style = OrangeButtonStyle.Secondary,
                onClick = onPrev,
            )
            OrangeButton(
                text = "下一步：导出",
                modifier = Modifier.weight(1f),
                onClick = onNext,
            )
        }
    }
}
