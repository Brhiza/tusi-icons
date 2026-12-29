package com.alice.toast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeEdgeFade
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeText

private fun GlassLookPreset.tunedFor(key: String, tuning: GlassIconTuning): Pair<IconBackdrop, IconTone> {
    val active = !tuning.isEmpty && (backdrop.isEnabled || !tone.isDefault)
    val tunedBd = if (backdrop.isEnabled && active) tuning.applyBackdrop(key, backdrop) else backdrop
    val tunedTn = if (active) tuning.applyTone(key, tone, tunedBd.takeIf { it.isEnabled }) ?: tone else tone
    return tunedBd to tunedTn
}

/**
 * Full-screen unified single-icon studio directly reusing the shared layer tabs and comparison stage.
 */
@Composable
internal fun SingleIconStudioPage(
    state: ToastAppState,
    target: SingleToneTarget,
    contentPadding: PaddingValues,
    onPickBackdropImage: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout
    val hasBackdrop = Product.BACKDROP
    val layerTabs = if (hasBackdrop) listOf("预设", "底板", "本体", "上层") else listOf("预设", "调色", "本体", "上层")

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
    var glassCategory by remember(target.key) { mutableStateOf(GlassLookCategory.ALL) }
    var toneCategory by remember(target.key) { mutableStateOf(ToneLookCategory.ALL) }
    var darkBg by remember { mutableStateOf(hasBackdrop) }

    val refCandidates = remember(state.library, state.apps, target.key) {
        state.singleToneReferenceKeys(target.key)
    }
    var refIndex by remember(target.key) { mutableIntStateOf(0) }
    val refKey = refCandidates[refIndex % refCandidates.size]
    val canCycleRef = refCandidates.size > 1

    val baseGlobalBdForTarget = remember(target.key, state.toneProfile.global, state.toneProfile.backdrop, state.glassIconTuning) {
        val raw = state.toneProfile.backdrop
        if (hasBackdrop && raw.applies(target.key)) {
            if (!state.glassIconTuning.isEmpty && raw.isEnabled) state.glassIconTuning.applyBackdrop(target.key, raw) else raw
        } else if (!hasBackdrop && raw.hasOverlay() && raw.applies(target.key)) {
            IconBackdrop.NONE.withOverlay(raw.plateOverlay, raw.plateOverlayStrength)
        } else null
    }
    val baseGlobalToneForTarget = remember(target.key, state.toneProfile.global, state.toneProfile.backdrop, state.glassIconTuning) {
        val b = state.toneProfile.global.resolveFor(target.key) ?: IconTone.DEFAULT
        if (!state.glassIconTuning.isEmpty && (b != IconTone.DEFAULT || baseGlobalBdForTarget != null)) {
            state.glassIconTuning.applyTone(target.key, b, baseGlobalBdForTarget) ?: b
        } else b
    }

    fun applyDelta(next: IconTone) {
        draftDelta = next
        customized = !next.isDefault
        state.saveSingleToneLive(target.key, next)
    }

    fun applyStyle(nextBackdrop: IconBackdrop, nextTone: IconTone) {
        val sanitizedBd = if (hasBackdrop) nextBackdrop
        else IconBackdrop.NONE.withOverlay(nextBackdrop.plateOverlay, nextBackdrop.plateOverlayStrength)
        draftBackdrop = sanitizedBd
        draftTone = nextTone
        customized = true
        state.saveSingleStyleLive(target.key, sanitizedBd, nextTone)
    }

    val previewBackdrop = if (deltaMode) baseGlobalBdForTarget else if (customized) draftBackdrop.takeIf { if (hasBackdrop) it.isEnabled else it.hasOverlay() } else state.effectiveBackdropFor(target.key)
    val previewTone = if (deltaMode) baseGlobalToneForTarget.applyPreProcessDelta(draftDelta) else if (customized) draftTone else state.effectiveToneFor(target.key)
    val hasCuratedTuning = remember(target.key, state.glassIconTuning) {
        state.glassIconTuning.entryForKey(target.key) != null
    }
    val hasStyleOverride = state.toneProfile.styleOverrides.containsKey(target.key)
    val statusLabel = when {
        deltaMode && !draftDelta.isDefault -> "跟随微调"
        !deltaMode && hasStyleOverride -> "独立外观"
        hasCuratedTuning -> "精选优化"
        else -> "跟随全局"
    }

    val allGlassPresets = remember(hasBackdrop) { if (hasBackdrop) activeBackdropPresets() else emptyList() }
    val glassCategories = remember(allGlassPresets) {
        if (!hasBackdrop) emptyList()
        else listOf(GlassLookCategory.ALL) + GlassLookCategory.entries.filter { cat ->
            cat != GlassLookCategory.ALL && allGlassPresets.any { it.category == cat }
        }
    }
    val filteredGlassPresets = remember(hasBackdrop, glassCategory, allGlassPresets) {
        if (!hasBackdrop) emptyList()
        else if (glassCategory == GlassLookCategory.ALL) allGlassPresets
        else allGlassPresets.filter { it.category == glassCategory }
    }

    val allTonePresets = remember(hasBackdrop) { if (hasBackdrop) emptyList() else activeUniversalTonePresets() }
    val toneCategories = remember(hasBackdrop) {
        if (hasBackdrop) emptyList() else activeToneCategories()
    }
    val filteredTonePresets = remember(hasBackdrop, toneCategory, allTonePresets) {
        if (hasBackdrop) emptyList()
        else if (toneCategory == ToneLookCategory.ALL) allTonePresets
        else allTonePresets.filter { it.category == toneCategory }
    }

    val compareStage: @Composable () -> Unit = {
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
            iconSize = if (useTwoPane) 82 else 68,
        )
    }

    val controlsPane: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            OrangeSegmentedTabRow(
                tabs = listOf("跟随全局微调", "独立外观"),
                selectedIndex = if (deltaMode) 0 else 1,
                onTabSelected = { idx ->
                    val nextDelta = (idx == 0)
                    if (nextDelta != deltaMode) {
                        deltaMode = nextDelta
                        if (nextDelta && state.toneProfile.styleOverrides.containsKey(target.key)) {
                            applyDelta(draftDelta)
                        }
                    }
                },
                accentSelected = true,
                height = UiHeight.SegmentedTab,
                cornerRadius = UiRadius.Card,
            )
            Spacer(Modifier.height(8.dp))

            if (deltaMode) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(bottom = 16.dp),
                ) {
                    StudioSectionTitle("微调偏移（切换全局预设仍保留）")
                    ToneColorSliders(tone = draftDelta, includeScale = true) { next ->
                        applyDelta(next)
                    }
                }
            } else {
                OrangeSegmentedTabRow(
                    tabs = layerTabs,
                    selectedIndex = tabIndex,
                    onTabSelected = { tabIndex = it },
                    height = UiHeight.SegmentedTab,
                    cornerRadius = UiRadius.Card,
                )
                Spacer(Modifier.height(8.dp))

                when (tabIndex) {
                    0 -> Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val catRowState = rememberLazyListState()
                        LazyRow(
                            state = catRowState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .orangeEdgeFade(
                                    fadeStart = catRowState.canScrollBackward,
                                    fadeEnd = catRowState.canScrollForward,
                                    fadeWidth = 20.dp,
                                ),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (hasBackdrop) {
                                items(glassCategories, key = { it.name }) { cat ->
                                    OrangeChip(
                                        label = cat.label,
                                        selected = glassCategory == cat,
                                        minHeight = UiHeight.ChipCompact,
                                        onClick = { glassCategory = cat },
                                    )
                                }
                            } else {
                                items(toneCategories, key = { it.name }) { cat ->
                                    OrangeChip(
                                        label = cat.label,
                                        selected = toneCategory == cat,
                                        minHeight = UiHeight.ChipCompact,
                                        onClick = { toneCategory = cat },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 104.dp),
                            modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (hasBackdrop) {
                                items(filteredGlassPresets, key = { it.id }) { preset ->
                                    val (tunedBd, tunedTn) = remember(preset.id, target.key, state.glassIconTuning) {
                                        preset.tunedFor(target.key, state.glassIconTuning)
                                    }
                                    StudioPresetGridCard(
                                        loader = state.iconLoader,
                                        sampleKey = target.key,
                                        label = preset.name,
                                        backdrop = tunedBd,
                                        tone = tunedTn,
                                        brandColors = state.brandColors,
                                        darkStage = preset.darkCardStage,
                                        selected = customized && preset.matches(draftBackdrop, draftTone),
                                        onClick = { applyStyle(tunedBd, tunedTn) },
                                    )
                                }
                            } else {
                                items(filteredTonePresets, key = { it.id }) { preset ->
                                    val ovBd = if (preset.overlay != IconBackdrop.OVERLAY_NONE) {
                                        IconBackdrop.NONE.withOverlay(preset.overlay, preset.overlayStrength)
                                    } else null
                                    StudioPresetGridCard(
                                        loader = state.iconLoader,
                                        sampleKey = target.key,
                                        label = preset.name,
                                        backdrop = ovBd,
                                        tone = preset.tone,
                                        darkStage = preset.darkCardStage,
                                        selected = customized && preset.matches(draftTone, draftBackdrop),
                                        onClick = {
                                            applyStyle(
                                                preset.applyOverlayTo(draftBackdrop),
                                                preset.applyTo(draftTone),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    1 -> Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(bottom = 16.dp),
                    ) {
                        if (hasBackdrop) {
                            GlassBackdropLayerTab(
                                state = state,
                                sampleKey = target.key,
                                backdrop = draftBackdrop,
                                tone = draftTone,
                                locked = false,
                                onToggleLock = {},
                                showLock = false,
                                onClearBackdrop = {
                                    applyStyle(
                                        IconBackdrop.NONE.withOverlay(draftBackdrop.plateOverlay, draftBackdrop.plateOverlayStrength),
                                        draftTone,
                                    )
                                },
                                onUpdateBackdrop = { applyStyle(it, draftTone) },
                                onApplyPair = { nb, nt -> applyStyle(nb, nt) },
                                onPickBackdropImage = onPickBackdropImage,
                            )
                        } else {
                            StudioColorHarmonyAndPreToneSection(
                                state = state,
                                sampleKey = target.key,
                                tone = draftTone,
                                showMinimalPalette = true,
                                showPreToneSection = true,
                                fallbackUnsupportedToOriginal = true,
                                onUpdateTone = { applyStyle(draftBackdrop, it) },
                            )
                        }
                    }
                    2 -> Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(bottom = 16.dp),
                    ) {
                        GlassBodyLayerTab(
                            state = state,
                            sampleKey = target.key,
                            backdrop = draftBackdrop,
                            tone = draftTone,
                            locked = false,
                            onToggleLock = {},
                            showLock = false,
                            showHarmonySection = hasBackdrop,
                            onUpdateTone = { applyStyle(draftBackdrop, it) },
                        )
                    }
                    else -> Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .orangeOverScroll()
                            .padding(bottom = 16.dp),
                    ) {
                        StudioOverlayLayerTab(
                            state = state,
                            sampleKey = target.key,
                            backdrop = draftBackdrop,
                            tone = draftTone,
                            locked = false,
                            onToggleLock = {},
                            showLock = false,
                            onClearOverlay = {
                                applyStyle(
                                    if (hasBackdrop) draftBackdrop.withOverlay(IconBackdrop.OVERLAY_NONE, 0) else IconBackdrop.NONE,
                                    draftTone,
                                )
                            },
                            onUpdateBackdrop = { applyStyle(it, draftTone) },
                        )
                    }
                }
            }
        }
    }

    FullWidthSubPageScaffold(
        title = target.label,
        contentPadding = contentPadding,
        onBack = onBack,
        actions = {
            OrangeChip(
                label = if (darkBg) "浅底" else "深底",
                minHeight = UiHeight.ChipCompact,
                onClick = { darkBg = !darkBg },
            )
            if (customized) {
                Spacer(Modifier.width(4.dp))
                OrangeChip(
                    label = "恢复全局",
                    minHeight = UiHeight.ChipCompact,
                    onClick = {
                        state.clearSingleToneLive(target.key)
                        draftDelta = IconTone.DEFAULT
                        draftBackdrop = baseGlobalBdForTarget ?: IconBackdrop.NONE
                        draftTone = baseGlobalToneForTarget
                        customized = false
                    },
                )
            }
        },
    ) {
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = UiSpace.TwoPaneMasterWidth,
                masterPane = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = UiSpace.ScreenHorizontal, end = 12.dp, top = 8.dp, bottom = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            compareStage()
                            OrangeText(
                                text = "当前状态：$statusLabel",
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                            )
                        }
                    }
                },
                detailPane = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 8.dp, end = UiSpace.ScreenHorizontal, top = 8.dp, bottom = 12.dp),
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
                    .padding(horizontal = UiSpace.ScreenHorizontal),
            ) {
                Spacer(Modifier.height(6.dp))
                compareStage()
                Spacer(Modifier.height(10.dp))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    controlsPane()
                }
            }
        }
    }
}
