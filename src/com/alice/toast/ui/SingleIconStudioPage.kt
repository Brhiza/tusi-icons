package com.alice.toast

import android.graphics.Bitmap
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.theme.OrangeTheme
import com.orange.navigation.OrangeTwoPaneLayout
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-screen unified single-icon studio reusing the canonical shared `DiyStudioContent`
 * and dual-icon comparison stage.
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
    var darkBg by remember { mutableStateOf(hasBackdrop) }

    val refCandidates = remember(state.library, state.apps, target.key) {
        state.singleToneReferenceKeys(target.key)
    }
    var refIndex by remember(target.key) { mutableStateOf(0) }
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

    val previewBackdrop = if (deltaMode) baseGlobalBdForTarget
    else if (customized) draftBackdrop.takeIf { if (hasBackdrop) it.isEnabled else it.hasOverlay() }
    else state.effectiveBackdropFor(target.key)
    val previewTone = if (deltaMode) baseGlobalToneForTarget.applyPreProcessDelta(draftDelta)
    else if (customized) draftTone
    else state.effectiveToneFor(target.key)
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

    var sampleBitmap by remember(target.key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(target.key) {
        sampleBitmap = withContext(Dispatchers.IO) {
            state.iconLoader.loadBaseThumbnailSync(target.key, 160)
        }
    }
    val brandHint = remember(target.key, state.brandColors) {
        if (!state.brandColors.isEmpty) state.brandColors.colorForKey(target.key) else 0
    }
    val sampleRenderer = remember(target.key, sampleBitmap, state.glassIconTuning, state.brandColors, brandHint) {
        val src = sampleBitmap
        DiySampleRenderer(
            cacheScopeKey = if (src == null || src.isRecycled) "" else "${target.key}|${System.identityHashCode(src)}|$brandHint",
            fallbackBitmap = src,
            render = { bd, tn, outputSize ->
                val bmp = src
                if (bmp == null || bmp.isRecycled) {
                    null
                } else {
                    val activeBd = bd.takeIf { if (hasBackdrop) it.isEnabled else it.hasOverlay() }
                    val tuningActive = !state.glassIconTuning.isEmpty && (activeBd != null || !tn.isDefault)
                    val tunedBd = run {
                        val baseBd = if (activeBd != null && tuningActive) state.glassIconTuning.applyBackdrop(target.key, activeBd)
                        else activeBd
                        if (baseBd != null && baseBd.tintOverride == 0 && brandHint != 0) baseBd.withTintOverride(brandHint)
                        else baseBd
                    }
                    val baseTone = tn.copy(scale = IconTone.DEFAULT_SCALE)
                    val tunedTone = run {
                        val t = if (tuningActive) state.glassIconTuning.applyTone(target.key, baseTone, tunedBd) ?: baseTone else baseTone
                        if (t.brandHint == 0 && brandHint != 0) t.withBrandHint(brandHint) else t
                    }
                    IconTone.applyBitmap(bmp, tunedTone, tunedBd ?: IconBackdrop.NONE, outputSize)
                }
            },
        )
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

    val deltaCard: @Composable () -> Unit = {
        OrangeCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OrangeText(
                    text = "微调偏移（切换全局预设仍保留）",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                val sliderScale = draftDelta.scale.coerceIn(IconTone.MIN_SCALE, IconTone.USER_MAX_SCALE)
                DiyResettableSlider(
                    label = "大小",
                    valueText = "${sliderScale}%",
                    value = sliderScale,
                    defaultValue = IconTone.DEFAULT_SCALE,
                    range = IconTone.MIN_SCALE..IconTone.USER_MAX_SCALE,
                    onChange = { applyDelta(draftDelta.copy(scale = it)) },
                )
                DiyResettableSlider(
                    label = "暗部提亮",
                    valueText = "${if (draftDelta.preShadows > 0) "+" else ""}${draftDelta.preShadows}",
                    value = draftDelta.preShadows,
                    defaultValue = 0,
                    range = -50..50,
                    onChange = { applyDelta(draftDelta.copy(preShadows = it)) },
                )
                DiyResettableSlider(
                    label = "亮度",
                    valueText = "${if (draftDelta.brightness > 0) "+" else ""}${draftDelta.brightness}",
                    value = draftDelta.brightness,
                    defaultValue = 0,
                    range = -30..30,
                    onChange = { applyDelta(draftDelta.copy(brightness = it)) },
                )
                DiyResettableSlider(
                    label = "冷暖",
                    valueText = if (draftDelta.warmth == 0) "0" else if (draftDelta.warmth < 0) "冷 ${-draftDelta.warmth}" else "暖 ${draftDelta.warmth}",
                    value = draftDelta.warmth,
                    defaultValue = 0,
                    range = -40..40,
                    onChange = { applyDelta(draftDelta.copy(warmth = it)) },
                )
                DiyResettableSlider(
                    label = "饱和度",
                    valueText = "${draftDelta.saturation}%",
                    value = draftDelta.saturation,
                    defaultValue = 100,
                    range = 0..160,
                    onChange = { applyDelta(draftDelta.copy(saturation = it)) },
                )
                DiyResettableSlider(
                    label = "对比度",
                    valueText = "${if (draftDelta.contrast > 0) "+" else ""}${draftDelta.contrast}",
                    value = draftDelta.contrast,
                    defaultValue = 0,
                    range = -30..30,
                    onChange = { applyDelta(draftDelta.copy(contrast = it)) },
                )
            }
        }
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
                    deltaCard()
                }
            } else {
                DiyStudioContent(
                    styleId = Product.STYLE,
                    hasBackdrop = hasBackdrop,
                    backdrop = draftBackdrop,
                    tone = draftTone,
                    renderer = sampleRenderer,
                    customPlates = state.customBackdropPlates,
                    onEmit = { nb, nt -> applyStyle(nb, nt) },
                    onApplyPreset = { presetBd, presetTone, isFilterPreset ->
                        val mergedBd = if (hasBackdrop && isFilterPreset && draftBackdrop.hasPlate()) {
                            draftBackdrop.withOverlay(presetBd.plateOverlay, presetBd.plateOverlayStrength)
                        } else if (hasBackdrop) {
                            presetBd
                        } else {
                            IconBackdrop.NONE.withOverlay(presetBd.plateOverlay, presetBd.plateOverlayStrength)
                        }
                        applyStyle(mergedBd, presetTone.copy(scale = draftTone.scale))
                    },
                    onPickCustomPlate = onPickBackdropImage,
                    onDeleteCustomPlate = { key ->
                        val bareId = key.removePrefix(BackdropImageStore.CUSTOM_KEY_PREFIX)
                        state.deleteCustomBackdrop(bareId)
                    },
                    favoritePresetIds = state.favoritePresetIds,
                    onToggleFavoritePreset = { state.toggleFavoritePreset(it) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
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
