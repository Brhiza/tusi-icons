package com.alice.toast

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import java.io.File
import java.io.IOException
import java.text.Collator
import java.util.Locale
import java.util.TreeMap
import java.util.TreeSet
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class ToastAppState(
    context: Context,
    val picking: Boolean,
) {
    internal val appContext = context.applicationContext
    internal val packPrefs = appContext.getSharedPreferences("personal_pack", Context.MODE_PRIVATE)
    private val appearancePrefs = IconTone.appearancePrefs(appContext)
    private val favPrefs = appContext.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val prefsMutex = Mutex()
    internal val isShutdown = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingForceAppsReload = false
    private var openPackIconsJob: Job? = null
    private var loadInstalledPacksJob: Job? = null
    val iconLoader = IconLoader(appContext).also { it.preloadResIds() }
    val redrawStore = RedrawStore(appContext)

    val availableLibraryModes: List<LibraryMode> = if (Product.SMARTISAN) {
        listOf(LibraryMode.ORIGINAL, LibraryMode.GENERIC, LibraryMode.SMARTISAN, LibraryMode.FAVORITES)
    } else {
        listOf(LibraryMode.ORIGINAL, LibraryMode.GENERIC, LibraryMode.FAVORITES)
    }

    var workbenchView by mutableStateOf(WorkbenchView.MY_APPS)
    var wizardStep by mutableIntStateOf(0)
    var appearanceInitialTab by mutableIntStateOf(0)
    var libraryMode by mutableStateOf(LibraryMode.ORIGINAL)
    var librarySection by mutableStateOf(TOAST_ALL)
    var libraryQuery by mutableStateOf("")
    var libraryLoading by mutableStateOf(true)
    var libraryError by mutableStateOf<String?>(null)
    var library by mutableStateOf<List<ToastIconEntry>>(emptyList())
        private set
    private var libraryIds: Set<String> = emptySet()
    private var libraryById: Map<String, ToastIconEntry> = emptyMap()
    private var aliasToBase: Map<String, String> = emptyMap()
    private var altVariantsByBaseId: Map<String, List<ToastIconEntry>> = emptyMap()
    private var baseByAltId: Map<String, ToastIconEntry> = emptyMap()
    private var officialByPkg: Map<String, List<ToastIconEntry>> = emptyMap()
    private var keyLabels: Map<String, String> = emptyMap()
    var libraryCategories by mutableStateOf<List<String>>(emptyList())
        private set
    private val ctrlRegex = Regex("[\\p{Cntrl}]")
    @Volatile private var favIds: Set<String> = emptySet()
    @Volatile private var favOrigIds: Set<String> = emptySet()
    var favVersion by mutableIntStateOf(0)
        private set

    var apps by mutableStateOf<CustomUiApps?>(null)
        private set
    var appsLoading by mutableStateOf(false)
    var appsError by mutableStateOf<String?>(null)
    var appsFilter by mutableStateOf(AppsFilter.ALL)
    var appsQuery by mutableStateOf("")

    var systemPackages by mutableStateOf<List<CustomUiApps.PackageEntry>?>(null)
        private set
    var systemPackagesLoading by mutableStateOf(false)
    var systemPackagesError by mutableStateOf<String?>(null)

    var choices by mutableStateOf<Map<String, String>>(loadInitialChoices())
        internal set
    var preferOriginals by mutableStateOf(if (Product.SMARTISAN) packPrefs.getBoolean("prefer_original", false) else false)
        private set
    var seriesIcons by mutableStateOf(SeriesIcons.EMPTY)
        private set
    var regionSeries by mutableStateOf(RegionSeries.EMPTY)
        private set
    var enabledSeries by mutableStateOf(loadEnabledSeries())
        private set
    var glassIconTuning by mutableStateOf(GlassIconTuning.EMPTY)
        private set
    var brandColors by mutableStateOf(BrandColorTable.EMPTY)
        private set
    var toneProfile by mutableStateOf(IconTone.Profile.load(appearancePrefs, GlassIconTuning.EMPTY, BrandColorTable.EMPTY))
        private set
    private var cachedStyleGlobal: IconTone? = null
    private var cachedStyleBackdrop: IconBackdrop? = null
    private var cachedStyleProfile: IconTone.Profile? = null
    private var cachedRawSanitizeInput: IconBackdrop? = null
    private var cachedRawSanitizeOutput: IconBackdrop? = null
    private val resolvedBackdropCache = HashMap<String, IconBackdrop?>()
    private val resolvedToneCache = HashMap<String, IconTone?>()
    var redrawItems by mutableStateOf<List<RedrawStore.Item>>(redrawStore.list())
        private set
    private var redrawIconIds by mutableStateOf<Set<String>>(redrawItems.mapTo(HashSet()) { it.iconId })
    var vivoCompat192 by mutableStateOf(packPrefs.getBoolean("vivo_compat_192", false))
        private set
    var exportDynamicIcons by mutableStateOf(packPrefs.getBoolean("export_dynamic_icons", true))
        private set
    var exportFullTheme by mutableStateOf(packPrefs.getBoolean("export_full_theme", true))
        private set
    var exportUnadaptedMask by mutableStateOf(packPrefs.getBoolean("export_unadapted_mask", false))
        private set
    var exportUnadaptedMaskMode by mutableStateOf(
        UnadaptedIconMask.Mode.fromKey(packPrefs.getString("export_unadapted_mask_mode", "both"))
    )
        private set
    var dynamicSupport by mutableStateOf(ThemeExport.DynamicSupport.NONE)
        private set
    var fullThemeSupport by mutableStateOf(ThemeExport.FullThemeSupport.NONE)
        private set
    var preferredExportFormat by mutableStateOf(loadPreferredExportFormat())
        private set
    var preferredExportDeviceOnly by mutableStateOf(packPrefs.getBoolean("last_export_device_only", true))
        private set

    // Active detail selections (used by both TwoPane on foldable/tablet and BottomSheet on phone)
    var selectedIcon by mutableStateOf<ToastIconEntry?>(null)
    var selectedApp by mutableStateOf<CustomUiApps.Entry?>(null)

    // Modal sheets & dialogs
    var showIconDetailSheet by mutableStateOf(false)
    var showAppDetailSheet by mutableStateOf(false)
    private var appearanceSessionBackdrop by mutableStateOf<IconBackdrop?>(null)
    private var appearanceSessionTone by mutableStateOf<IconTone?>(null)
    private var lastAppliedPresetBackdrop by mutableStateOf<IconBackdrop?>(null)
    private var lastAppliedPresetTone by mutableStateOf<IconTone?>(null)
    var comparingOriginalAppearance by mutableStateOf(false)
    var splitPreviewStage by mutableStateOf(false)
    val subPageStack = mutableStateListOf<AppSubPage>()
    val activeSubPage: AppSubPage?
        get() = subPageStack.lastOrNull()
    var myAppsMultiSelect by mutableStateOf(false)
    var hasPendingChanges by mutableStateOf(packPrefs.getBoolean("pending_export_changes", false))
        private set
    var quickPickerTarget by mutableStateOf<CustomUiApps.Entry?>(null)
    var quickPickerInitialMode by mutableStateOf(LibraryMode.ORIGINAL)
    var assignIconTarget by mutableStateOf<AssignIconTarget?>(null)
    var assignCommunityTarget by mutableStateOf<CommunityStore.IconEntry?>(null)
    var communityCatalog by mutableStateOf(CommunityStore.Catalog.EMPTY)
        internal set
    internal var communityLoadedLocal = false
    var communityLoading by mutableStateOf(false)
        internal set
    var communityRefreshing by mutableStateOf(false)
        internal set
    var communityQuickUploadBusy by mutableStateOf(false)
        internal set
    var communityApplyBusy by mutableStateOf(false)
        internal set
    var communityQuery by mutableStateOf("")
    var communityStyleFilter by mutableStateOf<String?>(Product.STYLE)
    var communityRankMode by mutableStateOf(CommunityPolicy.RankMode.CONTRIBUTION)
    var communityAuthorFilterId by mutableStateOf<String?>(null)
    var selectedCommunityIcon by mutableStateOf<CommunityStore.IconEntry?>(null)
    var showCommunityDetailSheet by mutableStateOf(false)
    var showCommunityLeaderboardSheet by mutableStateOf(false)
    var pendingCommunityZipFile: File? = null
    var showClearAllChoicesConfirm by mutableStateOf(false)
    var showSponsorSheet by mutableStateOf(false)
    var showAppearanceRecipeSheet by mutableStateOf(false)
    var showOverridesSheet by mutableStateOf(false)
    var savedAppearancePresets by mutableStateOf<List<AppearanceRecipe.SavedPreset>>(loadSavedAppearancePresets())
        private set
    var favoritePresetIds by mutableStateOf<Set<String>>(loadFavoritePresetIds())
        private set
    private val appearanceUndoStack = ArrayDeque<Pair<IconBackdrop, IconTone>>()
    private val appearanceRedoStack = ArrayDeque<Pair<IconBackdrop, IconTone>>()
    var canUndoAppearance by mutableStateOf(false)
        private set
    var canRedoAppearance by mutableStateOf(false)
        private set
    var redrawTarget by mutableStateOf<RedrawTarget?>(null)
    var installedPacksMap by mutableStateOf<Map<String, String>>(emptyMap())
    var openingPackTitle by mutableStateOf<String?>(null)
        private set
    var browsingPackIcons by mutableStateOf<Pair<String, IconSources.PackIcons>?>(null)
    var localConfirm by mutableStateOf<LocalConfirmState?>(null)
    var exportResult by mutableStateOf<ExportResultState?>(null)
    var lastExportNotice by mutableStateOf<String?>(null)
    var pendingInstallApk by mutableStateOf<File?>(null)
    var pendingConflictUninstall: Boolean = false
    var installedCustomPack by mutableStateOf<CustomPack.InstalledInfo?>(null)
        internal set
    var updateDialogData by mutableStateOf<JSONObject?>(null)

    var previewBackdropMode by mutableStateOf(loadPreviewBackdropMode())
        private set
    var customWallpaperBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var customBackdropPlates by mutableStateOf<List<BackdropImageStore.CustomPlateInfo>>(emptyList())
        private set
    var systemWallpaperBrush by mutableStateOf<Brush>(GlassShowcaseBrush)
        private set
    var wallpaperPaletteColors by mutableStateOf<List<Int>>(emptyList())
        private set

    val hasBackdropStudio: Boolean
        get() = Product.BACKDROP

    val liveSystemWallpaperActive: Boolean
        get() = !picking && activeSubPage == null &&
            workbenchView != WorkbenchView.COMMUNITY &&
            !(workbenchView == WorkbenchView.LIBRARY && libraryMode == LibraryMode.SMARTISAN && !effectiveBackdrop().official && !effectiveGlobalTone().official) &&
            effectiveShowcaseActive() &&
            previewBackdropMode == PreviewBackdropMode.SYSTEM

    // Export background job state
    var exportBusy by mutableStateOf(false)
        internal set
    var exportStatus by mutableStateOf("正在准备图标…")
        internal set
    internal var exportCancelToken = AtomicBoolean(false)

    // Feedback & SAF pending targets (persisted across Activity recreation)
    var pendingFeedbackFile: File? = null
    var pendingFeedbackRedrawKeys: List<String> = emptyList()
    var pendingImportTargetId: String? = null
    var pendingImportTargetLabel: String? = null
    var pendingExportFormat: ExportDialog? = null
    var pendingExportDeviceOnly: Boolean = false

    fun setPendingImportTarget(entry: CustomUiApps.Entry?) {
        pendingImportTargetId = entry?.id
        pendingImportTargetLabel = entry?.label
    }

    // Updates state
    val versionName: String = Updates.versionName(appContext)
    var autoUpdate by mutableStateOf(Updates.isAutomatic(appContext))
        private set
    var hasPendingUpdateReminder by mutableStateOf(Updates.hasPending(appContext))
        internal set
    var checkingUpdate by mutableStateOf(false)
        internal set

    private fun loadInitialChoices(): Map<String, String> {
        val map = TreeMap<String, String>()
        packPrefs.all.forEach { (k, v) ->
            if (v !is String) return@forEach
            if (k.startsWith(IconTone.Profile.OVERRIDE_PREFIX) || k.startsWith(IconTone.Profile.STYLE_OVERRIDE_PREFIX)) return@forEach
            val slash = k.indexOf('/')
            if (slash <= 0 || slash == k.length - 1 || slash != k.lastIndexOf('/')) return@forEach
            if (!(v.startsWith("t/") || v.startsWith("s/") || v.startsWith("r/") || v.startsWith("u/"))) return@forEach
            if (Product.SMARTISAN || !v.startsWith("s/")) map[k] = v
        }
        return map
    }

    private fun loadEnabledSeries(): Set<String> {
        val raw = packPrefs.getStringSet("enabled_series", null) ?: return emptySet()
        return TreeSet(raw)
    }

    private fun loadPreferredExportFormat(): ExportDialog {
        val raw = packPrefs.getString("last_export_format", null) ?: return ExportDialog.APK
        val parsed = runCatching { ExportDialog.valueOf(raw) }.getOrNull() ?: return ExportDialog.APK
        return if (parsed == ExportDialog.COMPAT) ExportDialog.VIVO else parsed
    }

    private fun loadPreviewBackdropMode(): PreviewBackdropMode =
        PreviewBackdropMode.fromPref(packPrefs.getString("preview_backdrop_mode", null))

    private fun loadSavedAppearancePresets(): List<AppearanceRecipe.SavedPreset> =
        AppearanceRecipe.loadSaved(appearancePrefs)

    private fun loadFavoritePresetIds(): Set<String> {
        val raw = appearancePrefs.getString("favorite_studio_preset_ids", "") ?: ""
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun toggleFavoritePreset(id: String) {
        if (id.isEmpty()) return
        val next = if (id in favoritePresetIds) favoritePresetIds - id else favoritePresetIds + id
        favoritePresetIds = next
        appearancePrefs.edit().putString("favorite_studio_preset_ids", next.joinToString(",")).apply()
    }

    fun pushAppearanceUndoSnapshot() {
        ensureAppearanceDraftInitialized()
        val snap = effectiveBackdrop() to effectiveGlobalTone()
        val top = appearanceUndoStack.lastOrNull()
        if (top != null && top.first.cacheKey() == snap.first.cacheKey() && top.second.cacheKey() == snap.second.cacheKey()) {
            return
        }
        if (appearanceUndoStack.size >= 25) appearanceUndoStack.removeFirst()
        appearanceUndoStack.addLast(snap)
        appearanceRedoStack.clear()
        canUndoAppearance = true
        canRedoAppearance = false
    }

    fun undoAppearanceDraft() {
        if (appearanceUndoStack.isEmpty()) return
        val cur = toneProfile.backdrop to toneProfile.global
        if (appearanceRedoStack.size >= 25) appearanceRedoStack.removeFirst()
        appearanceRedoStack.addLast(cur)
        val prev = appearanceUndoStack.removeLast()
        updateAppearanceLive(prev.first, prev.second)
        canUndoAppearance = appearanceUndoStack.isNotEmpty()
        canRedoAppearance = appearanceRedoStack.isNotEmpty()
    }

    fun redoAppearanceDraft() {
        if (appearanceRedoStack.isEmpty()) return
        val cur = toneProfile.backdrop to toneProfile.global
        if (appearanceUndoStack.size >= 25) appearanceUndoStack.removeFirst()
        appearanceUndoStack.addLast(cur)
        val next = appearanceRedoStack.removeLast()
        updateAppearanceLive(next.first, next.second)
        canUndoAppearance = appearanceUndoStack.isNotEmpty()
        canRedoAppearance = appearanceRedoStack.isNotEmpty()
    }

    private fun clearAppearanceUndoHistory() {
        appearanceUndoStack.clear()
        appearanceRedoStack.clear()
        canUndoAppearance = false
        canRedoAppearance = false
    }

    fun setPreviewBackdropModeValue(mode: PreviewBackdropMode) {
        previewBackdropMode = mode
        packPrefs.edit().putString("preview_backdrop_mode", mode.prefValue).apply()
        refreshActiveWallpaperPalette()
    }

    fun loadCustomWallpaperAsync() {
        appScope.launch {
            val (bmp, plates) = withContext(Dispatchers.IO) {
                PreviewWallpaper.loadCustom(appContext) to BackdropImageStore.listCustomPlates(appContext)
            }
            customBackdropPlates = plates
            if (bmp != null) {
                customWallpaperBitmap = bmp
                refreshActiveWallpaperPalette()
            } else if (previewBackdropMode == PreviewBackdropMode.CUSTOM) {
                setPreviewBackdropModeValue(PreviewBackdropMode.SYSTEM)
            }
        }
    }

    fun importCustomBackdrop(uri: Uri) {
        appScope.launch {
            val imported = withContext(Dispatchers.IO) { BackdropImageStore.importCustomPlate(appContext, uri) }
            if (imported == null) {
                toast("无法读取底板图片，请选择 PNG、JPEG 或 WebP")
            } else {
                customBackdropPlates = withContext(Dispatchers.IO) { BackdropImageStore.listCustomPlates(appContext) }
                iconLoader.clearBackdropCache()
                comparingOriginalAppearance = false
                ensureAppearanceDraftInitialized()
                val curBd = effectiveBackdrop()
                val curTn = effectiveGlobalTone()
                val nextBd = IconBackdrop(
                    IconBackdrop.STYLE_IMAGE_PLATE, 24, 64, IconBackdrop.DEFAULT_INSET,
                    curBd.official, curBd.local,
                    if (imported.hasNativeAlpha) 0 else 44,
                    !imported.hasNativeAlpha,
                    IconBackdrop.GLASS_TINT_CLEAR, 0, 0, IconBackdrop.BRAND_MODE_MIX, IconBackdrop.DEFAULT_CUSTOM_COLOR,
                    if (imported.isDark) 20 else 90, 0, 0, 52,
                    IconBackdrop.DEFAULT_LIGHT_ANGLE, IconBackdrop.DEFAULT_RIM_WIDTH, 0, 0, 18,
                    IconBackdrop.TEXTURE_NONE, 0, IconBackdrop.DEFAULT_SECONDARY_COLOR, false,
                    0, 0, 50, imported.key,
                )
                val nextTn = curTn.copy(
                    fgStyle = IconTone.FG_ORIGINAL,
                    fgGlow = 0,
                    fgShadow = if (imported.isDark) 54 else 28,
                )
                updateAppearanceLive(nextBd, nextTn)
                toast("已导入自定义底板：${imported.label}")
            }
        }
    }

    fun deleteCustomBackdrop(id: String) {
        appScope.launch {
            withContext(Dispatchers.IO) { BackdropImageStore.deleteCustomPlate(appContext, id) }
            customBackdropPlates = withContext(Dispatchers.IO) { BackdropImageStore.listCustomPlates(appContext) }
            iconLoader.clearBackdropCache()
            val curBd = effectiveBackdrop()
            if (curBd.plateImageKey == BackdropImageStore.CUSTOM_KEY_PREFIX + id) {
                val (nb, nt) = applyImagePlateVariantDefaults(curBd, 0, effectiveGlobalTone())
                updateAppearanceLive(nb, nt)
            }
            toast("已删除自定义底板")
        }
    }

    fun refreshSystemWallpaperColors() {
        appScope.launch {
            val (brush, palette) = withContext(Dispatchers.IO) {
                PreviewWallpaper.readSystemColors(appContext) to
                    PreviewWallpaper.activeWallpaperColors(appContext, previewBackdropMode, customWallpaperBitmap)
            }
            systemWallpaperBrush = brush
            wallpaperPaletteColors = palette
        }
    }

    private fun refreshActiveWallpaperPalette() {
        val modeSnap = previewBackdropMode
        val bmpSnap = customWallpaperBitmap
        appScope.launch {
            wallpaperPaletteColors = withContext(Dispatchers.IO) {
                PreviewWallpaper.activeWallpaperColors(appContext, modeSnap, bmpSnap)
            }
        }
    }

    fun importPreviewWallpaper(uri: Uri) {
        appScope.launch {
            val bmp = withContext(Dispatchers.IO) { PreviewWallpaper.importFromUri(appContext, uri) }
            if (bmp == null) {
                toast("无法读取壁纸图片，请选择 PNG、JPEG 或 WebP")
            } else {
                customWallpaperBitmap = bmp
                setPreviewBackdropModeValue(PreviewBackdropMode.CUSTOM)
                toast("已切换相册预览壁纸")
            }
        }
    }

    fun rememberExportPreference(format: ExportDialog, deviceOnly: Boolean) {
        val normalized = if (format == ExportDialog.COMPAT) ExportDialog.VIVO else format
        preferredExportFormat = normalized
        preferredExportDeviceOnly = deviceOnly
        packPrefs.edit()
            .putString("last_export_format", normalized.name)
            .putBoolean("last_export_device_only", deviceOnly)
            .apply()
    }

    fun setPreferredExportDeviceOnlyValue(deviceOnly: Boolean) {
        preferredExportDeviceOnly = deviceOnly
        packPrefs.edit().putBoolean("last_export_device_only", deviceOnly).apply()
    }

    fun resolvedExportFormat(base: ExportDialog = preferredExportFormat): ExportDialog =
        if (base == ExportDialog.VIVO && vivoCompat192) ExportDialog.COMPAT else base

    fun toast(msg: String) {
        Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show()
    }

    fun loadLibraryAsync() {
        if (library.isNotEmpty()) return
        libraryLoading = true
        libraryError = null
        iconLoader.execute {
            try {
                val snapshot = PackAssetsRepository.load(appContext)
                val loadedTuning = IconTone.Profile.loadGlassTuning(appContext)
                val loadedBrandColors = IconTone.Profile.loadBrandColors(appContext)
                val loadedDynamicSupport = ThemeExport.detectDynamicSupport(appContext)
                val loadedFullThemeSupport = ThemeExport.detectFullThemeSupport(appContext)
                val aliases = snapshot.searchAliases
                val inactive = snapshot.noLauncherNotes
                val data = ArrayList<ToastIconEntry>(snapshot.catalogLines.size + snapshot.officialVariantLines.size)
                for (line in snapshot.catalogLines) {
                    if (!line.startsWith("calendar_d")) {
                        data.add(parseIconLine(line, aliases, inactive, false))
                    }
                }
                if (data.isEmpty()) throw IOException("empty catalog")
                if (Product.SMARTISAN) {
                    for (line in snapshot.officialVariantLines) {
                        data.add(parseIconLine(resolveArchiveLabel(line), aliases, inactive, true))
                    }
                }
                val aliasMap = snapshot.aliasToBase
                val ids = HashSet<String>()
                val byId = HashMap<String, ToastIconEntry>()
                val primaryByName = HashMap<String, ToastIconEntry>()
                val labels = HashMap<String, String>()
                val secs = TreeSet<String>(Collator.getInstance(Locale.CHINA))
                val offByPkg = HashMap<String, MutableList<ToastIconEntry>>()
                for (icon in data) {
                    if (!icon.officialOnly) {
                        ids.add(icon.id)
                        byId[icon.id] = icon
                        labels.putIfAbsent("t/${icon.id}", icon.name)
                        if (!icon.name.contains(" · 备选") && !icon.id.contains("_v")) {
                            primaryByName.putIfAbsent(icon.name, icon)
                        }
                    } else if (Product.SMARTISAN) {
                        icon.packages.split(' ').forEach { pkg ->
                            if (pkg.isNotEmpty()) offByPkg.getOrPut(pkg) { ArrayList() }.add(icon)
                        }
                    }
                    if (icon.original.isNotEmpty()) {
                        labels.putIfAbsent("s/${icon.original}", icon.name)
                    }
                    secs.add(icon.section)
                }
                val altsByBase = HashMap<String, MutableList<ToastIconEntry>>()
                val baseByAlt = HashMap<String, ToastIconEntry>()
                val altSuffix = Regex("^(.+)_v[0-9a-zA-Z]+$")
                for (icon in data) {
                    if (icon.officialOnly) continue
                    val idMatch = altSuffix.matchEntire(icon.id)?.groupValues?.get(1)
                    val baseFromId = idMatch?.let { byId[it] }
                    val baseFromName = if (baseFromId == null && icon.name.contains(" · 备选")) {
                        primaryByName[icon.name.substringBefore(" · 备选")]
                    } else null
                    val base = (baseFromId ?: baseFromName)?.takeIf { it.id != icon.id } ?: continue
                    val list = altsByBase.getOrPut(base.id) { ArrayList() }
                    if (list.none { it.id == icon.id }) list.add(icon)
                    baseByAlt.putIfAbsent(icon.id, base)
                }
                secs.add(TOAST_NO_LAUNCHER)
                val loadedSeries = snapshot.seriesIcons
                val loadedRegion = snapshot.regionSeries
                for (entry in loadedSeries.entries()) {
                    val baseName = labels["t/${entry.iconId}"] ?: entry.iconId
                    labels.putIfAbsent("r/${entry.targetId}", "$baseName · ${entry.seriesName}系列")
                }
                for (re in loadedRegion.entries()) {
                    val synth = RegionSeries.syntheticId(re.iconId, re.badge)
                    if (synth != null) labels.putIfAbsent("r/$synth", "${re.label} · ${re.badge}")
                }
                val loadedFavIds = HashSet<String>()
                val loadedFavOrigIds = HashSet<String>()
                favPrefs.all.forEach { (k, v) ->
                    if (v != true) return@forEach
                    if (k.startsWith("original_")) loadedFavOrigIds.add(k.removePrefix("original_"))
                    else loadedFavIds.add(k)
                }
                val hasNoLauncher = data.any { !it.officialOnly && it.launcherNote.isNotEmpty() }
                val orderedCats = ArrayList<String>(secs.size + 1).apply {
                    addAll(secs)
                    remove(TOAST_NO_LAUNCHER)
                    if (hasNoLauncher) add(TOAST_NO_LAUNCHER)
                }
                runOnMain {
                    glassIconTuning = loadedTuning
                    brandColors = loadedBrandColors
                    toneProfile = IconTone.Profile(
                        toneProfile.global,
                        sanitizeBackdropForPack(toneProfile.backdrop),
                        toneProfile.overrides,
                        toneProfile.styleOverrides,
                        loadedTuning,
                        loadedBrandColors,
                    )
                    dynamicSupport = loadedDynamicSupport
                    fullThemeSupport = loadedFullThemeSupport
                    library = data
                    libraryIds = ids
                    libraryById = byId
                    aliasToBase = aliasMap
                    altVariantsByBaseId = altsByBase
                    baseByAltId = baseByAlt
                    officialByPkg = offByPkg
                    keyLabels = labels
                    libraryCategories = orderedCats
                    seriesIcons = loadedSeries
                    regionSeries = loadedRegion
                    favIds = loadedFavIds
                    favOrigIds = loadedFavOrigIds
                    favVersion++
                    libraryLoading = false
                }
            } catch (e: Exception) {
                android.util.Log.e("ToastAppState", "loadLibraryAsync failed", e)
                runOnMain {
                    libraryLoading = false
                    libraryError = "图标目录读取失败，请重新安装完整版本"
                }
            }
        }
    }

    private fun parseIconLine(
        line: String,
        aliases: Map<String, String>,
        inactive: Map<String, String>,
        officialOnly: Boolean,
    ): ToastIconEntry {
        val fields = line.split('\t')
        val id = fields[0]
        val name = fields[1]
        val section = fields[2]
        val packages = fields[3]
        val original = if (Product.SMARTISAN && fields.size > 4) fields[4] else ""
        val notes = packages.split(' ').mapNotNull { inactive[it] }
        val launcherNote = notes.joinToString("\n")
        val extra = if (fields.size > 5) fields[5] else ""
        val kw = "$extra ${if (launcherNote.isEmpty()) "" else "$TOAST_NO_LAUNCHER "}$name $packages $section $id ${aliases[id].orEmpty()}".lowercase(Locale.ROOT)
        return ToastIconEntry(id, name, name.lowercase(Locale.ROOT), section, packages, original, kw, launcherNote, officialOnly)
    }

    private fun resolveArchiveLabel(line: String): String {
        if (!line.endsWith("\tpending")) return line
        val row = line.split('\t').toMutableList()
        if (row.size != 7) return line
        val titleText = row[1]
        try {
            val pm = appContext.packageManager
            val local = pm.getApplicationLabel(pm.getApplicationInfo(row[3], 0))
                ?.toString()?.replace(ctrlRegex, " ")?.trim().orEmpty()
            if (local.isNotEmpty() && local.length <= 100 && local != row[3]) {
                val suffix = titleText.indexOf(" · ")
                row[1] = local + if (suffix < 0) "" else titleText.substring(suffix)
                row[5] = "$titleText ${row[5]}"
                return row.joinToString("\t")
            }
        } catch (_: Exception) {}
        row[1] = "$titleText（待核验）"
        return row.joinToString("\t")
    }

    fun isOriginal(icon: ToastIconEntry): Boolean = isOriginalForMode(icon, libraryMode)

    fun isOriginalForMode(icon: ToastIconEntry, mode: LibraryMode): Boolean {
        if (!Product.SMARTISAN) return false
        val useFavOrig = mode == LibraryMode.FAVORITES && icon.id in favOrigIds
        return icon.replaced(icon.officialOnly || mode == LibraryMode.SMARTISAN || useFavOrig)
    }

    fun inLibraryMode(icon: ToastIconEntry): Boolean = inLibraryMode(icon, libraryMode)

    fun inLibraryMode(icon: ToastIconEntry, mode: LibraryMode): Boolean = when (mode) {
        LibraryMode.GENERIC -> icon.id.startsWith("generic_")
        LibraryMode.SMARTISAN -> Product.SMARTISAN && icon.original.isNotEmpty()
        LibraryMode.FAVORITES -> icon.id in favIds &&
            (Product.SMARTISAN || icon.id !in favOrigIds)
        LibraryMode.ORIGINAL -> !icon.officialOnly
    }

    fun filteredLibrary(
        mode: LibraryMode,
        sectionOverride: String = librarySection,
        queryOverride: String = libraryQuery,
    ): List<ToastIconEntry> {
        val q = queryOverride.trim().lowercase(Locale.ROOT)
        val raw = library.filter { it.keywords.contains(q) && inLibraryMode(it, mode) && it.matchesSection(sectionOverride) }
        val sorted = if (q.isNotEmpty()) raw.sortedBy { it.searchRank(q) } else raw
        if (mode != LibraryMode.SMARTISAN) return sorted
        val seen = HashSet<String>()
        return sorted.filter { seen.add(it.original) }
    }

    fun isFavorite(iconId: String): Boolean {
        favVersion // subscribe to updates
        return iconId in favIds
    }

    fun toggleFavorite(icon: ToastIconEntry) {
        val isOrig = isOriginal(icon)
        val saved = icon.id in favIds
        if (saved) {
            favIds = favIds - icon.id
            favOrigIds = favOrigIds - icon.id
            favPrefs.edit().remove(icon.id).remove("original_${icon.id}").apply()
            toast("已取消收藏")
        } else {
            favIds = favIds + icon.id
            favOrigIds = if (isOrig) favOrigIds + icon.id else favOrigIds - icon.id
            favPrefs.edit().putBoolean(icon.id, true).putBoolean("original_${icon.id}", isOrig).apply()
            toast("已收藏")
        }
        favVersion++
    }

    fun hasIcon(id: String): Boolean = id in libraryIds

    private fun sampleToastKeys(count: Int): List<String> =
        library.asSequence().filter { !it.officialOnly }.take(count).map { "t/${it.id}" }.toList()

    fun singleToneReferenceKeys(excludeKey: String): List<String> {
        val result = ArrayList<String>(8)
        val seen = HashSet<String>()
        fun tryAdd(candidate: String) {
            if (result.size >= 8 || candidate == excludeKey || !seen.add(candidate)) return
            result.add(candidate)
        }
        val benchmarks = listOf(
            "iconbe3df197", "icon9b94ba82", "icon2613de68", "icona992a3d6",
            "icone350847b", "icon34b2a969", "iconf7872952", "cn_douyin", "toast_self",
        )
        for (id in benchmarks) {
            if (id == "toast_self" || hasIcon(id)) tryAdd("t/$id")
        }
        apps?.entries?.asSequence()?.mapNotNull { it.toast }?.take(6)?.forEach { id ->
            if (hasIcon(id)) tryAdd("t/$id")
        }
        sampleToastKeys(8).forEach(::tryAdd)
        return if (result.isEmpty()) listOf(excludeKey) else result
    }

    fun labelForKey(key: String?): String {
        if (key == null) return "未知图标"
        if (key == "t/toast_self") return Product.NAME
        if (key.startsWith("u/")) {
            val match = apps?.entries?.firstOrNull { choices[it.id] == key }
            return if (match != null) "${match.label}（导入）" else "自选导入图"
        }
        return keyLabels[key] ?: key.removePrefix("t/").removePrefix("s/")
    }

    fun ensureAppsLoaded(force: Boolean = false) {
        if (appsLoading) {
            if (force) pendingForceAppsReload = true
            return
        }
        if (!force && apps != null) return
        appsLoading = true
        appsError = null
        val ids = HashSet(choices.keys)
        appScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { CustomUiApps(appContext, ids) }
                apps = loaded
                appsLoading = false
            } catch (_: Exception) {
                appsLoading = false
                appsError = "应用列表读取失败，请点击刷新重试"
            }
            if (pendingForceAppsReload && !isShutdown.get()) {
                pendingForceAppsReload = false
                ensureAppsLoaded(force = true)
            }
        }
    }

    fun setVivoCompat192Value(on: Boolean) {
        vivoCompat192 = on
        packPrefs.edit().putBoolean("vivo_compat_192", on).apply()
    }

    fun setExportDynamicIconsValue(on: Boolean) {
        exportDynamicIcons = on
        packPrefs.edit().putBoolean("export_dynamic_icons", on).apply()
    }

    fun setExportFullThemeValue(on: Boolean) {
        exportFullTheme = on
        packPrefs.edit().putBoolean("export_full_theme", on).apply()
    }

    fun setExportUnadaptedMaskValue(on: Boolean) {
        exportUnadaptedMask = on
        packPrefs.edit().putBoolean("export_unadapted_mask", on).apply()
    }

    fun setExportUnadaptedMaskModeValue(mode: UnadaptedIconMask.Mode) {
        val safe = if (mode == UnadaptedIconMask.Mode.OFF) UnadaptedIconMask.Mode.BOTH else mode
        exportUnadaptedMaskMode = safe
        packPrefs.edit().putString("export_unadapted_mask_mode", safe.key).apply()
    }

    fun effectiveUnadaptedMaskMode(format: ExportDialog): UnadaptedIconMask.Mode {
        if (!exportUnadaptedMask) return UnadaptedIconMask.Mode.OFF
        if (format == ExportDialog.PNG) return UnadaptedIconMask.Mode.LOCAL_ONLY
        return exportUnadaptedMaskMode
    }

    fun trimMemory(aggressive: Boolean) {
        iconLoader.trimMemory(aggressive)
        IconForegroundPipeline.clearCaches()
        UnadaptedIconMask.clearPreviewCache()
        resolvedBackdropCache.clear()
        resolvedToneCache.clear()
        cachedStyleGlobal = null
        cachedStyleBackdrop = null
        cachedStyleProfile = null
        if (aggressive && activeSubPage !is AppSubPage.SystemPackages) {
            systemPackages = null
        }
    }

    fun setPreferOriginalsValue(on: Boolean) {
        if (!Product.SMARTISAN) return
        preferOriginals = on
        packPrefs.edit().putBoolean("prefer_original", on).apply()
        markPendingChanges()
    }

    fun toggleSeries(seriesId: String, on: Boolean) {
        val next = TreeSet(enabledSeries).apply {
            if (on) add(seriesId) else remove(seriesId)
        }
        enabledSeries = next
        packPrefs.edit().putStringSet("enabled_series", HashSet(next)).apply()
        markPendingChanges()
    }

    fun toggleAllSeries(on: Boolean) {
        val allIds = ArrayList(seriesIcons.groups().map { it.id })
        if (!regionSeries.isEmpty()) allIds.add(RegionSeries.SERIES_ID)
        val next = if (on) TreeSet(allIds) else TreeSet()
        enabledSeries = next
        packPrefs.edit().putStringSet("enabled_series", HashSet(next)).apply()
        markPendingChanges()
    }

    internal fun effectiveSeriesOverrides(): Map<String, String> {
        val base = LinkedHashMap(seriesIcons.overridesFor(enabledSeries))
        if (RegionSeries.SERIES_ID in enabledSeries && !regionSeries.isEmpty()) {
            base.putAll(regionSeries.overridesFor(base))
        }
        return base
    }

    internal fun dismissActiveModalSheets() {
        showAppDetailSheet = false
        showIconDetailSheet = false
        showCommunityDetailSheet = false
        showCommunityLeaderboardSheet = false
        showOverridesSheet = false
        showAppearanceRecipeSheet = false
        showSponsorSheet = false
        quickPickerTarget = null
        quickPickerInitialMode = LibraryMode.ORIGINAL
        assignIconTarget = null
        assignCommunityTarget = null
    }

    internal fun pushSubPage(page: AppSubPage) {
        if (subPageStack.lastOrNull() == page) return
        subPageStack.add(page)
    }

    private fun clearAppearanceSession() {
        appearanceSessionBackdrop = null
        appearanceSessionTone = null
        lastAppliedPresetBackdrop = null
        lastAppliedPresetTone = null
        comparingOriginalAppearance = false
        clearAppearanceUndoHistory()
    }

    private fun popSubPage() {
        if (subPageStack.isEmpty()) return
        val removed = subPageStack.removeAt(subPageStack.lastIndex)
        when (removed) {
            is AppSubPage.InstalledPackPicker -> {
                loadInstalledPacksJob?.cancel()
                loadInstalledPacksJob = null
                cancelOpenPackIcons()
            }
            is AppSubPage.SystemPackages -> systemPackages = null
            is AppSubPage.AppearanceStudio -> clearAppearanceSession()
            else -> Unit
        }
    }

    fun openFeedback(
        redrawOnly: Boolean = false,
        focusedAppId: String? = null,
        preselectedAppIds: Set<String> = emptySet(),
        extraApps: List<CustomUiApps.Entry> = emptyList(),
    ) {
        dismissActiveModalSheets()
        pushSubPage(AppSubPage.Feedback(FeedbackSession(redrawOnly, focusedAppId, preselectedAppIds, extraApps)))
    }

    fun openSystemPackages(initialQuery: String = "") {
        dismissActiveModalSheets()
        pushSubPage(AppSubPage.SystemPackages(initialQuery.trim()))
        ensureSystemPackagesLoaded()
    }

    fun ensureSystemPackagesLoaded(force: Boolean = false) {
        if (systemPackagesLoading || (!force && systemPackages != null)) return
        systemPackagesLoading = true
        systemPackagesError = null
        val launcherIds = apps?.entries?.mapTo(HashSet()) { it.id } ?: emptySet()
        appScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    CustomUiApps.listInstalledPackages(appContext, launcherIds)
                }
                systemPackages = loaded
                systemPackagesLoading = false
            } catch (_: Exception) {
                systemPackagesLoading = false
                systemPackagesError = "系统包列表读取失败，请重试"
            }
        }
    }

    fun openAbout() {
        dismissActiveModalSheets()
        pushSubPage(AppSubPage.About)
    }

    fun openAppearanceStudio(initialTab: Int = 0) {
        dismissActiveModalSheets()
        selectedApp = null
        selectedIcon = null
        selectedCommunityIcon = null
        appearanceSessionBackdrop = toneProfile.backdrop
        appearanceSessionTone = toneProfile.global
        appearanceInitialTab = initialTab
        comparingOriginalAppearance = false
        clearAppearanceUndoHistory()
        subPageStack.clear()
        wizardStep = 1
    }

    fun openSingleIconStudio(target: SingleToneTarget) {
        dismissActiveModalSheets()
        pushSubPage(AppSubPage.SingleIconStudio(target))
    }

    fun openExportCenter() {
        dismissActiveModalSheets()
        selectedApp = null
        selectedIcon = null
        selectedCommunityIcon = null
        refreshInstalledCustomPack()
        subPageStack.clear()
        wizardStep = 2
    }

    fun openSeriesCenter() {
        dismissActiveModalSheets()
        selectedApp = null
        selectedIcon = null
        selectedCommunityIcon = null
        ensureAppsLoaded()
        subPageStack.clear()
        workbenchView = WorkbenchView.SERIES
        wizardStep = 0
    }

    fun closeAppearanceStudio() {
        if (subPageStack.lastOrNull() is AppSubPage.AppearanceStudio) {
            popSubPage()
        } else {
            clearAppearanceSession()
            wizardStep = 0
        }
    }

    fun closeSubPage() {
        popSubPage()
    }

    internal fun markPendingChanges() {
        if (!hasPendingChanges) hasPendingChanges = true
        packPrefs.edit().putBoolean("pending_export_changes", true).apply()
    }

    internal fun clearPendingChanges() {
        if (hasPendingChanges) hasPendingChanges = false
        packPrefs.edit().putBoolean("pending_export_changes", false).apply()
    }

    fun ensureAppearanceDraftInitialized() {
        if (appearanceSessionBackdrop == null) appearanceSessionBackdrop = toneProfile.backdrop
        if (appearanceSessionTone == null) appearanceSessionTone = toneProfile.global
    }

    fun hasAppearanceDraftChanges(): Boolean {
        val baseBd = appearanceSessionBackdrop ?: return false
        val baseTn = appearanceSessionTone ?: return false
        val bdChanged = if (Product.BACKDROP) {
            toneProfile.backdrop.cacheKey() != baseBd.cacheKey()
        } else {
            toneProfile.backdrop.plateOverlay != baseBd.plateOverlay ||
                (toneProfile.backdrop.plateOverlay != IconBackdrop.OVERLAY_NONE &&
                    toneProfile.backdrop.plateOverlayStrength != baseBd.plateOverlayStrength)
        }
        val tdChanged = toneProfile.global.cacheKey() != baseTn.cacheKey()
        return bdChanged || tdChanged
    }

    fun resetSizeDraft() {
        val curTone = effectiveGlobalTone()
        val nextTone = curTone.copy(scale = IconTone.DEFAULT_SCALE)
        val nextBackdrop = if (Product.BACKDROP) {
            val curBackdrop = effectiveBackdrop()
            if (curBackdrop.hasPlate()) {
                val def = IconBackdrop.defaultPresetFor(curBackdrop.style)
                curBackdrop.copy(
                    iconScale = def.iconScale,
                    outerInset = def.outerInset,
                )
            } else curBackdrop
        } else toneProfile.backdrop
        updateAppearanceLive(nextBackdrop, nextTone)
    }

    fun resetAppearanceStudioDraft() {
        lastAppliedPresetBackdrop = null
        lastAppliedPresetTone = null
        if (Product.BACKDROP) {
            updateAppearanceLive(
                defaultBackdropForProduct().copy(official = false, local = false),
                defaultToneForBackdropProduct(IconTone.DEFAULT_SCALE),
            )
        } else {
            updateAppearanceLive(IconBackdrop.NONE, IconTone.DEFAULT)
        }
    }

    fun markPresetBaseline(bd: IconBackdrop, tn: IconTone) {
        lastAppliedPresetBackdrop = bd
        lastAppliedPresetTone = tn
    }

    fun hasDeviatedFromPresetBaseline(): Boolean {
        val pt = lastAppliedPresetTone ?: return false
        val pb = lastAppliedPresetBackdrop ?: return false
        val curT = effectiveGlobalTone()
        val curB = effectiveBackdrop()
        return curT.cacheKey() != pt.cacheKey() || curB.cacheKey() != pb.cacheKey()
    }

    fun restorePresetBaseline() {
        val pt = lastAppliedPresetTone ?: return
        val pb = lastAppliedPresetBackdrop ?: return
        pushAppearanceUndoSnapshot()
        ensureAppearanceDraftInitialized()
        updateAppearanceLive(pb, pt)
    }

    private fun persistGlobalAppearance(nextBackdrop: IconBackdrop, nextTone: IconTone) {
        val sanitized = sanitizeBackdropForPack(nextBackdrop)
        val bdChanged = if (Product.BACKDROP) {
            sanitized.cacheKey() != toneProfile.backdrop.cacheKey()
        } else {
            sanitized.plateOverlay != toneProfile.backdrop.plateOverlay ||
                (sanitized.plateOverlay != IconBackdrop.OVERLAY_NONE &&
                    sanitized.plateOverlayStrength != toneProfile.backdrop.plateOverlayStrength) ||
                sanitized.official != toneProfile.backdrop.official ||
                sanitized.local != toneProfile.backdrop.local
        }
        val changed = bdChanged || nextTone.cacheKey() != toneProfile.global.cacheKey()
        if (!changed) return
        sanitized.save(appearancePrefs)
        nextTone.save(appearancePrefs)
        toneProfile = IconTone.Profile(
            nextTone,
            sanitized,
            toneProfile.overrides,
            toneProfile.styleOverrides,
            glassIconTuning,
            brandColors,
        )
        markPendingChanges()
    }

    fun updateAppearanceLive(nextBackdrop: IconBackdrop, nextTone: IconTone) {
        ensureAppearanceDraftInitialized()
        comparingOriginalAppearance = false
        persistGlobalAppearance(nextBackdrop, nextTone)
    }

    fun updateBackdropDraft(next: IconBackdrop) {
        updateAppearanceLive(next, toneProfile.global)
    }

    fun updateToneDraft(next: IconTone) {
        updateAppearanceLive(toneProfile.backdrop, next)
    }

    private fun sanitizeBackdropForPack(raw: IconBackdrop): IconBackdrop {
        if (Product.BACKDROP) return raw
        if (!raw.hasPlate() && raw.plateImageKey.isEmpty() && raw.style == IconBackdrop.STYLE_NONE) return raw
        if (raw === cachedRawSanitizeInput) {
            cachedRawSanitizeOutput?.let { return it }
        }
        val clean = IconBackdrop.NONE.withOverlay(raw.plateOverlay, raw.plateOverlayStrength)
            .copy(official = raw.official, local = raw.local)
        cachedRawSanitizeInput = raw
        cachedRawSanitizeOutput = clean
        return clean
    }

    fun effectiveBackdrop(): IconBackdrop {
        val raw = if (comparingOriginalAppearance) (appearanceSessionBackdrop ?: toneProfile.backdrop) else toneProfile.backdrop
        return sanitizeBackdropForPack(raw)
    }

    fun effectiveGlobalTone(): IconTone =
        if (comparingOriginalAppearance) (appearanceSessionTone ?: toneProfile.global)
        else toneProfile.global

    fun effectiveNeedsDarkPreview(): Boolean =
        IconBackdrop.needsDarkPreview(effectiveBackdrop(), effectiveGlobalTone())

    fun effectiveShowcaseActive(): Boolean = effectiveNeedsDarkPreview()

    fun showcaseUsesLightText(): Boolean =
        effectiveShowcaseActive() && previewBackdropMode != PreviewBackdropMode.LIGHT

    fun needsDarkPreviewFor(key: String?): Boolean =
        useDarkShowcase(effectiveBackdropFor(key), effectiveToneFor(key))

    private fun ensureStyleCacheFresh(g: IconTone, bd: IconBackdrop) {
        if (g !== cachedStyleGlobal || bd !== cachedStyleBackdrop || toneProfile !== cachedStyleProfile) {
            resolvedBackdropCache.clear()
            resolvedToneCache.clear()
            cachedStyleGlobal = g
            cachedStyleBackdrop = bd
            cachedStyleProfile = toneProfile
        }
    }

    fun effectiveToneFor(key: String?): IconTone? {
        if (key == null) return null
        val g = effectiveGlobalTone()
        val bd = effectiveBackdrop()
        ensureStyleCacheFresh(g, bd)
        if (resolvedToneCache.containsKey(key)) return resolvedToneCache[key]
        val computed: IconTone? = run {
            if (Product.SMARTISAN || !key.startsWith("s/")) {
                val full = toneProfile.styleOverrides[key]
                if (full != null) {
                    return@run if (full.tone.isDefault) null else full.tone
                }
                val override = toneProfile.overrides[key]
                if (override != null) {
                    return@run if (g.appliesColor(key) && g.hasPixelEffect()) override.withForegroundFrom(g) else override
                }
            }
            val base = g.resolveFor(key)
            val tuningActive = !glassIconTuning.isEmpty && ((Product.BACKDROP && bd.isEnabled) || !g.isDefault)
            val tuned = if (tuningActive) {
                val resolvedBd = effectiveBackdropFor(key)
                glassIconTuning.applyTone(key, base, resolvedBd)
            } else {
                base
            }
            if (tuned != null && tuned.brandHint == 0 && !brandColors.isEmpty) {
                val bc = brandColors.colorForKey(key)
                if (bc != 0) tuned.withBrandHint(bc) else tuned
            } else {
                tuned
            }
        }
        resolvedToneCache[key] = computed
        return computed
    }

    fun effectiveBackdropFor(key: String?): IconBackdrop? {
        if (key == null) return null
        val g = effectiveGlobalTone()
        val b = effectiveBackdrop()
        ensureStyleCacheFresh(g, b)
        if (resolvedBackdropCache.containsKey(key)) return resolvedBackdropCache[key]
        val computed: IconBackdrop? = run {
            var resolved: IconBackdrop? = null
            if (Product.SMARTISAN || !key.startsWith("s/")) {
                val full = toneProfile.styleOverrides[key]
                if (full != null) {
                    val bd = if (Product.BACKDROP) {
                        full.backdrop.takeIf { it.isEnabled } ?: return@run null
                    } else {
                        if (full.backdrop.hasOverlay()) {
                            return@run IconBackdrop.NONE.withOverlay(full.backdrop.plateOverlay, full.backdrop.plateOverlayStrength)
                                .copy(official = full.backdrop.official, local = full.backdrop.local)
                        }
                        return@run null
                    }
                    resolved = if (!glassIconTuning.isEmpty) glassIconTuning.applyBackdrop(key, bd) else bd
                }
            }
            if (resolved == null) {
                if (Product.BACKDROP) {
                    if (!b.applies(key)) return@run null
                } else {
                    if (!b.hasOverlay() || !b.applies(key)) return@run null
                }
                val tuningActive = !glassIconTuning.isEmpty && (b.isEnabled || !g.isDefault)
                resolved = if (tuningActive) glassIconTuning.applyBackdrop(key, b) else b
            }
            if (resolved.tintOverride == 0 && !brandColors.isEmpty) {
                val bc = brandColors.colorForKey(key)
                if (bc != 0) resolved.withTintOverride(bc) else resolved
            } else {
                resolved
            }
        }
        resolvedBackdropCache[key] = computed
        return computed
    }

    private fun librarySeriesEntry(icon: ToastIconEntry): SeriesIcons.Entry? {
        if (isOriginal(icon) || libraryMode == LibraryMode.GENERIC || enabledSeries.isEmpty()) return null
        val entry = seriesIcons.entryFor(icon.id) ?: return null
        return entry.takeIf { it.seriesId in enabledSeries }
    }

    fun libraryPreviewKey(icon: ToastIconEntry): String {
        if (isOriginal(icon)) return "s/${icon.original}"
        val series = librarySeriesEntry(icon)
        return if (series != null) "r/${series.targetId}" else "t/${icon.id}"
    }

    fun resolveBaseId(rawId: String?): String? {
        if (rawId == null) return null
        return aliasToBase[rawId] ?: rawId
    }

    private fun appendAltVariants(out: LinkedHashMap<String, String>, baseId: String) {
        val alts = altVariantsByBaseId[baseId].orEmpty()
        alts.forEachIndexed { idx, alt ->
            val rawLabel = if (alt.name.contains(" · ")) alt.name.substringAfter(" · ") else "备选"
            val label = if (alts.size > 1 && rawLabel == "备选") "备选 ${idx + 1}" else rawLabel
            out.putIfAbsent("t/${alt.id}", label)
        }
    }

    private fun appendOfficialVariants(
        out: LinkedHashMap<String, String>,
        primaryOriginal: String?,
        fallbackOriginal: String?,
        pkgs: Iterable<String>,
    ) {
        if (!Product.SMARTISAN) return
        var offCount = 0
        fun addOfficial(orig: String?, entryName: String? = null) {
            if (orig.isNullOrEmpty()) return
            val key = "s/$orig"
            if (key in out) return
            offCount++
            val label = when {
                offCount == 1 -> Product.ORIGINALS_LABEL
                entryName != null && entryName.contains(" · ") -> entryName.substringAfter(" · ")
                else -> "原版 $offCount"
            }
            out[key] = label
        }
        addOfficial(primaryOriginal)
        addOfficial(fallbackOriginal)
        for (pkg in pkgs) {
            if (pkg.isEmpty()) continue
            officialByPkg[pkg]?.forEach { entry ->
                addOfficial(entry.original, entry.name)
            }
        }
    }

    fun variantsForApp(app: CustomUiApps.Entry): List<IconVariantOption> {
        val out = LinkedHashMap<String, String>()
        val rawToast = app.toast
        val baseId = resolveBaseId(rawToast)
        if (rawToast != null) {
            val primaryKey = if (baseId != null && baseId in libraryIds) "t/$baseId" else "t/$rawToast"
            out.putIfAbsent(primaryKey, "吐司原创")
        }
        if (baseId != null) {
            appendAltVariants(out, baseId)
        }
        if (app.seriesTarget != null) {
            val sLabel = if (!app.seriesName.isNullOrEmpty()) "${app.seriesName}系列" else "系列"
            out.putIfAbsent("r/${app.seriesTarget}", sLabel)
        } else if (baseId != null) {
            seriesIcons.entryFor(baseId)?.let { se ->
                out.putIfAbsent("r/${se.targetId}", "${se.seriesName}系列")
            }
        }
        if (app.regionBadge != null && baseId != null) {
            val regBase = if (app.seriesTarget != null && app.seriesId in enabledSeries) app.seriesTarget else baseId
            RegionSeries.syntheticId(regBase, app.regionBadge)?.let { synth ->
                out.putIfAbsent("r/$synth", "地区 · ${app.regionBadge}")
            }
        }
        val appPkg = app.id.substringBefore('/')
        appendOfficialVariants(
            out = out,
            primaryOriginal = app.original,
            fallbackOriginal = baseId?.let { libraryById[it]?.original },
            pkgs = listOf(appPkg),
        )
        return out.map { (k, v) -> IconVariantOption(k, v) }
    }

    fun variantsForIcon(icon: ToastIconEntry): List<IconVariantOption> {
        val base = when {
            icon.id in baseByAltId -> baseByAltId[icon.id]!!
            icon.officialOnly -> {
                val pkgs = icon.packages.split(' ').filter { it.isNotEmpty() }.toSet()
                library.firstOrNull { entry ->
                    !entry.officialOnly && pkgs.isNotEmpty() &&
                        entry.packages.split(' ').any { it in pkgs }
                } ?: icon
            }
            else -> icon
        }
        val out = LinkedHashMap<String, String>()
        if (!base.officialOnly) {
            out.putIfAbsent("t/${base.id}", "吐司原创")
            appendAltVariants(out, base.id)
            seriesIcons.entryFor(base.id)?.let { se ->
                out.putIfAbsent("r/${se.targetId}", "${se.seriesName}系列")
            }
        }
        val pkgs = (base.packages.split(' ') + icon.packages.split(' ')).filter { it.isNotEmpty() }.distinct()
        appendOfficialVariants(
            out = out,
            primaryOriginal = base.original.takeIf { it.isNotEmpty() },
            fallbackOriginal = icon.original.takeIf { it.isNotEmpty() },
            pkgs = pkgs,
        )
        return out.map { (k, v) -> IconVariantOption(k, v) }
    }

    fun matchedAppForIcon(icon: ToastIconEntry): CustomUiApps.Entry? {
        val loaded = apps?.entries ?: return null
        val base = baseByAltId[icon.id] ?: icon
        val pkgs = (base.packages.split(' ') + icon.packages.split(' ')).filter { it.isNotEmpty() }.toSet()
        return loaded.firstOrNull { entry ->
            val resolved = resolveBaseId(entry.toast)
            (resolved != null && resolved == base.id) ||
                (!base.officialOnly && entry.toast == icon.id) ||
                (pkgs.isNotEmpty() && entry.id.substringBefore('/') in pkgs)
        }
    }

    fun saveCurrentAppearancePreset(name: String): Boolean {
        val bd = sanitizeBackdropForPack(toneProfile.backdrop)
        val tn = toneProfile.global
        val created = AppearanceRecipe.savePreset(appearancePrefs, name, bd, tn)
        if (created == null) {
            toast("最多保存 ${AppearanceRecipe.MAX_SAVED} 组配方，请先删除旧配方")
            return false
        }
        savedAppearancePresets = AppearanceRecipe.loadSaved(appearancePrefs)
        toast("已保存配方「${created.name}」")
        return true
    }

    fun deleteSavedAppearancePreset(id: String) {
        if (AppearanceRecipe.deletePreset(appearancePrefs, id)) {
            savedAppearancePresets = AppearanceRecipe.loadSaved(appearancePrefs)
            toast("已删除配方")
        }
    }

    fun importAppearanceRecipeCode(raw: String): Boolean {
        val curBd = effectiveBackdrop()
        val curTn = effectiveGlobalTone()
        val decoded = AppearanceRecipe.decode(raw, curBd.official, curBd.local, curTn.official, curTn.local)
        if (decoded == null) {
            toast("配方码无效或校验失败，请确认包含完整的 TR1- 配方码")
            return false
        }
        updateAppearanceLive(sanitizeBackdropForPack(decoded.backdrop), decoded.tone)
        toast("已导入并生效")
        return true
    }

    fun saveSingleToneLive(key: String, next: IconTone) {
        if (next.isDefault) {
            clearSingleToneLive(key, showToast = false)
            return
        }
        IconTone.Profile.saveOverride(appearancePrefs, key, next)
        val nextOverrides = LinkedHashMap(toneProfile.overrides)
        nextOverrides[key] = next
        val nextStyles = LinkedHashMap(toneProfile.styleOverrides)
        nextStyles.remove(key)
        toneProfile = IconTone.Profile(
            toneProfile.global,
            toneProfile.backdrop,
            nextOverrides,
            nextStyles,
            glassIconTuning,
            brandColors,
        )
        markPendingChanges()
    }

    fun saveSingleStyleLive(key: String, nextBackdrop: IconBackdrop, nextTone: IconTone) {
        val sanitized = sanitizeBackdropForPack(nextBackdrop)
        IconTone.Profile.saveStyleOverride(appearancePrefs, key, sanitized, nextTone)
        val nextOverrides = LinkedHashMap(toneProfile.overrides)
        nextOverrides.remove(key)
        val nextStyles = LinkedHashMap(toneProfile.styleOverrides)
        nextStyles[key] = AppearanceRecipe.Entry(sanitized, nextTone)
        toneProfile = IconTone.Profile(
            toneProfile.global,
            toneProfile.backdrop,
            nextOverrides,
            nextStyles,
            glassIconTuning,
            brandColors,
        )
        markPendingChanges()
    }

    fun clearSingleToneLive(key: String, showToast: Boolean = false) {
        IconTone.Profile.clearOverride(appearancePrefs, key)
        val nextOverrides = LinkedHashMap(toneProfile.overrides)
        val removedTone = nextOverrides.remove(key) != null
        val nextStyles = LinkedHashMap(toneProfile.styleOverrides)
        val removedStyle = nextStyles.remove(key) != null
        if (removedTone || removedStyle) {
            toneProfile = IconTone.Profile(
                toneProfile.global,
                toneProfile.backdrop,
                nextOverrides,
                nextStyles,
                glassIconTuning,
                brandColors,
            )
            markPendingChanges()
        }
        if (showToast) toast("已恢复跟随全局")
    }

    fun clearAllSingleTones() {
        IconTone.Profile.clearAllOverrides(appearancePrefs)
        toneProfile = IconTone.Profile.load(appearancePrefs, glassIconTuning, brandColors)
        markPendingChanges()
        toast("已全部恢复跟随全局")
    }

    fun hasRedraw(iconId: String): Boolean = iconId in redrawIconIds

    fun saveRedraw(iconId: String, iconName: String, component: String, appLabel: String, reasons: List<String>, note: String): Boolean {
        if (reasons.isEmpty() && note.isBlank()) {
            toast("请至少选择一项原因或填写简短说明")
            return false
        }
        val item = RedrawStore.Item(iconId, iconName, reasons, note, component, appLabel, System.currentTimeMillis())
        redrawStore.put(item)
        val next = redrawStore.list()
        redrawItems = next
        redrawIconIds = next.mapTo(HashSet()) { it.iconId }
        return true
    }

    fun removeRedraw(key: String) {
        redrawStore.remove(key)
        val next = redrawStore.list()
        redrawItems = next
        redrawIconIds = next.mapTo(HashSet()) { it.iconId }
    }

    fun removeRedraws(keys: Collection<String>) {
        if (keys.isEmpty()) return
        redrawStore.removeAll(keys)
        val next = redrawStore.list()
        redrawItems = next
        redrawIconIds = next.mapTo(HashSet()) { it.iconId }
    }

    fun saveChoice(key: String, targetOverride: String? = null, successMessage: String? = null) {
        val entry = targetOverride ?: return
        if (exportBusy) return
        appScope.launch {
            val ok = prefsMutex.withLock {
                val previous = choices[entry]
                val saved = withContext(Dispatchers.IO) {
                    val committed = packPrefs.edit().putString(entry, key).commit()
                    if (!committed) LocalIcons.remove(appContext, key)
                    else if (key != previous) LocalIcons.remove(appContext, previous)
                    committed
                }
                if (saved) {
                    choices = TreeMap(choices).apply { put(entry, key) }
                }
                saved
            }
            if (!ok) {
                toast("无法保存自选图标，请检查存储空间")
                return@launch
            }
            markPendingChanges()
            if (apps?.entries?.none { it.id == entry } == true) {
                ensureAppsLoaded(force = true)
            }
            toast(successMessage ?: "已更新，点底部导出即可生效")
        }
    }

    fun removeChoice(entry: CustomUiApps.Entry) {
        if (exportBusy) return
        appScope.launch {
            val ok = prefsMutex.withLock {
                val oldKey = choices[entry.id]
                val removed = withContext(Dispatchers.IO) {
                    val committed = packPrefs.edit().remove(entry.id).commit()
                    if (committed) LocalIcons.remove(appContext, oldKey)
                    committed
                }
                if (removed) {
                    choices = TreeMap(choices).apply { remove(entry.id) }
                }
                removed
            }
            if (!ok) {
                toast("移除失败，请检查存储空间")
                return@launch
            }
            markPendingChanges()
            apps = apps?.withoutStale(entry.id)
            if (selectedApp?.id == entry.id) {
                selectedApp = null
                showAppDetailSheet = false
            }
            toast("已恢复默认图标")
        }
    }

    fun clearAllChoices() {
        if (exportBusy || choices.isEmpty()) return
        appScope.launch {
            var removedCount = 0
            var removedKeys: Set<String> = emptySet()
            val ok = prefsMutex.withLock {
                val oldChoices = choices.toMap()
                if (oldChoices.isEmpty()) return@withLock false
                removedCount = oldChoices.size
                removedKeys = oldChoices.keys.toSet()
                val removed = withContext(Dispatchers.IO) {
                    val editor = packPrefs.edit()
                    oldChoices.keys.forEach { editor.remove(it) }
                    val committed = editor.commit()
                    if (committed) {
                        oldChoices.values.forEach { LocalIcons.remove(appContext, it) }
                    }
                    committed
                }
                if (removed) choices = emptyMap()
                removed
            }
            if (!ok) {
                if (removedCount > 0) toast("全部恢复失败，请检查存储空间")
                return@launch
            }
            markPendingChanges()
            var nextApps = apps
            removedKeys.forEach { id -> nextApps = nextApps?.withoutStale(id) }
            apps = nextApps
            if (selectedApp?.id in removedKeys) {
                selectedApp = null
                showAppDetailSheet = false
            }
            toast("已恢复全部 $removedCount 项自选为默认图标")
        }
    }

    fun cancelOpenPackIcons() {
        openPackIconsJob?.cancel()
        openPackIconsJob = null
        openingPackTitle = null
        browsingPackIcons = null
    }

    fun loadInstalledPacks(entry: CustomUiApps.Entry) {
        loadInstalledPacksJob?.cancel()
        cancelOpenPackIcons()
        dismissActiveModalSheets()
        pushSubPage(AppSubPage.InstalledPackPicker(entry))
        loadInstalledPacksJob = appScope.launch {
            val packs = withContext(Dispatchers.IO) { IconSources.installedPacks(appContext) }
            if (packs.isEmpty()) {
                if (activeSubPage is AppSubPage.InstalledPackPicker) popSubPage()
                toast("没有找到可读取的已安装图标包")
            } else {
                installedPacksMap = packs
            }
        }
    }

    fun openPackIcons(pkg: String, title: String, entry: CustomUiApps.Entry) {
        openPackIconsJob?.cancel()
        openingPackTitle = title
        var job: Job? = null
        job = appScope.launch {
            try {
                val icons = withContext(Dispatchers.IO) { IconSources.PackIcons(appContext, pkg, entry.id) }
                if (icons.names.isEmpty()) toast("此图标包没有可读取的图标目录")
                else browsingPackIcons = title to icons
            } catch (_: Exception) {
                toast("无法读取此图标包")
            } finally {
                if (openPackIconsJob === job) openingPackTitle = null
            }
        }
        openPackIconsJob = job
    }

    fun pickPackIcon(pack: IconSources.PackIcons, name: String, targetApp: CustomUiApps.Entry) {
        if (activeSubPage is AppSubPage.InstalledPackPicker) popSubPage()
        else {
            openPackIconsJob?.cancel()
            openPackIconsJob = null
            openingPackTitle = null
            browsingPackIcons = null
        }
        iconLoader.execute {
            val bmp = try { pack.bitmap(name, 384) } catch (_: Exception) { null }
            runOnMain {
                if (bmp == null) toast("无法读取这枚图标")
                else localConfirm = LocalConfirmState(bmp, targetApp.id, targetApp.label)
            }
        }
    }

    fun openQuickPicker(entry: CustomUiApps.Entry, initialMode: LibraryMode = LibraryMode.ORIGINAL) {
        val modes = availableLibraryModes
        quickPickerInitialMode = if (initialMode in modes) initialMode else LibraryMode.ORIGINAL
        quickPickerTarget = entry
    }

    fun applyMaskChoice(entry: CustomUiApps.Entry) {
        if (exportBusy) return
        appScope.launch {
            val bg = if (hasBackdropStudio) effectiveBackdrop() else null
            val key = withContext(Dispatchers.IO) {
                val cn = android.content.ComponentName.unflattenFromString(entry.id) ?: return@withContext null
                val raw = UnadaptedIconMask.loadAppIconBitmap(appContext.packageManager, cn, 288) ?: return@withContext null
                var styled: Bitmap? = null
                try {
                    styled = UnadaptedIconMask.stylizeAppIcon(appContext, raw, 288, 0, Product.STYLE, bg, null, 0)
                    val outBmp = styled ?: return@withContext null
                    try {
                        LocalIcons.store(appContext, outBmp)
                    } catch (_: Exception) {
                        null
                    }
                } finally {
                    if (styled != null && styled !== raw && !styled.isRecycled) styled.recycle()
                    if (!raw.isRecycled) raw.recycle()
                }
            }
            if (key == null) {
                toast("无法生成遮罩图标，请重试")
                return@launch
            }
            saveChoice(key, targetOverride = entry.id, successMessage = "已为「${entry.label}」应用遮罩")
        }
    }

    fun applyMaskChoicesBatch(entries: List<CustomUiApps.Entry>) {
        if (exportBusy || entries.isEmpty()) return
        toast("正在为 ${entries.size} 款应用生成遮罩…")
        appScope.launch {
            val bg = if (hasBackdropStudio) effectiveBackdrop() else null
            val generated = withContext(Dispatchers.IO) {
                val out = LinkedHashMap<String, String>()
                val pm = appContext.packageManager
                for (entry in entries) {
                    val cn = android.content.ComponentName.unflattenFromString(entry.id) ?: continue
                    val raw = UnadaptedIconMask.loadAppIconBitmap(pm, cn, 288) ?: continue
                    var styled: Bitmap? = null
                    try {
                        styled = UnadaptedIconMask.stylizeAppIcon(appContext, raw, 288, 0, Product.STYLE, bg, null, 0)
                        val outBmp = styled ?: continue
                        val key = try {
                            LocalIcons.store(appContext, outBmp)
                        } catch (_: Exception) {
                            null
                        }
                        if (key != null) out[entry.id] = key
                    } finally {
                        if (styled != null && styled !== raw && !styled.isRecycled) styled.recycle()
                        if (!raw.isRecycled) raw.recycle()
                    }
                }
                out
            }
            if (generated.isEmpty()) {
                toast("未能生成遮罩图标，请重试")
                return@launch
            }
            val committed = prefsMutex.withLock {
                val oldKeys = ArrayList<String>()
                val ok = withContext(Dispatchers.IO) {
                    val ed = packPrefs.edit()
                    for ((id, newKey) in generated) {
                        val prev = choices[id]
                        if (prev != null && prev != newKey) oldKeys.add(prev)
                        ed.putString(id, newKey)
                    }
                    val saved = ed.commit()
                    if (saved) {
                        for (old in oldKeys) LocalIcons.remove(appContext, old)
                    } else {
                        for (newKey in generated.values) LocalIcons.remove(appContext, newKey)
                    }
                    saved
                }
                if (ok) {
                    choices = TreeMap(choices).apply { putAll(generated) }
                }
                ok
            }
            if (!committed) {
                toast("无法保存批量遮罩，请检查存储空间")
                return@launch
            }
            markPendingChanges()
            toast("已为 ${generated.size} 款应用应用遮罩")
        }
    }

    fun readAppIconForChoice(entry: CustomUiApps.Entry) {
        appScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) { IconSources.readAppIcon(appContext, entry.id) }
                if (bmp == null) toast("无法读取应用原图")
                else localConfirm = LocalConfirmState(bmp, entry.id, entry.label)
            } catch (_: Exception) {
                toast("无法读取应用原图")
            }
        }
    }

    fun handlePickedLocalUri(uri: Uri, entryId: String, entryLabel: String) {
        appScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                try { LocalIcons.read(appContext, uri) } catch (_: Exception) { null }
            }
            if (bmp == null) toast("无法读取图片，请选择 PNG、JPEG 或 WebP 文件")
            else localConfirm = LocalConfirmState(bmp, entryId, entryLabel)
        }
    }

    fun commitLocalBitmap(state: LocalConfirmState) {
        val localCount = choices.values.count { it.startsWith("u/") }
        val cur = choices[state.entryId]
        if (localCount >= PackWriter.LOCAL_ICON_LIMIT && (cur == null || !cur.startsWith("u/"))) {
            toast("个性版最多使用 ${PackWriter.LOCAL_ICON_LIMIT} 枚自选导入图，请先移除一枚")
            return
        }
        localConfirm = null
        appScope.launch {
            try {
                val storedKey = withContext(Dispatchers.IO) { LocalIcons.store(appContext, state.bitmap) }
                saveChoice(storedKey, targetOverride = state.entryId)
            } catch (_: IOException) {
                toast("保存图标失败，请检查存储空间")
            }
        }
    }

    fun setAutoUpdateEnabled(on: Boolean) {
        autoUpdate = on
        Updates.setAutomatic(appContext, on)
    }

    fun setPendingReminderEnabled(on: Boolean) {
        hasPendingUpdateReminder = on
        Updates.setPending(appContext, on)
    }

    fun shutdown() {
        isShutdown.set(true)
        exportCancelToken.set(true)
        loadInstalledPacksJob?.cancel()
        loadInstalledPacksJob = null
        openPackIconsJob?.cancel()
        openPackIconsJob = null
        appScope.cancel()
        pendingFeedbackFile?.delete()
        pendingFeedbackFile = null
        pendingFeedbackRedrawKeys = emptyList()
        pendingCommunityZipFile?.delete()
        pendingCommunityZipFile = null
        iconLoader.shutdown()
    }

    internal fun runOnMain(block: () -> Unit) {
        if (isShutdown.get()) return
        mainHandler.post {
            if (!isShutdown.get()) block()
        }
    }
}
