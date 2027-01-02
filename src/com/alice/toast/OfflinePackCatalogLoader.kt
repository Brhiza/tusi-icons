package com.alice.toast

import android.content.Context
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.CatalogItem
import com.alice.tusi.catalog.CatalogPackMeta
import com.alice.tusi.catalog.CatalogSeriesRef
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.RegionSeriesRule
import com.alice.tusi.catalog.SeriesGroupMeta
import com.alice.tusi.catalog.normalizeStyleId

/**
 * Adapts the single bundled offline icon pack's `PackAssetsRepository` tables
 * into the canonical `CatalogData` + `MappingBundle` consumed by the shared UI & engine.
 */
internal object OfflinePackCatalogLoader {
    @Volatile
    private var cached: Pair<CatalogData, MappingBundle>? = null

    fun load(context: Context): Pair<CatalogData, MappingBundle> {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            return build(context.applicationContext ?: context).also { cached = it }
        }
    }

    private fun build(ctx: Context): Pair<CatalogData, MappingBundle> {
        Product.configureOffline(OfflineProduct.STYLE, OfflineProduct.BACKDROP, OfflineProduct.SMARTISAN)
        val snap = PackAssetsRepository.load(ctx)
        val styleId = normalizeStyleId(OfflineProduct.STYLE)
        val seriesByAppId = HashMap<String, SeriesIcons.Entry>()
        for (entry in snap.seriesIcons.entries()) {
            seriesByAppId.putIfAbsent(entry.iconId, entry)
        }

        val items = ArrayList<CatalogItem>(snap.catalogRows.size)
        val catCounts = LinkedHashMap<String, Int>()
        for (row in snap.catalogRows) {
            val id = row.getOrNull(0)?.trim().orEmpty()
            if (id.isEmpty()) continue
            val name = row.getOrNull(1)?.trim().orEmpty().ifEmpty { id }
            val category = row.getOrNull(2)?.trim().orEmpty().ifEmpty { "其他" }
            val pkgs = row.getOrNull(3)?.trim().orEmpty()
                .split(' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val aliasText = snap.searchAliases[id].orEmpty()
            val aliases = if (aliasText.isEmpty()) {
                emptyList()
            } else {
                aliasText.split(' ').map { it.trim() }.filter { it.isNotEmpty() }
            }
            val sEntry = seriesByAppId[id]
            val seriesRef = sEntry?.let {
                CatalogSeriesRef(
                    groupId = it.seriesId,
                    groupName = it.seriesName.ifEmpty { it.seriesId },
                    stem = it.targetId,
                    mask = 1,
                )
            }
            val tier = if (snap.coreTiers.isNotEmpty()) {
                snap.coreTiers[id].orEmpty()
            } else {
                when {
                    items.size < 200 -> "T1"
                    items.size < 600 -> "T2"
                    else -> "T3"
                }
            }
            items.add(
                CatalogItem(
                    id = id,
                    name = name,
                    category = category,
                    packages = pkgs,
                    tier = tier,
                    aliases = aliases,
                    mainMask = 1,
                    series = seriesRef,
                    updatedAtSec = 0L,
                ),
            )
            catCounts[category] = (catCounts[category] ?: 0) + 1
        }

        val seriesGroups = snap.seriesIcons.groups().map { g ->
            SeriesGroupMeta(id = g.id, name = g.name, count = g.count)
        }
        val categories = catCounts.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }

        val packMeta = CatalogPackMeta(
            id = styleId,
            name = OfflineProduct.NAME,
            shortName = OfflineProduct.NAME.removePrefix("吐司").ifEmpty { OfflineProduct.NAME },
            mode = "full",
            mainCount = items.size,
            seriesCount = snap.seriesIcons.entries().size,
            expectedSeriesCount = snap.seriesIcons.entries().size,
            version = "",
            downloadUrl = "",
            hasSeries = !snap.seriesIcons.isEmpty,
            isGlass = OfflineProduct.BACKDROP,
            isFangwu = styleId == "fangwu",
            needsDarkBg = styleId == "line" || styleId == "minimal" || styleId == "dotmatrix",
            bitIndex = 0,
        )

        val catalog = CatalogData(
            updatedAt = "",
            packs = listOf(packMeta),
            seriesGroups = seriesGroups,
            categories = categories,
            items = items,
        )

        val brandColors = LinkedHashMap<String, String>()
        runCatching {
            ctx.assets.open(BrandColorTable.ASSET_NAME).bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val tab = line.indexOf('\t')
                    if (tab <= 0) continue
                    val id = line.substring(0, tab).trim()
                    val hex = line.substring(tab + 1).trim()
                    if (id.isNotEmpty() && hex.startsWith("#")) {
                        brandColors[id] = hex
                    }
                }
            }
        }

        val regionByPkg = LinkedHashMap<String, RegionSeriesRule>()
        for (entry in snap.regionSeries.entries()) {
            regionByPkg[entry.packageName] = RegionSeriesRule(
                packageName = entry.packageName,
                baseDrawableId = entry.iconId,
                badge = entry.badge,
                displayName = entry.label,
            )
        }

        val rawItems = snap.rawAppFilter.itemsMap()
        val rawCalendars = snap.rawAppFilter.calendarsMap()
        val componentToDrawable = LinkedHashMap<String, String>(rawItems.size + rawCalendars.size)
        for ((rawComp, drawable) in rawItems) {
            val flat = if (rawComp.startsWith("ComponentInfo{") && rawComp.endsWith("}")) {
                rawComp.substring(14, rawComp.length - 1)
            } else {
                rawComp
            }
            if (flat.isNotEmpty() && drawable.isNotEmpty()) {
                componentToDrawable[flat] = drawable
            }
        }
        for ((rawComp, prefix) in rawCalendars) {
            val flat = if (rawComp.startsWith("ComponentInfo{") && rawComp.endsWith("}")) {
                rawComp.substring(14, rawComp.length - 1)
            } else {
                rawComp
            }
            if (flat.isNotEmpty() && prefix.isNotEmpty()) {
                componentToDrawable.putIfAbsent(flat, "${prefix}1")
            }
        }

        val packageToDrawable = LinkedHashMap<String, String>(snap.rawAppFilter.packagesMap())
        val pkgCandidate = HashMap<String, String>()
        for ((flat, drawable) in componentToDrawable) {
            val pkg = flat.substringBefore('/', "")
            if (pkg.isEmpty()) continue
            val base = snap.aliasToBase[drawable] ?: drawable
            val prev = pkgCandidate[pkg]
            if (prev == null) {
                pkgCandidate[pkg] = base
            } else if (prev != base) {
                pkgCandidate[pkg] = ""
            }
        }
        for ((pkg, base) in pkgCandidate) {
            if (base.isNotEmpty()) {
                packageToDrawable.putIfAbsent(pkg, base)
            }
        }
        packageToDrawable.putIfAbsent(ctx.packageName, "toast_self")

        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "",
            componentToDrawable = componentToDrawable,
            packageToDrawable = packageToDrawable,
            aliases = snap.aliasToBase,
            regionByPackage = regionByPkg,
            brandColors = brandColors,
        )

        return catalog to mapping
    }
}
