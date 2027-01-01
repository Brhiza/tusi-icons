package com.alice.toast

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.orange.core.motion.orangeEdgeFade
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeEdgeFade
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeText

private val STAGE_LIGHT_PRIMARY = Color(0xFF1F242D)
private val STAGE_LIGHT_SECONDARY = Color(0xFF566070)

/** Shared list of up to 9 real sample icons for preview stages and recipe miniatures. */
internal fun studioSampleIconOptions(state: ToastAppState): List<Pair<String, String>> {
    val preferredSpecs = listOf(
        "iconbe3df197" to "微信",
        "icon9b94ba82" to "支付宝",
        "icon2613de68" to "B站",
        "icona348903a" to "网易云",
        "cn_douyin" to "抖音",
        "iconb9b8465e" to "知乎",
        "cn_meituan" to "美团",
        "cn_red" to "小红书",
        "icone350847b" to "高德",
    )
    val found = ArrayList<Pair<String, String>>(9)
    for ((id, label) in preferredSpecs) {
        if (state.hasIcon(id)) {
            found.add("t/$id" to label)
        }
    }
    if (found.isEmpty()) {
        state.library.asSequence().filter { !it.officialOnly }.take(9).forEach {
            found.add("t/${it.id}" to it.shortLabel)
        }
    }
    if (found.isEmpty()) {
        found.add("t/toast_self" to "自身")
    }
    return found
}

