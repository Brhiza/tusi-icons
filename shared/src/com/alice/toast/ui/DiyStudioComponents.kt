package com.alice.toast

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeSlider
import com.orange.ui.OrangeTag
import com.orange.ui.OrangeTagTone
import com.orange.ui.OrangeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal class DiySampleRenderer(
    val cacheScopeKey: String,
    val fallbackBitmap: Bitmap?,
    val render: (backdrop: IconBackdrop, tone: IconTone, outputSize: Int) -> Bitmap?,
)

internal val CLEAR_GLASS_STAGE_BRUSH = Brush.linearGradient(
    colors = listOf(Color(0xFF5B7496), Color(0xFF8CA4C4)),
)

internal val PLATE_STYLE_OPTIONS = listOf(
    "无底" to IconBackdrop.STYLE_NONE,
    "液态玻璃" to IconBackdrop.STYLE_LIQUID_GLASS,
    "实拍材质" to IconBackdrop.STYLE_IMAGE_PLATE,
    "品牌底" to IconBackdrop.STYLE_BRAND,
    "暗曜黑" to IconBackdrop.STYLE_DARK,
    "极简线框" to IconBackdrop.STYLE_OUTLINE,
    "立体键帽" to IconBackdrop.STYLE_KEYCAP,
    "金属框" to IconBackdrop.STYLE_BEZEL,
    "波普漫画" to IconBackdrop.STYLE_POP,
    "拍立得" to IconBackdrop.STYLE_FRAME,
    "亚克力" to IconBackdrop.STYLE_ACRYLIC,
    "复古卡带" to IconBackdrop.STYLE_CARTRIDGE,
    "陶瓷软雕" to IconBackdrop.STYLE_SCULPT,
    "纪念币" to IconBackdrop.STYLE_COIN,
    "CRT屏" to IconBackdrop.STYLE_CRT,
    "邮票" to IconBackdrop.STYLE_STAMP,
    "冰晶棱镜" to IconBackdrop.STYLE_PRISM,
)

internal val QUICK_SWATCH_COLORS = listOf(
    0xFF3B6DF6.toInt(),
    0xFF0EA5E9.toInt(),
    0xFF10B981.toInt(),
    0xFF6B9080.toInt(),
    0xFFF59E0B.toInt(),
    0xFFEA580C.toInt(),
    0xFFEF4444.toInt(),
    0xFFEC4899.toInt(),
    0xFF8B5CF6.toInt(),
    0xFF334155.toInt(),
    0xFF1E1E22.toInt(),
    0xFFF4EDE2.toInt(),
)

internal val HARMONY_DOTS: Map<Int, List<Int>> = mapOf(
    IconTone.HARMONY_NONE to listOf(0xFF34D399.toInt(), 0xFF3B82F6.toInt(), 0xFFF43F5E.toInt()),
    IconTone.HARMONY_FILM to listOf(0xFF2F586E.toInt(), 0xFFB8A793.toInt(), 0xFFF6E7C8.toInt()),
    IconTone.HARMONY_FUJI_CC to listOf(0xFF284654.toInt(), 0xFF6B8A7A.toInt(), 0xFFDFDFD6.toInt()),
    IconTone.HARMONY_KODAK_GOLD to listOf(0xFF6E431E.toInt(), 0xFFD9933D.toInt(), 0xFFFFEAB5.toInt()),
    IconTone.HARMONY_MORANDI to listOf(0xFF8C97A4.toInt(), 0xFFBFA99E.toInt(), 0xFFE3DDD6.toInt()),
    IconTone.HARMONY_MATCHA_MILK to listOf(0xFF6C8B69.toInt(), 0xFFBDD1B2.toInt(), 0xFFF4F1E5.toInt()),
    IconTone.HARMONY_WARM_AUTUMN to listOf(0xFF5C2E14.toInt(), 0xFFC76D2E.toInt(), 0xFFF2D6AE.toInt()),
    IconTone.HARMONY_CYBER_COOL to listOf(0xFF0EA5E9.toInt(), 0xFF8B5CF6.toInt(), 0xFF22D3EE.toInt()),
    IconTone.HARMONY_NEON_VAPOR to listOf(0xFF22D3EE.toInt(), 0xFFA855F7.toInt(), 0xFFF472B6.toInt()),
    IconTone.HARMONY_NOIR_CHROME to listOf(0xFF1E293B.toInt(), 0xFF64748B.toInt(), 0xFFE2E8F0.toInt()),
    IconTone.HARMONY_NOTHING_RED to listOf(0xFF141820.toInt(), 0xFFFF3B30.toInt(), 0xFFF8FAFC.toInt()),
    IconTone.HARMONY_SPLIT_TONE to listOf(0xFF1D4ED8.toInt(), 0xFF94A3B8.toInt(), 0xFFF59E0B.toInt()),
    IconTone.HARMONY_HUE_SHIFT to listOf(0xFFEF4444.toInt(), 0xFF10B981.toInt(), 0xFF6366F1.toInt()),
    IconTone.HARMONY_WALLPAPER to listOf(0xFF60A5FA.toInt(), 0xFFA78BFA.toInt(), 0xFFF472B6.toInt()),
)

