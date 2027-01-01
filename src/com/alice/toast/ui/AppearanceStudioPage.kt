package com.alice.toast

import android.graphics.Bitmap
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.preference.OrangePreferenceDivider
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSwitch
import com.orange.ui.OrangeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified full-screen appearance studio powered by the canonical single-level `DiyStudioContent`.
 * Adapts cleanly between phone layout and foldable/wide two-pane.
 */
@Composable
internal fun AppearanceStudioPage(
    state: ToastAppState,
    initialTab: Int = 0,
    contentPadding: PaddingValues,
    onPickWallpaper: () -> Unit,
    onPickBackdropImage: () -> Unit,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val hasBackdrop = state.hasBackdropStudio
    val mappedInitialTab = remember(initialTab, hasBackdrop) {
        if (hasBackdrop) initialTab.coerceIn(0, 4)
        else when (initialTab) {
            0 -> 0
            1 -> 3
            2 -> 1
            3 -> 2
            4 -> 3
            else -> 0
        }
    }

    var lockedTabs by remember { mutableStateOf(emptySet<Int>()) }
    var compactStageExpanded by remember { mutableStateOf(false) }

    val backdrop = state.effectiveBackdrop()
    val tone = state.effectiveGlobalTone()
    val canReset = canResetAppearanceStudio(backdrop, tone, hasBackdrop)
    val appearanceSummary = remember(backdrop, tone, hasBackdrop) {
        shortAppearanceSummary(backdrop, tone, hasBackdrop)
    }

    val sampleOptions = remember(state.library) { studioSampleIconOptions(state) }
    val (sampleKey, _) = sampleOptions.first()
    val previewRowIcons = remember(sampleOptions) { sampleOptions.take(5) }
    val previewExpandedIcons = remember(sampleOptions) { sampleOptions.take(10) }
    val previewGridIcons = remember(sampleOptions) { sampleOptions.take(9) }

    var sampleBitmap by remember(sampleKey) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(sampleKey) {
        sampleBitmap = withContext(Dispatchers.IO) {
            state.iconLoader.loadBaseThumbnailSync(sampleKey, 160)
        }
    }

    val brandHint = remember(sampleKey, state.brandColors) {
        if (!state.brandColors.isEmpty) state.brandColors.colorForKey(sampleKey) else 0
    }
    val sampleRenderer = remember(sampleKey, sampleBitmap, state.glassIconTuning, state.brandColors, brandHint) {
        val src = sampleBitmap
        DiySampleRenderer(
            cacheScopeKey = if (src == null || src.isRecycled) "" else "$sampleKey|${System.identityHashCode(src)}|$brandHint",
            fallbackBitmap = src,
            render = { bd, tn, outputSize ->
                val bmp = src
                if (bmp == null || bmp.isRecycled) {
                    null
                } else {
                    val activeBd = bd.takeIf { if (Product.BACKDROP) it.isEnabled else it.hasOverlay() }
                    val tuningActive = !state.glassIconTuning.isEmpty && (activeBd != null || !tn.isDefault)
                    val tunedBd = run {
                        val baseBd = if (activeBd != null && tuningActive) state.glassIconTuning.applyBackdrop(sampleKey, activeBd)
                        else activeBd
                        if (baseBd != null && baseBd.tintOverride == 0 && brandHint != 0) baseBd.withTintOverride(brandHint)
                        else baseBd
                    }
                    val baseTone = tn.copy(scale = IconTone.DEFAULT_SCALE)
                    val tunedTone = run {
                        val t = if (tuningActive) state.glassIconTuning.applyTone(sampleKey, baseTone, tunedBd) ?: baseTone else baseTone
                        if (t.brandHint == 0 && brandHint != 0) t.withBrandHint(brandHint) else t
                    }
                    IconTone.applyBitmap(bmp, tunedTone, tunedBd ?: IconBackdrop.NONE, outputSize)
                }
            },
        )
    }

    fun applyPair(nextBd: IconBackdrop, nextTone: IconTone, recordUndo: Boolean = false) {
        if (recordUndo) state.pushAppearanceUndoSnapshot()
        state.comparingOriginalAppearance = false
        state.ensureAppearanceDraftInitialized()
        val sanitizedBd = if (hasBackdrop) nextBd
        else IconBackdrop.NONE
            .withOverlay(nextBd.plateOverlay, nextBd.plateOverlayStrength)
            .copy(official = nextTone.official, local = nextTone.local)
        state.updateAppearanceLive(sanitizedBd, nextTone)
    }

    fun toggleLock(layerIdx: Int) {
        lockedTabs = if (layerIdx in lockedTabs) lockedTabs - layerIdx else lockedTabs + layerIdx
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
        // Without backdrop tab: 1=本体, 2=上层, 3=调色
        val bodyLocked = 1 in lockedTabs
        val overlayLocked = 2 in lockedTabs
        val colorLocked = 3 in lockedTabs
        val mergedTone = when {
            colorLocked && bodyLocked -> tone
            colorLocked -> nextTone.copy(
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
            bodyLocked -> tone.copy(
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
        val mergedBd = if (overlayLocked) backdrop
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
        DiyStudioContent(
            styleId = Product.STYLE,
            hasBackdrop = hasBackdrop,
            backdrop = backdrop,
            tone = tone,
            renderer = sampleRenderer,
            customPlates = state.customBackdropPlates,
            initialTab = mappedInitialTab,
            onEmit = { nb, nt -> applyPair(nb, nt, recordUndo = true) },
            onApplyPreset = { presetBd, presetTone, isFilterPreset ->
                if (hasBackdrop) {
                    val mergedBd = if (isFilterPreset && backdrop.hasPlate()) {
                        backdrop.withOverlay(presetBd.plateOverlay, presetBd.plateOverlayStrength)
                    } else {
                        presetBd
                    }
                    applyGlassPresetWithLocks(mergedBd, presetTone)
                } else {
                    applyTonePresetWithLocks(presetTone, presetBd)
                }
            },
            onPickCustomPlate = onPickBackdropImage,
            onDeleteCustomPlate = { key ->
                val bareId = key.removePrefix(BackdropImageStore.CUSTOM_KEY_PREFIX)
                state.deleteCustomBackdrop(bareId)
            },
            favoritePresetIds = state.favoritePresetIds,
            onToggleFavoritePreset = { state.toggleFavoritePreset(it) },
            savedPresets = state.savedAppearancePresets,
            onSelectSavedPreset = { saved ->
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
            lockedLayers = lockedTabs,
            onToggleLockLayer = ::toggleLock,
            extraColorBottomContent = {
                OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OrangeText(
                            text = "适用范围",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                        )
                        if (Product.SMARTISAN) {
                            val officialChecked = if (hasBackdrop) backdrop.official else tone.official
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val next = !officialChecked
                                        applyPair(backdrop.copy(official = next), tone.copy(official = next), recordUndo = true)
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                OrangeText(
                                    text = "${Product.ORIGINALS_LABEL}图标",
                                    fontSize = 12.sp,
                                    color = colors.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                OrangeSwitch(
                                    checked = officialChecked,
                                    onCheckedChange = { checked ->
                                        applyPair(backdrop.copy(official = checked), tone.copy(official = checked), recordUndo = true)
                                    },
                                )
                            }
                            OrangePreferenceDivider()
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val next = !tone.local
                                    applyPair(backdrop.copy(local = next), tone.copy(local = next), recordUndo = true)
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OrangeText(
                                text = "自选导入图",
                                fontSize = 12.sp,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            OrangeSwitch(
                                checked = tone.local,
                                onCheckedChange = { checked ->
                                    applyPair(backdrop.copy(local = checked), tone.copy(local = checked), recordUndo = true)
                                },
                            )
                        }
                    }
                }
                StudioOverridesHintCard(
                    overrideCount = state.toneProfile.overrideCount(),
                    onClick = { state.showOverridesSheet = true },
                )
            },
            modifier = Modifier.fillMaxSize(),
        )
    }

    val toolbarActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        OrangeIconButton(
            onClick = { if (state.canUndoAppearance) state.undoAppearanceDraft() },
            size = UiHeight.Chip,
            useGlass = false,
        ) {
            ToastUndoIcon(
                size = 15.dp,
                tint = if (state.canUndoAppearance) colors.textPrimary else colors.textTertiary.copy(alpha = 0.35f),
            )
        }
        OrangeIconButton(
            onClick = { if (state.canRedoAppearance) state.redoAppearanceDraft() },
            size = UiHeight.Chip,
            useGlass = false,
        ) {
            ToastRedoIcon(
                size = 15.dp,
                tint = if (state.canRedoAppearance) colors.textPrimary else colors.textTertiary.copy(alpha = 0.35f),
            )
        }
        OrangeChip(
            label = if (state.savedAppearancePresets.isEmpty()) "配方" else "配方 ${state.savedAppearancePresets.size}",
            minHeight = UiHeight.Chip,
            onClick = { state.showAppearanceRecipeSheet = true },
        )
    }

    val studioBody: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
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
                            trailingActions = if (embedded) toolbarActions else null,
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
                val visibleIcons = if (compactStageExpanded) previewExpandedIcons else previewRowIcons
                val stageExpanded = compactStageExpanded && previewExpandedIcons.size > 5
                Spacer(Modifier.height(4.dp))
                StudioLivePreviewStage(
                    state = state,
                    icons = visibleIcons,
                    compact = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                        .height(if (stageExpanded) 188.dp else 104.dp),
                )
                Spacer(Modifier.height(5.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrangeText(
                        text = if (state.comparingOriginalAppearance) "原图对比中" else "当前：$appearanceSummary",
                        fontSize = 11.sp,
                        color = if (state.comparingOriginalAppearance || canReset) colors.primary else colors.textTertiary,
                        fontWeight = if (state.comparingOriginalAppearance || canReset) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (previewExpandedIcons.size > 5) {
                        OrangeText(
                            text = if (compactStageExpanded) "收起" else "展开",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            modifier = Modifier
                                .clickable { compactStageExpanded = !compactStageExpanded }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                    if (canReset) {
                        OrangeText(
                            text = "重置",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.primary,
                            modifier = Modifier
                                .clickable(onClick = onResetStudio)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                StudioPreviewToolbar(
                    state = state,
                    canReset = canReset,
                    hasDraftChanges = state.hasAppearanceDraftChanges(),
                    comparingOriginal = state.comparingOriginalAppearance,
                    onPickWallpaper = onPickWallpaper,
                    onApplyWallpaperHarmony = onApplyHarmony,
                    onReset = onResetStudio,
                    onToggleCompare = onToggleCompare,
                    trailingActions = if (embedded) toolbarActions else null,
                )
                Spacer(Modifier.height(8.dp))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    controlsPane()
                }
            }
        }
    }

    if (embedded) {
        Column(modifier = Modifier.fillMaxSize(), content = studioBody)
    } else {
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
            content = studioBody,
        )
    }
}
