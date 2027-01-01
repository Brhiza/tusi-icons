package com.alice.tusi.catalog

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

data class OriginalIconItem(
    val ref: String,
    val name: String,
    val category: String,
    val defaultTargetId: String?,
)

data class OriginalsPool(
    val defaultByDrawable: Map<String, String>,
    val items: List<OriginalIconItem>,
)

/**
 * Per-style catalog for official classic original icons:
 * - Smartisan originals ("锤子原版") strictly scoped to `toast` & `light`
 * - iOS 6 originals ("iOS 6 原版") strictly scoped to `crystal` / `ios6`
 * All other styles return null per repository rules.
 */
object OriginalsCatalogStore {
    private const val ASSET_SMARTISAN = "originals/smartisan.tsv"
    private const val ASSET_IOS6 = "originals/ios6.tsv"
    private val REF_RE = Regex("^s_[a-f0-9]{32}$")

    @Volatile
    private var appContext: Context? = null
    private val poolCache = ConcurrentHashMap<String, OriginalsPool>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun originalsPoolKeyForStyle(styleId: String): String? = when (normalizeStyleId(styleId)) {
        "toast", "light" -> "toast"
        "crystal" -> "crystal"
        else -> null
    }

    fun originalsLabelForStyle(styleId: String): String? = when (originalsPoolKeyForStyle(styleId)) {
        "toast" -> "锤子原版"
        "crystal" -> "iOS 6 原版"
        else -> null
    }

    fun originalsCopyrightForStyle(styleId: String): String? = when (originalsPoolKeyForStyle(styleId)) {
        "toast" -> "可选锤子原版图标版权归锤子科技所有"
        "crystal" -> "可选 iOS 6 原版图标版权归 Apple Inc. 及各原应用开发者所有"
        else -> null
    }

    fun originalsBranchForStyle(styleId: String): String? = when (originalsPoolKeyForStyle(styleId)) {
        "toast" -> "toast"
        "crystal" -> "ios6"
        else -> null
    }

    fun isValidOriginalRef(ref: String?): Boolean = ref != null && REF_RE.matches(ref)

    fun parseTsv(text: String): OriginalsPool {
        val defaultByDrawable = LinkedHashMap<String, String>()
        val mappedItems = ArrayList<OriginalIconItem>()
        val extraItems = ArrayList<OriginalIconItem>()
        val seenRefs = HashSet<String>()

        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val cols = rawLine.split('\t')
            if (cols.size < 5) return@forEach
            val type = cols[0].trim()
            val id = cols[1].trim()
            val ref = cols[2].trim()
            val name = cols[3].trim()
            val category = cols[4].trim()
            if (!REF_RE.matches(ref)) return@forEach

            if (type == "M") {
                if (id.isNotEmpty() && !defaultByDrawable.containsKey(id)) {
                    defaultByDrawable[id] = ref
                }
                if (seenRefs.add(ref)) {
                    mappedItems.add(
                        OriginalIconItem(
                            ref = ref,
                            name = name.ifEmpty { id.ifEmpty { ref } },
                            category = category,
                            defaultTargetId = id.ifEmpty { null },
                        ),
                    )
                }
            } else if (type == "V") {
                if (seenRefs.add(ref)) {
                    extraItems.add(
                        OriginalIconItem(
                            ref = ref,
                            name = name.ifEmpty { id.ifEmpty { ref } },
                            category = category,
                            defaultTargetId = null,
                        ),
                    )
                }
            }
        }

        return OriginalsPool(
            defaultByDrawable = defaultByDrawable,
            items = mappedItems + extraItems,
        )
    }

    fun poolForStyle(styleId: String): OriginalsPool? {
        val poolKey = originalsPoolKeyForStyle(styleId) ?: return null
        poolCache[poolKey]?.let { return it }
        val ctx = appContext ?: return null
        val assetPath = if (poolKey == "toast") ASSET_SMARTISAN else ASSET_IOS6
        val loaded = runCatching {
            ctx.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { parseTsv(it.readText()) }
        }.getOrNull() ?: return null
        poolCache[poolKey] = loaded
        return loaded
    }

    fun resolveDefaultOriginalRef(
        styleId: String,
        drawableId: String?,
        baseDrawableId: String? = null,
    ): String? {
        val pool = poolForStyle(styleId) ?: return null
        if (!drawableId.isNullOrBlank()) {
            pool.defaultByDrawable[drawableId]?.let { return it }
        }
        if (!baseDrawableId.isNullOrBlank()) {
            pool.defaultByDrawable[baseDrawableId]?.let { return it }
        }
        return null
    }

    fun allOriginalItemsForStyle(styleId: String): List<OriginalIconItem> =
        poolForStyle(styleId)?.items.orEmpty()

    internal fun setTestPool(poolKey: String, pool: OriginalsPool?) {
        if (pool == null) poolCache.remove(poolKey) else poolCache[poolKey] = pool
    }
}
