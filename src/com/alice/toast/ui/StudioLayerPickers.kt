package com.alice.toast

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Visual category grouping for all 53 built-in real-texture backplates. */
internal enum class PlateVisualCategory(val label: String) {
    RECOMMENDED("推荐"),
    RETRO("复古"),
    CRAFT("纸布"),
    MATERIAL("材质"),
    HARDWARE("硬件"),
    SHAPED("异形"),
    JEWEL("玉瓷"),
    FESTIVE("喜庆"),
    ALL("全部"),
}

internal fun plateCategoryForVariant(variant: Int): PlateVisualCategory = when (variant) {
    40, 41, 42, 43, 44, 45, 46, 52, 6, 23 -> PlateVisualCategory.RETRO
    0, 4, 16, 30, 36, 37, 38, 48, 49, 50 -> PlateVisualCategory.CRAFT
    24, 25, 26, 27, 32, 33, 35, 39, 47, 51 -> PlateVisualCategory.HARDWARE
    20, 21, 22, 28, 31 -> PlateVisualCategory.SHAPED
    1, 12, 13, 14, 15, 17, 19 -> PlateVisualCategory.JEWEL
    8, 9, 10, 11 -> PlateVisualCategory.FESTIVE
    else -> PlateVisualCategory.MATERIAL
}

internal fun recommendedVariantsForPack(): List<Int> = when (Product.STYLE) {
    "line" -> listOf(32, 33, 34, 35, 24, 5, 47, 7)
    "sticker" -> listOf(36, 37, 38, 39, 34, 0, 23, 49)
    "mac84" -> listOf(40, 41, 42, 43, 35, 32, 47, 44)
    "clearvoxel" -> listOf(51, 24, 26, 47, 32, 35, 5, 46)
    "win95" -> listOf(44, 45, 52, 46, 40, 43, 41, 42)
    "sketch" -> listOf(49, 36, 38, 23, 50, 0, 37, 29)
    "plush" -> listOf(48, 16, 0, 37, 30, 36, 38, 50)
    "origami" -> listOf(50, 11, 36, 38, 49, 29, 30, 0)
    "dotmatrix" -> listOf(47, 35, 41, 51, 24, 33, 32, 5)
    else -> listOf(0, 1, 2, 5, 8, 13, 20, 22, 24, 25, 28, 31, 44, 45, 47, 51)
}

/** Visual 3-dot swatch metadata for all 12 curated Color Harmonies. */
internal data class HarmonyVisualSpec(
    val mode: Int,
    val label: String,
    val swatches: List<Int>,
)

