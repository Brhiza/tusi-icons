package com.alice.toast

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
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
import com.alice.tusi.ui.SearchIcon
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeCheckbox
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSegmentedTabRow
import com.orange.ui.OrangeSlider
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt

private val STUDIO_TABS = listOf("预设", "底板", "本体", "上层", "调色")

private val PLATE_STYLE_OPTIONS = listOf(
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

private val QUICK_SWATCH_COLORS = listOf(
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

private val HARMONY_DOTS: Map<Int, List<Int>> = mapOf(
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

private val PLATE_CAT_ALL = "全部" to (0..52).toList()
private val PLATE_CATEGORIES = listOf(
    PLATE_CAT_ALL,
    "玉瓷" to listOf(1, 10, 13, 14, 15, 17, 19, 21, 29),
    "材质" to listOf(0, 2, 3, 4, 5, 7, 16, 18, 22, 30, 31, 48, 49, 50),
    "国潮" to listOf(8, 9, 11, 12, 20),
    "数码" to listOf(6, 24, 25, 26, 33, 35, 39, 40, 41, 42, 43, 44, 45, 46, 47, 51, 52),
    "文具" to listOf(23, 27, 28, 32, 34, 36, 37, 38),
)

private data class UnifiedPresetEntry(
    val id: String,
    val name: String,
    val categoryKey: String,
    val backdrop: IconBackdrop,
    val tone: IconTone,
    val darkStage: Boolean,
    val isFilterPreset: Boolean,
)

/**
 * High-density full-fidelity DIY controls powered directly by the migrated original
 * `com.alice.toast` engine and `AppearancePresets.kt`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OriginalDiyStudioContent(
    styleId: String,
    appearanceCode: String,
    unadaptedMask: Boolean,
    sampleBitmap: Bitmap?,
    sampleIconId: String?,
    sampleBrandHex: String?,
    customPlateVersion: Int,
    startPad: Dp,
    endPad: Dp,
    onAppearanceCodeChange: (String) -> Unit,
    onUnadaptedMaskChange: (Boolean) -> Unit,
    onPickCustomPlate: () -> Unit,
    onDeleteCustomPlate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OrangeTheme.colors
    val context = LocalContext.current
    LaunchedEffect(styleId) { Product.setActiveStyle(styleId) }

    val (backdrop, tone) = remember(appearanceCode) {
        ToastAppearanceBridge.decodePair(appearanceCode)
    }

    var proMode by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) }
    var presetCat by remember { mutableStateOf("ALL") }
    var showSearch by remember { mutableStateOf(false) }
    var presetQuery by remember { mutableStateOf("") }
    var plateCatIdx by remember { mutableIntStateOf(0) }

    val customPlates = remember(customPlateVersion) {
        BackdropImageStore.listCustomPlates(context)
    }

    val allPresets = remember(styleId) {
        Product.setActiveStyle(styleId)
        val rawBd = activeBackdropPresets().map { p ->
            UnifiedPresetEntry(
                id = "b_${p.id}",
                name = if (!p.backdrop.hasPlate() && p.backdrop.plateOverlay == IconBackdrop.OVERLAY_NONE && p.tone.isDefault) "原味默认" else p.name,
                categoryKey = p.category.name,
                backdrop = p.backdrop,
                tone = p.tone,
                darkStage = p.darkCardStage,
                isFilterPreset = false,
            )
        }
        val rawTn = activeUniversalTonePresets().map { p ->
            val bd = if (p.overlay != IconBackdrop.OVERLAY_NONE) {
                IconBackdrop.NONE.withOverlay(p.overlay, p.overlayStrength)
            } else {
                IconBackdrop.NONE
            }
            UnifiedPresetEntry(
                id = "t_${p.id}",
                name = if (!bd.hasPlate() && bd.plateOverlay == IconBackdrop.OVERLAY_NONE && p.tone.isDefault) "原味默认" else p.name,
                categoryKey = "FILTER",
                backdrop = bd,
                tone = p.tone,
                darkStage = p.darkCardStage,
                isFilterPreset = true,
            )
        }
        fun visualKey(e: UnifiedPresetEntry): String {
            val tn = e.tone
            return "${e.backdrop.cacheKey()}|${tn.brightness}|${tn.warmth}|${tn.saturation}|${tn.contrast}|" +
                "${tn.fgStyle}|${tn.fgCustomColor}|${tn.fgSecondaryColor}|${tn.fgTint}|${tn.fgEmboss}|" +
                "${tn.fgGlow}|${tn.fgShadow}|${tn.colorHarmony}|${tn.colorHarmonyStrength}|${tn.preShadows}|${tn.effectMix}"
        }
        val seenNames = HashSet<String>()
        val seenVisuals = HashSet<String>()
        val deduped = ArrayList<UnifiedPresetEntry>()
        val ordered = (rawBd + rawTn).sortedByDescending { it.name == "原味默认" }
        ordered.forEach { entry ->
            val vKey = visualKey(entry)
            if (entry.name !in seenNames && vKey !in seenVisuals) {
                seenNames.add(entry.name)
                seenVisuals.add(vKey)
                deduped.add(entry)
            }
        }
        deduped
    }

    val presetCategories = remember(allPresets, styleId) {
        Product.setActiveStyle(styleId)
        buildList {
            add("ALL" to "全部")
            GlassLookCategory.entries.forEach { cat ->
                if (cat != GlassLookCategory.ALL && allPresets.any { !it.isFilterPreset && it.categoryKey == cat.name }) {
                    add(cat.name to cat.label)
                }
            }
            if (allPresets.any { it.isFilterPreset }) {
                add("FILTER" to "滤镜调色")
            }
        }
    }

    fun emit(nextBd: IconBackdrop, nextTone: IconTone) {
        Product.setActiveStyle(styleId)
        onAppearanceCodeChange(ToastAppearanceBridge.encodePair(nextBd, nextTone))
    }

    Column(modifier = modifier.fillMaxSize()) {
        OrangeSegmentedTabRow(
            tabs = listOf("默认", "专业"),
            selectedIndex = if (proMode) 1 else 0,
            onTabSelected = { proMode = it == 1 },
            accentSelected = false,
            height = 33.dp,
            cornerRadius = 9.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, bottom = 6.dp),
        )

        if (!proMode) {
            val quickFiltered = remember(allPresets, presetCat, presetQuery) {
                val q = presetQuery.trim()
                allPresets.filter { p ->
                    val catOk = when (presetCat) {
                        "ALL" -> true
                        "FILTER" -> p.isFilterPreset
                        else -> !p.isFilterPreset && p.categoryKey == presetCat
                    }
                    catOk && (q.isEmpty() || p.name.contains(q, ignoreCase = true))
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 76.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "tusi_quick_panel", span = { GridItemSpan(maxLineSpan) }) {
                    TusiLiquidQuickSection(
                        styleId = styleId,
                        backdrop = backdrop,
                        tone = tone,
                        unadaptedMask = unadaptedMask,
                        sampleBitmap = sampleBitmap,
                        sampleIconId = sampleIconId,
                        sampleBrandHex = sampleBrandHex,
                        onEmit = ::emit,
                        onUnadaptedMaskChange = onUnadaptedMaskChange,
                    )
                }
                item(key = "tusi_presets_header", span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            OrangeText(
                                text = "风格预设",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            OrangeIconButton(
                                onClick = {
                                    showSearch = !showSearch
                                    if (!showSearch) presetQuery = ""
                                },
                                size = 26.dp,
                            ) {
                                SearchIcon(tint = if (showSearch) colors.primary else colors.textPrimary, size = 14.dp)
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(presetCategories, key = { "q_${it.first}" }) { (key, label) ->
                                OrangeChip(
                                    label = label,
                                    selected = presetCat == key,
                                    minHeight = 25.dp,
                                    onClick = { presetCat = key },
                                )
                            }
                        }
                        if (showSearch) {
                            OrangeTextField(
                                value = presetQuery,
                                onValueChange = { presetQuery = it },
                                placeholder = "搜索预设（共 ${allPresets.size} 款）",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                items(quickFiltered, key = { "q_${it.id}" }) { p ->
                    val selected = remember(backdrop, tone, p) {
                        if (p.isFilterPreset) {
                            !backdrop.hasPlate() &&
                                backdrop.plateOverlay == p.backdrop.plateOverlay &&
                                tone.matchesPreset(p.tone)
                        } else {
                            p.backdrop.matchesPreset(backdrop) && p.tone.fgStyle == tone.fgStyle &&
                                p.tone.fgCustomColor == tone.fgCustomColor &&
                                p.tone.colorHarmony == tone.colorHarmony
                        }
                    }
                    RenderedSampleCard(
                        label = p.name,
                        selected = selected,
                        darkStage = p.darkStage,
                        sampleBitmap = sampleBitmap,
                        backdrop = p.backdrop,
                        tone = p.tone,
                        styleId = styleId,
                        iconId = sampleIconId,
                        brandHex = sampleBrandHex,
                        onClick = {
                            val mergedTone = p.tone.copy(scale = tone.scale)
                            val mergedBd = if (p.isFilterPreset && backdrop.hasPlate()) {
                                backdrop.withOverlay(p.backdrop.plateOverlay, p.backdrop.plateOverlayStrength)
                            } else {
                                p.backdrop
                            }
                            emit(mergedBd, mergedTone)
                        },
                    )
                }
            }
        } else {
        OrangeSegmentedTabRow(
            tabs = STUDIO_TABS,
            selectedIndex = activeTab,
            onTabSelected = { activeTab = it },
            accentSelected = false,
            height = 31.dp,
            cornerRadius = 9.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPad, end = endPad, bottom = 5.dp),
        )

        when (activeTab) {
            0 -> {
                val filtered = remember(allPresets, presetCat, presetQuery) {
                    val q = presetQuery.trim()
                    allPresets.filter { p ->
                        val catOk = when (presetCat) {
                            "ALL" -> true
                            "FILTER" -> p.isFilterPreset
                            else -> !p.isFilterPreset && p.categoryKey == presetCat
                        }
                        catOk && (q.isEmpty() || p.name.contains(q, ignoreCase = true))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        items(presetCategories, key = { it.first }) { (key, label) ->
                            OrangeChip(
                                label = label,
                                selected = presetCat == key,
                                minHeight = 25.dp,
                                onClick = { presetCat = key },
                            )
                        }
                    }
                    OrangeIconButton(
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) presetQuery = ""
                        },
                        size = 28.dp,
                    ) {
                        SearchIcon(tint = if (showSearch) colors.primary else colors.textPrimary, size = 14.dp)
                    }
                }
                if (showSearch) {
                    OrangeTextField(
                        value = presetQuery,
                        onValueChange = { presetQuery = it },
                        placeholder = "搜索预设（共 ${allPresets.size} 款）",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPad, end = endPad, top = 4.dp),
                    )
                }
                Spacer(Modifier.height(5.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 76.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                    contentPadding = PaddingValues(start = startPad, end = endPad, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filtered, key = { it.id }) { p ->
                        val selected = remember(backdrop, tone, p) {
                            if (p.isFilterPreset) {
                                !backdrop.hasPlate() &&
                                    backdrop.plateOverlay == p.backdrop.plateOverlay &&
                                    tone.matchesPreset(p.tone)
                            } else {
                                p.backdrop.matchesPreset(backdrop) && p.tone.fgStyle == tone.fgStyle &&
                                    p.tone.fgCustomColor == tone.fgCustomColor &&
                                    p.tone.colorHarmony == tone.colorHarmony
                            }
                        }
                        RenderedSampleCard(
                            label = p.name,
                            selected = selected,
                            darkStage = p.darkStage,
                            sampleBitmap = sampleBitmap,
                            backdrop = p.backdrop,
                            tone = p.tone,
                            styleId = styleId,
                            iconId = sampleIconId,
                            brandHex = sampleBrandHex,
                            onClick = {
                                val mergedTone = p.tone.copy(scale = tone.scale)
                                val mergedBd = if (p.isFilterPreset && backdrop.hasPlate()) {
                                    backdrop.withOverlay(p.backdrop.plateOverlay, p.backdrop.plateOverlayStrength)
                                } else {
                                    p.backdrop
                                }
                                emit(mergedBd, mergedTone)
                            },
                        )
                    }
                }
            }

            1 -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(start = startPad, end = endPad, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    // 17 original plate types
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(PLATE_STYLE_OPTIONS, key = { it.second }) { (label, plateStyle) ->
                            val isSel = backdrop.style == plateStyle
                            OrangeChip(
                                label = label,
                                selected = isSel,
                                minHeight = 26.dp,
                                onClick = {
                                    val nextBd = if (plateStyle == IconBackdrop.STYLE_NONE) {
                                        IconBackdrop.NONE.withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
                                    } else {
                                        IconBackdrop.defaultPresetFor(plateStyle)
                                            .withOverlay(backdrop.plateOverlay, backdrop.plateOverlayStrength)
                                    }
                                    emit(nextBd, tone)
                                },
                            )
                        }
                    }

                    // Variant selector for stylized plates
                    val variantOpts = remember(backdrop.style) { stylizedVariantOptions(backdrop.style) }
                    if (variantOpts.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            variantOpts.forEach { (label, v) ->
                                OrangeChip(
                                    label = label,
                                    selected = backdrop.plateVariant == v,
                                    minHeight = 25.dp,
                                    onClick = {
                                        val (nb, nt) = applyStylizedVariantDefaults(backdrop, v, tone)
                                        emit(nb, nt)
                                    },
                                )
                            }
                        }
                    }

                    // Glass tint modes
                    if (backdrop.isGlass) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            GLASS_TINTS.forEach { (label, mode) ->
                                OrangeChip(
                                    label = label,
                                    selected = backdrop.glassTint == mode,
                                    minHeight = 25.dp,
                                    onClick = { emit(backdrop.copy(glassTint = mode), tone) },
                                )
                            }
                        }
                    }

                    // Brand plate modes
                    if (backdrop.style == IconBackdrop.STYLE_BRAND) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            BRAND_MODES.forEach { (label, mode) ->
                                OrangeChip(
                                    label = label,
                                    selected = backdrop.brandMode == mode,
                                    minHeight = 25.dp,
                                    onClick = { emit(backdrop.copy(brandMode = mode), tone) },
                                )
                            }
                        }
                    }

                    // Image plates (53 built-in real WebPs + custom upload)
                    if (backdrop.style == IconBackdrop.STYLE_IMAGE_PLATE) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            LazyRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                items(PLATE_CATEGORIES.size) { idx ->
                                    OrangeChip(
                                        label = PLATE_CATEGORIES[idx].first,
                                        selected = plateCatIdx == idx,
                                        minHeight = 24.dp,
                                        onClick = { plateCatIdx = idx },
                                    )
                                }
                            }
                            OrangeChip(
                                label = "+ 上传",
                                minHeight = 24.dp,
                                onClick = onPickCustomPlate,
                            )
                        }

                        if (customPlates.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(customPlates, key = { it.key }) { cp ->
                                    val isSel = backdrop.plateImageKey == cp.key
                                    val shape = G2RoundedCornerShape(10.dp)
                                    Row(
                                        modifier = Modifier
                                            .clip(shape)
                                            .background(if (isSel) colors.primary.copy(alpha = 0.12f) else colors.cardSurface)
                                            .border(if (isSel) 1.dp else 0.5.dp, if (isSel) colors.primary else colors.divider, shape)
                                            .clickable { emit(backdrop.copy(plateImageKey = cp.key), tone) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        OrangeText(cp.label, fontSize = 10.5.sp, maxLines = 1)
                                        OrangeText(
                                            text = "×",
                                            fontSize = 12.sp,
                                            color = colors.textTertiary,
                                            modifier = Modifier.clickable { onDeleteCustomPlate(cp.key) },
                                        )
                                    }
                                }
                            }
                        }

                        val plateIndices = PLATE_CATEGORIES.getOrNull(plateCatIdx)?.second ?: PLATE_CAT_ALL.second
                        UniformCardGrid(
                            items = plateIndices,
                            minCellWidth = 66.dp,
                            hGap = 6.dp,
                            vGap = 6.dp,
                        ) { variantIdx ->
                            val label = IMAGE_PLATE_BUILTIN_OPTIONS.firstOrNull { it.second == variantIdx }?.first
                                ?: BackdropImageStore.builtinLabel(variantIdx)
                            val isSel = backdrop.plateImageKey.isEmpty() && backdrop.plateVariant == variantIdx
                            BuiltinPlateThumb(
                                variant = variantIdx,
                                label = label,
                                selected = isSel,
                                onClick = {
                                    val (nb, nt) = applyImagePlateVariantDefaults(
                                        backdrop.copy(plateImageKey = ""),
                                        variantIdx,
                                        tone,
                                    )
                                    emit(nb, nt)
                                },
                            )
                        }
                    }

                    // Shape, texture & color swatches for active plates
                    if (backdrop.hasPlate()) {
                        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    items(CORNER_PRESETS, key = { it.label }) { cp ->
                                        OrangeChip(
                                            label = cp.label,
                                            selected = backdrop.corner == cp.corner && backdrop.squircle == cp.squircle,
                                            minHeight = 24.dp,
                                            onClick = { emit(backdrop.copy(corner = cp.corner, squircle = cp.squircle), tone) },
                                        )
                                    }
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    items(PLATE_TEXTURES, key = { it.second }) { (label, tex) ->
                                        OrangeChip(
                                            label = label,
                                            selected = backdrop.plateTexture == tex,
                                            minHeight = 24.dp,
                                            onClick = {
                                                val s = if (tex == IconBackdrop.TEXTURE_NONE) 0
                                                else if (backdrop.plateTextureStrength == 0) 45
                                                else backdrop.plateTextureStrength
                                                emit(backdrop.copy(plateTexture = tex, plateTextureStrength = s), tone)
                                            },
                                        )
                                    }
                                }
                                CompactColorRow(
                                    selected = backdrop.customColor,
                                    onSelect = { c ->
                                        val nb = when {
                                            backdrop.isGlass -> backdrop.copy(glassTint = IconBackdrop.GLASS_TINT_CUSTOM, customColor = c)
                                            backdrop.style == IconBackdrop.STYLE_BRAND -> backdrop.copy(brandMode = IconBackdrop.BRAND_MODE_CUSTOM, customColor = c)
                                            else -> backdrop.copy(customColor = c)
                                        }
                                        emit(nb, tone)
                                    },
                                )
                                CompactSlider("底板圆角", "${backdrop.corner}", backdrop.corner.toFloat(), 0f..50f) {
                                    emit(backdrop.copy(corner = it), tone)
                                }
                                CompactSlider("前景缩放", "${backdrop.iconScale}%", backdrop.iconScale.toFloat(), 42f..86f) {
                                    emit(backdrop.copy(iconScale = it), tone)
                                }
                                CompactSlider("四周内缩", "${backdrop.outerInset}", backdrop.outerInset.toFloat(), 0f..14f) {
                                    emit(backdrop.copy(outerInset = it), tone)
                                }
                                CompactSlider("边框亮度", "${backdrop.rim}", backdrop.rim.toFloat(), 0f..100f) {
                                    emit(backdrop.copy(rim = it), tone)
                                }
                                CompactSlider("底板阴影", "${backdrop.shadow}", backdrop.shadow.toFloat(), 0f..100f) {
                                    emit(backdrop.copy(shadow = it), tone)
                                }
                                CompactSlider("底板明暗", "${backdrop.plateLightness}", backdrop.plateLightness.toFloat(), 0f..100f) {
                                    emit(backdrop.copy(plateLightness = it), tone)
                                }
                                CompactSlider("明暗渐变", "${backdrop.plateGradient}", backdrop.plateGradient.toFloat(), 0f..100f) {
                                    emit(backdrop.copy(plateGradient = it), tone)
                                }
                                if (backdrop.plateTexture != IconBackdrop.TEXTURE_NONE) {
                                    CompactSlider("纹理强度", "${backdrop.plateTextureStrength}", backdrop.plateTextureStrength.toFloat(), 0f..100f) {
                                        emit(backdrop.copy(plateTextureStrength = it), tone)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                val fgMaterials = remember(styleId, backdrop.hasPlate()) {
                    Product.setActiveStyle(styleId)
                    foregroundMaterialsForPack(backdrop.hasPlate())
                }
                val activePalettes = remember(tone.fgStyle) { palettesForFg(tone.fgStyle) }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(start = startPad, end = endPad, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    UniformCardGrid(
                        items = fgMaterials,
                        minCellWidth = 72.dp,
                        hGap = 6.dp,
                        vGap = 6.dp,
                    ) { (label, fgStyle) ->
                        val previewTone = tone.copy(fgStyle = fgStyle, fgEmboss = if (fgStyle == IconTone.FG_ORIGINAL) tone.fgEmboss else tone.fgEmboss.coerceAtLeast(32))
                        RenderedSampleCard(
                            label = label,
                            selected = tone.fgStyle == fgStyle,
                            darkStage = fgStyle == IconTone.FG_MONO_WHITE || fgStyle == IconTone.FG_OUTLINE_WHITE || fgStyle == IconTone.FG_LINE_NEON || fgStyle == IconTone.FG_DOT_MATRIX || fgStyle == IconTone.FG_LIQUID_GLASS,
                            sampleBitmap = sampleBitmap,
                            backdrop = backdrop,
                            tone = previewTone,
                            styleId = styleId,
                            iconId = sampleIconId,
                            brandHex = sampleBrandHex,
                            onClick = { emit(backdrop, tone.copy(fgStyle = fgStyle)) },
                        )
                    }

                    if (activePalettes.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(activePalettes, key = { it.name }) { pal ->
                                val isSel = tone.fgCustomColor == pal.startColor && tone.fgSecondaryColor == pal.endColor
                                val shape = G2RoundedCornerShape(9.dp)
                                Row(
                                    modifier = Modifier
                                        .clip(shape)
                                        .background(if (isSel) colors.primary.copy(alpha = 0.12f) else colors.cardSurface)
                                        .border(if (isSel) 1.dp else 0.5.dp, if (isSel) colors.primary else colors.divider, shape)
                                        .clickable {
                                            emit(backdrop, tone.copy(fgCustomColor = pal.startColor, fgSecondaryColor = pal.endColor))
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(pal.startColor)))
                                    Box(Modifier.size(9.dp).clip(CircleShape).background(Color(pal.endColor)))
                                    OrangeText(pal.name, fontSize = 10.5.sp, color = if (isSel) colors.primary else colors.textPrimary)
                                }
                            }
                        }
                    }

                    OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            CompactColorRow(
                                selected = tone.fgCustomColor,
                                onSelect = { c -> emit(backdrop, tone.copy(fgCustomColor = c)) },
                            )
                            CompactSlider("材质着色", "${tone.fgTint}", tone.fgTint.toFloat(), 0f..100f) {
                                emit(backdrop, tone.copy(fgTint = it))
                            }
                            CompactSlider("立体浮雕", "${tone.fgEmboss}", tone.fgEmboss.toFloat(), 0f..100f) {
                                emit(backdrop, tone.copy(fgEmboss = it))
                            }
                            CompactSlider("霓虹辉光", "${tone.fgGlow}", tone.fgGlow.toFloat(), 0f..100f) {
                                emit(backdrop, tone.copy(fgGlow = it))
                            }
                            CompactSlider("前景阴影", "${(if (tone.fgShadow < 0) 0 else tone.fgShadow)}", (if (tone.fgShadow < 0) 0 else tone.fgShadow).toFloat(), 0f..100f) {
                                emit(backdrop, tone.copy(fgShadow = it))
                            }
                            CompactSlider("效果混合", "${tone.effectMix}%", tone.effectMix.toFloat(), 0f..100f) {
                                emit(backdrop, tone.copy(effectMix = it))
                            }
                            CompactSlider("不透明度", "${tone.fgOpacity}%", tone.fgOpacity.toFloat(), 25f..100f) {
                                emit(backdrop, tone.copy(fgOpacity = it))
                            }
                        }
                    }
                }
            }

            3 -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(start = startPad, end = endPad, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    UniformCardGrid(
                        items = PLATE_OVERLAY_OPTIONS,
                        minCellWidth = 74.dp,
                        hGap = 6.dp,
                        vGap = 6.dp,
                    ) { (label, overlayId) ->
                        val strength = if (overlayId == IconBackdrop.OVERLAY_NONE) 0
                        else if (backdrop.plateOverlayStrength == 0) IconBackdrop.DEFAULT_OVERLAY_STRENGTH
                        else backdrop.plateOverlayStrength
                        RenderedSampleCard(
                            label = label,
                            selected = backdrop.plateOverlay == overlayId,
                            darkStage = overlayId != IconBackdrop.OVERLAY_NONE && overlayId != IconBackdrop.OVERLAY_OPAL_PEARL && overlayId != IconBackdrop.OVERLAY_PAPER_GRAIN,
                            sampleBitmap = sampleBitmap,
                            backdrop = backdrop.withOverlay(overlayId, strength),
                            tone = tone,
                            styleId = styleId,
                            iconId = sampleIconId,
                            brandHex = sampleBrandHex,
                            onClick = { emit(backdrop.withOverlay(overlayId, strength), tone) },
                        )
                    }
                    if (backdrop.plateOverlay != IconBackdrop.OVERLAY_NONE) {
                        OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                            CompactSlider(
                                "叠层强度",
                                "${backdrop.plateOverlayStrength}%",
                                backdrop.plateOverlayStrength.toFloat(),
                                0f..100f,
                            ) {
                                emit(backdrop.withOverlay(backdrop.plateOverlay, it), tone)
                            }
                        }
                    }
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .orangeOverScroll()
                        .padding(start = startPad, end = endPad, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    // Quick tone presets
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(TONE_PRESETS, key = { it.name }) { tp ->
                            val isSel = tone.brightness == tp.tone.brightness &&
                                tone.warmth == tp.tone.warmth &&
                                tone.saturation == tp.tone.saturation &&
                                tone.contrast == tp.tone.contrast
                            OrangeChip(
                                label = tp.name,
                                selected = isSel,
                                minHeight = 25.dp,
                                onClick = {
                                    emit(
                                        backdrop,
                                        tone.copy(
                                            brightness = tp.tone.brightness,
                                            warmth = tp.tone.warmth,
                                            saturation = tp.tone.saturation,
                                            contrast = tp.tone.contrast,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    // Color harmonies with 3-dot swatches
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        COLOR_HARMONIES.forEach { (label, hId) ->
                            val isSel = tone.colorHarmony == hId
                            val dots = HARMONY_DOTS[hId].orEmpty()
                            val shape = G2RoundedCornerShape(9.dp)
                            Row(
                                modifier = Modifier
                                    .clip(shape)
                                    .background(if (isSel) colors.primary.copy(alpha = 0.12f) else colors.cardSurface)
                                    .border(if (isSel) 1.dp else 0.5.dp, if (isSel) colors.primary else colors.divider, shape)
                                    .clickable {
                                        val str = if (hId == IconTone.HARMONY_NONE) 0
                                        else if (tone.colorHarmonyStrength == 0) 75
                                        else tone.colorHarmonyStrength
                                        emit(backdrop, tone.copy(colorHarmony = hId, colorHarmonyStrength = str))
                                    }
                                    .padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                dots.forEach { argb ->
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color(argb)))
                                }
                                OrangeText(label, fontSize = 10.5.sp, color = if (isSel) colors.primary else colors.textPrimary)
                            }
                        }
                    }

                    OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (tone.colorHarmony != IconTone.HARMONY_NONE) {
                                CompactSlider("和谐强度", "${tone.colorHarmonyStrength}%", tone.colorHarmonyStrength.toFloat(), 0f..100f) {
                                    emit(backdrop, tone.copy(colorHarmonyStrength = it))
                                }
                            }
                            CompactSlider("图标大小", "${tone.scale}%", tone.scale.toFloat(), 70f..120f) {
                                emit(backdrop, tone.copy(scale = it))
                            }
                            CompactSlider("亮度", "${tone.brightness}", tone.brightness.toFloat(), -40f..40f) {
                                emit(backdrop, tone.copy(brightness = it))
                            }
                            CompactSlider("色温", "${tone.warmth}", tone.warmth.toFloat(), -30f..30f) {
                                emit(backdrop, tone.copy(warmth = it))
                            }
                            CompactSlider("饱和度", "${tone.saturation}%", tone.saturation.toFloat(), 0f..160f) {
                                emit(backdrop, tone.copy(saturation = it))
                            }
                            CompactSlider("对比度", "${tone.contrast}", tone.contrast.toFloat(), -30f..30f) {
                                emit(backdrop, tone.copy(contrast = it))
                            }
                            CompactSlider("暗部提亮", "${tone.preShadows}", tone.preShadows.toFloat(), -50f..50f) {
                                emit(backdrop, tone.copy(preShadows = it))
                            }
                        }
                    }

                    OrangeCard(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        onClick = { onUnadaptedMaskChange(!unadaptedMask) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OrangeText("未适配自动套遮罩", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                            OrangeCheckbox(checked = unadaptedMask, onCheckedChange = onUnadaptedMaskChange)
                        }
                    }
                }
            }
        }
        }
    }
}

private val TUSI_RAINBOW_HUE_COLORS = listOf(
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TusiLiquidQuickSection(
    styleId: String,
    backdrop: IconBackdrop,
    tone: IconTone,
    unadaptedMask: Boolean,
    sampleBitmap: Bitmap?,
    sampleIconId: String?,
    sampleBrandHex: String?,
    onEmit: (IconBackdrop, IconTone) -> Unit,
    onUnadaptedMaskChange: (Boolean) -> Unit,
) {
    val colors = OrangeTheme.colors
    val snap = remember(backdrop, tone) {
        LiquidGlassQuickModel.inspect(backdrop, tone, hasBackdrop = true)
    }

    var savedHue by remember { mutableFloatStateOf(snap.hue) }
    var savedIntensity by remember { mutableIntStateOf(snap.intensity) }
    var savedFrost by remember { mutableIntStateOf(snap.frost) }
    var savedDefaultVar by remember { mutableIntStateOf(0) }
    var savedDarkVar by remember { mutableIntStateOf(0) }
    var savedClearVar by remember { mutableIntStateOf(0) }
    var savedTintedVar by remember { mutableIntStateOf(0) }
    var savedWithPlate by remember { mutableStateOf(snap.withPlate) }

    LaunchedEffect(snap) {
        if (snap.isLiquidGlassActive) {
            savedFrost = snap.frost
            savedWithPlate = snap.withPlate
            when (snap.mode) {
                LiquidGlassMode.DEFAULT -> savedDefaultVar = snap.variant
                LiquidGlassMode.DARK -> savedDarkVar = snap.variant
                LiquidGlassMode.CLEAR -> savedClearVar = snap.variant
                LiquidGlassMode.TINTED -> {
                    savedTintedVar = snap.variant
                    savedHue = snap.hue
                    savedIntensity = snap.intensity
                }
            }
        }
    }

    fun variantFor(mode: LiquidGlassMode): Int = when (mode) {
        LiquidGlassMode.DEFAULT -> savedDefaultVar
        LiquidGlassMode.DARK -> savedDarkVar
        LiquidGlassMode.CLEAR -> savedClearVar
        LiquidGlassMode.TINTED -> savedTintedVar
    }

    fun applySnap(next: LiquidGlassQuickSnapshot) {
        val (nb, nt) = LiquidGlassQuickModel.apply(next, backdrop, tone, hasBackdrop = true)
        onEmit(nb, nt)
    }

    val activeMode = snap.mode
    val activeVariant = snap.variant
    val activeWithPlate = if (snap.isLiquidGlassActive) snap.withPlate else savedWithPlate
    val activeFrost = if (snap.isLiquidGlassActive) snap.frost else savedFrost
    val activeHue = if (snap.mode == LiquidGlassMode.TINTED && snap.isLiquidGlassActive) snap.hue else savedHue
    val activeIntensity = if (snap.mode == LiquidGlassMode.TINTED && snap.isLiquidGlassActive) snap.intensity else savedIntensity

    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LiquidGlassMode.entries.forEach { mode ->
                val selected = snap.isLiquidGlassActive && activeMode == mode
                val pvVar = if (selected) activeVariant else variantFor(mode)
                val (pvBd, pvTone) = remember(mode, pvVar, activeHue, activeIntensity, activeFrost, activeWithPlate) {
                    LiquidGlassQuickModel.previewPair(
                        mode = mode,
                        variant = pvVar,
                        hue = activeHue,
                        intensity = activeIntensity,
                        frost = activeFrost,
                        hasBackdrop = true,
                        withPlate = activeWithPlate,
                    )
                }
                val darkStage = mode == LiquidGlassMode.DARK ||
                    mode == LiquidGlassMode.TINTED ||
                    (mode == LiquidGlassMode.CLEAR && pvVar == 1)
                Box(modifier = Modifier.weight(1f)) {
                    RenderedSampleCard(
                        label = mode.label,
                        selected = selected,
                        darkStage = darkStage,
                        sampleBitmap = sampleBitmap,
                        backdrop = pvBd,
                        tone = pvTone,
                        styleId = styleId,
                        iconId = sampleIconId,
                        brandHex = sampleBrandHex,
                        onClick = {
                            applySnap(
                                LiquidGlassQuickSnapshot(
                                    mode = mode,
                                    variant = variantFor(mode),
                                    frost = activeFrost,
                                    hue = activeHue,
                                    intensity = activeIntensity,
                                    withPlate = activeWithPlate,
                                    largeIcons = snap.largeIcons,
                                ),
                            )
                        },
                    )
                }
            }
        }

        val subLabels = remember(activeMode) {
            LiquidGlassQuickModel.subVariantLabels(activeMode, hasBackdrop = true)
        }
        if (snap.isLiquidGlassActive && subLabels.size >= 2) {
            OrangeSegmentedTabRow(
                tabs = subLabels,
                selectedIndex = activeVariant.coerceIn(0, subLabels.lastIndex),
                onTabSelected = { idx ->
                    when (activeMode) {
                        LiquidGlassMode.DEFAULT -> savedDefaultVar = idx
                        LiquidGlassMode.DARK -> savedDarkVar = idx
                        LiquidGlassMode.CLEAR -> savedClearVar = idx
                        LiquidGlassMode.TINTED -> savedTintedVar = idx
                    }
                    applySnap(
                        LiquidGlassQuickSnapshot(
                            mode = activeMode,
                            variant = idx,
                            frost = activeFrost,
                            hue = activeHue,
                            intensity = activeIntensity,
                            withPlate = activeWithPlate,
                            largeIcons = snap.largeIcons,
                        ),
                    )
                },
                accentSelected = false,
                height = 30.dp,
                cornerRadius = 9.dp,
            )
        }

        if (snap.isLiquidGlassActive) {
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OrangeText("玻璃质感", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, modifier = Modifier.weight(1f))
                        OrangeText("$activeFrost%", fontSize = 11.sp, color = colors.textSecondary)
                        if (activeFrost != LiquidGlassQuickModel.DEFAULT_FROST) {
                            Spacer(Modifier.width(6.dp))
                            OrangeChip(
                                label = "复位",
                                minHeight = 24.dp,
                                onClick = {
                                    savedFrost = LiquidGlassQuickModel.DEFAULT_FROST
                                    applySnap(
                                        LiquidGlassQuickSnapshot(
                                            mode = activeMode,
                                            variant = activeVariant,
                                            frost = LiquidGlassQuickModel.DEFAULT_FROST,
                                            hue = activeHue,
                                            intensity = activeIntensity,
                                            withPlate = activeWithPlate,
                                            largeIcons = snap.largeIcons,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    TusiLiquidGradientSlider(
                        label = "玻璃质感",
                        value = activeFrost.toFloat(),
                        valueRange = 0f..100f,
                        valueText = "$activeFrost%",
                        trackColors = listOf(Color(0x00FFFFFF), Color(0x88CBD5E1), Color(0xEBF1F5F9)),
                        showCheckerboard = true,
                        defaultFraction = 0.5f,
                        onValueChange = { v ->
                            val nextFrost = v.roundToInt().coerceIn(0, 100)
                            savedFrost = nextFrost
                            applySnap(
                                LiquidGlassQuickSnapshot(
                                    mode = activeMode,
                                    variant = activeVariant,
                                    frost = nextFrost,
                                    hue = activeHue,
                                    intensity = activeIntensity,
                                    withPlate = activeWithPlate,
                                    largeIcons = snap.largeIcons,
                                ),
                            )
                        },
                    )
                    Row(modifier = Modifier.fillMaxWidth()) {
                        OrangeText("清透", fontSize = 10.sp, color = colors.textTertiary, modifier = Modifier.weight(1f))
                        OrangeText("磨砂", fontSize = 10.sp, color = colors.textTertiary)
                    }
                }
            }
        }

        if (snap.isLiquidGlassActive && activeMode == LiquidGlassMode.TINTED) {
            val pureHueColor = remember(activeHue) {
                Color(LiquidGlassQuickModel.hsvToRgb(activeHue, 0.78f, 0.96f))
            }
            val dotColor = remember(activeHue, activeIntensity) {
                Color(LiquidGlassQuickModel.deriveTintedColors(activeHue, activeIntensity, airy = false)[0])
            }
            OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OrangeText("色相", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, modifier = Modifier.weight(1f))
                        Box(Modifier.size(14.dp).background(dotColor, CircleShape).border(1.dp, colors.textPrimary.copy(alpha = 0.24f), CircleShape))
                        OrangeText("${activeHue.roundToInt()}°", fontSize = 11.sp, color = colors.textSecondary)
                    }
                    TusiLiquidGradientSlider(
                        label = "色相",
                        value = activeHue,
                        valueRange = 0f..360f,
                        valueText = "${activeHue.roundToInt()}°",
                        trackColors = TUSI_RAINBOW_HUE_COLORS,
                        onValueChange = { h ->
                            savedHue = h
                            applySnap(
                                LiquidGlassQuickSnapshot(
                                    mode = LiquidGlassMode.TINTED,
                                    variant = activeVariant,
                                    frost = activeFrost,
                                    hue = h,
                                    intensity = activeIntensity,
                                    withPlate = activeWithPlate,
                                    largeIcons = snap.largeIcons,
                                ),
                            )
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OrangeText("浓郁度", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, modifier = Modifier.weight(1f))
                        OrangeText("$activeIntensity%", fontSize = 11.sp, color = colors.textSecondary)
                    }
                    TusiLiquidGradientSlider(
                        label = "浓郁度",
                        value = activeIntensity.toFloat(),
                        valueRange = 0f..100f,
                        valueText = "$activeIntensity%",
                        trackColors = listOf(Color(0xFFDDE3EC), pureHueColor),
                        onValueChange = { v ->
                            val nextInt = v.roundToInt().coerceIn(0, 100)
                            savedIntensity = nextInt
                            applySnap(
                                LiquidGlassQuickSnapshot(
                                    mode = LiquidGlassMode.TINTED,
                                    variant = activeVariant,
                                    frost = activeFrost,
                                    hue = activeHue,
                                    intensity = nextInt,
                                    withPlate = activeWithPlate,
                                    largeIcons = snap.largeIcons,
                                ),
                            )
                        },
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(QUICK_SWATCH_COLORS) { argb ->
                            val hsv = remember(argb) { LiquidGlassQuickModel.rgbToHsv(argb) }
                            val isSel = kotlin.math.abs(hsv[0] - activeHue) < 8f && hsv[1] > 0.1f
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(if (isSel) 2.dp else 0.75.dp, if (isSel) colors.primary else colors.divider, CircleShape)
                                    .clickable {
                                        val nextH = if (hsv[1] > 0.05f) hsv[0] else activeHue
                                        val nextI = ((hsv[1] - 0.15f) / 0.65f * 100f).roundToInt().coerceIn(25, 100)
                                        savedHue = nextH
                                        savedIntensity = nextI
                                        applySnap(
                                            LiquidGlassQuickSnapshot(
                                                mode = LiquidGlassMode.TINTED,
                                                variant = activeVariant,
                                                frost = activeFrost,
                                                hue = nextH,
                                                intensity = nextI,
                                                withPlate = activeWithPlate,
                                                largeIcons = snap.largeIcons,
                                            ),
                                        )
                                    },
                            )
                        }
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TusiMiniDualToggle(
                leftLabel = "标准",
                rightLabel = "大图",
                rightSelected = snap.largeIcons,
                onSelectRight = { isLarge ->
                    if (isLarge != snap.largeIcons) {
                        if (snap.isLiquidGlassActive) {
                            applySnap(
                                LiquidGlassQuickSnapshot(
                                    mode = activeMode,
                                    variant = activeVariant,
                                    frost = activeFrost,
                                    hue = activeHue,
                                    intensity = activeIntensity,
                                    withPlate = activeWithPlate,
                                    largeIcons = isLarge,
                                ),
                            )
                        } else {
                            onEmit(
                                backdrop,
                                tone.copy(scale = if (isLarge) LiquidGlassQuickModel.LARGE_ICON_SCALE else LiquidGlassQuickModel.STANDARD_ICON_SCALE),
                            )
                        }
                    }
                },
            )
            if (snap.isLiquidGlassActive) {
                TusiMiniDualToggle(
                    leftLabel = "有底",
                    rightLabel = "无底",
                    rightSelected = !activeWithPlate,
                    onSelectRight = { bare ->
                        val nextPlate = !bare
                        if (nextPlate != activeWithPlate) {
                            savedWithPlate = nextPlate
                            applySnap(
                                LiquidGlassQuickSnapshot(
                                    mode = activeMode,
                                    variant = activeVariant,
                                    frost = activeFrost,
                                    hue = activeHue,
                                    intensity = activeIntensity,
                                    withPlate = nextPlate,
                                    largeIcons = snap.largeIcons,
                                ),
                            )
                        }
                    },
                )
            }
            OrangeChip(
                label = "未适配遮罩",
                selected = unadaptedMask,
                minHeight = 28.dp,
                onClick = { onUnadaptedMaskChange(!unadaptedMask) },
            )
        }
    }
}

@Composable
private fun TusiMiniDualToggle(
    leftLabel: String,
    rightLabel: String,
    rightSelected: Boolean,
    onSelectRight: (Boolean) -> Unit,
) {
    val colors = OrangeTheme.colors
    val trackShape = G2RoundedCornerShape(9.dp)
    val pillShape = G2RoundedCornerShape(7.dp)
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(trackShape)
            .background(colors.divider.copy(alpha = 0.55f))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false to leftLabel, true to rightLabel).forEach { (isRight, text) ->
            val selected = isRight == rightSelected
            Box(
                modifier = Modifier
                    .height(24.dp)
                    .clip(pillShape)
                    .background(if (selected) colors.cardSurface else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(0.5.dp, colors.divider, pillShape) else Modifier,
                    )
                    .clickable { onSelectRight(isRight) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                OrangeText(
                    text = text,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TusiLiquidGradientSlider(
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

private fun palettesForFg(fgStyle: Int): List<DuotonePalette> = when (fgStyle) {
    IconTone.FG_DUOTONE, IconTone.FG_DUOTONE_REMAP, IconTone.FG_ACCENT_REMAP -> DUOTONE_PALETTES
    IconTone.FG_METAL_RELIEF, IconTone.FG_METAL_REMAP -> METAL_RELIEF_PALETTES
    IconTone.FG_RISOGRAPH -> RISO_INK_PALETTES
    IconTone.FG_GRADIENT_MAP -> GRADIENT_MAP_PALETTES
    IconTone.FG_DOT_MATRIX -> DOTMATRIX_PALETTES
    IconTone.FG_STICKER_BORDER -> STICKER_PALETTES
    IconTone.FG_VOXEL_Y2K -> VOXEL_Y2K_PALETTES
    IconTone.FG_MINIMAL_IOS18 -> MINIMAL_PALETTES
    IconTone.FG_LIQUID_GLASS -> LIQUID_GLASS_PALETTES
    else -> emptyList()
}

@Composable
private fun <T> UniformCardGrid(
    items: List<T>,
    minCellWidth: Dp,
    hGap: Dp,
    vGap: Dp,
    content: @Composable (T) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cols = ((maxWidth + hGap) / (minCellWidth + hGap)).toInt().coerceAtLeast(3)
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
private fun BuiltinPlateThumb(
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
                Box(Modifier.fillMaxSize().clip(G2RoundedCornerShape(9.dp)).background(colors.buttonGrayFill.copy(alpha = 0.25f)))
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
private fun RenderedSampleCard(
    label: String,
    selected: Boolean,
    darkStage: Boolean,
    sampleBitmap: Bitmap?,
    backdrop: IconBackdrop,
    tone: IconTone,
    styleId: String,
    iconId: String?,
    brandHex: String?,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    var rendered by remember(sampleBitmap, backdrop.cacheKey(), tone.fgStyle, tone.fgCustomColor, tone.fgSecondaryColor, tone.colorHarmony, tone.brightness, tone.warmth, tone.saturation, tone.contrast, styleId) {
        mutableStateOf<Bitmap?>(null)
    }
    LaunchedEffect(sampleBitmap, backdrop.cacheKey(), tone.fgStyle, tone.fgCustomColor, tone.fgSecondaryColor, tone.colorHarmony, tone.brightness, tone.warmth, tone.saturation, tone.contrast, styleId) {
        val src = sampleBitmap
        if (src == null || src.isRecycled) {
            rendered = null
            return@LaunchedEffect
        }
        rendered = withContext(Dispatchers.Default) {
            runCatching {
                ToastAppearanceBridge.renderInternal(
                    src = src,
                    backdrop = backdrop,
                    tone = tone,
                    styleId = styleId,
                    iconId = iconId,
                    brandHex = brandHex,
                    outputSize = 112,
                )
            }.getOrNull()
        }
    }
    val shape = G2RoundedCornerShape(11.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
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
                .size(46.dp)
                .clip(G2RoundedCornerShape(11.dp))
                .background(if (darkStage) Color(0xFF141820) else Color(0xFFF3F5F9)),
            contentAlignment = Alignment.Center,
        ) {
            val b = rendered ?: sampleBitmap
            if (b != null && !b.isRecycled) {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier.size(38.dp),
                    contentScale = ContentScale.Fit,
                )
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

@Composable
private fun CompactSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Int) -> Unit,
) {
    val colors = OrangeTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OrangeText(label, fontSize = 11.sp, color = colors.textSecondary)
            OrangeText(valueText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
        }
        OrangeSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            valueRange = range,
            onValueChange = { onChange(it.roundToInt()) },
        )
    }
}

@Composable
private fun CompactColorRow(
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = OrangeTheme.colors
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(QUICK_SWATCH_COLORS) { argb ->
            val active = argb == selected
            Box(
                modifier = Modifier
                    .size(22.dp)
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