internal val PLATE_CAT_ALL = "全部" to (0..52).toList()
internal val PLATE_CATEGORIES = listOf(
    PLATE_CAT_ALL,
    "玉瓷" to listOf(1, 10, 13, 14, 15, 17, 19, 21, 29),
    "材质" to listOf(0, 2, 3, 4, 5, 7, 16, 18, 22, 30, 31, 48, 49, 50),
    "国潮" to listOf(8, 9, 11, 12, 20),
    "数码" to listOf(6, 24, 25, 26, 33, 35, 39, 40, 41, 42, 43, 44, 45, 46, 47, 51, 52),
    "文具" to listOf(23, 27, 28, 32, 34, 36, 37, 38),
)

internal val TUSI_RAINBOW_HUE_COLORS = listOf(
    Color(0xFFFF3B30),
    Color(0xFFFF9500),
    Color(0xFFFFCC00),
    Color(0xFF34C759),
    Color(0xFF00C7BE),
    Color(0xFF007AFF),
    Color(0xFFAF52DE),
    Color(0xFFFF2D55),
    Color(0xFFFF3B30),
)

internal fun palettesForFg(fgStyle: Int): List<DuotonePalette> = when (fgStyle) {
    IconTone.FG_DUOTONE, IconTone.FG_DUOTONE_REMAP, IconTone.FG_ACCENT_REMAP -> DUOTONE_PALETTES
    IconTone.FG_METAL_RELIEF, IconTone.FG_METAL_REMAP -> METAL_RELIEF_PALETTES
    IconTone.FG_RISOGRAPH -> RISO_INK_PALETTES
    IconTone.FG_GRADIENT_MAP -> GRADIENT_MAP_PALETTES
    IconTone.FG_HALFTONE_DITHER -> MAC84_PALETTES
    IconTone.FG_DOT_MATRIX -> DOTMATRIX_PALETTES
    IconTone.FG_STICKER_BORDER -> STICKER_PALETTES
    IconTone.FG_VOXEL_Y2K -> VOXEL_Y2K_PALETTES
    IconTone.FG_MINIMAL_IOS18 -> MINIMAL_PALETTES
    IconTone.FG_LIQUID_GLASS -> LIQUID_GLASS_PALETTES
    IconTone.FG_NEON_GLASS -> NEON_GLASS_PALETTES
    else -> emptyList()
}

private val diySampleRenderCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

