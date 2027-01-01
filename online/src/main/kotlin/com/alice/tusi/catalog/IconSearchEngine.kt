package com.alice.tusi.catalog

/**
 * Pure Kotlin relevance-ranked search index for catalog icons, generic icons,
 * installed launcher apps, and classic original icons.
 */
data class CrossStyleMatch(
    val item: CatalogItem,
    val fallbackStyleId: String,
    val fallbackStyleShortName: String,
)

data class LibrarySearchResult(
    val inStyle: List<CatalogItem>,
    val otherStyleMatches: List<CrossStyleMatch>,
)

class CatalogSearchIndex internal constructor(
    val catalog: CatalogData,
    private val entries: List<IndexedItem>,
    private val entryById: Map<String, IndexedItem>,
    private val orderedPacks: List<CatalogPackMeta>,
) {
    internal data class IndexedItem(
        val item: CatalogItem,
        val orderIndex: Int,
        val normName: String,
        val compactName: String,
        val namePinyin: String,
        val normId: String,
        val normCategory: String,
        val normAliases: List<String>,
        val compactAliases: List<String>,
        val aliasPinyins: List<String>,
        val normPackages: List<String>,
        val fullBlob: String,
    )

    internal fun indexedById(id: String): IndexedItem? = entryById[id]

    fun searchLibrary(
        query: String,
        chosenBit: Int,
        preferredFallbackStyleId: String = "toast",
        maxOtherStyle: Int = 60,
    ): LibrarySearchResult {
        val parsed = IconSearchEngine.parseQuery(query)
        if (parsed == null) {
            val all = if (chosenBit >= 0) {
                catalog.items.filter { it.hasMainIn(chosenBit) }
            } else {
                emptyList()
            }
            return LibrarySearchResult(inStyle = all, otherStyleMatches = emptyList())
        }

        val inStyleHits = ArrayList<ScoredEntry>()
        val otherHits = ArrayList<ScoredEntry>()
        val fallbackOrder = buildFallbackPackOrder(preferredFallbackStyleId)

        for (entry in entries) {
            val score = IconSearchEngine.scoreItem(entry, parsed)
            if (score == Int.MAX_VALUE) continue
            if (chosenBit >= 0 && entry.item.hasMainIn(chosenBit)) {
                inStyleHits.add(ScoredEntry(entry, score))
            } else {
                val fallbackPack = fallbackOrder.firstOrNull { p ->
                    p.bitIndex != chosenBit && entry.item.hasMainIn(p.bitIndex)
                }
                if (fallbackPack != null) {
                    otherHits.add(ScoredEntry(entry, score, fallbackPack))
                }
            }
        }

        val comparator = compareBy<ScoredEntry>({ it.score }, { it.entry.normName.length }, { it.entry.orderIndex })
        inStyleHits.sortWith(comparator)
        otherHits.sortWith(comparator)

        return LibrarySearchResult(
            inStyle = inStyleHits.map { it.entry.item },
            otherStyleMatches = otherHits.take(maxOtherStyle).map {
                val pack = it.fallbackPack!!
                CrossStyleMatch(
                    item = it.entry.item,
                    fallbackStyleId = pack.id,
                    fallbackStyleShortName = pack.shortName,
                )
            },
        )
    }

    fun searchGeneric(query: String, targetBit: Int): List<CatalogItem> {
        val parsed = IconSearchEngine.parseQuery(query)
        if (parsed == null) {
            return catalog.genericItems.filter { targetBit < 0 || it.hasMainIn(targetBit) }
        }
        val hits = ArrayList<ScoredEntry>()
        for (entry in entries) {
            if (!entry.item.isGeneric) continue
            if (targetBit >= 0 && !entry.item.hasMainIn(targetBit)) continue
            val score = IconSearchEngine.scoreItem(entry, parsed)
            if (score != Int.MAX_VALUE) {
                hits.add(ScoredEntry(entry, score))
            }
        }
        hits.sortWith(compareBy({ it.score }, { it.entry.normName.length }, { it.entry.orderIndex }))
        return hits.map { it.entry.item }
    }

    private fun buildFallbackPackOrder(preferredStyleId: String): List<CatalogPackMeta> {
        val pref = normalizeStyleId(preferredStyleId)
        return orderedPacks.sortedWith(
            compareBy(
                { if (it.id == pref) 0 else if (it.id == "toast") 1 else 2 },
                { styleOrderIndex(it.id) },
            ),
        )
    }

    private data class ScoredEntry(
        val entry: IndexedItem,
        val score: Int,
        val fallbackPack: CatalogPackMeta? = null,
    )
}

object IconSearchEngine {
    internal data class ParsedQuery(
        val norm: String,
        val compact: String,
        val tokens: List<String>,
        val isAsciiAlnum: Boolean,
    )

