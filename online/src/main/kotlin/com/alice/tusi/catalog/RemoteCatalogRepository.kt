package com.alice.tusi.catalog

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.nio.charset.StandardCharsets
import java.text.Collator
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * Result of a conditional HTTP fetch supporting ETag / 304 Not Modified.
 */
data class ConditionalFetch<T>(
    val value: T,
    val notModified: Boolean,
)

internal sealed interface HttpConditionalResponse {
    data object NotModified : HttpConditionalResponse
    data class Modified(val body: String, val etag: String?) : HttpConditionalResponse
}

/**
 * Fetches, caches, and parses tusi.cc static hub index, catalog, and exact appfilter mapping bundle.
 * All parsing and conditional-cache functions are pure and directly unit-testable on JVM.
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
    private val dataRevCacheFile = File(hubDir, "data.rev")

    companion object {
        const val INDEX_URL = "https://tusi.cc/apps/index.json"
        const val DEFAULT_CATALOG_URL = "https://tusi.cc/preview/data/catalog.json"
        const val DEFAULT_MAPPING_URL = "https://tusi.cc/preview/data/appfilter-bundle.json"
        const val DEFAULT_IMAGE_BASE_URL = "https://tusi.cc/img"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 18_000
        private const val SUPPORTED_SCHEMA_VERSION = 1
        private const val MAX_JSON_BYTES = 16 * 1024 * 1024
        private val SHA256_RE = Regex("^[a-fA-F0-9]{64}$")

        private fun isTrustedTusiUrl(urlStr: String?): Boolean =
            SecurityIo.isTrustedHttpsUrl(urlStr, SecurityIo::isTrustedTusiHost)

        fun parseRemoteIndex(jsonText: String): RemoteIndex {
            val root = JSONObject(jsonText)
            val schemaVersion = root.optInt("schemaVersion", 1)
            if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                throw IOException("不支持的索引版本：$schemaVersion")
            }
            val mirrors = mutableListOf<MirrorSource>()
            val mirrorsArr = root.optJSONArray("mirrors")
            if (mirrorsArr != null) {
                for (i in 0 until mirrorsArr.length()) {
                    val m = mirrorsArr.optJSONObject(i) ?: continue
                    val name = m.optString("name").trim()
                    val prefix = m.optString("prefix").trim()
                    if (name.isNotEmpty() && SecurityIo.isValidMirrorPrefix(prefix)) {
                        mirrors.add(MirrorSource(name = name, prefix = prefix))
                    }
                }
            }
            val tusiApp = root.optJSONObject("tusiApp")?.let { parseArtifact(it) }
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
            val deltas = LinkedHashMap<String, String>()
            val deltasObj = root.optJSONObject("deltas")
            if (deltasObj != null) {
                val keys = deltasObj.keys()
                while (keys.hasNext()) {
                    val fromRev = keys.next().trim()
                    val url = deltasObj.optString(fromRev).trim()
                    if (fromRev.isNotEmpty() && isTrustedTusiUrl(url)) {
                        deltas[fromRev] = url
                    }
                }
            }
            val rawCatalogUrl = root.optString("catalogUrl", DEFAULT_CATALOG_URL).trim()
            val rawMappingUrl = root.optString("mappingUrl", DEFAULT_MAPPING_URL).trim()
            val rawImageBaseUrl = root.optString("imageBaseUrl", DEFAULT_IMAGE_BASE_URL).trim()
            val catalogSha = root.optString("catalogSha").trim().lowercase(Locale.ROOT)
                .takeIf { SecurityIo.isValidSha256PrefixOrFull(it) }.orEmpty()
            val mappingSha = root.optString("mappingSha").trim().lowercase(Locale.ROOT)
                .takeIf { SecurityIo.isValidSha256PrefixOrFull(it) }.orEmpty()
            return RemoteIndex(
                schemaVersion = schemaVersion,
                generatedAt = root.optString("generatedAt"),
                mirrors = mirrors,
                catalogUrl = rawCatalogUrl.takeIf { isTrustedTusiUrl(it) } ?: DEFAULT_CATALOG_URL,
                mappingUrl = rawMappingUrl.takeIf { isTrustedTusiUrl(it) } ?: DEFAULT_MAPPING_URL,
                imageBaseUrl = rawImageBaseUrl.takeIf { isTrustedTusiUrl(it) } ?: DEFAULT_IMAGE_BASE_URL,
                assistant = assistant,
                packs = packs,
                tusiApp = tusiApp,
                dataRev = root.optString("dataRev").trim(),
                catalogSha = catalogSha,
                mappingSha = mappingSha,
                catalogHashedUrl = root.optString("catalogHashedUrl").trim().takeIf { isTrustedTusiUrl(it) }.orEmpty(),
                mappingHashedUrl = root.optString("mappingHashedUrl").trim().takeIf { isTrustedTusiUrl(it) }.orEmpty(),
                deltas = deltas,
            )
        }

        fun parseSingleLatestManifest(jsonText: String): RemoteArtifactInfo? {
            val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
            val id = obj.optString("id").trim().ifEmpty { obj.optString("appId").trim() }
            if (id.isEmpty()) return null
            obj.put("id", id)
            return parseArtifact(obj)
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
            val schemaVersion = root.optInt("schemaVersion", 1)
            if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                throw IOException("不支持的映射表版本：$schemaVersion")
            }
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

        private fun parseCatalogPacks(packsArr: JSONArray?): List<CatalogPackMeta> {
            val packs = mutableListOf<CatalogPackMeta>()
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
            return packs
        }

        private fun parseSeriesGroups(sgArr: JSONArray?): List<SeriesGroupMeta> {
            val seriesGroups = mutableListOf<SeriesGroupMeta>()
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
            return seriesGroups
        }

        private fun parseCategories(catArr: JSONArray?): List<Pair<String, Int>> {
            val categories = mutableListOf<Pair<String, Int>>()
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val o = catArr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isNotEmpty()) {
                        categories.add(name to o.optInt("count", 0))
                    }
                }
            }
            return categories
        }

        private fun parseCatalogItems(itemsArr: JSONArray?): List<CatalogItem> {
            val items = mutableListOf<CatalogItem>()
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
            return items
        }

        private fun parseStringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) out.add(s)
            }
            return out
        }

        private fun parsePairsList(arr: JSONArray?): List<Pair<String, String>> {
            if (arr == null) return emptyList()
            val out = ArrayList<Pair<String, String>>(arr.length())
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                if (pair.length() >= 2) {
                    val k = pair.optString(0).trim()
                    val v = pair.optString(1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) out.add(k to v)
                }
            }
            return out
        }

        private fun parseStringMap(obj: JSONObject?, upperValues: Boolean = false): Map<String, String> {
            if (obj == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val raw = obj.optString(k).trim()
                val v = if (upperValues) raw.uppercase() else raw
                if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
            }
            return out
        }

        private fun parseRegionList(arr: JSONArray?): List<RegionSeriesRule> {
            if (arr == null) return emptyList()
            val out = ArrayList<RegionSeriesRule>(arr.length())
            for (i in 0 until arr.length()) {
                val row = arr.optJSONArray(i) ?: continue
                if (row.length() >= 4) {
                    val pkg = row.optString(0).trim()
                    val base = row.optString(1).trim()
                    val badge = row.optString(2).trim()
                    val name = row.optString(3).trim()
                    if (pkg.isNotEmpty() && base.isNotEmpty() && badge.isNotEmpty()) {
                        out.add(RegionSeriesRule(pkg, base, badge, name))
                    }
                }
            }
            return out
        }

        fun parseDataDelta(jsonText: String): DataDeltaPatch {
            val root = JSONObject(jsonText)
            val schemaVersion = root.optInt("schemaVersion", 1)
            if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                throw IOException("不支持的增量补丁版本：$schemaVersion")
            }
            val catObj = root.getJSONObject("catalog")
            val mapObj = root.getJSONObject("mapping")
            val mappingSchemaVersion = mapObj.optInt("schemaVersion", 1)
            if (mappingSchemaVersion != SUPPORTED_SCHEMA_VERSION) {
                throw IOException("不支持的增量映射版本：$mappingSchemaVersion")
            }
            return DataDeltaPatch(
                schemaVersion = schemaVersion,
                fromRev = root.optString("fromRev").trim(),
                toRev = root.optString("toRev").trim(),
                updatedAt = root.optString("updatedAt").trim(),
                catalog = CatalogDelta(
                    packs = parseCatalogPacks(catObj.optJSONArray("packs")),
                    seriesGroups = parseSeriesGroups(catObj.optJSONArray("seriesGroups")),
                    categories = parseCategories(catObj.optJSONArray("categories")),
                    upsertItems = parseCatalogItems(catObj.optJSONArray("upsertItems")),
                    removeItemIds = parseStringList(catObj.optJSONArray("removeItemIds")),
                ),
                mapping = MappingDelta(
                    schemaVersion = mappingSchemaVersion,
                    upsertComponents = parsePairsList(mapObj.optJSONArray("upsertComponents")),
                    removeComponents = parseStringList(mapObj.optJSONArray("removeComponents")),
                    upsertPackages = parsePairsList(mapObj.optJSONArray("upsertPackages")),
                    removePackages = parseStringList(mapObj.optJSONArray("removePackages")),
                    upsertAliases = parseStringMap(mapObj.optJSONObject("upsertAliases")),
                    removeAliases = parseStringList(mapObj.optJSONArray("removeAliases")),
                    upsertRegions = parseRegionList(mapObj.optJSONArray("upsertRegions")),
                    removeRegions = parseStringList(mapObj.optJSONArray("removeRegions")),
                    upsertBrandColors = parseStringMap(mapObj.optJSONObject("upsertBrandColors"), upperValues = true)
                        .filterValues { it.startsWith("#") && it.length == 7 },
                    removeBrandColors = parseStringList(mapObj.optJSONArray("removeBrandColors")),
                ),
            )
        }

        fun applyDelta(
            baseCatalog: CatalogData,
            baseMapping: MappingBundle,
            patch: DataDeltaPatch,
        ): Pair<CatalogData, MappingBundle> {
            val removeItems = patch.catalog.removeItemIds.toHashSet()
            val upsertItems = LinkedHashMap<String, CatalogItem>(patch.catalog.upsertItems.size)
            for (item in patch.catalog.upsertItems) {
                upsertItems[item.id] = item
            }
            val nextItems = ArrayList<CatalogItem>(baseCatalog.items.size + upsertItems.size)
            val seenItems = HashSet<String>(baseCatalog.items.size + upsertItems.size)
            for (item in baseCatalog.items) {
                if (item.id in removeItems) continue
                val replacement = upsertItems[item.id]
                if (replacement != null) {
                    if (seenItems.add(item.id)) nextItems.add(replacement)
                } else {
                    if (seenItems.add(item.id)) nextItems.add(item)
                }
            }
            for ((id, item) in upsertItems) {
                if (seenItems.add(id)) nextItems.add(item)
            }
            val nextPacks = patch.catalog.packs.ifEmpty { baseCatalog.packs }
            if (patch.catalog.packs.isNotEmpty() && baseCatalog.packs.isNotEmpty()) {
                val nextBitById = nextPacks.associate { it.id to it.bitIndex }
                for (oldPack in baseCatalog.packs) {
                    val newBit = nextBitById[oldPack.id]
                    if (newBit != oldPack.bitIndex) {
                        throw IOException("增量补丁包位索引变更（${oldPack.id}），回退全量同步")
                    }
                }
            }
            val nextCatalog = CatalogData(
                updatedAt = patch.updatedAt.ifBlank { baseCatalog.updatedAt },
                packs = nextPacks,
                seriesGroups = patch.catalog.seriesGroups.ifEmpty { baseCatalog.seriesGroups },
                categories = patch.catalog.categories.ifEmpty { baseCatalog.categories },
                items = nextItems,
            )

            val nextComps = LinkedHashMap<String, String>(baseMapping.componentToDrawable)
            patch.mapping.removeComponents.forEach { nextComps.remove(it) }
            patch.mapping.upsertComponents.forEach { (k, v) -> nextComps[k] = v }

            val nextPkgs = LinkedHashMap<String, String>(baseMapping.packageToDrawable)
            patch.mapping.removePackages.forEach { nextPkgs.remove(it) }
            patch.mapping.upsertPackages.forEach { (k, v) -> nextPkgs[k] = v }

            val nextAliases = HashMap<String, String>(baseMapping.aliases)
            patch.mapping.removeAliases.forEach { nextAliases.remove(it) }
            nextAliases.putAll(patch.mapping.upsertAliases)

            val nextRegions = LinkedHashMap<String, RegionSeriesRule>(baseMapping.regionByPackage)
            patch.mapping.removeRegions.forEach { nextRegions.remove(it) }
            patch.mapping.upsertRegions.forEach { r -> nextRegions[r.packageName] = r }

            val nextBrands = HashMap<String, String>(baseMapping.brandColors)
            patch.mapping.removeBrandColors.forEach { nextBrands.remove(it) }
            nextBrands.putAll(patch.mapping.upsertBrandColors)

            val nextMapping = MappingBundle(
                schemaVersion = patch.mapping.schemaVersion,
                updatedAt = patch.updatedAt.ifBlank { baseMapping.updatedAt },
                componentToDrawable = nextComps,
                packageToDrawable = nextPkgs,
                aliases = nextAliases,
                regionByPackage = nextRegions,
                brandColors = nextBrands,
            )
            return nextCatalog to nextMapping
        }

        fun serializeCatalog(catalog: CatalogData): String {
            val root = JSONObject()
            root.put("updatedAt", catalog.updatedAt)
            val packsArr = JSONArray()
            for (p in catalog.packs) {
                val o = JSONObject()
                o.put("id", p.id)
                o.put("name", p.name)
                o.put("shortName", p.shortName)
                o.put("mode", p.mode)
                o.put("mainCount", p.mainCount)
                o.put("seriesCount", p.seriesCount)
                o.put("expectedSeriesCount", p.expectedSeriesCount)
                o.put("version", p.version)
                o.put("downloadUrl", p.downloadUrl)
                o.put("hasSeries", p.hasSeries)
                o.put("isGlass", p.isGlass)
                o.put("isFangwu", p.isFangwu)
                o.put("needsDarkBg", p.needsDarkBg)
                packsArr.put(o)
            }
            root.put("packs", packsArr)
            val sgArr = JSONArray()
            for (sg in catalog.seriesGroups) {
                val o = JSONObject()
                o.put("id", sg.id)
                o.put("name", sg.name)
                o.put("count", sg.count)
                sgArr.put(o)
            }
            root.put("seriesGroups", sgArr)
            val catArr = JSONArray()
            for ((name, count) in catalog.categories) {
                val o = JSONObject()
                o.put("name", name)
                o.put("count", count)
                catArr.put(o)
            }
            root.put("categories", catArr)
            val itemsArr = JSONArray()
            for (item in catalog.items) {
                val o = JSONObject()
                o.put("id", item.id)
                o.put("n", item.name)
                o.put("c", item.category)
                o.put("p", item.packages.joinToString(" "))
                o.put("t", item.tier)
                if (item.aliases.isNotEmpty()) {
                    val aArr = JSONArray()
                    for (a in item.aliases) aArr.put(a)
                    o.put("a", aArr)
                }
                o.put("m", item.mainMask)
                val ser = item.series
                if (ser != null) {
                    val sArr = JSONArray()
                    sArr.put(ser.groupId)
                    sArr.put(ser.groupName)
                    sArr.put(ser.stem)
                    sArr.put(ser.mask)
                    o.put("s", sArr)
                }
                if (item.updatedAtSec > 0L) o.put("u", item.updatedAtSec)
                itemsArr.put(o)
            }
            root.put("items", itemsArr)
            return root.toString()
        }

        fun serializeMappingBundle(mapping: MappingBundle): String {
            val root = JSONObject()
            root.put("schemaVersion", mapping.schemaVersion)
            root.put("updatedAt", mapping.updatedAt)
            val compArr = JSONArray()
            for ((k, v) in mapping.componentToDrawable) {
                compArr.put(JSONArray().put(k).put(v))
            }
            root.put("components", compArr)
            val pkgArr = JSONArray()
            for ((k, v) in mapping.packageToDrawable) {
                pkgArr.put(JSONArray().put(k).put(v))
            }
            root.put("packages", pkgArr)
            val aliasObj = JSONObject()
            for ((k, v) in mapping.aliases) aliasObj.put(k, v)
            root.put("aliases", aliasObj)
            val regionArr = JSONArray()
            for (r in mapping.regionByPackage.values) {
                regionArr.put(JSONArray().put(r.packageName).put(r.baseDrawableId).put(r.badge).put(r.displayName))
            }
            root.put("regionSeries", regionArr)
            val brandObj = JSONObject()
            for ((k, v) in mapping.brandColors) brandObj.put(k, v)
            root.put("brandColors", brandObj)
            return root.toString()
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
                    if (drawableId == "toast_self") {
                        adapted++
                        continue
                    }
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

    suspend fun fetchIndex(forceRefresh: Boolean = true): Result<RemoteIndex> =
        fetchIndexConditional(forceRefresh = forceRefresh).map { it.value }

    suspend fun fetchIndexConditional(
        cachedInMemory: RemoteIndex? = null,
        forceRefresh: Boolean = true,
    ): Result<ConditionalFetch<RemoteIndex>> = withContext(Dispatchers.IO) {
        runCatching {
            fetchCachedWithEtag(
                cacheFile = indexCacheFile,
                cachedInMemory = cachedInMemory,
                forceRefresh = forceRefresh,
                loadCached = ::loadCachedIndex,
                parse = ::parseRemoteIndex,
                validate = { parsed ->
                    if (parsed.packs.isEmpty()) throw IOException("云端索引为空，请稍后重试")
                },
                fetchRemote = { etag -> httpGetConditional(INDEX_URL, etag) },
            )
        }
    }

    suspend fun fetchCatalog(
        catalogUrl: String = DEFAULT_CATALOG_URL,
        forceRefresh: Boolean = false,
    ): Result<CatalogData> =
        fetchCatalogConditional(catalogUrl = catalogUrl, forceRefresh = forceRefresh).map { it.value }

    suspend fun fetchCatalogConditional(
        catalogUrl: String = DEFAULT_CATALOG_URL,
        cachedInMemory: CatalogData? = null,
        forceRefresh: Boolean = false,
        expectedSha256: String? = null,
    ): Result<ConditionalFetch<CatalogData>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeUrl = catalogUrl.trim().takeIf { isTrustedTusiUrl(it) }
                ?: throw IOException("拒绝不受信任的图库地址")
            fetchCachedWithEtag(
                cacheFile = catalogCacheFile,
                cachedInMemory = cachedInMemory,
                forceRefresh = forceRefresh,
                loadCached = ::loadCachedCatalog,
                parse = ::parseCatalog,
                validate = { parsed ->
                    if (parsed.items.isEmpty()) throw IOException("云端图库索引为空，请稍后重试")
                },
                expectedSha256 = expectedSha256,
                fetchRemote = { etag -> httpGetConditional(safeUrl, etag) },
            )
        }.onFailure { if (it is CancellationException) throw it }
    }

    fun readLocalDataRev(): String = readCached(dataRevCacheFile)?.trim().orEmpty()

    private fun writeLocalDataRev(rev: String) {
        val clean = rev.trim()
        if (clean.isEmpty()) {
            dataRevCacheFile.delete()
        } else {
            writeAtomic(dataRevCacheFile, clean)
        }
    }

    private fun commitCatalogAndMappingAtomically(
        catalogBody: String?,
        mappingBody: String?,
        catalogEtag: String?,
        mappingEtag: String?,
        clearEtags: Boolean,
        nextRev: String,
    ) {
        val catTemp = catalogBody?.let { SecurityIo.createStagedTempFile(catalogCacheFile, it.toByteArray(StandardCharsets.UTF_8)) }
        val mapTemp = try {
            mappingBody?.let { SecurityIo.createStagedTempFile(mappingCacheFile, it.toByteArray(StandardCharsets.UTF_8)) }
        } catch (t: Throwable) {
            catTemp?.delete()
            throw t
        }
        val catBackup = if (catTemp != null && catalogCacheFile.isFile) {
            runCatching { SecurityIo.createStagedTempFile(catalogCacheFile, catalogCacheFile.readBytes()) }.getOrNull()
        } else {
            null
        }
        var catReplaced = false
        try {
            if (catTemp != null) {
                SecurityIo.atomicReplace(catTemp, catalogCacheFile)
                catReplaced = true
            }
            if (mapTemp != null) {
                SecurityIo.atomicReplace(mapTemp, mappingCacheFile)
            }
            if (clearEtags) {
                etagFileFor(catalogCacheFile).delete()
                etagFileFor(mappingCacheFile).delete()
            } else {
                if (catalogBody != null) writeEtag(catalogCacheFile, catalogEtag)
                if (mappingBody != null) writeEtag(mappingCacheFile, mappingEtag)
            }
            if (nextRev.isNotEmpty()) {
                writeLocalDataRev(nextRev)
            }
        } catch (t: Throwable) {
            if (catReplaced && catBackup != null && catBackup.isFile) {
                runCatching { SecurityIo.atomicReplace(catBackup, catalogCacheFile) }
            }
            throw t
        } finally {
            catTemp?.takeIf { it.exists() }?.delete()
            mapTemp?.takeIf { it.exists() }?.delete()
            catBackup?.takeIf { it.exists() }?.delete()
        }
    }

    suspend fun syncDataBundle(
        index: RemoteIndex?,
        cachedCatalog: CatalogData?,
        cachedMapping: MappingBundle?,
        forceRefresh: Boolean = true,
    ): Result<DataSyncResult> = withContext(Dispatchers.IO) {
        val catalogUrl = (index?.catalogHashedUrl?.ifBlank { index.catalogUrl } ?: DEFAULT_CATALOG_URL).trim()
        val mappingUrl = (index?.mappingHashedUrl?.ifBlank { index.mappingUrl } ?: DEFAULT_MAPPING_URL).trim()
        val expectedCatSha = index?.catalogSha?.trim().orEmpty()
        val expectedMapSha = index?.mappingSha?.trim().orEmpty()
        var pendingCatRaw: Pair<String, String?>? = null
        var pendingMapRaw: Pair<String, String?>? = null
        var committedByFullStage = false

        val result = syncDataBundleInternal(
            index = index,
            cachedCatalog = cachedCatalog,
            cachedMapping = cachedMapping,
            forceRefresh = forceRefresh,
            fetchDeltaText = { deltaUrl ->
                when (val resp = httpGetConditional(deltaUrl, cachedEtag = null)) {
                    is HttpConditionalResponse.Modified -> resp.body
                    HttpConditionalResponse.NotModified -> throw IOException("增量补丁响应异常")
                }
            },
            fetchFullCatalog = { force ->
                runCatching {
                    val safeUrl = catalogUrl.takeIf { isTrustedTusiUrl(it) }
                        ?: throw IOException("拒绝不受信任的图库地址")
                    val fallback = cachedCatalog ?: loadCachedCatalog()
                    if (!force && fallback != null) {
                        ConditionalFetch(fallback, notModified = true)
                    } else {
                        val savedEtag = if (fallback != null) readEtag(catalogCacheFile) else null
                        when (val resp = httpGetConditional(safeUrl, savedEtag)) {
                            HttpConditionalResponse.NotModified -> {
                                if (fallback == null) throw IOException("缓存已失效，请重新同步")
                                if (expectedCatSha.isNotEmpty() && !SecurityIo.matchesExpectedSha(catalogCacheFile, expectedCatSha)) {
                                    throw IOException("图库缓存校验失败，请重试")
                                }
                                ConditionalFetch(fallback, notModified = true)
                            }
                            is HttpConditionalResponse.Modified -> {
                                if (expectedCatSha.isNotEmpty() && !SecurityIo.matchesExpectedSha(resp.body.toByteArray(StandardCharsets.UTF_8), expectedCatSha)) {
                                    throw IOException("图库 SHA-256 校验失败")
                                }
                                val parsed = parseCatalog(resp.body)
                                if (parsed.items.isEmpty()) throw IOException("云端图库索引为空，请稍后重试")
                                pendingCatRaw = resp.body to resp.etag
                                ConditionalFetch(parsed, notModified = false)
                            }
                        }
                    }
                }.onFailure { if (it is CancellationException) throw it }
            },
            fetchFullMapping = { force ->
                runCatching {
                    val safeUrl = mappingUrl.takeIf { isTrustedTusiUrl(it) }
                        ?: throw IOException("拒绝不受信任的映射地址")
                    val fallback = cachedMapping ?: loadCachedMapping()
                    if (!force && fallback != null) {
                        ConditionalFetch(fallback, notModified = true)
                    } else {
                        val savedEtag = if (fallback != null) readEtag(mappingCacheFile) else null
                        when (val resp = httpGetConditional(safeUrl, savedEtag)) {
                            HttpConditionalResponse.NotModified -> {
                                if (fallback == null) throw IOException("缓存已失效，请重新同步")
                                if (expectedMapSha.isNotEmpty() && !SecurityIo.matchesExpectedSha(mappingCacheFile, expectedMapSha)) {
                                    throw IOException("映射缓存校验失败，请重试")
                                }
                                ConditionalFetch(fallback, notModified = true)
                            }
                            is HttpConditionalResponse.Modified -> {
                                if (expectedMapSha.isNotEmpty() && !SecurityIo.matchesExpectedSha(resp.body.toByteArray(StandardCharsets.UTF_8), expectedMapSha)) {
                                    throw IOException("映射 SHA-256 校验失败")
                                }
                                val parsed = parseMappingBundle(resp.body)
                                if (parsed.componentToDrawable.isEmpty()) throw IOException("云端入口映射表为空，请稍后重试")
                                pendingMapRaw = resp.body to resp.etag
                                ConditionalFetch(parsed, notModified = false)
                            }
                        }
                    }
                }.onFailure { if (it is CancellationException) throw it }
            },
            commitFull = { remoteRev ->
                committedByFullStage = true
                commitCatalogAndMappingAtomically(
                    catalogBody = pendingCatRaw?.first,
                    mappingBody = pendingMapRaw?.first,
                    catalogEtag = pendingCatRaw?.second,
                    mappingEtag = pendingMapRaw?.second,
                    clearEtags = false,
                    nextRev = remoteRev,
                )
            },
        )
        if (result.isFailure && !committedByFullStage) {
            pendingCatRaw = null
            pendingMapRaw = null
        }
        result.onFailure { if (it is CancellationException) throw it }
    }

    internal suspend fun syncDataBundleInternal(
        index: RemoteIndex?,
        cachedCatalog: CatalogData?,
        cachedMapping: MappingBundle?,
        forceRefresh: Boolean,
        fetchDeltaText: (String) -> String,
        fetchFullCatalog: suspend (Boolean) -> Result<ConditionalFetch<CatalogData>>,
        fetchFullMapping: suspend (Boolean) -> Result<ConditionalFetch<MappingBundle>>,
        commitFull: ((remoteRev: String) -> Unit)? = null,
    ): Result<DataSyncResult> = runCatching {
        val baseCatalog = cachedCatalog ?: loadCachedCatalog()
        val baseMapping = cachedMapping ?: loadCachedMapping()
        val remoteRev = index?.dataRev?.trim().orEmpty()
        val localRev = readLocalDataRev()

        // 1. Zero-request cache hit when index.dataRev matches local revision.
        if (
            remoteRev.isNotEmpty() &&
            localRev == remoteRev &&
            baseCatalog != null &&
            baseMapping != null &&
            catalogCacheFile.isFile &&
            catalogCacheFile.length() > 2L &&
            mappingCacheFile.isFile &&
            mappingCacheFile.length() > 2L
        ) {
            return@runCatching DataSyncResult(
                catalog = baseCatalog,
                mapping = baseMapping,
                notModified = true,
                mode = SyncMode.CACHE_HIT,
            )
        }

        // 2. Try single-hop delta patch when local revision is covered by server manifest.
        val deltaUrl = if (
            remoteRev.isNotEmpty() &&
            localRev.isNotEmpty() &&
            baseCatalog != null &&
            baseMapping != null
        ) {
            index?.deltas?.get(localRev)?.trim()?.takeIf { isTrustedTusiUrl(it) }
        } else {
            null
        }
        if (deltaUrl != null && baseCatalog != null && baseMapping != null) {
            val appliedRes = runCatching {
                val deltaText = fetchDeltaText(deltaUrl)
                val patch = parseDataDelta(deltaText)
                if (patch.schemaVersion != SUPPORTED_SCHEMA_VERSION || patch.mapping.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                    throw IOException("增量补丁版本不支持")
                }
                if (patch.fromRev != localRev || patch.toRev != remoteRev) {
                    throw IOException("增量补丁版本不匹配")
                }
                val (nextCatalog, nextMapping) = applyDelta(baseCatalog, baseMapping, patch)
                if (nextCatalog.items.isEmpty() || nextCatalog.packs.isEmpty()) {
                    throw IOException("增量补丁图库结果为空")
                }
                if (nextMapping.componentToDrawable.isEmpty()) {
                    throw IOException("增量补丁映射结果为空")
                }
                commitCatalogAndMappingAtomically(
                    catalogBody = serializeCatalog(nextCatalog),
                    mappingBody = serializeMappingBundle(nextMapping),
                    catalogEtag = null,
                    mappingEtag = null,
                    clearEtags = true,
                    nextRev = remoteRev,
                )
                DataSyncResult(
                    catalog = nextCatalog,
                    mapping = nextMapping,
                    notModified = false,
                    mode = SyncMode.DELTA,
                )
            }
            appliedRes.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            val applied = appliedRes.getOrNull()
            if (applied != null) return@runCatching applied
        }

        // 3. Fallback to immutable full snapshots in parallel.
        if (remoteRev.isNotEmpty() && localRev != remoteRev && commitFull == null) {
            etagFileFor(catalogCacheFile).delete()
            etagFileFor(mappingCacheFile).delete()
        }
        val effectiveForce = forceRefresh || (remoteRev.isNotEmpty() && localRev != remoteRev) || baseCatalog == null || baseMapping == null
        val (catRes, mapRes) = coroutineScope {
            val catDef = async { fetchFullCatalog(effectiveForce) }
            val mapDef = async { fetchFullMapping(effectiveForce) }
            catDef.await() to mapDef.await()
        }
        val catFetch = catRes.getOrElse { throw it }
        val mapFetch = mapRes.getOrElse { throw it }
        if (commitFull != null) {
            commitFull(remoteRev)
        } else if (remoteRev.isNotEmpty()) {
            writeLocalDataRev(remoteRev)
        }
        DataSyncResult(
            catalog = catFetch.value,
            mapping = mapFetch.value,
            notModified = catFetch.notModified && mapFetch.notModified,
            mode = SyncMode.FULL,
        )
    }

    suspend fun fetchMapping(
        mappingUrl: String = DEFAULT_MAPPING_URL,
        forceRefresh: Boolean = false,
    ): Result<MappingBundle> =
        fetchMappingConditional(mappingUrl = mappingUrl, forceRefresh = forceRefresh).map { it.value }

    suspend fun fetchMappingConditional(
        mappingUrl: String = DEFAULT_MAPPING_URL,
        cachedInMemory: MappingBundle? = null,
        forceRefresh: Boolean = false,
        expectedSha256: String? = null,
    ): Result<ConditionalFetch<MappingBundle>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeUrl = mappingUrl.trim().takeIf { isTrustedTusiUrl(it) }
                ?: throw IOException("拒绝不受信任的映射地址")
            fetchCachedWithEtag(
                cacheFile = mappingCacheFile,
                cachedInMemory = cachedInMemory,
                forceRefresh = forceRefresh,
                loadCached = ::loadCachedMapping,
                parse = ::parseMappingBundle,
                validate = { parsed ->
                    if (parsed.componentToDrawable.isEmpty()) throw IOException("云端入口映射表为空，请稍后重试")
                },
                expectedSha256 = expectedSha256,
                fetchRemote = { etag -> httpGetConditional(safeUrl, etag) },
            )
        }.onFailure { if (it is CancellationException) throw it }
    }

    internal fun <T : Any> fetchCachedWithEtag(
        cacheFile: File,
        cachedInMemory: T?,
        forceRefresh: Boolean,
        loadCached: () -> T?,
        parse: (String) -> T,
        validate: (T) -> Unit,
        fetchRemote: (etag: String?) -> HttpConditionalResponse,
        expectedSha256: String? = null,
    ): ConditionalFetch<T> {
        val cleanExpectedSha = expectedSha256?.trim().orEmpty()
        val fallback = cachedInMemory ?: loadCached()
        if (!forceRefresh && fallback != null) {
            return ConditionalFetch(fallback, notModified = true)
        }
        val savedEtag = if (fallback != null) readEtag(cacheFile) else null
        return when (val resp = fetchRemote(savedEtag)) {
            HttpConditionalResponse.NotModified -> {
                if (fallback == null) {
                    throw IOException("缓存已失效，请重新同步")
                }
                if (cleanExpectedSha.isNotEmpty() && !SecurityIo.matchesExpectedSha(cacheFile, cleanExpectedSha)) {
                    throw IOException("缓存校验失败，请重新同步")
                }
                ConditionalFetch(fallback, notModified = true)
            }
            is HttpConditionalResponse.Modified -> {
                if (cleanExpectedSha.isNotEmpty() && !SecurityIo.matchesExpectedSha(resp.body.toByteArray(StandardCharsets.UTF_8), cleanExpectedSha)) {
                    throw IOException("响应 SHA-256 校验失败")
                }
                val parsed = parse(resp.body)
                validate(parsed)
                writeAtomic(cacheFile, resp.body)
                writeEtag(cacheFile, resp.etag)
                ConditionalFetch(parsed, notModified = false)
            }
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
                        if (pkg == customPkg || pkg.startsWith("$customPkg.")) continue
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
                if (pkg == customPkg || pkg.startsWith("$customPkg.")) continue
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

        val collator = Collator.getInstance(Locale.CHINA).apply {
            strength = Collator.SECONDARY
        }
        map.values.sortedWith(
            compareBy<InstalledAppEntry, String>(collator) { it.label }
                .thenBy { it.flatComponent },
        )
    }

    private fun readCached(file: File): String? {
        if (!file.isFile || file.length() <= 2L) return null
        return runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull()
    }

    private fun etagFileFor(cacheFile: File): File = File(cacheFile.parentFile, "${cacheFile.name}.etag")

    private fun readEtag(cacheFile: File): String? =
        readCached(etagFileFor(cacheFile))?.trim()?.takeIf { it.isNotEmpty() }

    private fun writeEtag(cacheFile: File, etag: String?) {
        val file = etagFileFor(cacheFile)
        val clean = etag?.trim().orEmpty()
        if (clean.isEmpty()) {
            file.delete()
        } else {
            writeAtomic(file, clean)
        }
    }

    private fun writeAtomic(dest: File, content: String) {
        SecurityIo.writeAtomicText(dest, content)
    }

    suspend fun fetchLatestArtifact(appId: String): RemoteArtifactInfo? = withContext(Dispatchers.IO) {
        val cleanId = appId.trim()
        if (!SecurityIo.isSafeIdentifier(cleanId)) return@withContext null
        val endpoints = listOf(
            "https://download.tusi.cc/apps/$cleanId/android/latest.json",
            "https://tusi.cc/apps/$cleanId/android/latest.json",
        )
        for (url in endpoints) {
            val resp = runCatching { httpGetConditional(url, cachedEtag = null) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            if (resp is HttpConditionalResponse.Modified) {
                parseSingleLatestManifest(resp.body)?.let { return@withContext it }
            }
        }
        null
    }

    private fun httpGetConditional(urlStr: String, cachedEtag: String?): HttpConditionalResponse {
        val headers = if (!cachedEtag.isNullOrBlank()) mapOf("If-None-Match" to cachedEtag) else emptyMap()
        SecurityIo.openHttpsWithRedirects(
            startUrl = urlStr,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
            accept = "application/json",
            userAgent = "ToastIconAssistant/1.0",
            allowedHost = SecurityIo::isTrustedTusiHost,
            extraHeaders = headers,
            allowNotModified = true,
        ).use { resp ->
            if (resp.code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                return HttpConditionalResponse.NotModified
            }
            if (resp.contentLength > MAX_JSON_BYTES.toLong()) {
                throw IOException("响应内容超出大小上限")
            }
            val stream = resp.inputStream ?: throw IOException("响应内容为空")
            val body = String(SecurityIo.readBytesLimited(stream, MAX_JSON_BYTES), StandardCharsets.UTF_8)
            return HttpConditionalResponse.Modified(body, resp.etag)
        }
    }
}
