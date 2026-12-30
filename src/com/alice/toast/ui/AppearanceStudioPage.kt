package com.alice.toast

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeEdgeFade
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import kotlin.math.roundToInt
import kotlin.random.Random

private val BACKDROP_STUDIO_TABS = listOf("预设", "底板", "本体", "上层", "大小")
private val TONE_STUDIO_TABS = listOf("预设", "调色", "本体", "上层", "大小")

/**
 * Unified full-screen appearance studio replacing separate GlassStylesPage, ToneStudioPage,
 * and the floating size dock. Adapts cleanly between phone layout and foldable/wide two-pane.
 */
@Composable
internal fun AppearanceStudioPage(
    state: ToastAppState,
    initialTab: Int = 0,
    contentPadding: PaddingValues,
    onPickWallpaper: () -> Unit,
    onPickBackdropImage: () -> Unit,
    onBack: () -> Unit,
) {
    val hasBackdrop = state.hasBackdropStudio
    val tabs = if (hasBackdrop) BACKDROP_STUDIO_TABS else TONE_STUDIO_TABS

    var proMode by remember(initialTab) { mutableStateOf(initialTab != 0) }
    var activeTabIndex by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, tabs.lastIndex)) }
    var glassCategory by remember { mutableStateOf(GlassLookCategory.ALL) }
    var toneCategory by remember { mutableStateOf(ToneLookCategory.ALL) }
    var sampleIndex by remember { mutableIntStateOf(0) }
    var lockedTabs by remember { mutableStateOf(emptySet<Int>()) }
    var onlyFavorites by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val backdrop = state.effectiveBackdrop()
    val tone = state.effectiveGlobalTone()
    val canReset = canResetAppearanceStudio(backdrop, tone, hasBackdrop)

    val sampleOptions = remember(state.library) { studioSampleIconOptions(state) }
    val safeSampleIndex = sampleIndex.coerceIn(0, sampleOptions.lastIndex)
    val (sampleKey, sampleLabel) = sampleOptions[safeSampleIndex]
    val previewRowIcons = remember(sampleOptions) { sampleOptions.take(5) }
    val previewGridIcons = remember(sampleOptions) { sampleOptions.take(9) }

    val allGlassPresets = remember(hasBackdrop) { if (hasBackdrop) activeBackdropPresets() else emptyList() }
    val glassCategories = remember(allGlassPresets) {
        if (!hasBackdrop) emptyList()
        else GlassLookCategory.entries.filter { cat ->
            cat != GlassLookCategory.ALL && allGlassPresets.any { it.category == cat }
        }
    }
    val filteredGlassPresets = remember(hasBackdrop, glassCategory, allGlassPresets, onlyFavorites, searchQuery, state.favoritePresetIds) {
        if (!hasBackdrop) emptyList()
        else {
            val base = if (glassCategory == GlassLookCategory.ALL) allGlassPresets
            else allGlassPresets.filter { it.category == glassCategory }
            val q = searchQuery.trim()
            val matched = base.filter { p ->
                (!onlyFavorites || p.id in state.favoritePresetIds) &&
                    (q.isEmpty() || p.name.contains(q, ignoreCase = true))
            }
            if (glassCategory == GlassLookCategory.ALL && !onlyFavorites && q.isEmpty()) {
                matched.filter { it.id in state.favoritePresetIds } + matched.filterNot { it.id in state.favoritePresetIds }
            } else matched
        }
    }

    val allTonePresets = remember(hasBackdrop) { if (hasBackdrop) emptyList() else activeUniversalTonePresets() }
    val toneCategories = remember(hasBackdrop) {
        if (hasBackdrop) emptyList() else activeToneCategories().filter { it != ToneLookCategory.ALL }
    }
    val filteredTonePresets = remember(hasBackdrop, toneCategory, allTonePresets, onlyFavorites, searchQuery, state.favoritePresetIds) {
        if (hasBackdrop) emptyList()
        else {
            val base = if (toneCategory == ToneLookCategory.ALL) allTonePresets
            else allTonePresets.filter { it.category == toneCategory }
            val q = searchQuery.trim()
            val matched = base.filter { p ->
                (!onlyFavorites || p.id in state.favoritePresetIds) &&
                    (q.isEmpty() || p.name.contains(q, ignoreCase = true))
            }
            if (toneCategory == ToneLookCategory.ALL && !onlyFavorites && q.isEmpty()) {
                matched.filter { it.id in state.favoritePresetIds } + matched.filterNot { it.id in state.favoritePresetIds }
            } else matched
        }
    }

    fun updateBackdrop(next: IconBackdrop, recordUndo: Boolean = false) {
        if (recordUndo) state.pushAppearanceUndoSnapshot()
        state.comparingOriginalAppearance = false
        state.ensureAppearanceDraftInitialized()
        val sanitized = if (hasBackdrop) next
        else IconBackdrop.NONE
            .withOverlay(next.plateOverlay, next.plateOverlayStrength)
            .copy(official = tone.official, local = tone.local)
        state.updateBackdropDraft(sanitized)
    }

    fun updateTone(next: IconTone, recordUndo: Boolean = false) {
        if (recordUndo) state.pushAppearanceUndoSnapshot()
        state.comparingOriginalAppearance = false
        state.ensureAppearanceDraftInitialized()
        state.updateToneDraft(next)
    }

    fun applyPair(nextBd: IconBackdrop, nextTone: IconTone, recordUndo: Boolean = false) {
        if (recordUndo) state.pushAppearanceUndoSnapshot()
        state.updateAppearanceLive(nextBd, nextTone)
    }

    fun toggleLock(tab: Int) {
        lockedTabs = if (tab in lockedTabs) lockedTabs - tab else lockedTabs + tab
    }

    fun applyGlassPresetWithLocks(nextBd: IconBackdrop, nextTone: IconTone) {
        val mergedPlate = if (1 in lockedTabs) backdrop else nextBd
        val finalBd = when {
            3 in lockedTabs -> mergedPlate.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
            1 in lockedTabs -> mergedPlate.withOverlay(nextBd.plateOverlay, nextBd.plateOverlayStrength)
            else -> mergedPlate
        }.copy(official = backdrop.official, local = backdrop.local)
        val finalTone = if (2 in lockedTabs) tone
        else nextTone.copy(scale = tone.scale, official = tone.official, local = tone.local)
        state.pushAppearanceUndoSnapshot()
        applyPair(finalBd, finalTone)
        state.markPresetBaseline(finalBd, finalTone)
    }

    fun applyTonePresetWithLocks(nextTone: IconTone, nextBackdrop: IconBackdrop) {
        val mergedTone = when {
            1 in lockedTabs && 2 in lockedTabs -> tone
            1 in lockedTabs -> nextTone.copy(
                brightness = tone.brightness,
                warmth = tone.warmth,
                saturation = tone.saturation,
                contrast = tone.contrast,
                colorHarmony = tone.colorHarmony,
                colorHarmonyStrength = tone.colorHarmonyStrength,
                fgCustomColor = if (tone.colorHarmony == IconTone.HARMONY_WALLPAPER || tone.colorHarmony == IconTone.HARMONY_SPLIT_TONE || tone.colorHarmony == IconTone.HARMONY_HUE_SHIFT) tone.fgCustomColor else nextTone.fgCustomColor,
                fgSecondaryColor = if (tone.colorHarmony == IconTone.HARMONY_SPLIT_TONE) tone.fgSecondaryColor else nextTone.fgSecondaryColor,
                scale = tone.scale,
                official = tone.official,
                local = tone.local,
            )
            2 in lockedTabs -> tone.copy(
                brightness = nextTone.brightness,
                warmth = nextTone.warmth,
                saturation = nextTone.saturation,
                contrast = nextTone.contrast,
                colorHarmony = nextTone.colorHarmony,
                colorHarmonyStrength = nextTone.colorHarmonyStrength,
                fgCustomColor = if (nextTone.colorHarmony == IconTone.HARMONY_WALLPAPER || nextTone.colorHarmony == IconTone.HARMONY_SPLIT_TONE || nextTone.colorHarmony == IconTone.HARMONY_HUE_SHIFT) nextTone.fgCustomColor else tone.fgCustomColor,
                fgSecondaryColor = if (nextTone.colorHarmony == IconTone.HARMONY_SPLIT_TONE) nextTone.fgSecondaryColor else tone.fgSecondaryColor,
                scale = tone.scale,
                official = tone.official,
                local = tone.local,
            )
            else -> nextTone.copy(scale = tone.scale, official = tone.official, local = tone.local)
        }
        val mergedBd = if (3 in lockedTabs) backdrop
        else IconBackdrop.NONE
            .withOverlay(nextBackdrop.plateOverlay, nextBackdrop.plateOverlayStrength)
            .copy(official = tone.official, local = tone.local)
        state.pushAppearanceUndoSnapshot()
        applyPair(mergedBd, mergedTone)
        state.markPresetBaseline(mergedBd, mergedTone)
    }

    val onResetStudio: () -> Unit = {
        state.pushAppearanceUndoSnapshot()
        state.comparingOriginalAppearance = false
        state.resetAppearanceStudioDraft()
    }
    val onToggleCompare: () -> Unit = {
        state.comparingOriginalAppearance = !state.comparingOriginalAppearance
    }
    val onApplyHarmony: () -> Unit = {
        if (hasBackdrop) state.applyGlassWallpaperHarmony()
        else state.applyUniversalWallpaperHarmony()
    }

    val colors = OrangeTheme.colors
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout

    val controlsPane: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            OrangeSegmentedTabRow(
                tabs = listOf("默认", "专业"),
                selectedIndex = if (proMode) 1 else 0,
                onTabSelected = { proMode = it == 1 },
                accentSelected = false,
                height = UiHeight.ActionButton,
                cornerRadius = UiRadius.Card,
            )
            Spacer(Modifier.height(8.dp))

            if (!proMode) {
                val showSavedQuick = !onlyFavorites && searchQuery.isBlank() &&
                    (if (hasBackdrop) glassCategory == GlassLookCategory.ALL else toneCategory == ToneLookCategory.ALL) &&
                    state.savedAppearancePresets.isNotEmpty()
                val quickCatScroll = rememberLazyListState()
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                    contentPadding = PaddingValues(bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "quick_panel", span = { GridItemSpan(maxLineSpan) }) {
                        LiquidGlassQuickPanel(
                            state = state,
                            hasBackdrop = hasBackdrop,
                            backdrop = backdrop,
                            tone = tone,
                            sampleKey = sampleKey,
                            onCommitGesture = { state.pushAppearanceUndoSnapshot() },
                            onApplyPairLive = { nb, nt -> applyPair(nb, nt, recordUndo = false) },
                            onApplyPair = { nb, nt -> applyPair(nb, nt, recordUndo = true) },
                            onPickWallpaper = onPickWallpaper,
                        )
                    }
                    item(key = "presets_header", span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OrangeText(
                                    text = "风格预设",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeChip(
                                    label = if (searchQuery.isNotEmpty()) "搜:$searchQuery" else "搜索",
                                    selected = showSearch || searchQuery.isNotEmpty(),
                                    minHeight = UiHeight.ChipCompact,
                                    onClick = {
                                        showSearch = !showSearch
                                        if (!showSearch) searchQuery = ""
                                    },
                                )
                            }
                            LazyRow(
                                state = quickCatScroll,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .orangeEdgeFade(
                                        fadeStart = quickCatScroll.canScrollBackward,
                                        fadeEnd = quickCatScroll.canScrollForward,
                                        fadeWidth = 18.dp,
                                    ),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                item(key = "q_all") {
                                    val isAll = !onlyFavorites && (if (hasBackdrop) glassCategory == GlassLookCategory.ALL else toneCategory == ToneLookCategory.ALL)
                                    OrangeChip(
                                        label = "全部",
                                        selected = isAll,
                                        minHeight = UiHeight.ChipCompact,
                                        onClick = {
                                            onlyFavorites = false
                                            if (hasBackdrop) glassCategory = GlassLookCategory.ALL
                                            else toneCategory = ToneLookCategory.ALL
                                        },
                                    )
                                }
                                item(key = "q_fav") {
                                    OrangeChip(
                                        label = if (state.favoritePresetIds.isEmpty()) "收藏" else "收藏 ${state.favoritePresetIds.size}",
                                        selected = onlyFavorites,
                                        minHeight = UiHeight.ChipCompact,
                                        onClick = { onlyFavorites = !onlyFavorites },
                                    )
                                }
                                if (hasBackdrop) {
                                    items(glassCategories, key = { "q_${it.name}" }) { cat ->
                                        OrangeChip(
                                            label = cat.label,
                                            selected = !onlyFavorites && glassCategory == cat,
                                            minHeight = UiHeight.ChipCompact,
                                            onClick = {
                                                onlyFavorites = false
                                                glassCategory = cat
                                            },
                                        )
                                    }
                                } else {
                                    items(toneCategories, key = { "q_${it.name}" }) { cat ->
                                        OrangeChip(
                                            label = cat.label,
                                            selected = !onlyFavorites && toneCategory == cat,
                                            minHeight = UiHeight.ChipCompact,
                                            onClick = {
                                                onlyFavorites = false
                                                toneCategory = cat
                                            },
                                        )
                                    }
                                }
                            }
                            if (showSearch) {
                                OrangeTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = "搜索预设名称…",
                                )
                            }
                        }
                    }
                    if (showSavedQuick) {
                        items(state.savedAppearancePresets, key = { "q_saved_${it.id}" }) { saved ->
                            StudioPresetGridCard(
                                loader = state.iconLoader,
                                sampleKey = sampleKey,
                                label = saved.name,
                                backdrop = if (hasBackdrop) saved.backdrop else saved.backdrop.takeIf { it.hasOverlay() },
                                tone = saved.tone,
                                tuning = state.glassIconTuning,
                                brandColors = state.brandColors,
                                darkStage = IconBackdrop.needsDarkPreview(saved.backdrop, saved.tone),
                                selected = saved.matches(backdrop, tone),
                                onClick = {
                                    if (hasBackdrop) {
                                        applyGlassPresetWithLocks(
                                            saved.backdrop.copy(official = backdrop.official, local = backdrop.local),
                                            saved.tone.copy(scale = tone.scale, official = tone.official, local = tone.local),
                                        )
                                    } else {
                                        applyTonePresetWithLocks(
                                            saved.tone.copy(scale = tone.scale, official = tone.official, local = tone.local),
                                            saved.backdrop.copy(official = tone.official, local = tone.local),
                                        )
                                    }
                                },
                            )
                        }
                    }
                    if (hasBackdrop) {
                        items(filteredGlassPresets, key = { "q_${it.id}" }) { preset ->
                            StudioPresetGridCard(
                                loader = state.iconLoader,
                                sampleKey = sampleKey,
                                label = preset.name,
                                backdrop = preset.backdrop,
                                tone = preset.tone,
                                tuning = state.glassIconTuning,
                                brandColors = state.brandColors,
                                darkStage = preset.darkCardStage,
                                selected = preset.matches(backdrop, tone),
                                favorite = preset.id in state.favoritePresetIds,
                                onToggleFavorite = { state.toggleFavoritePreset(preset.id) },
                                onClick = {
                                    val (nb, nt) = preset.applyTo(backdrop, tone)
                                    applyGlassPresetWithLocks(nb, nt)
                                },
                            )
                        }
                    } else {
                        items(filteredTonePresets, key = { "q_${it.id}" }) { preset ->
                            StudioPresetGridCard(
                                loader = state.iconLoader,
                                sampleKey = sampleKey,
                                label = preset.name,
                                backdrop = if (preset.overlay != IconBackdrop.OVERLAY_NONE) {
                                    IconBackdrop.NONE.withOverlay(preset.overlay, preset.overlayStrength)
                                } else null,
                                tone = preset.tone,
                                darkStage = preset.darkCardStage,
                                selected = preset.matches(tone, backdrop),
                                favorite = preset.id in state.favoritePresetIds,
                                onToggleFavorite = { state.toggleFavoritePreset(preset.id) },
                                onClick = { applyTonePresetWithLocks(preset.applyTo(tone), preset.applyOverlayTo(backdrop)) },
                            )
                        }
                    }
                }
            } else {
            val tabLabels = tabs.mapIndexed { idx, label -> if (idx in lockedTabs) "$label·锁" else label }
            OrangeSegmentedTabRow(
                tabs = tabLabels,
                selectedIndex = activeTabIndex,
                onTabSelected = { activeTabIndex = it },
                accentSelected = false,
                height = UiHeight.SegmentedTab,
                cornerRadius = UiRadius.Card,
            )
            Spacer(Modifier.height(8.dp))

            when (activeTabIndex) {
                0 -> StudioPresetsTab(
                    state = state,
                    hasBackdrop = hasBackdrop,
                    backdrop = backdrop,
                    tone = tone,
                    tabs = tabs,
                    lockedTabs = lockedTabs,
                    onClearLocks = { lockedTabs = emptySet() },
                    onlyFavorites = onlyFavorites,
                    onToggleOnlyFavorites = { onlyFavorites = !onlyFavorites },
                    showSearch = showSearch,
                    onToggleSearch = {
                        showSearch = !showSearch
                        if (!showSearch) searchQuery = ""
                    },
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    sampleKey = sampleKey,
                    sampleLabel = sampleLabel,
                    showSampleSwitch = sampleOptions.size > 1,
                    onCycleSample = { sampleIndex = (safeSampleIndex + 1) % sampleOptions.size },
                    allGlassPresets = allGlassPresets,
                    glassCategories = glassCategories,
                    filteredGlassPresets = filteredGlassPresets,
                    selectedGlassCategory = glassCategory,
                    onSelectGlassCategory = {
                        onlyFavorites = false
                        glassCategory = it
                    },
                    allTonePresets = allTonePresets,
                    toneCategories = toneCategories,
                    filteredTonePresets = filteredTonePresets,
                    selectedToneCategory = toneCategory,
                    onSelectToneCategory = {
                        onlyFavorites = false
                        toneCategory = it
                    },
                    onUpdateBackdrop = { updateBackdrop(it, recordUndo = true) },
                    onUpdateTone = { updateTone(it, recordUndo = true) },
                    onApplyPair = { nb, nt -> applyPair(nb, nt, recordUndo = true) },
                    onApplyGlassPreset = ::applyGlassPresetWithLocks,
                    onApplyTonePreset = ::applyTonePresetWithLocks,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                1 -> Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(bottom = 14.dp),
                ) {
                    if (hasBackdrop) {
                        GlassBackdropLayerTab(
                            state = state,
                            sampleKey = sampleKey,
                            backdrop = backdrop,
                            tone = tone,
                            locked = 1 in lockedTabs,
                            onToggleLock = { toggleLock(1) },
                            onClearBackdrop = {
                                updateBackdrop(
                                    IconBackdrop.NONE
                                        .withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
                                        .copy(official = backdrop.official, local = backdrop.local),
                                    recordUndo = true,
                                )
                            },
                            onUpdateBackdrop = ::updateBackdrop,
                            onApplyPair = { nb, nt -> applyPair(nb, nt, recordUndo = true) },
                            onPickBackdropImage = onPickBackdropImage,
                        )
                    } else {
                        StudioColorTab(
                            state = state,
                            sampleKey = sampleKey,
                            tone = tone,
                            locked = 1 in lockedTabs,
                            onToggleLock = { toggleLock(1) },
                            onUpdateTone = { updateTone(it, recordUndo = true) },
                        )
                    }
                }
                2 -> Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(bottom = 14.dp),
                ) {
                    GlassBodyLayerTab(
                        state = state,
                        sampleKey = sampleKey,
                        backdrop = backdrop,
                        tone = tone,
                        locked = 2 in lockedTabs,
                        onToggleLock = { toggleLock(2) },
                        showHarmonySection = hasBackdrop,
                        onUpdateTone = { updateTone(it, recordUndo = true) },
                    )
                }
                3 -> Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(bottom = 14.dp),
                ) {
                    StudioOverlayLayerTab(
                        state = state,
                        sampleKey = sampleKey,
                        backdrop = backdrop,
                        tone = tone,
                        locked = 3 in lockedTabs,
                        onToggleLock = { toggleLock(3) },
                        onClearOverlay = {
                            updateBackdrop(
                                if (hasBackdrop) backdrop.withOverlay(IconBackdrop.OVERLAY_NONE, 0)
                                else IconBackdrop.NONE.copy(official = tone.official, local = tone.local),
                                recordUndo = true,
                            )
                        },
                        onUpdateBackdrop = { updateBackdrop(it, recordUndo = true) },
                    )
                }
                else -> Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(bottom = 14.dp),
                ) {
                    StudioSizeAndScopeTab(
                        state = state,
                        hasBackdrop = hasBackdrop,
                        backdrop = backdrop,
                        tone = tone,
                        onUpdateBackdrop = ::updateBackdrop,
                        onUpdateTone = { updateTone(it, recordUndo = true) },
                        onOpenOverrides = { state.showOverridesSheet = true },
                    )
                }
            }
        }
        }
    }

    FullWidthSubPageScaffold(
        title = "外观工坊",
        contentPadding = contentPadding,
        onBack = onBack,
        actions = {
            OrangeIconButton(
                onClick = { if (state.canUndoAppearance) state.undoAppearanceDraft() },
                size = UiHeight.ActionButton,
                useGlass = false,
            ) {
                ToastUndoIcon(
                    size = 16.dp,
                    tint = if (state.canUndoAppearance) colors.textPrimary else colors.textTertiary.copy(alpha = 0.35f),
                )
            }
            OrangeIconButton(
                onClick = { if (state.canRedoAppearance) state.redoAppearanceDraft() },
                size = UiHeight.ActionButton,
                useGlass = false,
            ) {
                ToastRedoIcon(
                    size = 16.dp,
                    tint = if (state.canRedoAppearance) colors.textPrimary else colors.textTertiary.copy(alpha = 0.35f),
                )
            }
            Spacer(Modifier.width(2.dp))
            OrangeChip(
                label = if (state.savedAppearancePresets.isEmpty()) "配方" else "配方 ${state.savedAppearancePresets.size}",
                minHeight = UiHeight.Chip,
                onClick = { state.showAppearanceRecipeSheet = true },
            )
        },
    ) {
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = UiSpace.TwoPaneMasterWidth,
                masterPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = UiSpace.ScreenHorizontal, end = 12.dp, top = 6.dp, bottom = 12.dp),
                    ) {
                        StudioLivePreviewStage(
                            state = state,
                            icons = previewGridIcons,
                            compact = false,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                        Spacer(Modifier.height(10.dp))
                        StudioPreviewToolbar(
                            state = state,
                            canReset = canReset,
                            hasDraftChanges = state.hasAppearanceDraftChanges(),
                            comparingOriginal = state.comparingOriginalAppearance,
                            onPickWallpaper = onPickWallpaper,
                            onApplyWallpaperHarmony = onApplyHarmony,
                            onReset = onResetStudio,
                            onToggleCompare = onToggleCompare,
                        )
                    }
                },
                detailPane = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 8.dp, end = UiSpace.ScreenHorizontal, top = 6.dp, bottom = 12.dp),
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
                Spacer(Modifier.height(4.dp))
                StudioLivePreviewStage(
                    state = state,
                    icons = previewRowIcons,
                    compact = true,
                    modifier = Modifier.fillMaxWidth().height(122.dp),
                )
                Spacer(Modifier.height(8.dp))
                StudioPreviewToolbar(
                    state = state,
                    canReset = canReset,
                    hasDraftChanges = state.hasAppearanceDraftChanges(),
                    comparingOriginal = state.comparingOriginalAppearance,
                    onPickWallpaper = onPickWallpaper,
                    onApplyWallpaperHarmony = onApplyHarmony,
                    onReset = onResetStudio,
                    onToggleCompare = onToggleCompare,
                )
                Spacer(Modifier.height(8.dp))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    controlsPane()
                }
            }
        }
    }
}