    internal fun parseQuery(raw: String): ParsedQuery? {
        val norm = PinyinLite.normalizeText(raw)
        if (norm.isEmpty()) return null
        val compact = PinyinLite.compactText(norm)
        val tokens = norm.split(' ').filter { it.isNotEmpty() }
        val isAsciiAlnum = PinyinLite.isAsciiAlnum(compact)
        return ParsedQuery(
            norm = norm,
            compact = compact,
            tokens = tokens,
            isAsciiAlnum = isAsciiAlnum,
        )
    }

    fun buildIndex(catalog: CatalogData): CatalogSearchIndex {
        val entries = ArrayList<CatalogSearchIndex.IndexedItem>(catalog.items.size)
        val byId = HashMap<String, CatalogSearchIndex.IndexedItem>(catalog.items.size * 2)
        for ((idx, item) in catalog.items.withIndex()) {
            val normName = PinyinLite.normalizeText(item.name)
            val compactName = PinyinLite.compactText(normName)
            val namePinyin = PinyinLite.pinyinInitials(normName)
            val normId = PinyinLite.normalizeText(item.id)
            val normCat = PinyinLite.normalizeText(item.category)
            val normAliases = item.aliases.map { PinyinLite.normalizeText(it) }.filter { it.isNotEmpty() }
            val compactAliases = normAliases.map { PinyinLite.compactText(it) }
            val aliasPinyins = normAliases.map { PinyinLite.pinyinInitials(it) }.filter { it.isNotEmpty() }
            val normPkgs = item.packages.map { PinyinLite.normalizeText(it) }.filter { it.isNotEmpty() }
            val fullBlob = buildString {
                append(normName).append(' ')
                append(compactName).append(' ')
                append(namePinyin).append(' ')
                append(normId).append(' ')
                append(normCat).append(' ')
                for (a in normAliases) append(a).append(' ')
                for (ap in aliasPinyins) append(ap).append(' ')
                for (p in normPkgs) append(p).append(' ')
            }
            val indexed = CatalogSearchIndex.IndexedItem(
                item = item,
                orderIndex = idx,
                normName = normName,
                compactName = compactName,
                namePinyin = namePinyin,
                normId = normId,
                normCategory = normCat,
                normAliases = normAliases,
                compactAliases = compactAliases,
                aliasPinyins = aliasPinyins,
                normPackages = normPkgs,
                fullBlob = fullBlob,
            )
            entries.add(indexed)
            byId[item.id] = indexed
        }
        val orderedPacks = catalog.packs.sortedBy { styleOrderIndex(it.id) }
        return CatalogSearchIndex(
            catalog = catalog,
            entries = entries,
            entryById = byId,
            orderedPacks = orderedPacks,
        )
    }

    internal fun scoreItem(e: CatalogSearchIndex.IndexedItem, q: ParsedQuery): Int {
        val norm = q.norm
        val compact = q.compact
        if (e.normName == norm || (compact.isNotEmpty() && e.compactName == compact) || e.normId == norm) return 0
        if (e.normAliases.any { it == norm } || (compact.isNotEmpty() && e.compactAliases.any { it == compact }) || e.normPackages.any { it == norm }) return 1
        if (e.normName.startsWith(norm) || (compact.isNotEmpty() && e.compactName.startsWith(compact))) return 2
        if (
            e.normAliases.any { it.startsWith(norm) } ||
            (compact.isNotEmpty() && e.compactAliases.any { it.startsWith(compact) }) ||
            (q.isAsciiAlnum && (e.namePinyin == compact || e.aliasPinyins.any { it == compact }))
        ) {
            return 3
        }
        if (q.isAsciiAlnum && (e.namePinyin.startsWith(compact) || e.aliasPinyins.any { it.startsWith(compact) })) return 4
        if (e.normName.contains(norm) || (compact.isNotEmpty() && e.compactName.contains(compact))) return 5
        if (e.normAliases.any { it.contains(norm) } || (compact.isNotEmpty() && e.compactAliases.any { it.contains(compact) })) return 6
        if (q.isAsciiAlnum && compact.length >= 2 && (e.namePinyin.contains(compact) || e.aliasPinyins.any { it.contains(compact) })) return 7
        if (e.normPackages.any { it.contains(norm) } || e.normId.contains(norm)) return 8
        if (e.normCategory.contains(norm)) return 9
        if (q.tokens.size > 1 && q.tokens.all { tok ->
                e.fullBlob.contains(tok) || PinyinLite.compactText(tok).let { ct -> ct.isNotEmpty() && e.fullBlob.contains(ct) }
            }
        ) {
            return 10
        }
        return Int.MAX_VALUE
    }

