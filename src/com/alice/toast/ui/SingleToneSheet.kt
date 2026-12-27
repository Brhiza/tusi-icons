package com.alice.toast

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeText
import kotlin.math.roundToInt

@Composable
internal fun SingleToneSheet(state: ToastAppState) {
    val target = state.singleToneTarget ?: return
    if (Product.BACKDROP) {
        GlassSingleStyleSheet(state, target)
    } else {
        UniversalSingleToneSheet(state, target)
    }
}

private fun GlassLookPreset.tunedFor(key: String, tuning: GlassIconTuning): Pair<IconBackdrop, IconTone> {
    val active = !tuning.isEmpty && (backdrop.isEnabled || !tone.isDefault)
    val tunedBd = if (backdrop.isEnabled && active) tuning.applyBackdrop(key, backdrop) else backdrop
    val tunedTn = if (active) tuning.applyTone(key, tone, tunedBd.takeIf { it.isEnabled }) ?: tone else tone
    return tunedBd to tunedTn
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlassSingleStyleSheet(state: ToastAppState, target: SingleToneTarget) {
    val colors = OrangeTheme.colors
    val existingFull = state.toneProfile.styleOverrides[target.key]
    val existingTone = state.toneProfile.overrides[target.key]
    val globalTone = state.effectiveGlobalTone()

    val initialBackdrop = remember(target.key) {
        when {
            existingFull != null -> {
                val bd = existingFull.backdrop
                if (!state.glassIconTuning.isEmpty && bd.isEnabled) {
                    state.glassIconTuning.applyBackdrop(target.key, bd)
                } else bd
            }
            else -> state.effectiveBackdropFor(target.key) ?: IconBackdrop.NONE
        }
    }
    val initialTone = remember(target.key) {
        when {
            existingFull != null -> existingFull.tone
            else -> state.effectiveToneFor(target.key)
                ?: if (globalTone.appliesColor(target.key)) globalTone else IconTone.DEFAULT
        }
    }

    var draftBackdrop by remember(target.key) { mutableStateOf(initialBackdrop) }
    var draftTone by remember(target.key) { mutableStateOf(initialTone) }
    var deltaMode by remember(target.key) { mutableStateOf(existingFull == null) }
    var draftDelta by remember(target.key) { mutableStateOf(existingTone ?: IconTone.DEFAULT) }
    var customized by remember(target.key) { mutableStateOf(existingFull != null || existingTone != null) }
    var tabIndex by remember(target.key) { mutableIntStateOf(0) }
    var selectedCategory by remember(target.key) { mutableStateOf(GlassLookCategory.ALL) }
    var darkBg by remember { mutableStateOf(true) }

    val refCandidates = remember(state.library, state.apps, target.key) {
        state.singleToneReferenceKeys(target.key)
    }
    var refIndex by remember(target.key) { mutableIntStateOf(0) }
    val refKey = refCandidates[refIndex % refCandidates.size]
    val canCycleRef = refCandidates.size > 1

    val baseGlobalBdForTarget = remember(target.key, state.toneProfile) {
        val raw = state.toneProfile.backdrop
        if (raw.applies(target.key)) {
            if (!state.glassIconTuning.isEmpty && raw.isEnabled) state.glassIconTuning.applyBackdrop(target.key, raw) else raw
        } else null
    }
    val baseGlobalToneForTarget = remember(target.key, state.toneProfile) {
        val b = state.toneProfile.global.resolveFor(target.key) ?: IconTone.DEFAULT
        if (!state.glassIconTuning.isEmpty && (b != IconTone.DEFAULT || baseGlobalBdForTarget != null)) {
            state.glassIconTuning.applyTone(target.key, b, baseGlobalBdForTarget) ?: b
        } else b
    }
    val previewBackdrop = if (deltaMode) baseGlobalBdForTarget else if (customized) draftBackdrop.takeIf { it.isEnabled } else state.effectiveBackdropFor(target.key)
    val previewTone = if (deltaMode) baseGlobalToneForTarget.applyPreProcessDelta(draftDelta) else if (customized) draftTone else state.effectiveToneFor(target.key)
    val hasCuratedTuning = remember(target.key, state.glassIconTuning) {
        state.glassIconTuning.entryForKey(target.key) != null
    }
    val statusLabel = when {
        deltaMode && !draftDelta.isDefault -> "前调补偿"
        !deltaMode && customized -> "独立方案"
        hasCuratedTuning -> "内置精选优化"
        else -> "跟随全局"
    }

    val allPresets = remember { activeBackdropPresets() }
    val activeCategories = remember(allPresets) {
        listOf(GlassLookCategory.ALL) + GlassLookCategory.entries.filter { cat ->
            cat != GlassLookCategory.ALL && allPresets.any { it.category == cat }
        }
    }
    val filteredPresets = remember(selectedCategory, allPresets) {
        if (selectedCategory == GlassLookCategory.ALL) allPresets
        else allPresets.filter { it.category == selectedCategory }
    }
    val fadeColor = colors.pageBackground.copy(alpha = 0.94f)

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { state.singleToneTarget = null },
        title = "微调 · ${target.label}",
        headerTrailing = {
            OrangeChip(
                label = if (darkBg) "浅色底" else "深色底",
                onClick = { darkBg = !darkBg },
                minHeight = 30.dp,
            )
        },
    ) {
        DualIconCompareStage(
            state = state,
            refKey = refKey,
            refLabel = if (canCycleRef) "${state.labelForKey(refKey)} · 换参照" else "参考（全局）",
            canCycleRef = canCycleRef,
            onCycleRef = { refIndex = (refIndex + 1) % refCandidates.size },
            targetKey = target.key,
            targetLabel = statusLabel,
            previewTone = previewTone,
            previewBackdrop = previewBackdrop,
            refTone = state.effectiveToneFor(refKey),
            refBackdrop = state.effectiveBackdropFor(refKey),
            darkBg = darkBg,
        )

        Spacer(Modifier.height(8.dp))
        OrangeSegmentedTabRow(
            tabs = listOf("前调补偿（随全局）", "独立方案"),
            selectedIndex = if (deltaMode) 0 else 1,
            onTabSelected = { deltaMode = (it == 0) },
            accentSelected = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        if (deltaMode) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll()
                    .padding(bottom = 12.dp),
            ) {
                BackdropSectionTitle("源图前调偏移（切换全局预设仍保留）")
                ToneColorSliders(tone = draftDelta, includeScale = true) { next ->
                    draftDelta = next
                    customized = !next.isDefault
                }
            }
        } else {
        StudioLayerStatusBar(
            backdrop = draftBackdrop,
            tone = draftTone,
            showBackdropLayer = true,
            activeTabIndex = tabIndex,
            onJumpTab = { tabIndex = it },
            onClearBackdrop = {
                draftBackdrop = IconBackdrop.NONE
                    .withOverlay(draftBackdrop.plateOverlay, draftBackdrop.plateOverlayStrength)
                    .copy(official = draftBackdrop.official, local = draftBackdrop.local)
                customized = true
            },
            onClearOverlay = {
                draftBackdrop = draftBackdrop.withOverlay(IconBackdrop.OVERLAY_NONE, 0)
                customized = true
            },
        )
        Spacer(Modifier.height(8.dp))
        OrangeSegmentedTabRow(
            tabs = listOf("预设", "底板", "本体", "上层"),
            selectedIndex = tabIndex,
            onTabSelected = { tabIndex = it },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 12.dp),
        ) {
            when (tabIndex) {
                0 -> {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(activeCategories, key = { it.name }) { cat ->
                            OrangeChip(
                                label = cat.label,
                                selected = selectedCategory == cat,
                                minHeight = 28.dp,
                                onClick = { selectedCategory = cat },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val rows = remember(filteredPresets) { filteredPresets.chunked(3) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { preset ->
                                    val (tunedPresetBd, tunedPresetTn) = remember(target.key, preset.id, state.glassIconTuning) {
                                        preset.tunedFor(target.key, state.glassIconTuning)
                                    }
                                    val tunedPreset = remember(preset, tunedPresetBd, tunedPresetTn) {
                                        preset.copy(backdrop = tunedPresetBd, tone = tunedPresetTn)
                                    }
                                    val selected = preset.matches(draftBackdrop, draftTone) ||
                                        tunedPreset.matches(draftBackdrop, draftTone)
                                    Box(modifier = Modifier.weight(1f)) {
                                        StudioPresetGridCard(
                                            loader = state.iconLoader,
                                            sampleKey = target.key,
                                            label = preset.name,
                                            backdrop = tunedPresetBd.takeIf { it.isEnabled },
                                            tone = tunedPresetTn,
                                            tuning = state.glassIconTuning,
                                            brandColors = state.brandColors,
                                            darkStage = preset.darkCardStage,
                                            selected = selected,
                                            onClick = {
                                                val (nb, nt) = tunedPreset.applyTo(draftBackdrop, draftTone)
                                                draftBackdrop = nb
                                                draftTone = nt
                                                customized = true
                                            },
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                1 -> {
                    BackdropSectionTitle("底板基底")
                    ProceduralBackdropVisualGrid(
                        loader = state.iconLoader,
                        sampleKey = target.key,
                        backdrop = draftBackdrop,
                        tone = draftTone,
                        tuning = state.glassIconTuning,
                        brandColors = state.brandColors,
                        onSelectFamily = { targetFamily ->
                            val (nb, nt) = switchBaseFamily(targetFamily, draftBackdrop, draftTone)
                            draftBackdrop = if (nb.isEnabled && !state.glassIconTuning.isEmpty) {
                                state.glassIconTuning.applyBackdrop(target.key, nb)
                            } else nb
                            draftTone = nt
                            customized = true
                        },
                    )
                    val variantOptions = remember(draftBackdrop.style) { stylizedVariantOptions(draftBackdrop.style) }
                    if (draftBackdrop.isImagePlate()) {
                        BackdropSectionTitle("实拍材质图库（53 款）")
                        BuiltinPlateVisualGrid(
                            state = state,
                            backdrop = draftBackdrop,
                            fadeColor = fadeColor,
                            onSelectBuiltin = { variant ->
                                val (nb, nt) = applyImagePlateVariantDefaults(draftBackdrop, variant, draftTone)
                                draftBackdrop = nb
                                draftTone = nt
                                customized = true
                            },
                            onSelectCustom = { item ->
                                draftBackdrop = draftBackdrop.copy(
                                    plateImageKey = item.key,
                                    squircle = !item.hasNativeAlpha,
                                    glassTint = IconBackdrop.GLASS_TINT_CLEAR,
                                    fillOpacity = 0,
                                )
                                draftTone = draftTone.copy(fgStyle = IconTone.FG_ORIGINAL, fgGlow = 0, fgShadow = if (item.isDark) 54 else 28)
                                customized = true
                            },
                            onPickBackdropImage = { state.toast("请在样式工坊中上传自定义底板") },
                        )
                        BackdropSectionTitle("底板染色")
                        BackdropChoiceRow(
                            IMAGE_PLATE_TINT_MODES,
                            draftBackdrop.glassTint.let {
                                if (it == IconBackdrop.GLASS_TINT_BRAND || it == IconBackdrop.GLASS_TINT_CUSTOM) it else IconBackdrop.GLASS_TINT_CLEAR
                            },
                        ) { tint ->
                            draftBackdrop = draftBackdrop.copy(
                                glassTint = tint,
                                fillOpacity = if (tint == IconBackdrop.GLASS_TINT_CLEAR) 0
                                else if (draftBackdrop.fillOpacity < 20) 78 else draftBackdrop.fillOpacity,
                            )
                            customized = true
                        }
                        if (draftBackdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) {
                            BackdropColorPicker(
                                selected = draftBackdrop.customColor,
                                wallpaperColors = state.wallpaperPaletteColors,
                                compact = true,
                            ) { color ->
                                draftBackdrop = draftBackdrop.copy(customColor = color)
                                customized = true
                            }
                        }
                    } else if (draftBackdrop.isStylized() && variantOptions.isNotEmpty()) {
                        BackdropSectionTitle("材质变体")
                        BackdropChoiceRow(variantOptions, draftBackdrop.plateVariant) { variant ->
                            val (nb, nt) = applyStylizedVariantDefaults(draftBackdrop, variant, draftTone)
                            draftBackdrop = nb
                            draftTone = nt
                            customized = true
                        }
                    } else if (draftBackdrop.hasPlate() && !draftBackdrop.dualColorPlate && draftBackdrop.style != IconBackdrop.STYLE_DARK) {
                        BackdropSectionTitle("底板主色")
                        MonetQuickColorStrip(
                            selected = draftBackdrop.customColor,
                            wallpaperColors = state.wallpaperPaletteColors,
                            fadeColor = fadeColor,
                            onSelect = { color ->
                                draftBackdrop = when {
                                    draftBackdrop.isGlass() || draftBackdrop.isOutline() ->
                                        draftBackdrop.copy(glassTint = IconBackdrop.GLASS_TINT_CUSTOM, customColor = color)
                                    else ->
                                        draftBackdrop.copy(brandMode = IconBackdrop.BRAND_MODE_CUSTOM, customColor = color)
                                }
                                if (draftBackdrop.style == IconBackdrop.STYLE_BRAND &&
                                    (draftTone.fgStyle == IconTone.FG_AUTO || draftTone.fgStyle == IconTone.FG_MONO_WHITE || draftTone.fgStyle == IconTone.FG_MONO_CHARCOAL)
                                ) {
                                    draftTone = draftTone.copy(fgStyle = if (ColorContrastPolicy.isBright(color)) IconTone.FG_MONO_CHARCOAL else IconTone.FG_MONO_WHITE)
                                }
                                customized = true
                            },
                        )
                    }
                }
                2 -> {
                    BackdropSectionTitle("本体工艺")
                    ForegroundCraftVisualGrid(
                        loader = state.iconLoader,
                        sampleKey = target.key,
                        backdrop = draftBackdrop,
                        tone = draftTone,
                        tuning = state.glassIconTuning,
                        brandColors = state.brandColors,
                        hasPlate = draftBackdrop.hasPlate(),
                        onSelectFgStyle = { fg ->
                            draftTone = when (fg) {
                                IconTone.FG_LINE_NEON -> draftTone.copy(fgStyle = fg, fgTint = 50, fgEmboss = if (draftTone.fgEmboss == 0) 55 else draftTone.fgEmboss, fgGlow = if (draftTone.fgGlow == 0) 68 else draftTone.fgGlow)
                                IconTone.FG_MINIMAL_IOS18 -> draftTone.copy(fgStyle = fg, fgTint = 50, fgEmboss = 42, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                                IconTone.FG_VOXEL_Y2K -> draftTone.copy(fgStyle = fg, fgCustomColor = 0xFFA855F7.toInt(), fgSecondaryColor = 0xFF7E22CE.toInt(), fgTint = 68, fgEmboss = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                                else -> draftTone.copy(fgStyle = fg)
                            }
                            customized = true
                        },
                    )
                    ForegroundMaterialSection(
                        state = state,
                        tone = draftTone,
                        hasPlate = draftBackdrop.hasPlate(),
                        fadeColor = fadeColor,
                        title = "配色微调",
                        showMaterialChips = false,
                        onUpdateTone = { next ->
                            draftTone = next
                            customized = true
                        },
                    )
                    val supportsHarmony = draftTone.fgStyle == IconTone.FG_ORIGINAL ||
                        draftTone.fgStyle == IconTone.FG_AUTO ||
                        draftTone.fgStyle == IconTone.FG_TINTED_GLASS ||
                        draftTone.fgStyle == IconTone.FG_DEBOSSED ||
                        draftTone.fgStyle == IconTone.FG_INK_OUTLINE ||
                        draftTone.fgStyle == IconTone.FG_LINE_NEON ||
                        draftTone.fgStyle == IconTone.FG_SDF_RELIGHT ||
                        draftTone.fgStyle == IconTone.FG_EXTRUDE_3D ||
                        draftTone.fgStyle == IconTone.FG_CEL_GOUACHE
                    if (supportsHarmony) {
                        BackdropSectionTitle("氛围色系")
                        ColorHarmonyVisualGrid(
                            loader = state.iconLoader,
                            sampleKey = target.key,
                            tone = draftTone,
                            wallpaperPrimary = state.wallpaperPaletteColors.firstOrNull(),
                            onSelectHarmony = { mode ->
                                val anchor = when {
                                    mode == IconTone.HARMONY_WALLPAPER -> state.wallpaperPaletteColors.firstOrNull() ?: draftTone.fgCustomColor
                                    mode == IconTone.HARMONY_SPLIT_TONE -> if (draftTone.colorHarmony == mode) draftTone.fgCustomColor else 0xFF1F4B5C.toInt()
                                    mode == IconTone.HARMONY_HUE_SHIFT -> if (draftTone.colorHarmony == mode) draftTone.fgCustomColor else colorFromHueShiftDegrees(28)
                                    else -> draftTone.fgCustomColor
                                }
                                draftTone = draftTone.copy(
                                    colorHarmony = mode,
                                    fgCustomColor = anchor,
                                    fgSecondaryColor = if (mode == IconTone.HARMONY_SPLIT_TONE && draftTone.colorHarmony != mode) 0xFFFFC98B.toInt() else draftTone.fgSecondaryColor,
                                    colorHarmonyStrength = if (mode == IconTone.HARMONY_NONE) 0
                                    else if (draftTone.colorHarmonyStrength < 20) 76 else draftTone.colorHarmonyStrength,
                                )
                                customized = true
                            },
                        )
                        ColorHarmonyFineControls(
                            state = state,
                            tone = draftTone,
                            fadeColor = fadeColor,
                            onUpdateTone = { next ->
                                draftTone = next
                                customized = true
                            },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    ForegroundFxSliders(
                        tone = draftTone,
                        backdrop = draftBackdrop,
                        hasPlate = draftBackdrop.hasPlate(),
                        showOpacity = true,
                        tintLabel = if (draftTone.isOutlineStyle()) "线条粗细" else "材质浓度",
                        embossLabel = "前景立体",
                        glowLabel = "霓虹辉光",
                    ) { next ->
                        draftTone = next
                        customized = true
                    }
                    BackdropSectionTitle("源图前调（应用前）")
                    ToneColorSliders(tone = draftTone, includeScale = true) { next ->
                        draftTone = next
                        customized = true
                    }
                }
                else -> {
                    BackdropSectionTitle(if (draftBackdrop.hasPlate()) "上层封层" else "上层叠加（直用于无底图标）")
                    OverlayLayerVisualGrid(
                        loader = state.iconLoader,
                        sampleKey = target.key,
                        backdrop = draftBackdrop,
                        tone = draftTone,
                        tuning = state.glassIconTuning,
                        brandColors = state.brandColors,
                        onSelectOverlay = { ov ->
                            val strength = if (ov == IconBackdrop.OVERLAY_NONE) 0
                            else if (draftBackdrop.plateOverlayStrength < 15) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
                            else draftBackdrop.plateOverlayStrength
                            draftBackdrop = draftBackdrop.withOverlay(ov, strength)
                            customized = true
                        },
                    )
                    if (draftBackdrop.plateOverlay != IconBackdrop.OVERLAY_NONE) {
                        Spacer(Modifier.height(6.dp))
                        BackdropSlider("叠加浓度", draftBackdrop.plateOverlayStrength, IconBackdrop.DEFAULT_OVERLAY_STRENGTH) {
                            draftBackdrop = draftBackdrop.withOverlay(draftBackdrop.plateOverlay, it)
                            customized = true
                        }
                    }
                }
            }
        }
        }

        OrangeDivider()
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OrangeButton(
                onClick = {
                    state.singleToneTarget = null
                    state.clearSingleTone(target.key)
                },
                style = OrangeButtonStyle.Secondary,
                modifier = Modifier.weight(1f),
            ) {
                OrangeText("跟随全局", color = colors.buttonGrayText, fontWeight = FontWeight.SemiBold)
            }
            OrangeButton(
                onClick = {
                    state.singleToneTarget = null
                    if (deltaMode) {
                        if (draftDelta.isDefault) state.clearSingleTone(target.key)
                        else state.saveSingleTone(target.key, draftDelta)
                    } else {
                        state.saveSingleStyle(target.key, draftBackdrop, draftTone)
                    }
                },
                style = OrangeButtonStyle.Primary,
                modifier = Modifier.weight(1.3f),
            ) {
                OrangeText("保存此图标", color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun UniversalSingleToneSheet(state: ToastAppState, target: SingleToneTarget) {
    val colors = OrangeTheme.colors
    val existingFull = state.toneProfile.styleOverrides[target.key]
    val existingTone = state.toneProfile.overrides[target.key]
    val fallback = state.toneProfile.global.resolveFor(target.key) ?: IconTone.DEFAULT
    val initial = existingFull?.tone ?: existingTone ?: fallback
    val initialOverlayBd = remember(target.key) {
        val raw = existingFull?.backdrop ?: state.effectiveBackdropFor(target.key) ?: IconBackdrop.NONE
        if (raw.hasOverlay()) IconBackdrop.NONE.withOverlay(raw.plateOverlay, raw.plateOverlayStrength)
        else IconBackdrop.NONE
    }

    var draftBackdrop by remember(target.key) { mutableStateOf(initialOverlayBd) }
    var draftTone by remember(target.key) { mutableStateOf(initial) }
    var deltaMode by remember(target.key) { mutableStateOf(existingFull == null) }
    var draftDelta by remember(target.key) { mutableStateOf(existingTone ?: IconTone.DEFAULT) }
    var customized by remember(target.key) { mutableStateOf(existingFull != null || existingTone != null) }
    var tabIndex by remember(target.key) { mutableIntStateOf(0) }
    var selectedCategory by remember(target.key) { mutableStateOf(ToneLookCategory.ALL) }
    var darkBg by remember { mutableStateOf(IconBackdrop.needsDarkPreview(initialOverlayBd, initial)) }

    val refCandidates = remember(state.library, state.apps, target.key) {
        state.singleToneReferenceKeys(target.key)
    }
    var refIndex by remember(target.key) { mutableIntStateOf(0) }
    val refKey = refCandidates[refIndex % refCandidates.size]
    val canCycleRef = refCandidates.size > 1

    val baseGlobalOverlay = remember(target.key, state.toneProfile) {
        val raw = state.toneProfile.backdrop
        if (raw.hasOverlay() && raw.applies(target.key)) IconBackdrop.NONE.withOverlay(raw.plateOverlay, raw.plateOverlayStrength)
        else null
    }
    val previewBackdrop = if (deltaMode) baseGlobalOverlay else if (customized) draftBackdrop.takeIf { it.hasOverlay() } else state.effectiveBackdropFor(target.key)
    val previewTone = if (deltaMode) fallback.applyPreProcessDelta(draftDelta) else if (customized) draftTone else state.effectiveToneFor(target.key)
    val allPresets = remember { activeUniversalTonePresets() }
    val activeCategories = remember { activeToneCategories() }
    val filteredPresets = remember(selectedCategory, allPresets) {
        if (selectedCategory == ToneLookCategory.ALL) allPresets
        else allPresets.filter { it.category == selectedCategory }
    }
    val fadeColor = colors.pageBackground.copy(alpha = 0.94f)

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = { state.singleToneTarget = null },
        title = "微调 · ${target.label}",
        headerTrailing = {
            OrangeChip(
                label = if (darkBg) "浅色底" else "深色底",
                onClick = { darkBg = !darkBg },
                minHeight = 30.dp,
            )
        },
    ) {
        DualIconCompareStage(
            state = state,
            refKey = refKey,
            refLabel = if (canCycleRef) "${state.labelForKey(refKey)} · 换参照" else "参考（全局）",
            canCycleRef = canCycleRef,
            onCycleRef = { refIndex = (refIndex + 1) % refCandidates.size },
            targetKey = target.key,
            targetLabel = when {
                deltaMode && !draftDelta.isDefault -> "前调补偿"
                !deltaMode && customized -> "独立方案"
                else -> "跟随全局"
            },
            previewTone = previewTone,
            previewBackdrop = previewBackdrop,
            refTone = state.effectiveToneFor(refKey),
            refBackdrop = state.effectiveBackdropFor(refKey),
            darkBg = darkBg,
        )

        Spacer(Modifier.height(10.dp))
        OrangeSegmentedTabRow(
            tabs = listOf("前调补偿（随全局）", "独立方案"),
            selectedIndex = if (deltaMode) 0 else 1,
            onTabSelected = { deltaMode = (it == 0) },
            accentSelected = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        if (deltaMode) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll()
                    .padding(bottom = 12.dp),
            ) {
                BackdropSectionTitle("源图前调偏移（切换全局预设仍保留）")
                ToneColorSliders(tone = draftDelta, includeScale = true) { next ->
                    draftDelta = next
                    customized = !next.isDefault
                }
            }
        } else {
        OrangeSegmentedTabRow(
            tabs = listOf("配色", "本体", "上层"),
            selectedIndex = tabIndex,
            onTabSelected = { tabIndex = it },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .verticalScroll(rememberScrollState())
                .orangeOverScroll()
                .padding(bottom = 12.dp),
        ) {
            when (tabIndex) {
                0 -> {
                    OrangeText(
                        "快速套用预设",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(activeCategories, key = { it.name }) { cat ->
                            OrangeChip(
                                label = cat.label,
                                selected = selectedCategory == cat,
                                minHeight = 28.dp,
                                onClick = { selectedCategory = cat },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredPresets, key = { it.id }) { preset ->
                            val selected = preset.matches(draftTone, draftBackdrop)
                            val stageShape = G2RoundedCornerShape(14.dp)
                            val ovBd = if (preset.overlay != IconBackdrop.OVERLAY_NONE) {
                                IconBackdrop.NONE.withOverlay(preset.overlay, preset.overlayStrength)
                            } else null
                            Column(
                                modifier = Modifier
                                    .width(64.dp)
                                    .clip(G2RoundedCornerShape(15.dp))
                                    .clickable {
                                        draftTone = preset.applyTo(draftTone)
                                        draftBackdrop = preset.applyOverlayTo(draftBackdrop)
                                        customized = true
                                    }
                                    .padding(vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(stageShape)
                                        .background(if (preset.darkCardStage) GlassShowcaseBrush else GlassLightShowcaseBrush)
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) colors.primary else colors.divider,
                                            shape = stageShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ToastIconImage(
                                        loader = state.iconLoader,
                                        key = target.key,
                                        tone = preset.tone.copy(scale = IconTone.DEFAULT_SCALE),
                                        size = 38.dp,
                                        backdrop = ovBd,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                OrangeText(
                                    preset.name,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) colors.primary else colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    BackdropSectionTitle("氛围色系")
                    ColorHarmonyVisualGrid(
                        loader = state.iconLoader,
                        sampleKey = target.key,
                        tone = draftTone,
                        wallpaperPrimary = state.wallpaperPaletteColors.firstOrNull(),
                        onSelectHarmony = { mode ->
                            val anchor = when {
                                mode == IconTone.HARMONY_WALLPAPER -> state.wallpaperPaletteColors.firstOrNull() ?: draftTone.fgCustomColor
                                mode == IconTone.HARMONY_SPLIT_TONE -> if (draftTone.colorHarmony == mode) draftTone.fgCustomColor else 0xFF1F4B5C.toInt()
                                mode == IconTone.HARMONY_HUE_SHIFT -> if (draftTone.colorHarmony == mode) draftTone.fgCustomColor else colorFromHueShiftDegrees(28)
                                else -> draftTone.fgCustomColor
                            }
                            val supportsHarmony = draftTone.fgStyle == IconTone.FG_ORIGINAL ||
                                draftTone.fgStyle == IconTone.FG_AUTO ||
                                draftTone.fgStyle == IconTone.FG_TINTED_GLASS ||
                                draftTone.fgStyle == IconTone.FG_DEBOSSED ||
                                draftTone.fgStyle == IconTone.FG_INK_OUTLINE ||
                                draftTone.fgStyle == IconTone.FG_SDF_RELIGHT ||
                                draftTone.fgStyle == IconTone.FG_EXTRUDE_3D ||
                                draftTone.fgStyle == IconTone.FG_CEL_GOUACHE
                            val nextFg = if (mode == IconTone.HARMONY_NONE || supportsHarmony) draftTone.fgStyle else IconTone.FG_ORIGINAL
                            draftTone = draftTone.copy(
                                fgStyle = nextFg,
                                colorHarmony = mode,
                                fgCustomColor = anchor,
                                fgSecondaryColor = if (mode == IconTone.HARMONY_SPLIT_TONE && draftTone.colorHarmony != mode) 0xFFFFC98B.toInt() else draftTone.fgSecondaryColor,
                                colorHarmonyStrength = if (mode == IconTone.HARMONY_NONE) 0
                                else if (draftTone.colorHarmonyStrength < 20) 76 else draftTone.colorHarmonyStrength,
                            )
                            customized = true
                        },
                    )
                    ColorHarmonyFineControls(
                        state = state,
                        tone = draftTone,
                        fadeColor = fadeColor,
                        onUpdateTone = { next ->
                            draftTone = next
                            customized = true
                        },
                    )

                    BackdropSectionTitle("源图前调（应用前）")
                    ToneColorSliders(tone = draftTone, includeScale = true) { next ->
                        draftTone = next
                        customized = true
                    }
                }
                1 -> {
                    BackdropSectionTitle("本体工艺")
                    ForegroundCraftVisualGrid(
                        loader = state.iconLoader,
                        sampleKey = target.key,
                        backdrop = draftBackdrop,
                        tone = draftTone,
                        tuning = state.glassIconTuning,
                        brandColors = state.brandColors,
                        hasPlate = false,
                        onSelectFgStyle = { fg ->
                            draftTone = when (fg) {
                                IconTone.FG_MINIMAL_IOS18 -> draftTone.copy(fgStyle = fg, fgTint = 50, fgEmboss = 42, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                                IconTone.FG_VOXEL_Y2K -> draftTone.copy(fgStyle = fg, fgCustomColor = 0xFFA855F7.toInt(), fgSecondaryColor = 0xFF7E22CE.toInt(), fgTint = 68, fgEmboss = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                                else -> draftTone.copy(fgStyle = fg)
                            }
                            customized = true
                        },
                    )
                    ForegroundMaterialSection(
                        state = state,
                        tone = draftTone,
                        hasPlate = false,
                        fadeColor = fadeColor,
                        title = "配色微调",
                        showMaterialChips = false,
                        onUpdateTone = { next ->
                            draftTone = next
                            customized = true
                        },
                    )

                    BackdropSectionTitle("质感参数")
                    ForegroundFxSliders(
                        tone = draftTone,
                        backdrop = draftBackdrop,
                        hasPlate = false,
                        showOpacity = true,
                        tintLabel = if (draftTone.isOutlineStyle()) "线条粗细" else "材质浓度",
                    ) { next ->
                        draftTone = next
                        customized = true
                    }

                    val resolvedShadow = draftTone.resolvedFgShadow(draftBackdrop)
                    if (resolvedShadow > 0 || draftTone.fgEmboss > 0) {
                        ToneSliderRow(
                            "光向角度",
                            formatAngleLabel(draftTone.fgLightAngle),
                            draftTone.fgLightAngle.toFloat(),
                            0f..360f,
                            IconTone.DEFAULT_FG_LIGHT_ANGLE.toFloat(),
                        ) { angle ->
                            draftTone = draftTone.copy(fgLightAngle = (angle.roundToInt() % 360 + 360) % 360)
                            customized = true
                        }
                    }
                }
                else -> {
                    BackdropSectionTitle("上层叠加")
                    OverlayLayerVisualGrid(
                        loader = state.iconLoader,
                        sampleKey = target.key,
                        backdrop = draftBackdrop,
                        tone = draftTone,
                        tuning = state.glassIconTuning,
                        brandColors = state.brandColors,
                        onSelectOverlay = { ov ->
                            val strength = if (ov == IconBackdrop.OVERLAY_NONE) 0
                            else if (draftBackdrop.plateOverlayStrength < 15) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
                            else draftBackdrop.plateOverlayStrength
                            draftBackdrop = IconBackdrop.NONE.withOverlay(ov, strength)
                            customized = true
                        },
                    )
                    if (draftBackdrop.plateOverlay != IconBackdrop.OVERLAY_NONE) {
                        Spacer(Modifier.height(6.dp))
                        BackdropSlider("叠加浓度", draftBackdrop.plateOverlayStrength, IconBackdrop.DEFAULT_OVERLAY_STRENGTH) {
                            draftBackdrop = IconBackdrop.NONE.withOverlay(draftBackdrop.plateOverlay, it)
                            customized = true
                        }
                    }
                }
            }
        }
        }

        OrangeDivider()
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OrangeButton(
                onClick = {
                    state.singleToneTarget = null
                    state.clearSingleTone(target.key)
                },
                style = OrangeButtonStyle.Secondary,
                modifier = Modifier.weight(1f),
            ) {
                OrangeText("跟随全局", color = colors.buttonGrayText, fontWeight = FontWeight.SemiBold)
            }
            OrangeButton(
                onClick = {
                    state.singleToneTarget = null
                    if (deltaMode) {
                        if (draftDelta.isDefault) state.clearSingleTone(target.key)
                        else state.saveSingleTone(target.key, draftDelta)
                    } else {
                        state.saveSingleStyle(target.key, draftBackdrop, draftTone)
                    }
                },
                style = OrangeButtonStyle.Primary,
                modifier = Modifier.weight(1.3f),
            ) {
                OrangeText("保存此图标", color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
