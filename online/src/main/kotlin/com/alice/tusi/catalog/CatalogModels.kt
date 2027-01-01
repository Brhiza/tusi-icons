package com.alice.tusi.catalog

data class MirrorSource(
    val name: String,
    val prefix: String,
)

data class RemoteArtifactInfo(
    val id: String,
    val name: String,
    val packageName: String,
    val description: String,
    val iconUrl: String,
    val version: String,
    val versionCode: Long,
    val fileName: String,
    val apkSize: Long,
    val sha256: String,
    val apkUrl: String,
    val checksumUrl: String,
    val fallbackUrl: String,
    val releaseUrl: String,
    val releaseNotes: String,
    val date: String,
    val styleId: String = "",
    val shortName: String = "",
    val showcaseUrl: String = "",
    val downloadPageUrl: String = "",
)

data class RemoteIndex(
    val schemaVersion: Int,
    val generatedAt: String,
    val mirrors: List<MirrorSource>,
    val catalogUrl: String,
    val mappingUrl: String,
    val imageBaseUrl: String,
    val assistant: RemoteArtifactInfo?,
    val packs: List<RemoteArtifactInfo>,
    val tusiApp: RemoteArtifactInfo? = null,
    val dataRev: String = "",
    val catalogSha: String = "",
    val mappingSha: String = "",
    val catalogHashedUrl: String = "",
    val mappingHashedUrl: String = "",
    val deltas: Map<String, String> = emptyMap(),
)

data class CatalogDelta(
    val packs: List<CatalogPackMeta>,
    val seriesGroups: List<SeriesGroupMeta>,
    val categories: List<Pair<String, Int>>,
    val upsertItems: List<CatalogItem>,
    val removeItemIds: List<String>,
)

data class MappingDelta(
    val schemaVersion: Int,
    val upsertComponents: List<Pair<String, String>>,
    val removeComponents: List<String>,
    val upsertPackages: List<Pair<String, String>>,
    val removePackages: List<String>,
    val upsertAliases: Map<String, String>,
    val removeAliases: List<String>,
    val upsertRegions: List<RegionSeriesRule>,
    val removeRegions: List<String>,
    val upsertBrandColors: Map<String, String>,
    val removeBrandColors: List<String>,
)

data class DataDeltaPatch(
    val schemaVersion: Int,
    val fromRev: String,
    val toRev: String,
    val updatedAt: String,
    val catalog: CatalogDelta,
    val mapping: MappingDelta,
)

enum class SyncMode {
    CACHE_HIT,
    DELTA,
    FULL,
}

data class DataSyncResult(
    val catalog: CatalogData,
    val mapping: MappingBundle,
    val notModified: Boolean,
    val mode: SyncMode,
)

data class CatalogPackMeta(
    val id: String, // public styleId (e.g., "crystal")
    val name: String,
    val shortName: String,
    val mode: String, // "full" | "on_demand"
    val mainCount: Int,
    val seriesCount: Int,
    val expectedSeriesCount: Int,
    val version: String,
    val downloadUrl: String,
    val hasSeries: Boolean,
    val isGlass: Boolean,
    val isFangwu: Boolean,
    val needsDarkBg: Boolean,
    val bitIndex: Int,
)

data class SeriesGroupMeta(
    val id: String,
    val name: String,
    val count: Int,
)

data class CatalogSeriesRef(
    val groupId: String,
    val groupName: String,
    val stem: String,
    val mask: Int,
)

data class CatalogItem(
    val id: String,
    val name: String,
    val category: String,
    val packages: List<String>,
    val tier: String,
    val aliases: List<String>,
    val mainMask: Int,
    val series: CatalogSeriesRef?,
    val updatedAtSec: Long,
) {
    fun hasMainIn(packBitIndex: Int): Boolean =
        packBitIndex in 0..30 && ((mainMask ushr packBitIndex) and 1) == 1

    fun hasSeriesIn(packBitIndex: Int): Boolean =
        series != null && packBitIndex in 0..30 && ((series.mask ushr packBitIndex) and 1) == 1

    val isGeneric: Boolean get() = id.startsWith("generic_")
}

data class CatalogData(
    val updatedAt: String,
    val packs: List<CatalogPackMeta>,
    val seriesGroups: List<SeriesGroupMeta>,
    val categories: List<Pair<String, Int>>,
    val items: List<CatalogItem>,
) {
    val packById: Map<String, CatalogPackMeta> = packs.associateBy { it.id }
    val itemById: Map<String, CatalogItem> = items.associateBy { it.id }
    val genericItems: List<CatalogItem> = items.filter { it.isGeneric }

    fun packBitIndex(styleId: String): Int =
        packById[normalizeStyleId(styleId)]?.bitIndex ?: -1
}

data class RegionSeriesRule(
    val packageName: String,
    val baseDrawableId: String,
    val badge: String,
    val displayName: String,
)

data class MappingBundle(
    val schemaVersion: Int,
    val updatedAt: String,
    val componentToDrawable: Map<String, String>,
    val packageToDrawable: Map<String, String>,
    val aliases: Map<String, String>,
    val regionByPackage: Map<String, RegionSeriesRule>,
    val brandColors: Map<String, String>,
) {
    fun resolveDrawable(flatComponent: String, packageName: String): String? {
        val raw = componentToDrawable[flatComponent]
            ?: packageToDrawable[packageName]
            ?: if (packageName == "com.alice.tusi") "toast_self" else return null
        return aliases[raw] ?: raw
    }

    fun resolveBaseDrawable(drawableId: String): String =
        aliases[drawableId] ?: drawableId
}

data class InstalledAppEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
    val appCategory: Int = -1,
) {
    val flatComponent: String get() = "$packageName/$activityName"
}

data class PackCoverageStats(
    val styleId: String,
    val adaptedCount: Int,
    val totalApps: Int,
    val percent: Int,
)

val STYLE_CREATION_ORDER = listOf(
    "toast", "sugar", "voxel", "light", "fangwu", "glass",
    "liuli", "crystal", "ios6", "kcute", "dotmatrix", "sketch", "sticker",
    "line", "spatial", "minimal", "plush", "blackgold", "origami",
    "win95", "mac84", "braun", "clearvoxel", "push", "nook", "doodle", "irasutoya",
)

fun styleOrderIndex(styleId: String): Int {
    val norm = normalizeStyleId(styleId)
    val idx = STYLE_CREATION_ORDER.indexOf(norm)
    if (idx >= 0) return idx
    val rawIdx = STYLE_CREATION_ORDER.indexOf(styleId.lowercase())
    return if (rawIdx >= 0) rawIdx else Int.MAX_VALUE
}

/**
 * Normalizes internal branch/package identifiers (e.g., "ios6") to public CDN style IDs ("crystal").
 */
fun normalizeStyleId(rawStyleId: String): String = when (rawStyleId.lowercase()) {
    "ios6" -> "crystal"
    else -> rawStyleId.lowercase()
}

/**
 * Maps public styleId back to the Android package name of the official icon pack APK.
 */
fun officialPackageForStyle(styleId: String): String = when (normalizeStyleId(styleId)) {
    "toast" -> "com.alice.toast"
    "crystal", "ios6" -> "com.alice.toast.ios6"
    else -> "com.alice.toast.${normalizeStyleId(styleId)}"
}