@Composable
internal fun DiySearchIcon(tint: Color, size: Dp = 14.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        drawCircle(
            color = tint,
            radius = w * 0.27f,
            center = Offset(w * 0.44f, w * 0.44f),
            style = stroke,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.64f, w * 0.64f),
            end = Offset(w * 0.85f, w * 0.85f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun DiyStarIcon(filled: Boolean, tint: Color, size: Dp = 12.dp) {
    Canvas(Modifier.size(size)) {
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val outerR = this.size.minDimension * 0.46f
        val innerR = outerR * 0.44f
        val path = Path()
        for (i in 0 until 10) {
            val angle = (-90.0 + i * 36.0) * PI / 180.0
            val r = if (i % 2 == 0) outerR else innerR
            val px = cx + (r * cos(angle)).toFloat()
            val py = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        if (filled) {
            drawPath(path = path, color = tint)
        } else {
            drawPath(
                path = path,
                color = tint,
                style = Stroke(width = this.size.minDimension * 0.1f, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
internal fun DiyLayerHeader(
    title: String,
    statusTag: String? = null,
    clearLabel: String? = null,
    onClear: (() -> Unit)? = null,
    locked: Boolean = false,
    onToggleLock: (() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OrangeText(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            maxLines = 1,
        )
        if (!statusTag.isNullOrBlank()) {
            OrangeTag(text = statusTag, tone = OrangeTagTone.Primary)
        }
        Spacer(Modifier.weight(1f))
        if (!locked && !clearLabel.isNullOrBlank() && onClear != null) {
            OrangeChip(
                label = clearLabel,
                minHeight = 25.dp,
                cornerRadius = 8.dp,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                onClick = onClear,
            )
        }
        if (onToggleLock != null) {
            OrangeChip(
                label = if (locked) "已锁定" else "锁定本层",
                selected = locked,
                minHeight = 25.dp,
                cornerRadius = 8.dp,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                onClick = onToggleLock,
            )
        }
    }
}

@Composable
internal fun DiyCollapsibleCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = OrangeTheme.colors
    val angle by animateFloatAsState(targetValue = if (expanded) 180f else 0f, label = "diy_chevron")
    OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(G2RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggle)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OrangeText(
                    text = title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                OrangeText(
                    text = summary,
                    fontSize = 11.sp,
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Canvas(
                    modifier = Modifier
                        .size(14.dp)
                        .rotate(angle),
                ) {
                    val w = size.width
                    val h = size.height
                    val path = Path().apply {
                        moveTo(w * 0.22f, h * 0.36f)
                        lineTo(w * 0.50f, h * 0.66f)
                        lineTo(w * 0.78f, h * 0.36f)
                    }
                    drawPath(
                        path = path,
                        color = colors.textTertiary,
                        style = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OrangeDivider()
                    content()
                }
            }
        }
    }
}

@Composable
internal fun DiyResettableSlider(
    label: String,
    valueText: String,
    value: Int,
    defaultValue: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    val colors = OrangeTheme.colors
    val modified = value != defaultValue
    val pillShape = G2RoundedCornerShape(6.dp)
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeText(
                text = label,
                fontSize = 11.5.sp,
                color = colors.textSecondary,
                maxLines = 1,
            )
            Box(
                modifier = Modifier
                    .clip(pillShape)
                    .background(if (modified) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                    .then(
                        if (modified) Modifier.clickable { onChange(defaultValue) } else Modifier,
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                OrangeText(
                    text = valueText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (modified) colors.primary else colors.textPrimary,
                    maxLines = 1,
                )
            }
        }
        OrangeSlider(
            value = value.coerceIn(range.first, range.last).toFloat(),
            valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
        )
    }
}

@Composable
internal fun DiyLiquidGradientSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    trackColors: List<Color>,
    showCheckerboard: Boolean = false,
    defaultFraction: Float? = null,
    onValueChange: (Float) -> Unit,
) {
    val colors = OrangeTheme.colors
    val density = LocalDensity.current
    val thumbSize = 20.dp
    val thumbPx = with(density) { thumbSize.toPx() }
    val cellPx = with(density) { 5.dp.toPx() }
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-4f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val travelPx = (trackWidthPx - thumbPx).coerceAtLeast(1f)

    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentTravel by rememberUpdatedState(travelPx)
    val currentStart by rememberUpdatedState(valueRange.start)
    val currentSpan by rememberUpdatedState(span)

    fun mapX(x: Float): Float {
        val f = ((x - thumbPx * 0.5f) / currentTravel).coerceIn(0f, 1f)
        return currentStart + f * currentSpan
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { trackWidthPx = it.width }
            .pointerInput(Unit) {
                detectTapGestures { offset -> currentOnChange(mapX(offset.x)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> currentOnChange(mapX(offset.x)) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        currentOnChange(mapX(change.position.x))
                    },
                )
            }
            .semantics {
                contentDescription = label
                stateDescription = valueText
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
                .clip(CircleShape)
                .background(if (showCheckerboard) Color(0xFFFFFFFF) else Color.Transparent),
        ) {
            if (showCheckerboard) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val cols = ceil(size.width / cellPx).toInt()
                    val rows = ceil(size.height / cellPx).toInt()
                    val dark = Color(0xFFD5DCE6)
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            if ((r + c) and 1 == 1) {
                                drawRect(
                                    color = dark,
                                    topLeft = Offset(c * cellPx, r * cellPx),
                                    size = Size(cellPx, cellPx),
                                )
                            }
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Brush.horizontalGradient(trackColors))
                    .border(1.dp, colors.textPrimary.copy(alpha = 0.14f), CircleShape),
            )
        }
        if (defaultFraction != null && trackWidthPx > 0) {
            val tickX = (thumbPx * 0.5f + defaultFraction.coerceIn(0f, 1f) * travelPx).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(tickX - 1, 0) }
                    .width(2.dp)
                    .height(9.dp)
                    .background(colors.textPrimary.copy(alpha = 0.28f), CircleShape),
            )
        }
        if (trackWidthPx > 0) {
            val thumbOffsetX = (fraction * travelPx).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetX, 0) }
                    .size(thumbSize)
                    .background(Color.White, CircleShape)
                    .border(1.5.dp, colors.textPrimary.copy(alpha = 0.24f), CircleShape),
            )
        }
    }
}