/** Shared live preview stage for full-screen style/tone studios (5-icon row on phone, 3×3 grid on wide/foldable, optional split). */
@Composable
internal fun StudioLivePreviewStage(
    state: ToastAppState,
    icons: List<Pair<String, String>>,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val stageShape = G2RoundedCornerShape(UiRadius.Showcase)
    if (state.splitPreviewStage) {
        val leftIcons = if (compact) icons.take(2) else icons.take(4)
        val rightIcons = if (compact) icons.drop(2).take(2).ifEmpty { leftIcons } else icons.drop(4).take(4).ifEmpty { leftIcons }
        Row(
            modifier = modifier
                .clip(stageShape)
                .border(1.dp, colors.divider, stageShape),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(GlassLightShowcaseBrush),
                contentAlignment = Alignment.Center,
            ) {
                if (compact) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        leftIcons.forEach { (key, label) ->
                            StudioPreviewIconCell(state = state, key = key, label = label, darkText = true, iconSize = 48)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(14.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        leftIcons.chunked(2).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                row.forEach { (key, label) ->
                                    StudioPreviewIconCell(state = state, key = key, label = label, darkText = true, iconSize = 54)
                                }
                            }
                        }
                    }
                }
            }
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(colors.divider))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(GlassShowcaseBrush),
                contentAlignment = Alignment.Center,
            ) {
                if (compact) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rightIcons.forEach { (key, label) ->
                            StudioPreviewIconCell(state = state, key = key, label = label, darkText = false, iconSize = 48)
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(14.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        rightIcons.chunked(2).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                row.forEach { (key, label) ->
                                    StudioPreviewIconCell(state = state, key = key, label = label, darkText = false, iconSize = 54)
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }
    val darkText = state.previewBackdropMode == PreviewBackdropMode.LIGHT

    GlassShowcaseSurface(
        state = state,
        allowLiveWindow = false,
        modifier = modifier
            .clip(stageShape)
            .border(1.dp, colors.divider, stageShape),
    ) {
        if (compact) {
            val rows = remember(icons) { icons.chunked(5) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                rows.forEach { rowIcons ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowIcons.forEach { (key, label) ->
                            StudioPreviewIconCell(
                                state = state,
                                key = key,
                                label = label,
                                darkText = darkText,
                                iconSize = 46,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat((5 - rowIcons.size).coerceAtLeast(0)) {
                            Box(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        } else {
            val rows = remember(icons) { icons.chunked(3) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                rows.forEach { rowIcons ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowIcons.forEach { (key, label) ->
                            StudioPreviewIconCell(state = state, key = key, label = label, darkText = darkText, iconSize = 58)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioPreviewIconCell(
    state: ToastAppState,
    key: String,
    label: String,
    darkText: Boolean,
    iconSize: Int,
    modifier: Modifier = Modifier,
) {
    val textColor = if (darkText) Color(0xFF1E293B) else Color(0xFFF8FAFC)
    Column(
        modifier = if (modifier == Modifier) Modifier.width((iconSize + 14).dp) else modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ToastIconImage(
            loader = state.iconLoader,
            key = key,
            tone = state.effectiveToneFor(key),
            size = iconSize.dp,
            backdrop = state.effectiveBackdropFor(key),
        )
        Spacer(Modifier.height(5.dp))
        OrangeText(
            text = label,
            fontSize = if (iconSize >= 56) 11.sp else 10.sp,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = if (darkText) TextStyle.Default else GlassWallpaperLabelStyle,
        )
    }
}

/** Compact preview toolbar beneath `StudioLivePreviewStage`. */
@Composable
internal fun StudioPreviewToolbar(
    state: ToastAppState,
    canReset: Boolean,
    hasDraftChanges: Boolean,
    comparingOriginal: Boolean,
    onPickWallpaper: () -> Unit,
    onApplyWallpaperHarmony: () -> Unit,
    onReset: () -> Unit,
    onToggleCompare: () -> Unit,
    trailingActions: (@Composable RowScope.() -> Unit)? = null,
) {
    var bgExpanded by remember { mutableStateOf(false) }
    val bgShortLabel = when {
        state.splitPreviewStage -> "分屏"
        state.previewBackdropMode == PreviewBackdropMode.SYSTEM -> "系统"
        state.previewBackdropMode == PreviewBackdropMode.CUSTOM -> "相册"
        state.previewBackdropMode == PreviewBackdropMode.LIGHT -> "浅雾"
        else -> "深蓝"
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        val barScroll = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = UiHeight.Chip)
                .horizontalScroll(barScroll)
                .orangeEdgeFade(
                    fadeStart = barScroll.canScrollBackward,
                    fadeEnd = barScroll.canScrollForward,
                    fadeWidth = 18.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeChip(
                label = "背景 · $bgShortLabel",
                selected = bgExpanded || state.splitPreviewStage || state.previewBackdropMode != PreviewBackdropMode.PRESET,
                minHeight = UiHeight.Chip,
                onClick = { bgExpanded = !bgExpanded },
            )
            if (state.wallpaperPaletteColors.isNotEmpty()) {
                OrangeChip(
                    label = "随壁纸",
                    minHeight = UiHeight.Chip,
                    onClick = onApplyWallpaperHarmony,
                )
            }
            if (hasDraftChanges) {
                OrangeChip(
                    label = if (comparingOriginal) "原样" else "对比",
                    selected = comparingOriginal,
                    minHeight = UiHeight.Chip,
                    onClick = onToggleCompare,
                )
            }
            if (canReset) {
                OrangeChip(
                    label = "重置",
                    minHeight = UiHeight.Chip,
                    onClick = onReset,
                )
            }
            trailingActions?.invoke(this)
        }
        if (bgExpanded) {
            Spacer(Modifier.height(6.dp))
            val rowState = rememberLazyListState()
            LazyRow(
                state = rowState,
                modifier = Modifier
                    .fillMaxWidth()
                    .orangeEdgeFade(
                        fadeStart = rowState.canScrollBackward,
                        fadeEnd = rowState.canScrollForward,
                        fadeWidth = 20.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "bg_preset") {
                    OrangeChip(
                        label = "深蓝",
                        selected = !state.splitPreviewStage && state.previewBackdropMode == PreviewBackdropMode.PRESET,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            state.splitPreviewStage = false
                            state.setPreviewBackdropModeValue(PreviewBackdropMode.PRESET)
                        },
                    )
                }
                item(key = "bg_light") {
                    OrangeChip(
                        label = "浅雾",
                        selected = !state.splitPreviewStage && state.previewBackdropMode == PreviewBackdropMode.LIGHT,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            state.splitPreviewStage = false
                            state.setPreviewBackdropModeValue(PreviewBackdropMode.LIGHT)
                        },
                    )
                }
                item(key = "bg_system") {
                    OrangeChip(
                        label = "系统",
                        selected = !state.splitPreviewStage && state.previewBackdropMode == PreviewBackdropMode.SYSTEM,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            state.splitPreviewStage = false
                            state.setPreviewBackdropModeValue(PreviewBackdropMode.SYSTEM)
                        },
                    )
                }
                item(key = "bg_custom") {
                    OrangeChip(
                        label = "相册",
                        selected = !state.splitPreviewStage && state.previewBackdropMode == PreviewBackdropMode.CUSTOM,
                        minHeight = UiHeight.ChipCompact,
                        onClick = {
                            state.splitPreviewStage = false
                            if (state.customWallpaperBitmap == null) onPickWallpaper()
                            else state.setPreviewBackdropModeValue(PreviewBackdropMode.CUSTOM)
                        },
                    )
                }
                if (state.customWallpaperBitmap != null) {
                    item(key = "bg_pick") {
                        OrangeChip(
                            label = "换图",
                            minHeight = UiHeight.ChipCompact,
                            onClick = onPickWallpaper,
                        )
                    }
                }
                item(key = "bg_split") {
                    OrangeChip(
                        label = "分屏",
                        selected = state.splitPreviewStage,
                        minHeight = UiHeight.ChipCompact,
                        onClick = { state.splitPreviewStage = !state.splitPreviewStage },
                    )
                }
            }
        }
    }
}

/** Shared visual preset card for both global and single-icon appearance studios. */
@Composable
internal fun StudioPresetGridCard(
    loader: IconLoader,
    sampleKey: String,
    label: String,
    backdrop: IconBackdrop?,
    tone: IconTone,
    tuning: GlassIconTuning = GlassIconTuning.EMPTY,
    brandColors: BrandColorTable = BrandColorTable.EMPTY,
    darkStage: Boolean,
    selected: Boolean,
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val cardShape = G2RoundedCornerShape(UiRadius.Card)
    val stageShape = G2RoundedCornerShape(UiRadius.Inner)
    val activeBackdrop = backdrop?.takeIf { if (Product.BACKDROP) it.isEnabled else it.hasOverlay() }
    val tuningActive = !tuning.isEmpty && (activeBackdrop != null || !tone.isDefault)
    val brandHint = remember(sampleKey, brandColors) {
        if (!brandColors.isEmpty()) brandColors.colorForKey(sampleKey) else 0
    }
    val tunedBackdrop = remember(sampleKey, activeBackdrop?.cacheKey(), tuning, tuningActive, brandHint) {
        val baseBd = if (activeBackdrop != null && tuningActive) tuning.applyBackdrop(sampleKey, activeBackdrop)
        else activeBackdrop
        if (baseBd != null && baseBd.tintOverride == 0 && brandHint != 0) baseBd.withTintOverride(brandHint)
        else baseBd
    }
    val previewTone = remember(sampleKey, tone.cacheKey(), tunedBackdrop?.cacheKey(), tuning, tuningActive, brandHint) {
        val base = tone.copy(scale = IconTone.DEFAULT_SCALE)
        val tuned = if (tuningActive) tuning.applyTone(sampleKey, base, tunedBackdrop) ?: base else base
        if (tuned.brandHint == 0 && brandHint != 0) tuned.withBrandHint(brandHint) else tuned
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(if (selected) colors.primary.copy(alpha = 0.08f) else colors.cardSurface)
            .then(
                if (selected) Modifier.border(width = 1.5.dp, color = colors.primary, shape = cardShape)
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
                .clip(stageShape)
                .background(if (darkStage) GlassShowcaseBrush else GlassLightShowcaseBrush),
            contentAlignment = Alignment.Center,
        ) {
            ToastIconImage(
                loader = loader,
                key = sampleKey,
                tone = previewTone,
                size = 56.dp,
                backdrop = tunedBackdrop,
            )
            if (onToggleFavorite != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                if (favorite) colors.primary.copy(alpha = 0.22f)
                                else if (darkStage) Color(0x55000000) else Color(0x88FFFFFF),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        ToastStarIcon(
                            filled = favorite,
                            size = 13.dp,
                            tint = if (favorite) Color(0xFFFBBF24) else if (darkStage) Color(0xCCFFFFFF) else Color(0x99334155),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        OrangeText(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (selected) colors.primary else colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
        )
    }
}

/** Shared banner card linking to per-icon overrides management. */
@Composable
internal fun StudioOverridesHintCard(
    overrideCount: Int,
    onClick: () -> Unit,
) {
    if (overrideCount <= 0) return
    val colors = OrangeTheme.colors
    Spacer(Modifier.height(8.dp))
    OrangeCard(
        containerColor = colors.primary.copy(alpha = 0.08f),
        contentPadding = UiSpace.BannerPadding,
        onClick = onClick,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OrangeText(
                "另有 $overrideCount 枚单枚微调优先于全局",
                fontSize = 12.sp,
                color = colors.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            OrangeText("管理", fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.Bold)
        }
    }
}

/** Shared side-by-side reference vs. edited icon comparison stage for single-icon tuning. */
@Composable
internal fun DualIconCompareStage(
    state: ToastAppState,
    refKey: String,
    refLabel: String,
    canCycleRef: Boolean,
    onCycleRef: () -> Unit,
    targetKey: String,
    targetLabel: String,
    previewTone: IconTone?,
    previewBackdrop: IconBackdrop?,
    refTone: IconTone?,
    refBackdrop: IconBackdrop?,
    darkBg: Boolean,
    iconSize: Int = 68,
) {
    val stageBackdrop = previewBackdrop ?: IconBackdrop.NONE
    val useGlass = darkBg && IconBackdrop.needsDarkPreview(stageBackdrop, previewTone)
    val stageContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(G2RoundedCornerShape(UiRadius.Card))
                    .then(if (canCycleRef) Modifier.clickable(onClick = onCycleRef) else Modifier)
                    .padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ToastIconImage(
                    state.iconLoader,
                    refKey,
                    refTone,
                    iconSize.dp,
                    backdrop = refBackdrop,
                )
                Spacer(Modifier.height(6.dp))
                OrangeText(
                    refLabel,
                    fontSize = 11.sp,
                    color = if (darkBg) Color(0xFFD7D9DF) else STAGE_LIGHT_SECONDARY,
                    style = if (useGlass) GlassWallpaperLabelStyle else TextStyle.Default,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(iconSize.dp)
                    .background(if (darkBg) Color(0x33FFFFFF) else Color(0x22000000)),
            )
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                ToastIconImage(
                    state.iconLoader,
                    targetKey,
                    previewTone,
                    iconSize.dp,
                    backdrop = previewBackdrop,
                )
                Spacer(Modifier.height(6.dp))
                OrangeText(
                    targetLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (darkBg) Color.White else STAGE_LIGHT_PRIMARY,
                    style = if (useGlass) GlassWallpaperLabelStyle else TextStyle.Default,
                    maxLines = 1,
                )
            }
        }
    }
    if (useGlass) {
        GlassShowcaseSurface(
            state = state,
            allowLiveWindow = false,
            modifier = Modifier
                .fillMaxWidth()
                .clip(G2RoundedCornerShape(UiRadius.Showcase)),
        ) {
            stageContent()
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(G2RoundedCornerShape(UiRadius.Showcase))
                .background(if (darkBg) SolidColor(Color(0xFF232730)) else SolidColor(Color(0xFFECEFF4))),
        ) {
            stageContent()
        }
    }
}

internal fun defaultBackdropForProduct(): IconBackdrop = when (Product.STYLE) {
    "glass" -> IconBackdrop.HYPER_GLASS
    "line" -> IconBackdrop.OBSIDIAN_SQUIRCLE
    else -> IconBackdrop.NONE
}

internal fun defaultToneForBackdropProduct(scale: Int = IconTone.DEFAULT_SCALE): IconTone =
    IconTone.DEFAULT.copy(
        scale = scale,
        fgStyle = if ("glass" == Product.STYLE) IconTone.FG_FROSTED_WHITE else IconTone.FG_ORIGINAL,
    )

private fun canResetBackdropStudio(backdrop: IconBackdrop, tone: IconTone): Boolean {
    val defaultBd = defaultBackdropForProduct()
    val defaultFg = if ("glass" == Product.STYLE) IconTone.FG_FROSTED_WHITE else IconTone.FG_ORIGINAL
    val fgChanged = tone.fgStyle != IconTone.FG_AUTO && tone.fgStyle != defaultFg
    return !defaultBd.matchesPreset(backdrop) ||
        fgChanged ||
        tone.brightness != 0 || tone.warmth != 0 || tone.saturation != 100 || tone.contrast != 0 ||
        tone.preShadows != 0 || tone.effectMix != IconTone.DEFAULT_EFFECT_MIX ||
        tone.fgLightAngle != IconTone.DEFAULT_FG_LIGHT_ANGLE ||
        tone.fgOpacity != IconTone.DEFAULT_FG_OPACITY || tone.fgEmboss != 0 || tone.fgGlow != 0 ||
        tone.fgShadow != IconTone.FG_SHADOW_AUTO ||
        tone.colorHarmony != IconTone.HARMONY_NONE || tone.colorHarmonyStrength != 0 ||
        backdrop.plateTexture != IconBackdrop.TEXTURE_NONE || backdrop.dualColorPlate ||
        backdrop.plateVariant != IconBackdrop.DEFAULT_PLATE_VARIANT ||
        backdrop.plateDepth != IconBackdrop.DEFAULT_PLATE_DEPTH ||
        backdrop.plateImageKey.isNotEmpty() ||
        backdrop.plateOverlay != IconBackdrop.OVERLAY_NONE ||
        backdrop.official || tone.official ||
        backdrop.local || tone.local
}

internal fun canResetAppearanceStudio(
    backdrop: IconBackdrop,
    tone: IconTone,
    hasBackdropStudio: Boolean,
): Boolean = tone.scale != IconTone.DEFAULT_SCALE || if (hasBackdropStudio) {
    canResetBackdropStudio(backdrop, tone)
} else {
    tone.hasColorOrFx() || tone.official || tone.local || backdrop.hasOverlay()
}
