package com.alice.tusi.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.ExternalIconPackLoader
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.InstalledIconPackInfo
import com.alice.tusi.catalog.LoadedExternalPack
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ExternalIconPackPickerSection(
    hub: HubState,
    app: InstalledAppEntry,
    modifier: Modifier = Modifier,
    onImported: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val colors = OrangeTheme.colors
    val scope = rememberCoroutineScope()

    var selectedPack by remember(app.flatComponent) { mutableStateOf<InstalledIconPackInfo?>(null) }
    var searchQuery by remember(selectedPack?.packageName) { mutableStateOf("") }
    var debouncedQuery by remember(selectedPack?.packageName) { mutableStateOf("") }
    var importingDrawable by remember(selectedPack?.packageName) { mutableStateOf<String?>(null) }

    LaunchedEffect(searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            debouncedQuery = ""
        } else {
            delay(150L)
            debouncedQuery = trimmed
        }
    }

    val packsState by produceState<List<InstalledIconPackInfo>?>(initialValue = null, context) {
        value = withContext(Dispatchers.IO) {
            runCatching { ExternalIconPackLoader.listInstalledPacks(context) }.getOrDefault(emptyList())
        }
    }

    val pack = selectedPack
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pack == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeChip(
                    label = "← 返回",
                    minHeight = 30.dp,
                    onClick = onCancel,
                )
                OrangeText(
                    text = "选择图标包",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                packsState?.takeIf { it.isNotEmpty() }?.let { list ->
                    OrangeText(
                        text = "${list.size} 个",
                        fontSize = 11.5.sp,
                        color = colors.textTertiary,
                    )
                }
            }

            val packs = packsState
            when {
                packs == null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OrangeText(
                            text = "正在扫描已安装的图标包...",
                            fontSize = 12.5.sp,
                            color = colors.textSecondary,
                        )
                    }
                }
                packs.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OrangeEmptyState(title = "未发现其他已安装图标包")
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 4.dp),
                    ) {
                        items(packs, key = { it.packageName }) { item ->
                            OrangeCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                onClick = { selectedPack = item },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    SystemAppIconImage(packageName = item.packageName, size = 36.dp)
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        OrangeText(
                                            text = item.label,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        OrangeText(
                                            text = item.packageName,
                                            fontSize = 11.sp,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val loadedState by produceState<Result<LoadedExternalPack>?>(
                initialValue = null,
                pack.packageName,
                app.flatComponent,
            ) {
                value = withContext(Dispatchers.IO) {
                    runCatching {
                        ExternalIconPackLoader.loadPackIcons(
                            context = context,
                            pack = pack,
                            targetComponent = app.flatComponent,
                            targetPackage = app.packageName,
                        )
                    }
                }
            }
            val loaded = loadedState?.getOrNull()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeChip(
                    label = "← 图标包列表",
                    minHeight = 30.dp,
                    onClick = { if (importingDrawable == null) selectedPack = null },
                )
                OrangeText(
                    text = pack.label,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (loaded != null) {
                    OrangeText(
                        text = "${loaded.allNames.size} 个",
                        fontSize = 11.5.sp,
                        color = colors.textTertiary,
                    )
                }
            }

            when {
                loadedState == null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OrangeText(
                            text = "正在读取「${pack.label}」...",
                            fontSize = 12.5.sp,
                            color = colors.textSecondary,
                        )
                    }
                }
                loadedState?.isFailure == true || loaded == null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OrangeEmptyState(
                            title = "无法读取图标包",
                            description = loadedState?.exceptionOrNull()?.message ?: "请尝试其他图标包",
                            actionText = "返回列表",
                            onAction = { selectedPack = null },
                        )
                    }
                }
                else -> {
                    OrangeTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "搜索图标名称",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val matchedSet = remember(loaded) { loaded.matchedNames.toHashSet() }
                    val showMatchedSection = debouncedQuery.isEmpty() && loaded.matchedNames.isNotEmpty()
                    val filteredNames = remember(loaded, debouncedQuery, showMatchedSection, matchedSet) {
                        if (debouncedQuery.isEmpty()) {
                            if (showMatchedSection) loaded.allNames.filterNot { it in matchedSet }
                            else loaded.allNames
                        } else {
                            loaded.allNames.filter { it.contains(debouncedQuery, ignoreCase = true) }
                        }
                    }

                    if (filteredNames.isEmpty() && !showMatchedSection) {
                        Box(
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            OrangeEmptyState(
                                title = if (loaded.allNames.isEmpty()) "该图标包未提供可浏览图标" else "无匹配图标",
                            )
                        }
                    } else {
                        fun onSelectDrawable(name: String) {
                            if (importingDrawable != null) return
                            importingDrawable = name
                            scope.launch {
                                val bytes = withContext(Dispatchers.IO) {
                                    ExternalIconPackLoader.renderDrawablePngBytes(loaded, name, outputSize = 288)
                                }
                                if (bytes == null) {
                                    importingDrawable = null
                                    hub.toast("导入图标失败：无法解码该图标")
                                    return@launch
                                }
                                hub.importLocalIconBytesForApp(
                                    app = app,
                                    pngBytes = bytes,
                                    prefix = "extpack",
                                ) { ok ->
                                    importingDrawable = null
                                    if (ok) onImported()
                                }
                            }
                        }

                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 68.dp),
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (showMatchedSection) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "ext_matched_header") {
                                    OrangeText(
                                        text = "匹配当前应用",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textSecondary,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                items(loaded.matchedNames, key = { "ext_m_$it" }) { drawableName ->
                                    ExternalIconTile(
                                        pack = loaded,
                                        drawableName = drawableName,
                                        dimmed = importingDrawable != null && importingDrawable != drawableName,
                                        onClick = { onSelectDrawable(drawableName) },
                                    )
                                }
                                if (filteredNames.isNotEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }, key = "ext_all_header") {
                                        OrangeText(
                                            text = "全部图标",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textSecondary,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                            }
                            items(filteredNames, key = { "ext_a_$it" }) { drawableName ->
                                ExternalIconTile(
                                    pack = loaded,
                                    drawableName = drawableName,
                                    dimmed = importingDrawable != null && importingDrawable != drawableName,
                                    onClick = { onSelectDrawable(drawableName) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalIconTile(
    pack: LoadedExternalPack,
    drawableName: String,
    dimmed: Boolean,
    onClick: () -> Unit,
) {
    val colors = OrangeTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .alpha(if (dimmed) 0.45f else 1f)
            .clip(G2RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        ExternalPackIconImage(pack = pack, drawableName = drawableName, size = 44.dp)
        OrangeText(
            text = drawableName,
            fontSize = 10.sp,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ExternalPackIconImage(
    pack: LoadedExternalPack,
    drawableName: String,
    size: Dp,
) {
    val colors = OrangeTheme.colors
    val bitmap by produceState<Bitmap?>(initialValue = null, pack.packageName, drawableName) {
        value = withContext(Dispatchers.IO) {
            ExternalIconPackLoader.loadThumbBitmap(pack, drawableName, maxPx = 128)
        }
    }
    val bmp = bitmap
    Box(
        modifier = Modifier
            .size(size)
            .clip(G2RoundedCornerShape(10.dp))
            .background(colors.cardSurface.copy(alpha = if (bmp == null) 0.6f else 0f)),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = drawableName,
                modifier = Modifier.size(size),
                contentScale = ContentScale.Fit,
            )
        }
    }
}