@Composable
internal fun DiyColorSwatchRow(
    selected: Int,
    onSelect: (Int) -> Unit,
    colorsList: List<Int> = QUICK_SWATCH_COLORS,
) {
    val colors = OrangeTheme.colors
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(colorsList) { argb ->
            val active = argb == selected
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (active) 2.dp else 0.75.dp,
                        color = if (active) colors.primary else colors.divider,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) },
            )
        }
    }
}

@Composable
internal fun <T> DiyUniformGrid(
    items: List<T>,
    minCellWidth: Dp,
    minColumns: Int = 3,
    hGap: Dp = 6.dp,
    vGap: Dp = 6.dp,
    content: @Composable (T) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cols = ((maxWidth + hGap) / (minCellWidth + hGap)).toInt().coerceAtLeast(minColumns)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(vGap),
        ) {
            items.chunked(cols).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(hGap),
                ) {
                    rowItems.forEach { item ->
                        Box(modifier = Modifier.weight(1f)) {
                            content(item)
                        }
                    }
                    repeat((cols - rowItems.size).coerceAtLeast(0)) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun DiyBuiltinPlateThumb(
    variant: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    var bmp by remember(variant) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(variant) {
        bmp = withContext(Dispatchers.IO) { BackdropImageStore.loadBuiltinPreview(variant) }
    }
    val shape = G2RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.cardSurface)
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) colors.primary else colors.divider, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            val b = bmp
            if (b != null && !b.isRecycled) {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier.fillMaxSize().clip(G2RoundedCornerShape(9.dp)),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(G2RoundedCornerShape(9.dp))
                        .background(colors.buttonGrayFill.copy(alpha = 0.25f)),
                )
            }
        }
        OrangeText(
            text = label,
            fontSize = 9.5.sp,
            color = if (selected) colors.primary else colors.textSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun DiyRenderedSampleCard(
    label: String,
    selected: Boolean,
    darkStage: Boolean,
    renderer: DiySampleRenderer,
    backdrop: IconBackdrop,
    tone: IconTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    previewHeight: Dp = 48.dp,
    iconSize: Dp = 38.dp,
    stageBrush: Brush? = null,
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val colors = OrangeTheme.colors
    val cacheKey = remember(renderer.cacheScopeKey, backdrop.cacheKey(), tone.cacheKey()) {
        if (renderer.cacheScopeKey.isEmpty()) ""
        else "${renderer.cacheScopeKey}|${backdrop.cacheKey()}|${tone.cacheKey()}"
    }
    var rendered by remember(cacheKey) {
        mutableStateOf(
            if (cacheKey.isNotEmpty()) diySampleRenderCache.get(cacheKey)?.takeUnless { it.isRecycled } else null,
        )
    }
    LaunchedEffect(cacheKey, renderer) {
        if (cacheKey.isEmpty()) {
            rendered = null
            return@LaunchedEffect
        }
        val hit = diySampleRenderCache.get(cacheKey)?.takeUnless { it.isRecycled }
        if (hit != null) {
            rendered = hit
            return@LaunchedEffect
        }
        val bmp = withContext(Dispatchers.Default) {
            runCatching { renderer.render(backdrop, tone, 112) }.getOrNull()
        }
        if (bmp != null && !bmp.isRecycled) {
            diySampleRenderCache.put(cacheKey, bmp)
            rendered = bmp
        }
    }
    val shape = G2RoundedCornerShape(11.dp)
    val stageBgModifier = if (stageBrush != null) {
        Modifier.background(stageBrush)
    } else {
        Modifier.background(if (darkStage) Color(0xFF141820) else Color(0xFFF2F4F8))
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else colors.cardSurface)
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) colors.primary else colors.divider, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(previewHeight)
                .clip(G2RoundedCornerShape(11.dp))
                .then(stageBgModifier),
            contentAlignment = Alignment.Center,
        ) {
            val b = rendered ?: renderer.fallbackBitmap
            if (b != null && !b.isRecycled) {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier.size(iconSize),
                    contentScale = ContentScale.Fit,
                )
            }
            if (onToggleFavorite != null) {
                val starTint = when {
                    favorite -> Color(0xFFFFB800)
                    stageBrush != null || darkStage -> Color(0xB8FFFFFF)
                    else -> Color(0x99475569)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(22.dp)
                        .clickable(onClick = onToggleFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    DiyStarIcon(filled = favorite, tint = starTint, size = 12.dp)
                }
            } else if (onDelete != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color(0x990F172A))
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    OrangeText(
                        text = "×",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
        OrangeText(
            text = label,
            fontSize = 10.sp,
            color = if (selected) colors.primary else colors.textSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
