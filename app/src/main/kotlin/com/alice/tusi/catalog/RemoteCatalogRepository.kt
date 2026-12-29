package com.alice.tusi.catalog

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Fetches, caches, and parses tusi.cc static hub index, catalog, and exact appfilter mapping bundle.
 * All parsing functions are pure and directly unit-testable on JVM.
 */
class RemoteCatalogRepository(
    context: Context? = null,
    private val baseDirOverride: File? = null,
) {
    private val appContext = context?.applicationContext
    private val hubDir: File = (baseDirOverride ?: File(appContext!!.filesDir, "hub")).apply { mkdirs() }
    private val indexCacheFile = File(hubDir, "index.json")
    private val catalogCacheFile = File(hubDir, "catalog.json")
    private val mappingCacheFile = File(hubDir, "appfilter-bundle.json")

    companion object {
        const val INDEX_URL = "https://tusi.cc/apps/index.json"
        const val DEFAULT_CATALOG_URL = "https://tusi.cc/preview/data/catalog.json"
        const val DEFAULT_MAPPING_URL = "https://tusi.cc/preview/data/appfilter-bundle.json"
        const val DEFAULT_IMAGE_BASE_URL = "https://tusi.cc/img"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 18_000
        private val SHA256_RE = Regex("^[a-fA-F0-9]{64}$")

        fun parseRemoteIndex(jsonText: String): RemoteIndex {
            val root = JSONObject(jsonText)
            val mirrors = mutableListOf<MirrorSource>()
            val mirrorsArr = root.optJSONArray("mirrors")
            if (mirrorsArr != null) {
                for (i in 0 until mirrorsArr.length()) {
                    val m = mirrorsArr.optJSONObject(i) ?: continue
                    val name = m.optString("name").trim()
                    val prefix = m.optString("prefix").trim()
                    if (name.isNotEmpty() && prefix.startsWith("https://") && prefix.endsWith("/")) {
                        mirrors.add(MirrorSource(name = name, prefix = prefix))
                    }
                }
            }
            val assistant = root.optJSONObject("assistant")?.let { parseArtifact(it) }
            val packs = mutableListOf<RemoteArtifactInfo>()
            val packsArr = root.optJSONArray("packs")
            if (packsArr != null) {
                for (i in 0 until packsArr.length()) {
                    val obj = packsArr.optJSONObject(i) ?: continue
                    val art = parseArtifact(obj) ?: continue
                    packs.add(art)
                }
            }
            return RemoteIndex(
                schemaVersion = root.optInt("schemaVersion", 1),
                generatedAt = root.optString("generatedAt"),
                mirrors = mirrors,
                catalogUrl = root.optString("catalogUrl", DEFAULT_CATALOG_URL).ifBlank { DEFAULT_CATALOG_URL },
                mappingUrl = root.optString("mappingUrl", DEFAULT_MAPPING_URL).ifBlank { DEFAULT_MAPPING_URL },
                imageBaseUrl = root.optString("imageBaseUrl", DEFAULT_IMAGE_BASE_URL).ifBlank { DEFAULT_IMAGE_BASE_URL },
                assistant = assistant,
                packs = packs,
            )
        }

        private fun parseArtifact(obj: JSONObject): RemoteArtifactInfo? {
            val id = obj.optString("id").trim()
            val pkg = obj.optString("packageName").trim()
            val sha = obj.optString("sha256").trim().lowercase()
            val version = obj.optString("version").trim()
            val apkUrl = obj.optString("apkUrl").trim()
            val fallbackUrl = obj.optString("fallbackUrl").trim()
            if (id.isEmpty() || pkg.isEmpty() || version.isEmpty() || !SHA256_RE.matches(sha)) {
                return null
            }
            if (!apkUrl.startsWith("https://") && !fallbackUrl.startsWith("https://")) {
                return null
            }
            val rawStyle = obj.optString("styleId").trim()
            val styleId = if (rawStyle.isNotEmpty()) normalizeStyleId(rawStyle) else ""
            val name = obj.optString("name", id).trim()
            val shortName = obj.optString("shortName").trim()
                .ifEmpty { name.removePrefix("吐司").removeSuffix("图标包").ifEmpty { name } }
            return RemoteArtifactInfo(
                id = id,
                name = name,
                packageName = pkg,
                description = obj.optString("description").trim(),
                iconUrl = obj.optString("iconUrl").trim(),
                version = version,
                versionCode = obj.optLong("versionCode", 1L),
                fileName = obj.optString("fileName").trim().ifEmpty { "$id-$version.apk" },
                apkSize = obj.optLong("apkSize", 0L),
                sha256 = sha,
                apkUrl = apkUrl,
                checksumUrl = obj.optString("checksumUrl").trim(),
                fallbackUrl = fallbackUrl,
                releaseUrl = obj.optString("releaseUrl").trim(),
                releaseNotes = obj.optString("releaseNotes").trim(),
                date = obj.optString("date").trim(),
                styleId = styleId,
                shortName = shortName,
                showcaseUrl = obj.optString("showcaseUrl").trim(),
                downloadPageUrl = obj.optString("downloadPageUrl").trim(),
            )
        }

        fun parseCatalog(jsonText: String): CatalogData {
            val root = JSONObject(jsonText)
            val packs = mutableListOf<CatalogPackMeta>()
            val packsArr = root.optJSONArray("packs")
            if (packsArr != null) {
                for (i in 0 until packsArr.length()) {
                    val o = packsArr.optJSONObject(i) ?: continue
                    val id = normalizeStyleId(o.optString("id").trim())
                    if (id.isEmpty()) continue
                    packs.add(
                        CatalogPackMeta(
                            id = id,
                            name = o.optString("name", id),
                            shortName = o.optString("shortName", id),
                            mode = o.optString("mode", "on_demand"),
                            mainCount = o.optInt("mainCount", 0),
                            seriesCount = o.optInt("seriesCount", 0),
                            expectedSeriesCount = o.optInt("expectedSeriesCount", 0),
                            version = o.optString("version"),
                            downloadUrl = o.optString("downloadUrl"),
                            hasSeries = o.optBoolean("hasSeries", true),
                            isGlass = o.optBoolean("isGlass", false),
                            isFangwu = o.optBoolean("isFangwu", false),
                            needsDarkBg = o.optBoolean("needsDarkBg", false),
                            bitIndex = i,
                        ),
                    )
                }
            }
            val seriesGroups = mutableListOf<SeriesGroupMeta>()
            val sgArr = root.optJSONArray("seriesGroups")
            if (sgArr != null) {
                for (i in 0 until sgArr.length()) {
                    val o = sgArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    seriesGroups.add(
                        SeriesGroupMeta(
                            id = id,
                            name = o.optString("name", id),
                            count = o.optInt("count", 0),
                        ),
                    )
                }
            }
            val categories = mutableListOf<Pair<String, Int>>()
            val catArr = root.optJSONArray("categories")
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val o = catArr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isNotEmpty()) {
                        categories.add(name to o.optInt("count", 0))
                    }
                }
            }
            val items = mutableListOf<CatalogItem>()
            val itemsArr = root.optJSONArray("items")
            if (itemsArr != null) {
                for (i in 0 until itemsArr.length()) {
                    val o = itemsArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    val pkgStr = o.optString("p").trim()
                    val pkgs = if (pkgStr.isEmpty()) emptyList() else pkgStr.split(' ').filter { it.isNotBlank() }
                    val aliases = mutableListOf<String>()
                    val aliasArr = o.optJSONArray("a")
                    if (aliasArr != null) {
                        for (j in 0 until aliasArr.length()) {
                            val v = aliasArr.optString(j).trim()
                            if (v.isNotEmpty()) aliases.add(v)
                        }
                    }
                    val seriesArr = o.optJSONArray("s")
                    val seriesRef = if (seriesArr != null && seriesArr.length() >= 4) {
                        CatalogSeriesRef(
                            groupId = seriesArr.optString(0),
                            groupName = seriesArr.optString(1),
                            stem = seriesArr.optString(2),
                            mask = seriesArr.optInt(3, 0),
                        )
                    } else {
                        null
                    }
                    items.add(
                        CatalogItem(
                            id = id,
                            name = o.optString("n", id),
                            category = o.optString("c", "其他"),
                            packages = pkgs,
                            tier = o.optString("t"),
                            aliases = aliases,
                            mainMask = o.optInt("m", 0),
                            series = seriesRef,
                            updatedAtSec = o.optLong("u", 0L),
                        ),
                    )
                }
            }
            return CatalogData(
                updatedAt = root.optString("updatedAt"),
                packs = packs,
                seriesGroups = seriesGroups,
                categories = categories,
                items = items,
            )
        }

        fun parseMappingBundle(jsonText: String): MappingBundle {
            val root = JSONObject(jsonText)
            val compMap = LinkedHashMap<String, String>()
            val compArr = root.optJSONArray("components")
            if (compArr != null) {
                for (i in 0 until compArr.length()) {
                    val pair = compArr.optJSONArray(i) ?: continue
                    if (pair.length() >= 2) {
                        val comp = pair.optString(0).trim()
                        val drawable = pair.optString(1).trim()
                        if (comp.isNotEmpty() && drawable.isNotEmpty()) {
                            compMap[comp] = drawable
                        }
                    }
                }
            }
            val pkgMap = LinkedHashMap<String, String>()
            val pkgArr = root.optJSONArray("packages")
            if (pkgArr != null) {
                for (i in 0 until pkgArr.length()) {
                    val pair = pkgArr.optJSONArray(i) ?: continue
                    if (pair.length() >= 2) {
                        val pkg = pair.optString(0).trim()
                        val drawable = pair.optString(1).trim()
                        if (pkg.isNotEmpty() && drawable.isNotEmpty()) {
                            pkgMap[pkg] = drawable
                        }
                    }
                }
            }
            val aliasMap = HashMap<String, String>()
            val aliasObj = root.optJSONObject("aliases")
            if (aliasObj != null) {
                val keys = aliasObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = aliasObj.optString(k).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        aliasMap[k] = v
                    }
                }
            }
            val regionMap = LinkedHashMap<String, RegionSeriesRule>()
            val regionArr = root.optJSONArray("regionSeries")
            if (regionArr != null) {
                for (i in 0 until regionArr.length()) {
                    val arr = regionArr.optJSONArray(i) ?: continue
                    if (arr.length() >= 4) {
                        val pkg = arr.optString(0).trim()
                        val base = arr.optString(1).trim()
                        val badge = arr.optString(2).trim()
                        val name = arr.optString(3).trim()
                        if (pkg.isNotEmpty() && base.isNotEmpty() && badge.isNotEmpty()) {
                            regionMap[pkg] = RegionSeriesRule(pkg, base, badge, name)
                        }
                    }
                }
            }
            val brandColors = HashMap<String, String>()
            val brandObj = root.optJSONObject("brandColors")
            if (brandObj != null) {
                val keys = brandObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val hex = brandObj.optString(k).trim().uppercase()
                    if (k.isNotEmpty() && hex.startsWith("#") && hex.length == 7) {
                        brandColors[k] = hex
                    }
                }
            }
            return MappingBundle(
                schemaVersion = root.optInt("schemaVersion", 1),
                updatedAt = root.optString("updatedAt"),
                componentToDrawable = compMap,
                packageToDrawable = pkgMap,
                aliases = aliasMap,
                regionByPackage = regionMap,
                brandColors = brandColors,
            )
        }

        fun computeCoverage(
            installedApps: List<InstalledAppEntry>,
            catalog: CatalogData,
            mapping: MappingBundle,
        ): Map<String, PackCoverageStats> {
            val total = installedApps.size
            val resolvedDrawables = installedApps.map { app ->
                mapping.resolveDrawable(app.flatComponent, app.packageName)
            }
            val result = LinkedHashMap<String, PackCoverageStats>()
            for (pack in catalog.packs) {
                var adapted = 0
                for (drawableId in resolvedDrawables) {
                    if (drawableId == null) continue
                    val item = catalog.itemById[drawableId]
                        ?: catalog.itemById[mapping.resolveBaseDrawable(drawableId)]
                        ?: continue
                    if (item.hasMainIn(pack.bitIndex)) {
                        adapted++
                    }
                }
                val percent = if (total == 0) 0 else ((adapted * 100f) / total).toInt().coerceIn(0, 100)
                result[pack.id] = PackCoverageStats(
                    styleId = pack.id,
                    adaptedCount = adapted,
                    totalApps = total,
                    percent = percent,
                )
            }
            return result
        }
    }

    fun loadCachedIndex(): RemoteIndex? = readCached(indexCacheFile)?.let {
        runCatching { parseRemoteIndex(it) }.getOrNull()
    }

    fun loadCachedCatalog(): CatalogData? = readCached(catalogCacheFile)?.let {
        runCatching { parseCatalog(it) }.getOrNull()
    }

    fun loadCachedMapping(): MappingBundle? = readCached(mappingCacheFile)?.let {
        runCatching { parseMappingBundle(it) }.getOrNull()
    }

    suspend fun fetchIndex(forceRefresh: Boolean = true): Result<RemoteIndex> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            loadCachedIndex()?.let { return@withContext Result.success(it) }
        }
        runCatching {
            val text = httpGetText(INDEX_URL)
            val parsed = parseRemoteIndex(text)
            if (parsed.packs.isEmpty()) {
                throw IOException("云端索引为空，请稍后重试")
            }
            writeAtomic(indexCacheFile, text)
            parsed
        }
    }

    suspend fun fetchCatalog(
        catalogUrl: String = DEFAULT_CATALOG_URL,
        forceRefresh: Boolean = false,
    ): Result<CatalogData> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            loadCachedCatalog()?.let { return@withContext Result.success(it) }
        }
        runCatching {
            val text = httpGetText(catalogUrl)
            val parsed = parseCatalog(text)
            if (parsed.items.isEmpty()) {
                throw IOException("云端图库索引为空，请稍后重试")
            }
            writeAtomic(catalogCacheFile, text)
            parsed
        }
    }

    suspend fun fetchMapping(
        mappingUrl: String = DEFAULT_MAPPING_URL,
        forceRefresh: Boolean = false,
    ): Result<MappingBundle> = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            loadCachedMapping()?.let { return@withContext Result.success(it) }
        }
        runCatching {
            val text = httpGetText(mappingUrl)
            val parsed = parseMappingBundle(text)
            if (parsed.componentToDrawable.isEmpty()) {
                throw IOException("云端入口映射表为空，请稍后重试")
            }
            writeAtomic(mappingCacheFile, text)
            parsed
        }
    }

    suspend fun scanInstalledLauncherApps(): List<InstalledAppEntry> = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext emptyList()
        val selfPkg = ctx.packageName
        val customPkg = "$selfPkg.custom"
        val map = LinkedHashMap<String, InstalledAppEntry>()

        // Primary: LauncherApps covers work/clone profiles cleanly without extra permissions.
        runCatching {
            val launcherApps = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            val userManager = ctx.getSystemService(Context.USER_SERVICE) as? UserManager
            val handles = userManager?.userProfiles ?: listOf(Process.myUserHandle())
            if (launcherApps != null) {
                for (handle in handles) {
                    val list = launcherApps.getActivityList(null, handle) ?: continue
                    for (info in list) {
                        val pkg = info.componentName.packageName
                        val cls = info.componentName.className
                        if (pkg == selfPkg || pkg == customPkg) continue
                        val key = "$pkg/$cls"
                        if (!map.containsKey(key)) {
                            val cat = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                info.applicationInfo?.category ?: -1
                            } else {
                                -1
                            }
                            map[key] = InstalledAppEntry(
                                packageName = pkg,
                                activityName = cls,
                                label = info.label?.toString()?.trim().orEmpty().ifEmpty { pkg },
                                appCategory = cat,
                            )
                        }
                    }
                }
            }
        }

        // Fallback/supplement: PackageManager queryIntentActivities.
        runCatching {
            val pm = ctx.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, 0)
            for (ri in resolved) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                val cls = ai.name ?: continue
                if (pkg == selfPkg || pkg == customPkg) continue
                val key = "$pkg/$cls"
                if (!map.containsKey(key)) {
                    val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault(pkg)
                    val cat = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        ai.applicationInfo?.category ?: -1
                    } else {
                        -1
                    }
                    map[key] = InstalledAppEntry(pkg, cls, label.ifEmpty { pkg }, appCategory = cat)
                }
            }
        }

        map.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    private fun readCached(file: File): String? {
        if (!file.isFile || file.length() <= 2L) return null
        return runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull()
    }

    private fun writeAtomic(dest: File, content: String) {
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        tmp.writeText(content, StandardCharsets.UTF_8)
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    private fun httpGetText(urlStr: String): String {
        val url = URL(urlStr)
        if (url.protocol != "https") {
            throw IOException("仅允许 HTTPS 地址：$urlStr")
        }
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ToastIconAssistant/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IOException("请求失败（HTTP $code），请检查网络后重试")
            }
            return conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
