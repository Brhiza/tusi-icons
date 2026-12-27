package com.alice.toast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeTextField
import com.orange.ui.OrangeTopAppBar
import kotlin.math.roundToInt
import kotlin.random.Random

private val TONE_STUDIO_TABS = listOf("预设", "配色", "本体", "上层")

internal fun canResetToneStudio(tone: IconTone, backdrop: IconBackdrop = IconBackdrop.NONE): Boolean =
    tone.hasColorOrFx() || tone.official || tone.local || backdrop.hasOverlay()

/**
 * Dedicated full-screen tone & foreground-craft studio for universal base packs (`!Product.BACKDROP`).
 * Shares preview stage, wallpaper controls, preset cards, material pickers, and action bar with GlassStylesPage.
 */
@Composable
internal fun ToneStudioPage(
    state: ToastAppState,
    contentPadding: PaddingValues,
    onPickWallpaper: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val layoutDir = LocalLayoutDirection.current
    val useTwoPane = OrangeTheme.windowInfo.useTwoPaneLayout

    var activeTabIndex by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf(ToneLookCategory.ALL) }
    var sampleIndex by remember { mutableIntStateOf(0) }
    var lockedTabs by remember { mutableStateOf(emptySet<Int>()) }
    var onlyFavorites by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val backdrop = state.effectiveBackdrop()
    val tone = state.effectiveGlobalTone()
    val canReset = canResetToneStudio(tone, backdrop)
    val fadeColor = colors.pageBackground

    val sampleOptions = remember(state.library) { studioSampleIconOptions(state) }
    val safeSampleIndex = sampleIndex.coerceIn(0, sampleOptions.lastIndex)
    val (sampleKey, sampleLabel) = sampleOptions[safeSampleIndex]
    val previewRowIcons = remember(sampleOptions) { sampleOptions.take(5) }
    val previewGridIcons = remember(sampleOptions) { sampleOptions.take(9) }

    val allPresets = remember { activeUniversalTonePresets() }
    val activeCategories = remember { activeToneCategories() }
    val filteredPresets = remember(selectedCategory, allPresets, onlyFavorites, searchQuery, state.favoritePresetIds) {
        val base = if (selectedCategory == ToneLookCategory.ALL) allPresets
        else allPresets.filter { it.category == selectedCategory }
        val q = searchQuery.trim()
        val matched = base.filter { p ->
            (!onlyFavorites || p.id in state.favoritePresetIds) &&
                (q.isEmpty() || p.name.contains(q, ignoreCase = true))
        }
        if (selectedCategory == ToneLookCategory.ALL && !onlyFavorites && q.isEmpty()) {
            matched.filter { it.id in state.favoritePresetIds } + matched.filterNot { it.id in state.favoritePresetIds }
        } else matched
    }

    fun updateTone(next: IconTone) {
        state.comparingOriginalAppearance = false
        state.ensureAppearanceDraftInitialized()
        state.updateToneDraft(next)
    }

    fun updateBackdrop(next: IconBackdrop) {
        state.comparingOriginalAppearance = false
        state.ensureAppearanceDraftInitialized()
        state.updateBackdropDraft(
            IconBackdrop.NONE
                .withOverlay(next.plateOverlay, next.plateOverlayStrength)
                .copy(official = next.official, local = next.local),
        )
    }

    fun applyPresetWithLocks(nextTone: IconTone, nextBackdrop: IconBackdrop) {
        state.pushAppearanceUndoSnapshot()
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
        else IconBackdrop.NONE.withOverlay(nextBackdrop.plateOverlay, nextBackdrop.plateOverlayStrength)
            .copy(official = tone.official, local = tone.local)
        updateTone(mergedTone)
        updateBackdrop(mergedBd)
        state.markPresetBaseline(mergedBd, mergedTone)
    }

    val controlsPane: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            OrangeSegmentedTabRow(
                tabs = TONE_STUDIO_TABS,
                selectedIndex = activeTabIndex,
                onTabSelected = { activeTabIndex = it },
                accentSelected = true,
                height = 36.dp,
            )
            Spacer(Modifier.height(6.dp))
            StudioLayerStatusBar(
                backdrop = backdrop,
                tone = tone,
                showBackdropLayer = false,
                activeTabIndex = activeTabIndex,
                onJumpTab = { activeTabIndex = it },
                lockedTabs = lockedTabs,
                onToggleLock = { tab ->
                    lockedTabs = if (tab in lockedTabs) lockedTabs - tab else lockedTabs + tab
                },
                onClearBackdrop = {},
                onClearOverlay = {
                    state.pushAppearanceUndoSnapshot()
                    updateBackdrop(IconBackdrop.NONE.copy(official = backdrop.official, local = backdrop.local))
                },
            )
            if (state.hasDeviatedFromPresetBaseline()) {
                Spacer(Modifier.height(4.dp))
                OrangeChip(
                    label = "复位预设参数",
                    minHeight = 26.dp,
                    onClick = { state.restorePresetBaseline() },
                )
            }
            Spacer(Modifier.height(8.dp))

            when (activeTabIndex) {
                0 -> ToneGalleryPresetsPane(
                    state = state,
                    allPresets = allPresets,
                    categories = activeCategories,
                    filteredPresets = filteredPresets,
                    selectedCategory = selectedCategory,
                    onSelectCategory = {
                        onlyFavorites = false
                        selectedCategory = it
                    },
                    onlyFavorites = onlyFavorites,
                    onToggleOnlyFavorites = { onlyFavorites = !onlyFavorites },
                    showSearch = showSearch,
                    onToggleSearch = {
                        showSearch = !showSearch
                        if (!showSearch) searchQuery = ""
                    },
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                    lockedTabs = lockedTabs,
                    sampleKey = sampleKey,
                    sampleLabel = sampleLabel,
                    showSampleSwitch = sampleOptions.size > 1,
                    onCycleSample = { sampleIndex = (safeSampleIndex + 1) % sampleOptions.size },
                    backdrop = backdrop,
                    tone = tone,
                    fadeColor = fadeColor,
                    onUpdateTone = {
                        state.pushAppearanceUndoSnapshot()
                        updateTone(it)
                    },
                    onApplyPair = { nt, nb ->
                        state.pushAppearanceUndoSnapshot()
                        updateTone(nt)
                        updateBackdrop(nb)
                    },
                    onApplyPreset = ::applyPresetWithLocks,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                1 -> ToneColorTab(
                    state = state,
                    sampleKey = sampleKey,
                    tone = tone,
                    fadeColor = fadeColor,
                    onUpdateTone = ::updateTone,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                2 -> ToneCraftTab(
                    state = state,
                    sampleKey = sampleKey,
                    backdrop = backdrop,
                    tone = tone,
                    fadeColor = fadeColor,
                    onUpdateTone = ::updateTone,
                    onOpenOverrides = { state.showOverridesSheet = true },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                else -> ToneOverlayTab(
                    state = state,
                    sampleKey = sampleKey,
                    backdrop = backdrop,
                    tone = tone,
                    onUpdateBackdrop = ::updateBackdrop,
                    onUpdateTone = ::updateTone,
                    onOpenOverrides = { state.showOverridesSheet = true },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.pageBackground)
            .padding(
                start = contentPadding.calculateStartPadding(layoutDir),
                top = contentPadding.calculateTopPadding(),
                end = contentPadding.calculateEndPadding(layoutDir),
                bottom = contentPadding.calculateBottomPadding(),
            ),
    ) {
        OrangeTopAppBar(
            title = "调色工坊",
            compact = true,
            applyStatusBarsPadding = false,
            navigationIcon = {
                OrangeIconButton(onClick = onCancel, size = 36.dp) {
                    ToastBackIcon(size = 18.dp, tint = colors.textPrimary)
                }
            },
            actions = {
                OrangeIconButton(
                    onClick = { if (state.canUndoAppearance) state.undoAppearanceDraft() },
                    size = 32.dp,
                ) {
                    ToastUndoIcon(
                        size = 16.dp,
                        tint = if (state.canUndoAppearance) colors.textPrimary else colors.textTertiary.copy(alpha = 0.35f),
                    )
                }
                OrangeIconButton(
                    onClick = { if (state.canRedoAppearance) state.redoAppearanceDraft() },
                    size = 32.dp,
                ) {
                    ToastRedoIcon(
                        size = 16.dp,
                        tint = if (state.canRedoAppearance) colors.textPrimary else colors.textTertiary.copy(alpha = 0.35f),
                    )
                }
                Spacer(Modifier.width(2.dp))
                OrangeChip(
                    label = if (state.savedAppearancePresets.isEmpty()) "配方" else "配方 ${state.savedAppearancePresets.size}",
                    minHeight = 30.dp,
                    onClick = { state.showAppearanceRecipeSheet = true },
                )
            },
        )

        val activeTag = shortToneLabel(tone)
        if (useTwoPane) {
            OrangeTwoPaneLayout(
                showDetailOnCompact = false,
                maxMasterWidth = 420.dp,
                masterPane = {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
                    ) {
                        StudioLivePreviewStage(
                            state = state,
                            icons = previewGridIcons,
                            compact = false,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                        Spacer(Modifier.height(10.dp))
                        StudioWallpaperQuickRow(
                            state = state,
                            activeTag = activeTag,
                            fadeColor = fadeColor,
                            onPickWallpaper = onPickWallpaper,
                            onApplyWallpaperHarmony = { state.applyUniversalWallpaperHarmony() },
                        )
                        Spacer(Modifier.height(10.dp))
                        OrangeDivider()
                        Spacer(Modifier.height(10.dp))
                        StudioActionBar(
                            canReset = canReset,
                            hasDraftChanges = state.hasAppearanceDraftChanges(),
                            comparingOriginal = state.comparingOriginalAppearance,
                            onReset = {
                                state.pushAppearanceUndoSnapshot()
                                state.comparingOriginalAppearance = false
                                state.resetToneStudioDraft()
                            },
                            onToggleCompare = { state.comparingOriginalAppearance = !state.comparingOriginalAppearance },
                            onCancel = onCancel,
                            onApply = onApply,
                        )
                    }
                },
                detailPane = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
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
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                StudioLivePreviewStage(
                    state = state,
                    icons = previewRowIcons,
                    compact = true,
                    modifier = Modifier.fillMaxWidth().height(126.dp),
                )
                Spacer(Modifier.height(8.dp))
                StudioWallpaperQuickRow(
                    state = state,
                    activeTag = activeTag,
                    fadeColor = fadeColor,
                    onPickWallpaper = onPickWallpaper,
                    onApplyWallpaperHarmony = { state.applyUniversalWallpaperHarmony() },
                )
                Spacer(Modifier.height(8.dp))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    controlsPane()
                }
            }
            OrangeDivider()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                StudioActionBar(
                    canReset = canReset,
                    hasDraftChanges = state.hasAppearanceDraftChanges(),
                    comparingOriginal = state.comparingOriginalAppearance,
                    onReset = {
                        state.pushAppearanceUndoSnapshot()
                        state.comparingOriginalAppearance = false
                        state.resetToneStudioDraft()
                    },
                    onToggleCompare = { state.comparingOriginalAppearance = !state.comparingOriginalAppearance },
                    onCancel = onCancel,
                    onApply = onApply,
                )
            }
        }
    }
}

