package com.alice.tusi.studio

import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.CatalogItem
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource

data class AutoAdaptPlan(
    val newOverrides: Map<String, IconOverride>,
    val crossStyleCount: Int,
    val genericMatchCount: Int,
    val remainingUnadaptedCount: Int,
    val shouldEnableMask: Boolean,
) {
    val totalMatched: Int get() = crossStyleCount + genericMatchCount
}

/**
 * Pure Kotlin planner for one-click adaptation of unadapted apps:
 * 1) Cross-style fallback when the primary style lacks an icon that another style already has.
 * 2) Keyword matching against generic icons in the primary style (or fallback toast generics).
 * 3) Auto-enabling the unadapted mask when any apps still lack a match.
 */
object OneClickAdaptEngine {
    private val FALLBACK_STYLE_ORDER = listOf(
        "toast", "sugar", "voxel", "fangwu", "light", "glass", "liuli", "crystal",
    )

    private data class KeywordBucket(
        val appTokens: List<String>,
        val genericTokens: List<String>,
    )

    private val KEYWORD_BUCKETS = listOf(
        KeywordBucket(listOf("银行", "金融", "支付", "钱包", "理财", "基金", "证券", "bank", "pay", "wallet", "finance"), listOf("bank", "wallet", "pay", "finance", "card", "银行", "金融", "支付", "钱包")),
        KeywordBucket(listOf("音乐", "音频", "电台", "听歌", "播客", "music", "audio", "podcast", "radio"), listOf("music", "audio", "headphone", "音乐", "音频", "耳机", "唱片")),
        KeywordBucket(listOf("视频", "影视", "电影", "剧", "直播", "播放", "video", "movie", "player", "cinema", "live"), listOf("video", "movie", "play", "tv", "视频", "影视", "播放")),
        KeywordBucket(listOf("相机", "拍照", "修图", "相册", "摄影", "美图", "滤镜", "camera", "photo", "album", "gallery"), listOf("camera", "photo", "album", "gallery", "相机", "相册", "摄影", "照片")),
        KeywordBucket(listOf("浏览器", "上网", "browser", "web"), listOf("browser", "globe", "web", "浏览器", "地球")),
        KeywordBucket(listOf("阅读", "小说", "书", "读书", "漫画", "book", "read", "novel", "comic"), listOf("book", "read", "novel", "阅读", "书")),
        KeywordBucket(listOf("笔记", "文档", "备忘", "日记", "清单", "便签", "note", "memo", "doc", "todo", "diary"), listOf("note", "memo", "doc", "notebook", "笔记", "备忘", "便签", "文档")),
        KeywordBucket(listOf("游戏", "手游", "棋牌", "game", "play"), listOf("game", "gamepad", "joystick", "游戏", "手柄")),
        KeywordBucket(listOf("地图", "导航", "打车", "出行", "公交", "地铁", "火车", "机票", "酒店", "旅游", "map", "nav", "trip", "travel", "taxi"), listOf("map", "nav", "compass", "trip", "travel", "地图", "导航", "出行")),
        KeywordBucket(listOf("购物", "商城", "外卖", "电商", "团购", "买菜", "超市", "shop", "mall", "store", "market", "buy", "cart"), listOf("shop", "bag", "cart", "mall", "购物", "商城", "外卖")),
        KeywordBucket(listOf("社交", "聊天", "消息", "短信", "电话", "通讯", "chat", "msg", "sms", "message", "call", "contact"), listOf("chat", "message", "sms", "phone", "call", "聊天", "消息", "短信", "电话")),
        KeywordBucket(listOf("日历", "日程", "倒数", "calendar", "schedule"), listOf("calendar", "日历", "日程")),
        KeywordBucket(listOf("时钟", "闹钟", "计时", "秒表", "clock", "alarm", "timer"), listOf("clock", "alarm", "timer", "时钟", "闹钟")),
        KeywordBucket(listOf("天气", "气象", "weather", "forecast"), listOf("weather", "cloud", "sun", "天气", "云")),
        KeywordBucket(listOf("计算器", "换算", "calc", "calculator"), listOf("calc", "计算")),
        KeywordBucket(listOf("文件", "网盘", "云盘", "传输", "压缩", "file", "drive", "cloud", "disk", "zip"), listOf("file", "folder", "drive", "cloud", "文件", "网盘", "云盘")),
        KeywordBucket(listOf("邮件", "邮箱", "mail", "email"), listOf("mail", "email", "envelope", "邮件", "邮箱", "信封")),
        KeywordBucket(listOf("汽车", "车", "停车", "充电", "驾", "car", "auto", "ev", "drive"), listOf("car", "auto", "key", "车", "汽车")),
        KeywordBucket(listOf("人工智能", "大模型", "智能助手", "deepseek", "chatgpt", "gemini", "claude", "copilot", "gpt"), listOf("ai", "bot", "brain", "spark", "智能", "助手", "AI")),
        KeywordBucket(listOf("工具", "清理", "管家", "设置", "系统", "终端", "抓包", "tool", "clean", "setting", "util", "terminal", "proxy"), listOf("tool", "gear", "setting", "wrench", "工具", "设置", "齿轮")),
    )