@Composable
private fun StudioPresetsTab(
    state: ToastAppState,
    hasBackdrop: Boolean,
    backdrop: IconBackdrop,
    tone: IconTone,
    tabs: List<String>,
    lockedTabs: Set<Int>,
    onClearLocks: () -> Unit,
    onlyFavorites: Boolean,
    onToggleOnlyFavorites: () -> Unit,
    showSearch: Boolean,
    onToggleSearch: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    sampleKey: String,
    sampleLabel: String,
    showSampleSwitch: Boolean,
    onCycleSample: () -> Unit,
    allGlassPresets: List<GlassLookPreset>,
    glassCategories: List<GlassLookCategory>,
    filteredGlassPresets: List<GlassLookPreset>,
    selectedGlassCategory: GlassLookCategory,
    onSelectGlassCategory: (GlassLookCategory) -> Unit,
    allTonePresets: List<ToneLookPreset>,
    toneCategories: List<ToneLookCategory>,
    filteredTonePresets: List<ToneLookPreset>,
    selectedToneCategory: ToneLookCategory,
    onSelectToneCategory: (ToneLookCategory) -> Unit,
    onUpdateBackdrop: (IconBackdrop) -> Unit,
    onUpdateTone: (IconTone) -> Unit,
    onApplyPair: (IconBackdrop, IconTone) -> Unit,
    onApplyGlassPreset: (IconBackdrop, IconTone) -> Unit,
    onApplyTonePreset: (IconTone, IconBackdrop) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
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
            item(key = "cat_all") {
                val isAll = !onlyFavorites && (if (hasBackdrop) selectedGlassCategory == GlassLookCategory.ALL else selectedToneCategory == ToneLookCategory.ALL)
                OrangeChip(
                    label = "全部",
                    selected = isAll,
                    minHeight = UiHeight.Chip,
                    onClick = {
                        if (hasBackdrop) onSelectGlassCategory(GlassLookCategory.ALL)
                        else onSelectToneCategory(ToneLookCategory.ALL)
                    },
                )
            }
            item(key = "fav_filter") {
                OrangeChip(
                    label = if (state.favoritePresetIds.isEmpty()) "收藏" else "收藏 ${state.favoritePresetIds.size}",
                    selected = onlyFavorites,
                    minHeight = UiHeight.Chip,
                    onClick = onToggleOnlyFavorites,
                )
            }
            if (hasBackdrop) {
                items(glassCategories, key = { it.name }) { cat ->
                    OrangeChip(
                        label = cat.label,
                        selected = !onlyFavorites && selectedGlassCategory == cat,
                        minHeight = UiHeight.Chip,
                        onClick = { onSelectGlassCategory(cat) },
                    )
                }
            } else {
                items(toneCategories, key = { it.name }) { cat ->
                    OrangeChip(
                        label = cat.label,
                        selected = !onlyFavorites && selectedToneCategory == cat,
                        minHeight = UiHeight.Chip,
                        onClick = { onSelectToneCategory(cat) },
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Row 2: Compact utility strip
        val utilRowState = rememberLazyListState()
        LazyRow(
            state = utilRowState,
            modifier = Modifier
                .fillMaxWidth()
                .orangeEdgeFade(
                    fadeStart = utilRowState.canScrollBackward,
                    fadeEnd = utilRowState.canScrollForward,
                    fadeWidth = 20.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
                item(key = "search_toggle") {
                    OrangeChip(
                        label = if (searchQuery.isNotEmpty()) "搜:$searchQuery" else "搜索",
                        selected = showSearch || searchQuery.isNotEmpty(),
                        minHeight = UiHeight.ChipCompact,
                        onClick = onToggleSearch,
                    )
                }
                item(key = "shuffle") {
                    OrangeChip(
                        label = "随机",
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            if (hasBackdrop) {
                                val pool = filteredGlassPresets.filterNot { it.matches(backdrop, tone) }.ifEmpty { allGlassPresets }
                                if (pool.isNotEmpty()) {
                                    val pick = pool[Random.nextInt(pool.size)]
                                    val (nb, nt) = pick.applyTo(backdrop, tone)
                                    onApplyGlassPreset(nb, nt)
                                    state.toast("抽中预设「${pick.name}」")
                                }
                            } else {
                                val pool = filteredTonePresets.filterNot { it.matches(tone, backdrop) }.ifEmpty { allTonePresets }
                                if (pool.isNotEmpty()) {
                                    val pick = pool[Random.nextInt(pool.size)]
                                    onApplyTonePreset(pick.applyTo(tone), pick.applyOverlayTo(backdrop))
                                    state.toast("抽中预设「${pick.name}」")
                                }
                            }
                        },
                    )
                }
                item(key = "remix") {
                    OrangeChip(
                        label = "混搭",
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            if (hasBackdrop) {
                                val res = remixThreeLayerBackdrop(
                                    curBackdrop = backdrop,
                                    curTone = tone,
                                    lockBackdrop = 1 in lockedTabs,
                                    lockBody = 2 in lockedTabs,
                                    lockOverlay = 3 in lockedTabs,
                                )
                                onApplyPair(res.backdrop, res.tone)
                                state.toast(res.summary)
                            } else {
                                val res = remixThreeLayerTone(
                                    curBackdrop = backdrop,
                                    curTone = tone,
                                    lockColor = 1 in lockedTabs,
                                    lockBody = 2 in lockedTabs,
                                    lockOverlay = 3 in lockedTabs,
                                )
                                onApplyPair(res.backdrop, res.tone)
                                state.toast(res.summary)
                            }
                        },
                    )
                }
                if (showSampleSwitch) {
                    item(key = "sample_switch") {
                        OrangeChip(
                            label = "样板 · $sampleLabel",
                            minHeight = UiHeight.ChipCompact,
                            onClick = onCycleSample,
                        )
                    }
                }
                if (tone.fgStyle == IconTone.FG_STICKER_BORDER) {
                    item(key = "sticker_holo") {
                        val holoOn = tone.colorHarmony == IconTone.HARMONY_CYBER_COOL
                        OrangeChip(
                            label = "幻彩",
                            selected = holoOn,
                            minHeight = UiHeight.ChipCompact,
                            onClick = {
                                onUpdateTone(
                                    if (holoOn) tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                                    else tone.copy(fgTint = 100, fgEmboss = 76, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100),
                                )
                            },
                        )
                    }
                }
                if (tone.fgStyle == IconTone.FG_DUOTONE_REMAP) {
                    item(key = "mac84_invert") {
                        OrangeChip(
                            label = "反色",
                            minHeight = UiHeight.ChipCompact,
                            onClick = {
                                onUpdateTone(tone.copy(fgCustomColor = tone.fgSecondaryColor, fgSecondaryColor = tone.fgCustomColor))
                            },
                        )
                    }
                }
                if (tone.fgStyle == IconTone.FG_DOT_MATRIX) {
                    item(key = "dotmatrix_mode") {
                        val isNothing = tone.colorHarmony == IconTone.HARMONY_NOTHING_RED
                        val mono = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                        OrangeChip(
                            label = if (isNothing) "红白" else if (mono) "单色" else "原彩",
                            selected = isNothing || mono,
                            minHeight = UiHeight.ChipCompact,
                            onClick = {
                                onUpdateTone(
                                    when {
                                        mono -> tone.copy(fgCustomColor = 0xFFFF3B30.toInt(), fgSecondaryColor = 0xFF0D1016.toInt(), colorHarmony = IconTone.HARMONY_NOTHING_RED, colorHarmonyStrength = 100)
                                        isNothing -> tone.copy(colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                                        else -> tone.copy(colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                                    },
                                )
                            },
                        )
                    }
                }
                if (!hasBackdrop && tone.fgStyle == IconTone.FG_MINIMAL_IOS18) {
                    item(key = "minimal_mode") {
                        val custom = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                        OrangeChip(
                            label = if (custom) "原彩" else "自选",
                            selected = custom,
                            minHeight = UiHeight.ChipCompact,
                            onClick = {
                                onUpdateTone(
                                    tone.copy(
                                        colorHarmony = if (custom) IconTone.HARMONY_NONE else IconTone.HARMONY_WALLPAPER,
                                        colorHarmonyStrength = if (custom) 0 else 100,
                                    ),
                                )
                            },
                        )
                    }
                }
                if (state.hasDeviatedFromPresetBaseline()) {
                    item(key = "restore_baseline") {
                        OrangeChip(
                            label = "复位预设",
                            minHeight = UiHeight.ChipCompact,
                            onClick = { state.restorePresetBaseline() },
                        )
                    }
                }
                if (lockedTabs.isNotEmpty()) {
                    item(key = "active_locks") {
                        val lockNames = lockedTabs.sorted().mapNotNull { tabs.getOrNull(it) }.joinToString("/")
                        OrangeChip(
                            label = "锁定: $lockNames ×",
                            selected = true,
                            minHeight = UiHeight.ChipCompact,
                            onClick = onClearLocks,
                        )
                    }
                }
        }

        // Contextual quick color / palette strip
        val plateUsesCustomColor = hasBackdrop && backdrop.hasPlate() && (
            ((backdrop.isGlass() || backdrop.isOutline()) && backdrop.glassTint == IconBackdrop.GLASS_TINT_CUSTOM) ||
                (backdrop.style == IconBackdrop.STYLE_BRAND && backdrop.brandMode == IconBackdrop.BRAND_MODE_CUSTOM)
            )
        val fgUsesDual = tone.fgStyle == IconTone.FG_DUOTONE ||
            tone.fgStyle == IconTone.FG_DUOTONE_REMAP ||
            tone.fgStyle == IconTone.FG_ACCENT_REMAP ||
            tone.fgStyle == IconTone.FG_STICKER_BORDER ||
            tone.fgStyle == IconTone.FG_DOT_MATRIX ||
            tone.fgStyle == IconTone.FG_MINIMAL_IOS18 ||
            tone.fgStyle == IconTone.FG_VOXEL_Y2K ||
            tone.fgStyle == IconTone.FG_LIQUID_GLASS ||
            (tone.fgStyle == IconTone.FG_LINE_NEON && tone.colorHarmony == IconTone.HARMONY_WALLPAPER)
        val fgUsesMetal = tone.fgStyle == IconTone.FG_METAL_RELIEF || tone.fgStyle == IconTone.FG_METAL_REMAP
        val plateUsesDual = plateUsesCustomColor && backdrop.dualColorPlate
        val fgUsesCustomColor = tone.fgStyle == IconTone.FG_MONO_CUSTOM ||
            tone.fgStyle == IconTone.FG_OUTLINE_CUSTOM ||
            (!hasBackdrop && tone.colorHarmony == IconTone.HARMONY_WALLPAPER)

        if (fgUsesDual || fgUsesMetal || plateUsesDual) {
            val stripPalettes = palettesForForegroundStyle(tone.fgStyle).let {
                if (fgUsesDual || fgUsesMetal) it else DUOTONE_PALETTES
            }
            Spacer(Modifier.height(6.dp))
            DuotonePaletteStrip(
                selectedStart = if (fgUsesDual || fgUsesMetal) tone.fgCustomColor else backdrop.customColor,
                selectedEnd = if (fgUsesDual || fgUsesMetal) tone.fgSecondaryColor else backdrop.secondaryColor,
                palettes = stripPalettes,
                onSelect = { pal ->
                    when {
                        tone.fgStyle == IconTone.FG_STICKER_BORDER -> onUpdateTone(
                            tone.copy(
                                fgCustomColor = pal.startColor,
                                fgSecondaryColor = pal.endColor,
                                fgTint = if (tone.fgTint == 0) 100 else tone.fgTint,
                                colorHarmony = IconTone.HARMONY_NONE,
                                colorHarmonyStrength = 0,
                            ),
                        )
                        tone.fgStyle == IconTone.FG_DOT_MATRIX ||
                            tone.fgStyle == IconTone.FG_MINIMAL_IOS18 ||
                            tone.fgStyle == IconTone.FG_VOXEL_Y2K ||
                            tone.fgStyle == IconTone.FG_LIQUID_GLASS -> onUpdateTone(
                            tone.copy(
                                fgCustomColor = pal.startColor,
                                fgSecondaryColor = pal.endColor,
                                colorHarmony = IconTone.HARMONY_WALLPAPER,
                                colorHarmonyStrength = 100,
                            ),
                        )
                        fgUsesDual || fgUsesMetal -> onUpdateTone(
                            tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor),
                        )
                        else -> {
                            val nextBd = backdrop.copy(customColor = pal.startColor, secondaryColor = pal.endColor)
                            if (backdrop.style == IconBackdrop.STYLE_BRAND) {
                                val lum = 0.5 * (IconBackdrop.relativeLuminance(pal.startColor) + IconBackdrop.relativeLuminance(pal.endColor))
                                onApplyPair(nextBd, tone.copy(fgStyle = if (lum > 0.56) IconTone.FG_MONO_CHARCOAL else IconTone.FG_MONO_WHITE))
                            } else {
                                onUpdateBackdrop(nextBd)
                            }
                        }
                    }
                },
            )
        } else if (plateUsesCustomColor || fgUsesCustomColor) {
            Spacer(Modifier.height(6.dp))
            MonetQuickColorStrip(
                selected = if (plateUsesCustomColor) backdrop.customColor else tone.fgCustomColor,
                wallpaperColors = state.wallpaperPaletteColors,
                onSelect = { color ->
                    if (plateUsesCustomColor) {
                        val nextBd = backdrop.copy(customColor = color)
                        if (backdrop.style == IconBackdrop.STYLE_BRAND) {
                            val bright = ColorContrastPolicy.isBright(color)
                            onApplyPair(nextBd, tone.copy(fgStyle = if (bright) IconTone.FG_MONO_CHARCOAL else IconTone.FG_MONO_WHITE))
                        } else {
                            onUpdateBackdrop(nextBd)
                        }
                    } else {
                        onUpdateTone(tone.copy(fgCustomColor = color))
                    }
                },
            )
        }

        if (showSearch) {
            Spacer(Modifier.height(6.dp))
            OrangeTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = "搜索预设名称…",
            )
        }
        Spacer(Modifier.height(10.dp))

        val showSaved = !onlyFavorites && searchQuery.isBlank() &&
            (if (hasBackdrop) selectedGlassCategory == GlassLookCategory.ALL else selectedToneCategory == ToneLookCategory.ALL) &&
            state.savedAppearancePresets.isNotEmpty()

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
            contentPadding = PaddingValues(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showSaved) {
                items(state.savedAppearancePresets, key = { "saved_${it.id}" }) { saved ->
                    StudioPresetGridCard(
                        loader = state.iconLoader,
                        sampleKey = sampleKey,
                        label = saved.name,
                        backdrop = if (hasBackdrop) saved.backdrop else saved.backdrop.takeIf { it.hasOverlay() },
                        tone = saved.tone,
                        tuning = state.glassIconTuning,
                        brandColors = state.brandColors,
                        darkStage = IconBackdrop.needsDarkPreview(saved.backdrop, saved.tone),
                        selected = saved.matches(backdrop, tone),
                        onClick = {
                            if (hasBackdrop) {
                                onApplyGlassPreset(
                                    saved.backdrop.copy(official = backdrop.official, local = backdrop.local),
                                    saved.tone.copy(scale = tone.scale, official = tone.official, local = tone.local),
                                )
                            } else {
                                onApplyTonePreset(
                                    saved.tone.copy(scale = tone.scale, official = tone.official, local = tone.local),
                                    saved.backdrop.copy(official = tone.official, local = tone.local),
                                )
                            }
                        },
                    )
                }
            }
            if (hasBackdrop) {
                items(filteredGlassPresets, key = { it.id }) { preset ->
                    StudioPresetGridCard(
                        loader = state.iconLoader,
                        sampleKey = sampleKey,
                        label = preset.name,
                        backdrop = preset.backdrop,
                        tone = preset.tone,
                        tuning = state.glassIconTuning,
                        brandColors = state.brandColors,
                        darkStage = preset.darkCardStage,
                        selected = preset.matches(backdrop, tone),
                        favorite = preset.id in state.favoritePresetIds,
                        onToggleFavorite = { state.toggleFavoritePreset(preset.id) },
                        onClick = {
                            val (nb, nt) = preset.applyTo(backdrop, tone)
                            onApplyGlassPreset(nb, nt)
                        },
                    )
                }
            } else {
                items(filteredTonePresets, key = { it.id }) { preset ->
                    StudioPresetGridCard(
                        loader = state.iconLoader,
                        sampleKey = sampleKey,
                        label = preset.name,
                        backdrop = if (preset.overlay != IconBackdrop.OVERLAY_NONE) {
                            IconBackdrop.NONE.withOverlay(preset.overlay, preset.overlayStrength)
                        } else null,
                        tone = preset.tone,
                        darkStage = preset.darkCardStage,
                        selected = preset.matches(tone, backdrop),
                        favorite = preset.id in state.favoritePresetIds,
                        onToggleFavorite = { state.toggleFavoritePreset(preset.id) },
                        onClick = { onApplyTonePreset(preset.applyTo(tone), preset.applyOverlayTo(backdrop)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioColorTab(
    state: ToastAppState,
    sampleKey: String,
    tone: IconTone,
    locked: Boolean,
    onToggleLock: () -> Unit,
    onUpdateTone: (IconTone) -> Unit,
) {
    StudioLayerTabHeader(
        title = "氛围与调色",
        locked = locked,
        onToggleLock = onToggleLock,
    )
    StudioColorHarmonyAndPreToneSection(
        state = state,
        sampleKey = sampleKey,
        tone = tone,
        showMinimalPalette = true,
        showPreToneSection = true,
        fallbackUnsupportedToOriginal = true,
        onUpdateTone = onUpdateTone,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudioSizeAndScopeTab(
    state: ToastAppState,
    hasBackdrop: Boolean,
    backdrop: IconBackdrop,
    tone: IconTone,
    onUpdateBackdrop: (IconBackdrop) -> Unit,
    onUpdateTone: (IconTone) -> Unit,
    onOpenOverrides: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val defPreset = IconBackdrop.defaultPresetFor(backdrop.style)
    val sizeChanged = tone.scale != IconTone.DEFAULT_SCALE || (
        hasBackdrop && backdrop.hasPlate() && (
            backdrop.iconScale != defPreset.iconScale || backdrop.outerInset != defPreset.outerInset
            )
        )

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrangeText(
            text = "缩放比例",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (sizeChanged) {
            OrangeChip(
                label = "恢复默认",
                minHeight = UiHeight.ChipCompact,
                onClick = {
                    state.pushAppearanceUndoSnapshot()
                    state.resetSizeDraft()
                },
            )
        }
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SIZE_QUICK_PRESETS.forEach { pct ->
            OrangeChip(
                label = "$pct%",
                selected = tone.scale == pct,
                minHeight = UiHeight.Chip,
                onClick = { onUpdateTone(tone.copy(scale = pct)) },
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    val sliderScale = tone.scale.coerceIn(IconTone.MIN_SCALE, IconTone.USER_MAX_SCALE)
    ToneSliderRow(
        "微调百分比",
        "${sliderScale}%",
        sliderScale.toFloat(),
        IconTone.MIN_SCALE.toFloat()..IconTone.USER_MAX_SCALE.toFloat(),
        IconTone.DEFAULT_SCALE.toFloat(),
    ) {
        onUpdateTone(tone.copy(scale = it.roundToInt()))
    }

    if (hasBackdrop && backdrop.hasPlate()) {
        StudioSectionTitle("底板比例")
        BackdropSlider(
            "图标占比",
            backdrop.iconScale,
            defPreset.iconScale,
            IconBackdrop.MIN_ICON_SCALE..IconBackdrop.MAX_ICON_SCALE,
        ) {
            onUpdateBackdrop(backdrop.copy(iconScale = it))
        }
        BackdropSlider(
            "底板边距",
            backdrop.outerInset,
            defPreset.outerInset,
            IconBackdrop.MIN_INSET..IconBackdrop.MAX_INSET,
        ) {
            onUpdateBackdrop(backdrop.copy(outerInset = it))
        }
    }

    StudioSectionTitle("适用范围")
    if (Product.SMARTISAN) {
        BackdropCheckbox("${Product.ORIGINALS_LABEL}图标", if (hasBackdrop) backdrop.official else tone.official, Modifier.fillMaxWidth()) { checked ->
            onUpdateBackdrop(backdrop.copy(official = checked))
            onUpdateTone(tone.copy(official = checked))
        }
    }
    BackdropCheckbox("自选导入图（相册 / 原图 / 其他图标包）", tone.local, Modifier.fillMaxWidth()) { checked ->
        onUpdateBackdrop(backdrop.copy(local = checked))
        onUpdateTone(tone.copy(local = checked))
    }

    StudioOverridesHintCard(
        overrideCount = state.toneProfile.overrideCount(),
        onClick = onOpenOverrides,
    )
}