    fun searchInstalledApps(
        apps: List<InstalledAppEntry>,
        query: String,
        catalog: CatalogData?,
        mapping: MappingBundle?,
        searchIndex: CatalogSearchIndex? = null,
    ): List<InstalledAppEntry> {
        val parsed = parseQuery(query) ?: return apps
        val scored = ArrayList<Triple<InstalledAppEntry, Int, Int>>()
        for ((idx, app) in apps.withIndex()) {
            val normLabel = PinyinLite.normalizeText(app.label)
            val compactLabel = PinyinLite.compactText(normLabel)
            val labelPinyin = PinyinLite.pinyinInitials(normLabel)
            val normPkg = PinyinLite.normalizeText(app.packageName)

            var best = when {
                normLabel == parsed.norm || (parsed.compact.isNotEmpty() && compactLabel == parsed.compact) -> 0
                normPkg == parsed.norm -> 1
                normLabel.startsWith(parsed.norm) || (parsed.compact.isNotEmpty() && compactLabel.startsWith(parsed.compact)) -> 2
                parsed.isAsciiAlnum && labelPinyin == parsed.compact -> 3
                parsed.isAsciiAlnum && labelPinyin.startsWith(parsed.compact) -> 4
                normLabel.contains(parsed.norm) || (parsed.compact.isNotEmpty() && compactLabel.contains(parsed.compact)) -> 5
                parsed.isAsciiAlnum && parsed.compact.length >= 2 && labelPinyin.contains(parsed.compact) -> 7
                normPkg.contains(parsed.norm) -> 8
                else -> Int.MAX_VALUE
            }

            // Enrich match via catalog Chinese name, aliases, and pinyin when mapped.
            if (best > 1 && catalog != null && mapping != null) {
                val drawableId = mapping.resolveDrawable(app.flatComponent, app.packageName)
                val catEntry = if (drawableId != null) {
                    val baseId = mapping.resolveBaseDrawable(drawableId)
                    searchIndex?.indexedById(drawableId) ?: searchIndex?.indexedById(baseId)
                } else {
                    null
                }
                if (catEntry != null) {
                    val catScore = scoreItem(catEntry, parsed)
                    if (catScore < best) best = catScore
                } else if (parsed.tokens.size > 1) {
                    val blob = "$normLabel $compactLabel $labelPinyin $normPkg"
                    if (parsed.tokens.all { blob.contains(it) }) best = minOf(best, 10)
                }
            } else if (best == Int.MAX_VALUE && parsed.tokens.size > 1) {
                val blob = "$normLabel $compactLabel $labelPinyin $normPkg"
                if (parsed.tokens.all { blob.contains(it) }) best = 10
            }

            if (best != Int.MAX_VALUE) {
                scored.add(Triple(app, best, idx))
            }
        }
        scored.sortWith(compareBy({ it.second }, { it.first.label.length }, { it.third }))
        return scored.map { it.first }
    }

    fun searchOriginals(
        items: List<OriginalIconItem>,
        query: String,
    ): List<OriginalIconItem> {
        val parsed = parseQuery(query) ?: return items
        val scored = ArrayList<Triple<OriginalIconItem, Int, Int>>()
        for ((idx, item) in items.withIndex()) {
            val normName = PinyinLite.normalizeText(item.name)
            val compactName = PinyinLite.compactText(normName)
            val namePinyin = PinyinLite.pinyinInitials(normName)
            val normCat = PinyinLite.normalizeText(item.category)
            val normRef = PinyinLite.normalizeText(item.ref)
            val score = when {
                normName == parsed.norm || (parsed.compact.isNotEmpty() && compactName == parsed.compact) || normRef == parsed.norm -> 0
                normName.startsWith(parsed.norm) || (parsed.compact.isNotEmpty() && compactName.startsWith(parsed.compact)) -> 2
                parsed.isAsciiAlnum && namePinyin == parsed.compact -> 3
                parsed.isAsciiAlnum && namePinyin.startsWith(parsed.compact) -> 4
                normName.contains(parsed.norm) || (parsed.compact.isNotEmpty() && compactName.contains(parsed.compact)) -> 5
                parsed.isAsciiAlnum && parsed.compact.length >= 2 && namePinyin.contains(parsed.compact) -> 7
                normRef.contains(parsed.norm) -> 8
                normCat.contains(parsed.norm) -> 9
                parsed.tokens.size > 1 -> {
                    val blob = "$normName $compactName $namePinyin $normRef $normCat"
                    if (parsed.tokens.all { blob.contains(it) }) 10 else Int.MAX_VALUE
                }
                else -> Int.MAX_VALUE
            }
            if (score != Int.MAX_VALUE) {
                scored.add(Triple(item, score, idx))
            }
        }
        scored.sortWith(compareBy({ it.second }, { it.first.name.length }, { it.third }))
        return scored.map { it.first }
    }
}