internal val HARMONY_VISUAL_SPECS = listOf(
    HarmonyVisualSpec(IconTone.HARMONY_NONE, "原色", listOf(0xFF34D399.toInt(), 0xFF3B82F6.toInt(), 0xFFF43F5E.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_FILM, "日系胶片", listOf(0xFF2F586E.toInt(), 0xFFB8A793.toInt(), 0xFFF6E7C8.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_FUJI_CC, "富士负片", listOf(0xFF284654.toInt(), 0xFF6B8A7A.toInt(), 0xFFDFDFD6.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_KODAK_GOLD, "柯达金卷", listOf(0xFF6E431E.toInt(), 0xFFD9933D.toInt(), 0xFFFFEAB5.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_MORANDI, "莫兰迪", listOf(0xFF8C97A4.toInt(), 0xFFBFA99E.toInt(), 0xFFE3DDD6.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_MATCHA_MILK, "奶油抹茶", listOf(0xFF6C8B69.toInt(), 0xFFBDD1B2.toInt(), 0xFFF4F1E5.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_WARM_AUTUMN, "焦糖暖秋", listOf(0xFF8E4D24.toInt(), 0xFFD98744.toInt(), 0xFFF4D0A2.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_CYBER_COOL, "赛博冷青", listOf(0xFF0EA5E9.toInt(), 0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_NEON_VAPOR, "蒸汽波", listOf(0xFF22D3EE.toInt(), 0xFFA855F7.toInt(), 0xFFF472B6.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_NOIR_CHROME, "黑银单色", listOf(0xFF1E293B.toInt(), 0xFF64748B.toInt(), 0xFFE2E8F0.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_NOTHING_RED, "Nothing红白", listOf(0xFF141820.toInt(), 0xFFFF3B30.toInt(), 0xFFF8FAFC.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_SPLIT_TONE, "影调分离", listOf(0xFF1F4B5C.toInt(), 0xFF9FB8AD.toInt(), 0xFFFFC98B.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_HUE_SHIFT, "色相偏移", listOf(0xFFF43F5E.toInt(), 0xFF34D399.toInt(), 0xFF3B82F6.toInt())),
    HarmonyVisualSpec(IconTone.HARMONY_WALLPAPER, "跟随壁纸", listOf(0xFF3B82F6.toInt(), 0xFF60A5FA.toInt(), 0xFF93C5FD.toInt())),
)

/**
 * Interactive 3-layer stack status pill bar (`底板 · 本体 · 上层` or `配色 · 本体 · 上层`).
 * Supports one-tap jump, optional lock toggle (to pin layers during preset/remix browsing), and clear.
 */
@Composable
internal fun StudioLayerStatusBar(
    backdrop: IconBackdrop,
    tone: IconTone,
    showBackdropLayer: Boolean,
    activeTabIndex: Int,
    onJumpTab: (Int) -> Unit,
    onClearBackdrop: () -> Unit,
    onClearOverlay: () -> Unit,
    lockedTabs: Set<Int> = emptySet(),
    onToggleLock: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val ovLabel = if (backdrop.hasOverlay()) backdrop.overlayName() else "无叠加"

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBackdropLayer) {
            val bdLabel = if (backdrop.hasPlate()) backdrop.styleName() else "无底"
            val bodyLabel = tone.foregroundTag().ifEmpty { "原彩" }
            LayerStatusPill(
                layerName = "底板",
                valueLabel = bdLabel,
                selected = activeTabIndex == 1,
                active = backdrop.hasPlate(),
                locked = 1 in lockedTabs,
                onClick = { onJumpTab(1) },
                onToggleLock = onToggleLock?.let { fn -> { fn(1) } },
                onClear = if (backdrop.hasPlate() && 1 !in lockedTabs) onClearBackdrop else null,
                modifier = Modifier.weight(1f),
            )
            LayerStatusPill(
                layerName = "本体",
                valueLabel = bodyLabel,
                selected = activeTabIndex == 2,
                active = tone.hasColorOrFx(),
                locked = 2 in lockedTabs,
                onClick = { onJumpTab(2) },
                onToggleLock = onToggleLock?.let { fn -> { fn(2) } },
                onClear = null,
                modifier = Modifier.weight(1f),
            )
        } else {
            val harmonyActive = tone.colorHarmony != IconTone.HARMONY_NONE && tone.colorHarmonyStrength > 0
            val colorActive = harmonyActive || !tone.isColorDefault
            val colorLabel = when {
                harmonyActive -> tone.harmonyShortName()
                !tone.isColorDefault -> "已调色"
                else -> "原色"
            }
            val bodyCustom = (tone.fgStyle != IconTone.FG_AUTO && tone.fgStyle != IconTone.FG_ORIGINAL) ||
                tone.fgEmboss > 0 || tone.fgGlow > 0 || tone.fgOpacity != IconTone.DEFAULT_FG_OPACITY
            val bodyLabel = if (tone.fgStyle == IconTone.FG_AUTO || tone.fgStyle == IconTone.FG_ORIGINAL) "原彩" else tone.fgStyleName()
            LayerStatusPill(
                layerName = "配色",
                valueLabel = colorLabel,
                selected = activeTabIndex == 1,
                active = colorActive,
                locked = 1 in lockedTabs,
                onClick = { onJumpTab(1) },
                onToggleLock = onToggleLock?.let { fn -> { fn(1) } },
                onClear = null,
                modifier = Modifier.weight(1f),
            )
            LayerStatusPill(
                layerName = "本体",
                valueLabel = bodyLabel,
                selected = activeTabIndex == 2,
                active = bodyCustom,
                locked = 2 in lockedTabs,
                onClick = { onJumpTab(2) },
                onToggleLock = onToggleLock?.let { fn -> { fn(2) } },
                onClear = null,
                modifier = Modifier.weight(1f),
            )
        }
        LayerStatusPill(
            layerName = "上层",
            valueLabel = ovLabel,
            selected = activeTabIndex == 3,
            active = backdrop.hasOverlay(),
            locked = 3 in lockedTabs,
            onClick = { onJumpTab(3) },
            onToggleLock = onToggleLock?.let { fn -> { fn(3) } },
            onClear = if (backdrop.hasOverlay() && 3 !in lockedTabs) onClearOverlay else null,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LayerStatusPill(
    layerName: String,
    valueLabel: String,
    selected: Boolean,
    active: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    onToggleLock: (() -> Unit)?,
    onClear: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val shape = G2RoundedCornerShape(12.dp)
    val bg = when {
        selected -> colors.primary.copy(alpha = 0.14f)
        locked -> colors.primary.copy(alpha = 0.08f)
        active -> colors.cardSurface
        else -> colors.buttonGrayFill
    }
    val stroke = when {
        selected -> colors.primary
        locked -> colors.primary.copy(alpha = 0.55f)
        active -> colors.divider
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, stroke, shape)
            .clickable(onClick = onClick)
            .padding(start = 7.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OrangeText(
            text = layerName,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected || locked) colors.primary else colors.textTertiary,
            maxLines = 1,
        )
        Spacer(Modifier.width(3.dp))
        OrangeText(
            text = valueLabel,
            fontSize = 11.sp,
            fontWeight = if (active || selected || locked) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active || selected || locked) colors.textPrimary else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onClear != null) {
            OrangeText(
                text = "×",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textTertiary,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onClear)
                    .padding(horizontal = 3.dp),
            )
        }
        if (onToggleLock != null) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleLock),
                contentAlignment = Alignment.Center,
            ) {
                ToastLockIcon(
                    locked = locked,
                    size = 12.dp,
                    tint = if (locked) colors.primary else colors.textTertiary.copy(alpha = 0.65f),
                )
            }
        }
    }
}

/** Shared fine controls for Wallpaper Harmony, Split-Tone dual colors, and Hue Shift angle. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorHarmonyFineControls(
    state: ToastAppState,
    tone: IconTone,
    fadeColor: Color,
    onUpdateTone: (IconTone) -> Unit,
) {
    if (tone.colorHarmony == IconTone.HARMONY_NONE) return
    Spacer(Modifier.height(4.dp))
    if (tone.colorHarmony == IconTone.HARMONY_HUE_SHIFT) {
        val deg = hueShiftDegreesFromColor(tone.fgCustomColor)
        ToneSliderRow(
            label = "色相角",
            valueText = "${if (deg > 0) "+" else ""}$deg°",
            value = deg.toFloat(),
            range = -180f..180f,
            defaultValue = 0f,
        ) { nextDeg ->
            onUpdateTone(tone.copy(fgCustomColor = colorFromHueShiftDegrees(nextDeg.roundToInt())))
        }
    }
    BackdropSlider("氛围浓度", tone.colorHarmonyStrength, 76) {
        onUpdateTone(tone.copy(colorHarmonyStrength = it))
    }
    when (tone.colorHarmony) {
        IconTone.HARMONY_WALLPAPER -> {
            Spacer(Modifier.height(4.dp))
            MonetQuickColorStrip(
                selected = tone.fgCustomColor,
                wallpaperColors = state.wallpaperPaletteColors,
                fadeColor = fadeColor,
                onSelect = { color -> onUpdateTone(tone.copy(fgCustomColor = color)) },
            )
        }
        IconTone.HARMONY_SPLIT_TONE -> {
            var editHigh by remember { mutableStateOf(false) }
            Spacer(Modifier.height(4.dp))
            DuotonePaletteStrip(
                selectedStart = tone.fgCustomColor,
                selectedEnd = tone.fgSecondaryColor,
                fadeColor = fadeColor,
                palettes = SPLIT_TONE_PALETTES,
                onSelect = { pal ->
                    onUpdateTone(tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor))
                },
            )
            Spacer(Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeChip(label = "暗部色", selected = !editHigh, minHeight = 28.dp, onClick = { editHigh = false })
                OrangeChip(label = "亮部色", selected = editHigh, minHeight = 28.dp, onClick = { editHigh = true })
            }
            BackdropColorPicker(
                selected = if (editHigh) tone.fgSecondaryColor else tone.fgCustomColor,
                wallpaperColors = state.wallpaperPaletteColors,
                compact = true,
            ) { color ->
                onUpdateTone(if (editHigh) tone.copy(fgSecondaryColor = color) else tone.copy(fgCustomColor = color))
            }
        }
    }
}

/** Visual 3-column thumbnail grid for procedural base families (`无底 / 液态玻璃 / 暗曜 / 键帽 / ...`). */
@Composable
internal fun ProceduralBackdropVisualGrid(
    loader: IconLoader,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    tuning: GlassIconTuning,
    brandColors: BrandColorTable,
    onSelectFamily: (GlassBaseFamily) -> Unit,
) {
    val activeFamily = currentBaseFamily(backdrop)
    val rows = remember { GlassBaseFamily.entries.chunked(3) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { fam ->
                    val (previewBd, previewTone) = remember(fam, backdrop.official, backdrop.local) {
                        switchBaseFamily(fam, backdrop.copy(plateOverlay = IconBackdrop.OVERLAY_NONE, plateOverlayStrength = 0), IconTone.DEFAULT)
                    }
                    VisualMiniIconCard(
                        loader = loader,
                        sampleKey = sampleKey,
                        label = fam.label,
                        backdrop = previewBd.takeIf { it.hasPlate() },
                        tone = previewTone,
                        tuning = tuning,
                        brandColors = brandColors,
                        darkStage = IconBackdrop.needsDarkPreview(previewBd, previewTone),
                        selected = activeFamily == fam,
                        onClick = { onSelectFamily(fam) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Visual categorized WebP thumbnail grid for all 53 built-in real-texture backplates
 * plus custom uploaded images and `+ 上传底板` card.
 */
@Composable
internal fun BuiltinPlateVisualGrid(
    state: ToastAppState,
    backdrop: IconBackdrop,
    fadeColor: Color,
    onSelectBuiltin: (Int) -> Unit,
    onSelectCustom: (BackdropImageStore.CustomPlateInfo) -> Unit,
    onPickBackdropImage: () -> Unit,
) {
    var selectedCat by remember { mutableStateOf(PlateVisualCategory.RECOMMENDED) }
    val allById = remember { IMAGE_PLATE_BUILTIN_OPTIONS.associate { it.second to it.first } }
    val visibleVariants = remember(selectedCat) {
        when (selectedCat) {
            PlateVisualCategory.RECOMMENDED -> recommendedVariantsForPack()
            PlateVisualCategory.ALL -> IMAGE_PLATE_BUILTIN_OPTIONS.map { it.second }
            else -> IMAGE_PLATE_BUILTIN_OPTIONS.map { it.second }.filter { plateCategoryForVariant(it) == selectedCat }
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(end = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(PlateVisualCategory.entries, key = { it.name }) { cat ->
                OrangeChip(
                    label = cat.label,
                    selected = selectedCat == cat,
                    minHeight = 28.dp,
                    onClick = { selectedCat = cat },
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(18.dp)
                .height(28.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, fadeColor))),
        )
    }
    Spacer(Modifier.height(8.dp))

    val cols = if (OrangeTheme.windowInfo.useTwoPaneLayout) 4 else 3
    val rows = remember(visibleVariants, cols) { visibleVariants.chunked(cols) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { variant ->
                    val label = allById[variant] ?: "底板 $variant"
                    val isDark = BackdropImageStore.builtinSpec(variant).defaultDark
                    BuiltinPlateThumbCard(
                        variant = variant,
                        label = label,
                        darkStage = isDark,
                        selected = backdrop.isImagePlate() && backdrop.plateImageKey.isEmpty() && backdrop.plateVariant == variant,
                        onClick = { onSelectBuiltin(variant) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.customBackdropPlates.forEach { item ->
            OrangeChip(
                label = item.label,
                selected = backdrop.plateImageKey == item.key,
                minHeight = 30.dp,
                onClick = { onSelectCustom(item) },
            )
        }
        OrangeChip(
            label = "+ 上传底板",
            selected = false,
            minHeight = 30.dp,
            onClick = onPickBackdropImage,
        )
        if (backdrop.plateImageKey.startsWith(BackdropImageStore.CUSTOM_KEY_PREFIX)) {
            val selectedId = backdrop.plateImageKey.removePrefix(BackdropImageStore.CUSTOM_KEY_PREFIX)
            OrangeChip(
                label = "删除当前",
                selected = false,
                minHeight = 30.dp,
                onClick = { state.deleteCustomBackdrop(selectedId) },
            )
        }
    }
}

@Composable
private fun BuiltinPlateThumbCard(
    variant: Int,
    label: String,
    darkStage: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val bmp by produceState<Bitmap?>(initialValue = null, variant) {
        value = withContext(Dispatchers.IO) { BackdropImageStore.loadBuiltinPreview(variant) }
    }
    val cardShape = G2RoundedCornerShape(14.dp)
    val stageShape = G2RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(cardShape)
            .background(if (selected) colors.primary.copy(alpha = 0.09f) else colors.cardSurface)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.divider, cardShape)
            .clickable(onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(stageShape)
                .background(if (darkStage) GlassShowcaseBrush else GlassLightShowcaseBrush),
            contentAlignment = Alignment.Center,
        ) {
            val safe = bmp?.takeUnless { it.isRecycled }
            if (safe != null) {
                val img = remember(safe) { safe.asImageBitmap() }
                Image(
                    bitmap = img,
                    contentDescription = label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(44.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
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

/** Visual 3-column grid for all 12 curated Color Harmonies with 3-dot palette swatch + live mini icon. */
@Composable
internal fun ColorHarmonyVisualGrid(
    loader: IconLoader,
    sampleKey: String,
    tone: IconTone,
    wallpaperPrimary: Int?,
    onSelectHarmony: (Int) -> Unit,
) {
    val colors = OrangeTheme.colors
    val rows = remember { HARMONY_VISUAL_SPECS.chunked(3) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { spec ->
                    val selected = tone.colorHarmony == spec.mode
                    val previewTone = remember(spec.mode, wallpaperPrimary, tone.fgStyle) {
                        val baseStyle = when (tone.fgStyle) {
                            IconTone.FG_DOT_MATRIX, IconTone.FG_MINIMAL_IOS18 -> tone.fgStyle
                            else -> IconTone.FG_ORIGINAL
                        }
                        IconTone.DEFAULT.copy(
                            fgStyle = baseStyle,
                            colorHarmony = spec.mode,
                            colorHarmonyStrength = if (spec.mode == IconTone.HARMONY_NONE) 0 else 72,
                            fgCustomColor = when {
                                spec.mode == IconTone.HARMONY_WALLPAPER && wallpaperPrimary != null -> wallpaperPrimary
                                spec.mode == IconTone.HARMONY_SPLIT_TONE -> 0xFF1F4B5C.toInt()
                                spec.mode == IconTone.HARMONY_HUE_SHIFT -> colorFromHueShiftDegrees(28)
                                else -> tone.fgCustomColor
                            },
                            fgSecondaryColor = if (spec.mode == IconTone.HARMONY_SPLIT_TONE) 0xFFFFC98B.toInt() else tone.fgSecondaryColor,
                        )
                    }
                    val cardShape = G2RoundedCornerShape(14.dp)
                    val stageShape = G2RoundedCornerShape(10.dp)
                    val dots = if (spec.mode == IconTone.HARMONY_WALLPAPER && wallpaperPrimary != null) {
                        listOf(wallpaperPrimary, tone.fgSecondaryColor, 0xFF93C5FD.toInt())
                    } else spec.swatches
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(cardShape)
                            .background(if (selected) colors.primary.copy(alpha = 0.09f) else colors.cardSurface)
                            .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.divider, cardShape)
                            .clickable { onSelectHarmony(spec.mode) }
                            .padding(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clip(stageShape)
                                .background(
                                    if (spec.mode == IconTone.HARMONY_NOTHING_RED || spec.mode == IconTone.HARMONY_NEON_VAPOR || spec.mode == IconTone.HARMONY_CYBER_COOL) {
                                        GlassShowcaseBrush
                                    } else {
                                        GlassLightShowcaseBrush
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            ToastIconImage(
                                loader = loader,
                                key = sampleKey,
                                tone = previewTone,
                                size = 38.dp,
                                backdrop = null,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            dots.forEach { argb ->
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb)),
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        OrangeText(
                            text = spec.label,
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
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Visual 3-column grid for Layer 2 (`本体`) foreground crafts, with pack signature craft placed first. */
@Composable
internal fun ForegroundCraftVisualGrid(
    loader: IconLoader,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    tuning: GlassIconTuning,
    brandColors: BrandColorTable,
    hasPlate: Boolean,
    onSelectFgStyle: (Int) -> Unit,
) {
    val options = remember(hasPlate) {
        val base = foregroundMaterialsForPack(hasPlate)
        val sig = signatureFgStyleForPack()
        if (sig != null) {
            base.filter { it.second == sig } + base.filter { it.second != sig }
        } else base
    }
    val rows = remember(options) { options.chunked(3) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { (label, fg) ->
                    val previewTone = remember(fg, tone.fgCustomColor, tone.fgSecondaryColor) {
                        defaultPreviewToneForCraft(fg)
                    }
                    val bd = backdrop.takeIf { hasPlate && it.hasPlate() }
                    val dark = IconBackdrop.needsDarkPreview(bd ?: IconBackdrop.NONE, previewTone)
                    VisualMiniIconCard(
                        loader = loader,
                        sampleKey = sampleKey,
                        label = label,
                        backdrop = bd,
                        tone = previewTone,
                        tuning = tuning,
                        brandColors = brandColors,
                        darkStage = dark,
                        selected = tone.fgStyle == fg,
                        onClick = { onSelectFgStyle(fg) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun defaultPreviewToneForCraft(fg: Int): IconTone = when (fg) {
    IconTone.FG_DUOTONE -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFF38BDF8.toInt(), fgSecondaryColor = 0xFFF472B6.toInt(), fgTint = 68)
    IconTone.FG_METAL_RELIEF -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFFF4D88C.toInt(), fgSecondaryColor = 0xFF8C6122.toInt(), fgTint = 56)
    IconTone.FG_LINE_NEON -> IconTone.DEFAULT.copy(fgStyle = fg, fgTint = 52, fgEmboss = 56, fgGlow = 68)
    IconTone.FG_DUOTONE_REMAP -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFF4ADE80.toInt(), fgSecondaryColor = 0xFF0B1A10.toInt(), fgTint = 48, fgEmboss = 48)
    IconTone.FG_METAL_REMAP -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFFD8E2EE.toInt(), fgSecondaryColor = 0xFF11151C.toInt(), fgTint = 56, fgEmboss = 36)
    IconTone.FG_ACCENT_REMAP -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFFF97316.toInt(), fgSecondaryColor = 0xFF1E2229.toInt(), fgTint = 66, fgEmboss = 42)
    IconTone.FG_STICKER_BORDER -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFF7DD3FC.toInt(), fgSecondaryColor = 0xFFFF7CE5.toInt(), fgTint = 100, fgEmboss = 72, colorHarmony = IconTone.HARMONY_CYBER_COOL, colorHarmonyStrength = 100)
    IconTone.FG_DOT_MATRIX -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFFFFB020.toInt(), fgSecondaryColor = 0xFF18120B.toInt(), fgTint = 68, fgEmboss = 48, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
    IconTone.FG_MINIMAL_IOS18 -> IconTone.DEFAULT.copy(fgStyle = fg, fgTint = 50, fgEmboss = 42)
    IconTone.FG_VOXEL_Y2K -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFFA855F7.toInt(), fgTint = 68, fgEmboss = 38, colorHarmony = IconTone.HARMONY_WALLPAPER, colorHarmonyStrength = 100)
    IconTone.FG_SDF_RELIGHT -> IconTone.DEFAULT.copy(fgStyle = fg, fgTint = 84, fgEmboss = 64)
    IconTone.FG_EXTRUDE_3D -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFF1F2937.toInt(), fgTint = 28, fgEmboss = 62)
    IconTone.FG_CEL_GOUACHE -> IconTone.DEFAULT.copy(fgStyle = fg, fgTint = 60, fgEmboss = 52)
    IconTone.FG_RISOGRAPH -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFFFF4D6D.toInt(), fgSecondaryColor = 0xFF008B9A.toInt(), fgTint = 48, fgEmboss = 54)
    IconTone.FG_HALFTONE_DITHER -> IconTone.DEFAULT.copy(fgStyle = fg, fgTint = 16, fgEmboss = 46)
    IconTone.FG_GRADIENT_MAP -> IconTone.DEFAULT.copy(fgStyle = fg, fgCustomColor = 0xFFF59E0B.toInt(), fgSecondaryColor = 0xFF2B4C7E.toInt(), fgTint = 52, fgEmboss = 24)
    else -> IconTone.DEFAULT.copy(fgStyle = fg)
}

/** Visual 3-column thumbnail grid for all 12 Layer 3 (`上层`) overlays, working with OR without backplates! */
@Composable
internal fun OverlayLayerVisualGrid(
    loader: IconLoader,
    sampleKey: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    tuning: GlassIconTuning,
    brandColors: BrandColorTable,
    onSelectOverlay: (Int) -> Unit,
) {
    val rows = remember { PLATE_OVERLAY_OPTIONS.chunked(3) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { (label, ovId) ->
                    val previewBd = remember(backdrop.cacheKey(), ovId) {
                        val strength = if (ovId == IconBackdrop.OVERLAY_NONE) 0
                        else if (backdrop.plateOverlayStrength < 20) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
                        else backdrop.plateOverlayStrength
                        backdrop.withOverlay(ovId, strength)
                    }
                    val dark = IconBackdrop.needsDarkPreview(previewBd, tone)
                    VisualMiniIconCard(
                        loader = loader,
                        sampleKey = sampleKey,
                        label = label,
                        backdrop = previewBd.takeIf { it.isEnabled },
                        tone = tone.copy(scale = IconTone.DEFAULT_SCALE),
                        tuning = tuning,
                        brandColors = brandColors,
                        darkStage = dark,
                        selected = backdrop.plateOverlay == ovId,
                        onClick = { onSelectOverlay(ovId) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun VisualMiniIconCard(
    loader: IconLoader,
    sampleKey: String,
    label: String,
    backdrop: IconBackdrop?,
    tone: IconTone,
    tuning: GlassIconTuning,
    brandColors: BrandColorTable,
    darkStage: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val cardShape = G2RoundedCornerShape(14.dp)
    val stageShape = G2RoundedCornerShape(10.dp)
    val brandHint = remember(sampleKey, brandColors) {
        if (!brandColors.isEmpty()) brandColors.colorForKey(sampleKey) else 0
    }
    val tunedBd = remember(sampleKey, backdrop?.cacheKey(), tuning, brandHint) {
        val base = if (backdrop != null && !tuning.isEmpty) tuning.applyBackdrop(sampleKey, backdrop) else backdrop
        if (base != null && base.tintOverride == 0 && brandHint != 0) base.withTintOverride(brandHint) else base
    }
    val tunedTone = remember(sampleKey, tone.cacheKey(), tunedBd?.cacheKey(), tuning, brandHint) {
        val base = tone.copy(scale = IconTone.DEFAULT_SCALE)
        val t = if (!tuning.isEmpty) tuning.applyTone(sampleKey, base, tunedBd) ?: base else base
        if (t.brandHint == 0 && brandHint != 0) t.withBrandHint(brandHint) else t
    }
    Column(
        modifier = modifier
            .clip(cardShape)
            .background(if (selected) colors.primary.copy(alpha = 0.09f) else colors.cardSurface)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.divider, cardShape)
            .clickable(onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(stageShape)
                .background(if (darkStage) GlassShowcaseBrush else GlassLightShowcaseBrush),
            contentAlignment = Alignment.Center,
        ) {
            ToastIconImage(
                loader = loader,
                key = sampleKey,
                tone = tunedTone,
                size = 42.dp,
                backdrop = tunedBd,
            )
        }
        Spacer(Modifier.height(4.dp))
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
