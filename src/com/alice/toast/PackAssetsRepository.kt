package com.alice.toast

import android.content.Context
import iconkit.PackMapping
import java.io.IOException
import java.util.Collections
import java.util.regex.Pattern

/**
 * Process-wide singleton repository caching parsed asset tables (catalog, aliases,
 * launcher-labels, search-aliases, no-launcher, series, region-series, official tables).
 * Avoids repeated cold-start asset I/O and duplicate parsing across UI and app matching.
 */
class PackAssetsRepository private constructor() {
    class Snapshot(
        catalogLines: List<String>,
        officialVariantLines: List<String>,
        aliasToBase: Map<String, String>,
        searchAliases: Map<String, String>,
        noLauncherNotes: Map<String, String>,
        originalRefs: Map<String, String>,
        catalogRows: List<Array<String>>,
        aliasRows: List<Array<String>>,
        officialPreferredRows: List<Array<String>>,
        launcherLabelRows: List<Array<String>>,
        @JvmField val seriesIcons: SeriesIcons,
        @JvmField val regionSeries: RegionSeries,
        @JvmField val rawAppFilter: PackMapping.RawAppFilter,
        coreTiers: Map<String, String> = emptyMap(),
    ) {
        @JvmField val catalogLines: List<String> = Collections.unmodifiableList(catalogLines)
        @JvmField val officialVariantLines: List<String> = Collections.unmodifiableList(officialVariantLines)
        @JvmField val aliasToBase: Map<String, String> = Collections.unmodifiableMap(aliasToBase)
        @JvmField val searchAliases: Map<String, String> = Collections.unmodifiableMap(searchAliases)
        @JvmField val noLauncherNotes: Map<String, String> = Collections.unmodifiableMap(noLauncherNotes)
        @JvmField val originalRefs: Map<String, String> = Collections.unmodifiableMap(originalRefs)
        @JvmField val catalogRows: List<Array<String>> = Collections.unmodifiableList(catalogRows)
        @JvmField val aliasRows: List<Array<String>> = Collections.unmodifiableList(aliasRows)
        @JvmField val officialPreferredRows: List<Array<String>> = Collections.unmodifiableList(officialPreferredRows)
        @JvmField val launcherLabelRows: List<Array<String>> = Collections.unmodifiableList(launcherLabelRows)
        @JvmField val coreTiers: Map<String, String> = Collections.unmodifiableMap(coreTiers)

        fun populateLabels(labels: PackMapping.Labels) {
            for (row in catalogRows) labels.readRow(row)
            for (row in aliasRows) labels.readRow(row)
            if (OfflineProduct.SMARTISAN) {
                for (row in officialPreferredRows) labels.readRow(row)
            }
        }
    }

    companion object {
        private val TAB = Pattern.compile("\t")

        @Volatile
        private var snapshot: Snapshot? = null

        @JvmStatic
        @Throws(IOException::class)
        fun load(context: Context): Snapshot {
            snapshot?.let { return it }
            synchronized(PackAssetsRepository::class.java) {
                snapshot?.let { return it }
                val app = context.applicationContext ?: context
                return readFromAssets(app).also { snapshot = it }
            }
        }

        @Throws(IOException::class)
        private fun readFromAssets(ctx: Context): Snapshot {
            val assets = ctx.assets
            val catalogLines = ArrayList<String>(4096)
            val catalogRows = ArrayList<Array<String>>(4096)
            val originalRefs = HashMap<String, String>()
            assets.open("catalog.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty()) continue
                    catalogLines.add(line)
                    val row = TAB.split(line, -1)
                    catalogRows.add(row)
                    if (OfflineProduct.SMARTISAN && row.size >= 5 && row[4].isNotEmpty()) {
                        originalRefs[row[0]] = row[4]
                    }
                }
            }

            val aliasRows = ArrayList<Array<String>>()
            val aliasToBase = HashMap<String, String>()
            try {
                assets.open("aliases.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty()) continue
                        val row = TAB.split(line, -1)
                        aliasRows.add(row)
                        if (row.size >= 2 && row[0].isNotEmpty() && row[1].isNotEmpty()) {
                            aliasToBase[row[0]] = row[1]
                        }
                        if (OfflineProduct.SMARTISAN && row.size >= 3 && row[2].isNotEmpty()) {
                            originalRefs[row[0]] = row[2]
                        }
                    }
                }
            } catch (_: IOException) {
            }

            val officialVariantLines = ArrayList<String>()
            val officialPreferredRows = ArrayList<Array<String>>()
            if (OfflineProduct.SMARTISAN) {
                try {
                    assets.open("official-variants.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                        for (line in lines) if (line.isNotEmpty()) officialVariantLines.add(line)
                    }
                } catch (_: IOException) {
                }
                try {
                    assets.open("official-preferred.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                        for (line in lines) {
                            if (line.isEmpty()) continue
                            val row = TAB.split(line, -1)
                            officialPreferredRows.add(row)
                            if (row.size >= 2 && row[1].isNotEmpty()) {
                                originalRefs[row[0]] = row[1]
                            }
                        }
                    }
                } catch (_: IOException) {
                }
            }

            val searchAliases = HashMap<String, String>()
            try {
                assets.open("search-aliases.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty()) continue
                        val row = TAB.split(line, 2)
                        if (row.size == 2) searchAliases[row[0]] = row[1]
                    }
                }
            } catch (_: IOException) {
            }

            val noLauncherNotes = LinkedHashMap<String, String>()
            try {
                assets.open("no-launcher.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty()) continue
                        val row = TAB.split(line)
                        if (row.size >= 4) noLauncherNotes[row[0]] = "${row[1]} ${row[2]} · ${row[3]}"
                    }
                }
            } catch (_: IOException) {
            }

            val launcherLabelRows = ArrayList<Array<String>>()
            try {
                assets.open("launcher-labels.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) if (line.isNotEmpty()) launcherLabelRows.add(TAB.split(line, -1))
                }
            } catch (_: IOException) {
            }

            var seriesIcons = SeriesIcons.EMPTY
            try {
                assets.open(SeriesIcons.ASSET_NAME).use { input -> seriesIcons = SeriesIcons.parse(input) }
            } catch (_: IOException) {
            }

            var regionSeries = RegionSeries.EMPTY
            try {
                assets.open(RegionSeries.ASSET_NAME).use { input -> regionSeries = RegionSeries.parse(input) }
            } catch (_: IOException) {
            }

            val coreTiers = HashMap<String, String>()
            try {
                assets.open("core-apps.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        val trimmed = line.trim()
                        if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                        val row = TAB.split(trimmed, -1)
                        if (row.size >= 2) {
                            val id = row[0].trim()
                            val tier = row[1].trim()
                            if (id.isNotEmpty() && (tier == "T1" || tier == "T2")) {
                                coreTiers[id] = tier
                            }
                        }
                    }
                }
            } catch (_: IOException) {
            }

            val rawAppFilter = try {
                assets.open("appfilter.xml").use { input -> PackMapping.parse(input) }
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("图标包映射表解析失败，请重新安装完整图标包", e)
            }

            return Snapshot(catalogLines, officialVariantLines, aliasToBase, searchAliases,
                noLauncherNotes, originalRefs, catalogRows, aliasRows, officialPreferredRows,
                launcherLabelRows, seriesIcons, regionSeries, rawAppFilter, coreTiers)
        }
    }
}