@Composable
private fun ToneGalleryPresetsPane(
    state: ToastAppState,
    allPresets: List<ToneLookPreset>,
    categories: List<ToneLookCategory>,
    filteredPresets: List<ToneLookPreset>,
    selectedCategory: ToneLookCategory,
    onSelectCategory: (ToneLookCategory) -> Unit,
    onlyFavorites: Boolean,
    onToggleOnlyFavorites: () -> Unit,
    showSearch: Boolean,
    onToggleSearch: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    lockedTabs: Set<Int>,
    sampleKey: String,
    sampleLabel: String,
    showSampleSwitch: Boolean,
    onCycleSample: () -> Unit,
    backdrop: IconBackdrop,
    tone: IconTone,
    fadeColor: Color,
    onUpdateTone: (IconTone) -> Unit,
    onApplyPair: (IconTone, IconBackdrop) -> Unit,
    onApplyPreset: (IconTone, IconBackdrop) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(end = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "fav_filter") {
                    OrangeChip(
                        label = if (state.favoritePresetIds.isEmpty()) "收藏" else "收藏 ${state.favoritePresetIds.size}",
                        selected = onlyFavorites,
                        minHeight = 30.dp,
                        onClick = onToggleOnlyFavorites,
                    )
                }
                items(categories, key = { it.name }) { cat ->
                    OrangeChip(
                        label = cat.label,
                        selected = !onlyFavorites && selectedCategory == cat,
                        minHeight = 30.dp,
                        onClick = { onSelectCategory(cat) },
                    )
                }
                item(key = "search_toggle") {
                    OrangeChip(
                        label = if (searchQuery.isNotEmpty()) "搜:$searchQuery" else "搜索",
                        selected = showSearch || searchQuery.isNotEmpty(),
                        minHeight = 30.dp,
                        onClick = onToggleSearch,
                    )
                }
                item(key = "shuffle") {
                    OrangeChip(
                        label = "抽预设",
                        minHeight = 30.dp,
                        onClick = {
                            val candidates = filteredPresets.filterNot { it.matches(tone, backdrop) }.ifEmpty { allPresets }
                            val pick = candidates[Random.nextInt(candidates.size)]
                            onApplyPreset(pick.applyTo(tone), pick.applyOverlayTo(backdrop))
                            state.toast("抽中预设「${pick.name}」")
                        },
                    )
                }
                item(key = "remix") {
                    OrangeChip(
                        label = "三层混搭",
                        minHeight = 30.dp,
                        onClick = {
                            val res = remixThreeLayerTone(
                                curBackdrop = backdrop,
                                curTone = tone,
                                lockColor = 1 in lockedTabs,
                                lockBody = 2 in lockedTabs,
                                lockOverlay = 3 in lockedTabs,
                            )
                            onApplyPair(res.tone, res.backdrop)
                            state.toast(res.summary)
                        },
                    )
                }
                if (showSampleSwitch) {
                    item(key = "sample_switch") {
                        OrangeChip(
                            label = "样板 · $sampleLabel",
                            minHeight = 30.dp,
                            onClick = onCycleSample,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(18.dp)
                    .height(30.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, fadeColor))),
            )
        }

        // Contextual quick color / duotone / metal palette strip matching current tone.
        val fgUsesDual = tone.fgStyle == IconTone.FG_DUOTONE ||
            tone.fgStyle == IconTone.FG_DUOTONE_REMAP ||
            tone.fgStyle == IconTone.FG_ACCENT_REMAP ||
            tone.fgStyle == IconTone.FG_STICKER_BORDER ||
            tone.fgStyle == IconTone.FG_DOT_MATRIX ||
            tone.fgStyle == IconTone.FG_MINIMAL_IOS18 ||
            tone.fgStyle == IconTone.FG_VOXEL_Y2K
        val fgUsesMetal = tone.fgStyle == IconTone.FG_METAL_RELIEF ||
            tone.fgStyle == IconTone.FG_METAL_REMAP
        val fgUsesCustom = tone.fgStyle == IconTone.FG_MONO_CUSTOM ||
            tone.fgStyle == IconTone.FG_OUTLINE_CUSTOM ||
            tone.colorHarmony == IconTone.HARMONY_WALLPAPER
        if (fgUsesDual || fgUsesMetal) {
            val palettes = when (tone.fgStyle) {
                IconTone.FG_METAL_RELIEF -> METAL_RELIEF_PALETTES
                IconTone.FG_DUOTONE_REMAP -> MAC84_PALETTES
                IconTone.FG_METAL_REMAP -> BLACKGOLD_PALETTES
                IconTone.FG_ACCENT_REMAP -> BRAUN_PALETTES
                IconTone.FG_STICKER_BORDER -> STICKER_PALETTES
                IconTone.FG_DOT_MATRIX -> DOTMATRIX_PALETTES
                IconTone.FG_MINIMAL_IOS18 -> MINIMAL_PALETTES
                IconTone.FG_VOXEL_Y2K -> VOXEL_Y2K_PALETTES
                else -> DUOTONE_PALETTES
            }
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    DuotonePaletteStrip(
                        selectedStart = tone.fgCustomColor,
                        selectedEnd = tone.fgSecondaryColor,
                        fadeColor = fadeColor,
                        palettes = palettes,
                        onSelect = { pal ->
                            val next = when (tone.fgStyle) {
                                IconTone.FG_STICKER_BORDER ->
                                    tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                                IconTone.FG_DOT_MATRIX, IconTone.FG_MINIMAL_IOS18, IconTone.FG_VOXEL_Y2K ->
                                    tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                                else ->
                                    tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor)
                            }
                            onUpdateTone(next)
                        },
                    )
                }
                if (tone.fgStyle == IconTone.FG_DUOTONE_REMAP) {
                    OrangeChip(
                        label = "反色",
                        selected = false,
                        minHeight = 28.dp,
                        onClick = {
                            onUpdateTone(tone.copy(fgCustomColor = tone.fgSecondaryColor, fgSecondaryColor = tone.fgCustomColor))
                        },
                    )
                } else if (tone.fgStyle == IconTone.FG_STICKER_BORDER) {
                    val holo = tone.colorHarmony == IconTone.HARMONY_CYBER_COOL
                    OrangeChip(
                        label = "幻彩",
                        selected = holo,
                        minHeight = 28.dp,
                        onClick = {
                            onUpdateTone(
                                tone.copy(
                                    colorHarmony = if (holo) IconTone.HARMONY_NONE else IconTone.HARMONY_CYBER_COOL,
                                    colorHarmonyStrength = if (holo) 0 else 100,
                                ),
                            )
                        },
                    )
                } else if (tone.fgStyle == IconTone.FG_MINIMAL_IOS18) {
                    val custom = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                    OrangeChip(
                        label = if (custom) "原彩" else "自选",
                        selected = custom,
                        minHeight = 28.dp,
                        onClick = {
                            onUpdateTone(
                                tone.copy(
                                    colorHarmony = if (custom) IconTone.HARMONY_NONE else IconTone.HARMONY_WALLPAPER,
                                    colorHarmonyStrength = if (custom) 0 else 100,
                                ),
                            )
                        },
                    )
                } else if (tone.fgStyle == IconTone.FG_DOT_MATRIX) {
                    val isNothing = tone.colorHarmony == IconTone.HARMONY_NOTHING_RED
                    val mono = tone.colorHarmony == IconTone.HARMONY_WALLPAPER
                    OrangeChip(
                        label = if (isNothing) "红白" else if (mono) "单色" else "原彩",
                        selected = isNothing || mono,
                        minHeight = 28.dp,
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
        } else if (fgUsesCustom) {
            Spacer(Modifier.height(6.dp))
            MonetQuickColorStrip(
                selected = tone.fgCustomColor,
                wallpaperColors = state.wallpaperPaletteColors,
                fadeColor = fadeColor,
                onSelect = { color ->
                    onUpdateTone(tone.copy(fgCustomColor = color))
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

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
            contentPadding = PaddingValues(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!onlyFavorites && searchQuery.isBlank() && selectedCategory == ToneLookCategory.ALL && state.savedAppearancePresets.isNotEmpty()) {
                items(state.savedAppearancePresets, key = { "saved_${it.id}" }) { saved ->
                    StudioPresetGridCard(
                        loader = state.iconLoader,
                        sampleKey = sampleKey,
                        label = saved.name,
                        backdrop = saved.backdrop.takeIf { it.hasOverlay() },
                        tone = saved.tone,
                        darkStage = IconBackdrop.needsDarkPreview(saved.backdrop, saved.tone),
                        selected = saved.matches(backdrop, tone),
                        onClick = {
                            onApplyPreset(
                                saved.tone.copy(scale = tone.scale, official = tone.official, local = tone.local),
                                saved.backdrop.copy(official = tone.official, local = tone.local),
                            )
                        },
                    )
                }
            }
            items(filteredPresets, key = { it.id }) { preset ->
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
                    onClick = { onApplyPreset(preset.applyTo(tone), preset.applyOverlayTo(backdrop)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneColorTab(
    state: ToastAppState,
    sampleKey: String,
    tone: IconTone,
    fadeColor: Color,
    onUpdateTone: (IconTone) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(bottom = 12.dp),
    ) {
        if (tone.fgStyle == IconTone.FG_MINIMAL_IOS18) {
            BackdropSectionTitle("暗黑图标配色")
            DuotonePaletteStrip(
                selectedStart = tone.fgCustomColor,
                selectedEnd = tone.fgSecondaryColor,
                fadeColor = fadeColor,
                palettes = MINIMAL_PALETTES,
                onSelect = { pal ->
                    onUpdateTone(
                        tone.copy(
                            fgCustomColor = pal.startColor,
                            fgSecondaryColor = pal.endColor,
                            colorHarmony = IconTone.HARMONY_WALLPAPER,
                            colorHarmonyStrength = 100,
                        ),
                    )
                },
            )
            Spacer(Modifier.height(6.dp))
        }
        BackdropSectionTitle("氛围色系")
        ColorHarmonyVisualGrid(
            loader = state.iconLoader,
            sampleKey = sampleKey,
            tone = tone,
            wallpaperPrimary = state.wallpaperPaletteColors.firstOrNull(),
            onSelectHarmony = { mode ->
                val anchor = when {
                    mode == IconTone.HARMONY_WALLPAPER -> state.wallpaperPaletteColors.firstOrNull() ?: tone.fgCustomColor
                    mode == IconTone.HARMONY_SPLIT_TONE -> if (tone.colorHarmony == mode) tone.fgCustomColor else 0xFF1F4B5C.toInt()
                    mode == IconTone.HARMONY_HUE_SHIFT -> if (tone.colorHarmony == mode) tone.fgCustomColor else colorFromHueShiftDegrees(28)
                    else -> tone.fgCustomColor
                }
                val secondary = if (mode == IconTone.HARMONY_SPLIT_TONE && tone.colorHarmony != mode) 0xFFFFC98B.toInt() else tone.fgSecondaryColor
                val supportsHarmony = tone.fgStyle == IconTone.FG_ORIGINAL ||
                    tone.fgStyle == IconTone.FG_AUTO ||
                    tone.fgStyle == IconTone.FG_TINTED_GLASS ||
                    tone.fgStyle == IconTone.FG_DEBOSSED ||
                    tone.fgStyle == IconTone.FG_INK_OUTLINE ||
                    tone.fgStyle == IconTone.FG_LINE_NEON ||
                    tone.fgStyle == IconTone.FG_SDF_RELIGHT ||
                    tone.fgStyle == IconTone.FG_EXTRUDE_3D ||
                    tone.fgStyle == IconTone.FG_CEL_GOUACHE
                val nextFg = when {
                    mode == IconTone.HARMONY_NONE -> tone.fgStyle
                    mode == IconTone.HARMONY_NOTHING_RED && tone.fgStyle == IconTone.FG_DOT_MATRIX -> IconTone.FG_DOT_MATRIX
                    supportsHarmony -> tone.fgStyle
                    else -> IconTone.FG_ORIGINAL
                }
                onUpdateTone(
                    tone.copy(
                        fgStyle = nextFg,
                        colorHarmony = mode,
                        fgCustomColor = anchor,
                        fgSecondaryColor = secondary,
                        colorHarmonyStrength = if (mode == IconTone.HARMONY_NONE) 0
                        else if (tone.colorHarmonyStrength < 20) 76 else tone.colorHarmonyStrength,
                    ),
                )
            },
        )
        ColorHarmonyFineControls(
            state = state,
            tone = tone,
            fadeColor = fadeColor,
            onUpdateTone = onUpdateTone,
        )

        BackdropSectionTitle("源图前调（应用前）")
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TONE_PRESETS.forEachIndexed { idx, tonePreset ->
                val selected = if (idx == 0) {
                    tone.isColorDefault
                } else {
                    tone.brightness == tonePreset.tone.brightness &&
                        tone.warmth == tonePreset.tone.warmth &&
                        tone.saturation == tonePreset.tone.saturation &&
                        tone.contrast == tonePreset.tone.contrast
                }
                OrangeChip(
                    label = tonePreset.name,
                    selected = selected,
                    minHeight = 30.dp,
                    onClick = {
                        if (idx == 0) {
                            onUpdateTone(tone.copy(brightness = 0, warmth = 0, saturation = 100, contrast = 0))
                        } else {
                            onUpdateTone(
                                tone.copy(
                                    brightness = tonePreset.tone.brightness,
                                    warmth = tonePreset.tone.warmth,
                                    saturation = tonePreset.tone.saturation,
                                    contrast = tonePreset.tone.contrast,
                                ),
                            )
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        ToneColorSliders(tone = tone, includeScale = true, onChange = onUpdateTone)
    }
}

@Composable
private fun ToneCraftTab(
    state: ToastAppState,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    fadeColor: Color,
    onUpdateTone: (IconTone) -> Unit,
    onOpenOverrides: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(bottom = 12.dp),
    ) {
        BackdropSectionTitle("本体工艺")
        ForegroundCraftVisualGrid(
            loader = state.iconLoader,
            sampleKey = sampleKey,
            backdrop = backdrop,
            tone = tone,
            tuning = state.glassIconTuning,
            brandColors = state.brandColors,
            hasPlate = false,
            onSelectFgStyle = { fg ->
                val next = when (fg) {
                    IconTone.FG_LINE_NEON -> tone.copy(fgStyle = fg, fgTint = 50, fgEmboss = if (tone.fgEmboss == 0) 55 else tone.fgEmboss, fgGlow = if (tone.fgGlow == 0) 68 else tone.fgGlow)
                    IconTone.FG_DUOTONE_REMAP -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFF1A1A1A.toInt(), fgSecondaryColor = 0xFFF4EFE6.toInt(), fgTint = 0)
                    IconTone.FG_METAL_REMAP -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFFE6C173.toInt(), fgSecondaryColor = 0xFF14161B.toInt(), fgTint = 56)
                    IconTone.FG_ACCENT_REMAP -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFFE85B20.toInt(), fgSecondaryColor = 0xFFEAE7E0.toInt(), fgTint = 66)
                    IconTone.FG_STICKER_BORDER -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFF7DD3FC.toInt(), fgSecondaryColor = 0xFFFF7CE5.toInt(), fgTint = 100, fgEmboss = 72, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100)
                    IconTone.FG_DOT_MATRIX -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFF0B0E14.toInt(), fgTint = 78, fgEmboss = 52, fgGlow = 46, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    IconTone.FG_MINIMAL_IOS18 -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgTint = 50, fgEmboss = 42, colorHarmony = IconTone.HARMONY_NONE, colorHarmonyStrength = 0)
                    IconTone.FG_VOXEL_Y2K -> if (tone.fgStyle == fg) tone else tone.copy(fgStyle = fg, fgCustomColor = 0xFFA855F7.toInt(), fgSecondaryColor = 0xFF7E22CE.toInt(), fgTint = 68, fgEmboss = 42, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
                    else -> tone.copy(fgStyle = fg)
                }
                onUpdateTone(next)
            },
        )
        ForegroundMaterialSection(
            state = state,
            tone = tone,
            hasPlate = false,
            fadeColor = fadeColor,
            title = "配色微调",
            showMaterialChips = false,
            onUpdateTone = onUpdateTone,
        )

        BackdropSectionTitle("质感参数")
        ForegroundFxSliders(
            tone = tone,
            backdrop = backdrop,
            hasPlate = false,
            showOpacity = true,
            tintLabel = if (tone.isOutlineStyle()) "线条粗细" else "材质融合",
            onChange = onUpdateTone,
        )
        val resolvedShadow = tone.resolvedFgShadow(backdrop)
        val needsCraftAngle = tone.fgStyle == IconTone.FG_SDF_RELIGHT ||
            tone.fgStyle == IconTone.FG_EXTRUDE_3D ||
            tone.fgStyle == IconTone.FG_RISOGRAPH ||
            tone.fgStyle == IconTone.FG_GRADIENT_MAP
        if (needsCraftAngle || resolvedShadow > 0 || tone.fgEmboss > 0) {
            ToneSliderRow(
                if (tone.fgStyle == IconTone.FG_RISOGRAPH) "错版角度" else "光向角度",
                formatAngleLabel(tone.fgLightAngle),
                tone.fgLightAngle.toFloat(),
                0f..360f,
                IconTone.DEFAULT_FG_LIGHT_ANGLE.toFloat(),
            ) { angle ->
                onUpdateTone(tone.copy(fgLightAngle = (angle.roundToInt() % 360 + 360) % 360))
            }
        }

        StudioOverridesHintCard(
            overrideCount = state.toneProfile.overrideCount(),
            onClick = onOpenOverrides,
        )
    }
}

@Composable
private fun ToneOverlayTab(
    state: ToastAppState,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    onUpdateBackdrop: (IconBackdrop) -> Unit,
    onUpdateTone: (IconTone) -> Unit,
    onOpenOverrides: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .orangeOverScroll()
            .padding(bottom = 12.dp),
    ) {
        BackdropSectionTitle("上层叠加（直用于无底图标）")
        OverlayLayerVisualGrid(
            loader = state.iconLoader,
            sampleKey = sampleKey,
            backdrop = IconBackdrop.NONE.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
                .copy(official = tone.official, local = tone.local),
            tone = tone,
            tuning = state.glassIconTuning,
            brandColors = state.brandColors,
            onSelectOverlay = { ov ->
                val strength = if (ov == IconBackdrop.OVERLAY_NONE) 0
                else if (backdrop.plateOverlayStrength < 15) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
                else backdrop.plateOverlayStrength
                onUpdateBackdrop(
                    IconBackdrop.NONE.withOverlay(ov, strength).copy(official = tone.official, local = tone.local),
                )
            },
        )
        if (backdrop.plateOverlay != IconBackdrop.OVERLAY_NONE) {
            Spacer(Modifier.height(6.dp))
            BackdropSlider("叠加浓度", backdrop.plateOverlayStrength, IconBackdrop.DEFAULT_OVERLAY_STRENGTH) {
                onUpdateBackdrop(
                    IconBackdrop.NONE.withOverlay(backdrop.plateOverlay, it).copy(official = tone.official, local = tone.local),
                )
            }
        }

        BackdropSectionTitle("适用范围")
        if (Product.SMARTISAN) {
            BackdropCheckbox("${Product.ORIGINALS_LABEL}图标（仅调色与质感）", tone.official, Modifier.fillMaxWidth()) { checked ->
                onUpdateTone(tone.copy(official = checked))
                onUpdateBackdrop(backdrop.copy(official = checked))
            }
        }
        BackdropCheckbox("自选导入图（相册 / 原图 / 其他图标包）", tone.local, Modifier.fillMaxWidth()) { checked ->
            onUpdateTone(tone.copy(local = checked))
            onUpdateBackdrop(backdrop.copy(local = checked))
        }

        StudioOverridesHintCard(
            overrideCount = state.toneProfile.overrideCount(),
            onClick = onOpenOverrides,
        )
    }
}
