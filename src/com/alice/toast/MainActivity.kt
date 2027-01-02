package com.alice.toast

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.CatalogItem
import com.alice.tusi.catalog.HybridIconAssetStore
import com.alice.tusi.catalog.IconAssetKey
import com.alice.tusi.catalog.IconAssetKind
import com.alice.tusi.catalog.IconSearchEngine
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.design.TusiThemeShell
import com.alice.tusi.studio.StudioRepository
import com.alice.tusi.ui.AppShellConfig
import com.alice.tusi.ui.HubState
import com.alice.tusi.ui.TusiAppHost
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import com.orange.ui.OrangeTopAppBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Thin offline icon pack host that reuses the single unified `TusiAppHost` UI & engine
 * with Step 0 ("风格") hidden and 100% local asset loading.
 * Also serves third-party launcher icon-picker intents and `IconProvider`.
 */
class MainActivity : ComponentActivity() {
    private var activeHubState: HubState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Product.configureOffline(OfflineProduct.STYLE, OfflineProduct.BACKDROP, OfflineProduct.SMARTISAN)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )

        val action = intent?.action
        val picking = Intent.ACTION_PICK == action ||
            Intent.ACTION_GET_CONTENT == action ||
            "org.adw.launcher.icons.ACTION_PICK_ICON" == action ||
            "com.phonemetra.turbo.launcher.icons.ACTION_PICK_ICON" == action

        if (picking) {
            setContent {
                TusiThemeShell(this) {
                    OfflineIconPickerScreen(
                        activity = this,
                        onPicked = { iconId ->
                            val uri = Uri.parse("content://$packageName.icons/t/$iconId")
                            val result = Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            setResult(Activity.RESULT_OK, result)
                            finish()
                        },
                        onClose = {
                            setResult(Activity.RESULT_CANCELED)
                            finish()
                        },
                    )
                }
            }
            return
        }

        val config = AppShellConfig(
            isOfflinePack = true,
            appTitle = OfflineProduct.NAME,
            fixedStyleId = OfflineProduct.STYLE,
            fixedStyleHasBackdrop = OfflineProduct.BACKDROP,
            updateAppId = OfflineProduct.UPDATES,
            localCatalogLoader = OfflinePackCatalogLoader::load,
        )

        setContent {
            TusiAppHost(
                activity = this,
                config = config,
                onHubStateReady = { activeHubState = it },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        activeHubState?.refreshLocalState()
        activeHubState?.onAppResumed()
    }

    override fun onPause() {
        super.onPause()
        activeHubState?.onAppPaused()
    }

    /** Only the specific icon granted through the system picker can be read (with active DIY code applied). */
    class IconProvider : ContentProvider() {
        @Volatile private var cachedRecipeStamp: String = ""
        @Volatile private var cachedAppearanceCode: String = ""
        @Volatile private var cachedRepo: StudioRepository? = null

        override fun onCreate(): Boolean {
            Product.configureOffline(OfflineProduct.STYLE, OfflineProduct.BACKDROP, OfflineProduct.SMARTISAN)
            return true
        }
        override fun getType(uri: Uri): String = "image/png"

        private fun activeAppearanceCode(ctx: android.content.Context, styleId: String): String {
            val recipesDir = File(ctx.filesDir, "recipes")
            val activeFile = File(recipesDir, ".active_id")
            val activeId = if (activeFile.isFile) runCatching { activeFile.readText(Charsets.UTF_8).trim() }.getOrDefault("default") else "default"
            val safeId = activeId.ifEmpty { "default" }
            val recipeFile = File(recipesDir, "$safeId.json")
            val fileStamp = if (recipeFile.isFile && recipeFile.length() in 1L..(512L * 1024L)) {
                runCatching {
                    val digest = MessageDigest.getInstance("SHA-256").digest(recipeFile.readBytes())
                    digest.joinToString("") { "%02x".format(it) }
                }.getOrElse { "${recipeFile.lastModified()}|${recipeFile.length()}" }
            } else {
                "${recipeFile.lastModified()}|${recipeFile.length()}"
            }
            val stamp = "$safeId|$fileStamp"
            if (stamp == cachedRecipeStamp) return cachedAppearanceCode
            val repo = cachedRepo ?: StudioRepository(ctx).also { cachedRepo = it }
            val activeRecipe = repo.listRecipes().let { list ->
                list.firstOrNull { it.id == safeId } ?: list.firstOrNull()
            }
            val code = activeRecipe?.appearanceCodeFor(styleId).orEmpty()
            cachedRecipeStamp = stamp
            cachedAppearanceCode = code
            return code
        }

        private fun validKey(uri: Uri): String {
            val path = uri.path ?: throw FileNotFoundException()
            val pattern = if (OfflineProduct.SMARTISAN) Regex("/[tsr]/[a-zA-Z0-9_]+") else Regex("/[tr]/[a-zA-Z0-9_]+")
            if (!path.matches(pattern)) throw FileNotFoundException()
            return path.substring(1)
        }

        private fun openLocalIcon(ctx: android.content.Context, key: String): InputStream {
            val kind = key.firstOrNull()
            val iconId = key.substring(2)
            return when (kind) {
                's' -> {
                    for (p in listOf("smartisan/$iconId.webp", "smartisan/$iconId.png")) {
                        runCatching { return ctx.assets.open(p) }
                    }
                    throw FileNotFoundException()
                }
                'r' -> {
                    for (p in listOf("series/$iconId.webp", "series/$iconId.png")) {
                        runCatching { return ctx.assets.open(p) }
                    }
                    throw FileNotFoundException()
                }
                else -> {
                    val resId = ctx.resources.getIdentifier(iconId, "drawable", ctx.packageName)
                    if (resId != 0) {
                        runCatching { return ctx.resources.openRawResource(resId) }
                    }
                    val srcDir = ctx.applicationInfo?.sourceDir ?: throw FileNotFoundException()
                    val apk = File(srcDir)
                    if (!apk.isFile) throw FileNotFoundException()
                    ZipFile(apk).use { zip ->
                        for (p in listOf("res/drawable-nodpi-v4/$iconId.webp", "res/drawable-nodpi-v4/$iconId.png")) {
                            val entry = zip.getEntry(p) ?: continue
                            val bytes = zip.getInputStream(entry).use { it.readBytes() }
                            return bytes.inputStream()
                        }
                    }
                    throw FileNotFoundException()
                }
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode != "r") throw FileNotFoundException()
            Product.configureOffline(OfflineProduct.STYLE, OfflineProduct.BACKDROP, OfflineProduct.SMARTISAN)
            val key = validKey(uri)
            val ctx = context ?: throw FileNotFoundException()
            ToastAppearanceBridge.init(ctx)
            val regionSpec = if (key.startsWith("r/")) RegionSeries.parseSynthetic(key.substring(2)) else null
            val baseKey = if (regionSpec != null) {
                (if (regionSpec.baseDrawableId.startsWith("series_")) "r/" else "t/") + regionSpec.baseDrawableId
            } else {
                key
            }
            val preOpened = openLocalIcon(ctx, baseKey)
            val styleId = normalizeStyleId(OfflineProduct.STYLE)
            val appearanceCode = activeAppearanceCode(ctx, styleId)
            return try {
                openPipeHelper(uri, getType(uri), null, preOpened) { fd, _, _, _, stream ->
                    var bitmap: Bitmap? = null
                    var transformed: Bitmap? = null
                    var dest: ParcelFileDescriptor.AutoCloseOutputStream? = null
                    var closedWithError = false
                    try {
                        bitmap = stream.use { src -> BitmapFactory.decodeStream(src) }
                        if (bitmap == null) {
                            closedWithError = true
                            runCatching { fd.closeWithError("图标解码失败") }
                            return@openPipeHelper
                        }
                        val out = if (ToastAppearanceBridge.needsTransform(appearanceCode, regionSpec?.badge)) {
                            transformed = ToastAppearanceBridge.renderBitmap(
                                src = bitmap,
                                appearanceCode = appearanceCode,
                                styleId = styleId,
                                iconId = baseKey.substring(2),
                                regionBadge = regionSpec?.badge,
                                outputSize = 288,
                            )
                            transformed
                        } else {
                            bitmap
                        }
                        dest = ParcelFileDescriptor.AutoCloseOutputStream(fd)
                        if (!out.compress(Bitmap.CompressFormat.PNG, 100, dest)) {
                            throw IOException("图标编码失败")
                        }
                    } catch (e: IOException) {
                        closedWithError = true
                        runCatching { fd.closeWithError(e.message ?: "图标读取失败") }
                        runCatching { dest?.close() }
                        dest = null
                    } finally {
                        if (!closedWithError) {
                            runCatching { dest?.close() }
                        }
                        if (transformed != null && transformed !== bitmap && !transformed.isRecycled) {
                            transformed.recycle()
                        }
                        if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
                    }
                }
            } catch (e: Throwable) {
                runCatching { preOpened.close() }
                throw e
            }
        }

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            args: Array<String>?,
            order: String?,
        ): Cursor? = try {
            val key = validKey(uri)
            val ctx = context ?: return null
            val regionSpec = if (key.startsWith("r/")) RegionSeries.parseSynthetic(key.substring(2)) else null
            val baseKey = if (regionSpec != null) {
                (if (regionSpec.baseDrawableId.startsWith("series_")) "r/" else "t/") + regionSpec.baseDrawableId
            } else {
                key
            }
            openLocalIcon(ctx, baseKey).use {}
            val names = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            MatrixCursor(names).apply {
                newRow().also { row ->
                    for (name in names) {
                        row.add(if (OpenableColumns.DISPLAY_NAME == name) "${uri.lastPathSegment}.png" else null)
                    }
                }
            }
        } catch (_: IOException) {
            null
        }

        override fun insert(u: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
        override fun update(u: Uri, values: ContentValues?, s: String?, args: Array<String>?): Int = throw UnsupportedOperationException()
        override fun delete(u: Uri, s: String?, args: Array<String>?): Int = throw UnsupportedOperationException()
    }
}