    private val SHORT_ASCII_TOKENS = listOf(
        "ai" to listOf("ai", "bot", "spark", "智能", "助手", "AI"),
        "tv" to listOf("tv", "video", "play", "视频", "电视"),
        "fm" to listOf("music", "radio", "audio", "电台", "音乐"),
    )

    fun planAutoAdapt(
        installedApps: List<InstalledAppEntry>,
        recipe: MixRecipe,
        catalog: CatalogData,
        mapping: MappingBundle,
    ): AutoAdaptPlan {
        val primaryStyle = normalizeStyleId(recipe.primaryStyleId)
        val primaryBit = catalog.packBitIndex(primaryStyle)
        val primaryGenerics = catalog.genericItems.filter { it.hasMainIn(primaryBit) }
        val toastBit = catalog.packBitIndex("toast")
        val fallbackGenericPool: Pair<String, List<CatalogItem>> = when {
            primaryGenerics.isNotEmpty() -> primaryStyle to primaryGenerics
            catalog.genericItems.any { it.hasMainIn(toastBit) } -> "toast" to catalog.genericItems.filter { it.hasMainIn(toastBit) }
            else -> primaryStyle to catalog.genericItems
        }

        val orderedPacks = buildList {
            FALLBACK_STYLE_ORDER.forEach { sid ->
                catalog.packById[sid]?.let { add(it) }
            }
            catalog.packs.forEach { p ->
                if (none { it.id == p.id }) add(p)
            }
        }

        val newOverrides = LinkedHashMap<String, IconOverride>()
        var crossStyleCount = 0
        var genericMatchCount = 0
        var remainingUnadaptedCount = 0

        val currentOverrides = recipe.overridesFor(primaryStyle)
        for (app in installedApps) {
            // Never overwrite an explicit user override in this style.
            if (currentOverrides.containsKey(app.flatComponent)) continue
            val resolved = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
            if (resolved !is ResolvedIconSource.Unadapted) continue

            // Pass 1: Cross-style fill from another pack containing this exact app icon.
            val drawableId = mapping.resolveDrawable(app.flatComponent, app.packageName)
            val catalogItem = drawableId?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
            if (catalogItem != null) {
                val fallbackPack = orderedPacks.firstOrNull { p ->
                    p.id != primaryStyle && catalogItem.hasMainIn(p.bitIndex)
                }
                if (fallbackPack != null) {
                    newOverrides[app.flatComponent] = IconOverride.StyleIcon(
                        styleId = fallbackPack.id,
                        iconId = catalogItem.id,
                        useSeries = false,
                    )
                    crossStyleCount++
                    continue
                }
            }

            // Pass 2: Keyword match to a generic icon.
            val matchedGeneric = matchGenericForApp(app, fallbackGenericPool.second)
            if (matchedGeneric != null) {
                val targetStyle = if (primaryBit >= 0 && matchedGeneric.hasMainIn(primaryBit)) {
                    primaryStyle
                } else {
                    fallbackGenericPool.first
                }
                newOverrides[app.flatComponent] = IconOverride.GenericIcon(
                    styleId = targetStyle,
                    genericId = matchedGeneric.id,
                )
                genericMatchCount++
                continue
            }

            remainingUnadaptedCount++
        }

        return AutoAdaptPlan(
            newOverrides = newOverrides,
            crossStyleCount = crossStyleCount,
            genericMatchCount = genericMatchCount,
            remainingUnadaptedCount = remainingUnadaptedCount,
            shouldEnableMask = false, // Never auto-enable mask during smart matching.
        )
    }

    private fun matchGenericForApp(
        app: InstalledAppEntry,
        pool: List<CatalogItem>,
    ): CatalogItem? {
        if (pool.isEmpty()) return null
        val labelLower = app.label.lowercase()
        val pkgLower = app.packageName.lowercase()
        val haystack = "$labelLower $pkgLower"
        val pkgSegments = pkgLower.split('.', '_', '-', ' ').filter { it.isNotEmpty() }.toSet()

        val matchedBucket = KEYWORD_BUCKETS.firstOrNull { bucket ->
            bucket.appTokens.any { token -> token in haystack }
        }
        val genericCandidates = matchedBucket?.genericTokens
            ?: SHORT_ASCII_TOKENS.firstOrNull { (shortTok, _) ->
                shortTok in pkgSegments || Regex("(^|[^a-z])$shortTok([^a-z]|$)").containsMatchIn(labelLower)
            }?.second
            ?: return null

        return pool.firstOrNull { item ->
            val itemHaystack = buildString {
                append(item.id.lowercase())
                append(' ')
                append(item.name.lowercase())
                if (item.aliases.isNotEmpty()) {
                    append(' ')
                    append(item.aliases.joinToString(" ") { it.lowercase() })
                }
            }
            genericCandidates.any { gTok -> gTok.lowercase() in itemHaystack }
        }
    }
}