@Composable
private fun OfflineIconPickerScreen(
    activity: ComponentActivity,
    onPicked: (String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val styleId = remember { normalizeStyleId(OfflineProduct.STYLE) }
    val assetStore = remember { HybridIconAssetStore(activity.applicationContext, localOnly = true) }
    var catalog by remember { mutableStateOf<CatalogData?>(null) }
    var searchIndex by remember { mutableStateOf<com.alice.tusi.catalog.CatalogSearchIndex?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<CatalogItem>>(emptyList()) }

    LaunchedEffect(reloadKey) {
        loading = true
        loadError = null
        try {
            val loaded = withContext(Dispatchers.IO) { OfflinePackCatalogLoader.load(activity.applicationContext).first }
            val idx = withContext(Dispatchers.Default) { IconSearchEngine.buildIndex(loaded) }
            catalog = loaded
            searchIndex = idx
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            loadError = e.message?.takeIf { it.isNotBlank() } ?: "本地图库加载失败，请重试"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(catalog, searchIndex, query) {
        val cat = catalog ?: return@LaunchedEffect
        val idx = searchIndex
        results = withContext(Dispatchers.Default) {
            if (query.isBlank() || idx == null) {
                cat.items
            } else {
                idx.searchLibrary(
                    query = query,
                    chosenBit = 0,
                    preferredFallbackStyleId = styleId,
                    maxOtherStyle = 0,
                ).inStyle
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.pageBackground)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        OrangeTopAppBar(
            title = "选择${OfflineProduct.NAME}图标",
            compact = true,
            applyStatusBarsPadding = false,
            actions = {
                OrangeText(
                    text = "取消",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .clip(G2RoundedCornerShape(8.dp))
                        .clickable(onClick = onClose)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
            },
        )
        OrangeTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索图标名称、拼音或包名",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        OrangeDivider()
        if (loading) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(title = "正在加载本地图库...")
            }
        } else if (loadError != null) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(
                    title = "本地图库加载失败",
                    description = loadError,
                    actionText = "重试",
                    onAction = { reloadKey++ },
                )
            }
        } else if (results.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                OrangeEmptyState(title = if (query.isBlank()) "暂无可选图标" else "未找到匹配图标")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 72.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().orangeOverScroll(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(results, key = { it.id }) { item ->
                    val bmp by produceState<Bitmap?>(initialValue = null, item.id) {
                        value = assetStore.loadBitmap(IconAssetKey(styleId, IconAssetKind.MAIN, item.id), maxPx = 128)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(G2RoundedCornerShape(10.dp))
                            .clickable { onPicked(item.id) }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val b = bmp
                        if (b != null && !b.isRecycled) {
                            Image(
                                bitmap = b.asImageBitmap(),
                                contentDescription = item.name,
                                modifier = Modifier.size(44.dp),
                                contentScale = ContentScale.Fit,
                            )
                        } else {
                            Box(modifier = Modifier.size(44.dp))
                        }
                        OrangeText(
                            text = item.name,
                            fontSize = 10.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
