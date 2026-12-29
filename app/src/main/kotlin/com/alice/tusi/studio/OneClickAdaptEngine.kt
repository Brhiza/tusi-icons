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
    val crossStyleCount: Int = 0,
    val nameMatchCount: Int = 0,
    val genericMatchCount: Int = 0,
    val categoryMatchCount: Int = 0,
    val remainingUnadaptedCount: Int = 0,
    val shouldEnableMask: Boolean = false,
) {
    val totalMatched: Int get() = crossStyleCount + nameMatchCount + genericMatchCount + categoryMatchCount
}

/**
 * Pure Kotlin 4-tier smart matcher for unadapted apps (never auto-enables mask):
 * 1) Cross-style exact fill: app exists in another style pack.
 * 2) Normalized official-app name/variant match: strips suffixes like 极速版/国际版/Lite/Pro.
 * 3) Full 200-generic alias + domain keyword scoring (handles space-separated Chinese aliases
 *    and all 48 generic_app_* functional icons).
 * 4) Android ApplicationInfo.category fallback.
 */
object OneClickAdaptEngine {
    private val FALLBACK_STYLE_ORDER = listOf(
        "toast", "sugar", "voxel", "light", "fangwu", "glass", "liuli", "crystal",
        "kcute", "dotmatrix", "sketch", "sticker",
    )

    private val STRIP_SUFFIXES = listOf(
        "极速版", "国际版", "青春版", "精简版", "概念版", "测试版", "内测版", "体验版",
        "专业版", "尊享版", "标准版", "官方版", "免费版", "高清版", "车载版", "平板版",
        "lite", "beta", "alpha", "plus", "pro", "max", "mini", "hd", "dev", "nightly", "app", "global", "cn",
    )

    private data class DomainRule(
        val appTokens: List<String>,
        val preferredGenericIds: List<String>,
        val shortPkgTokens: List<String> = emptyList(),
    )

    private val DOMAIN_RULES = listOf(
        DomainRule(listOf("代理", "翻墙", "节点", "vpn", "clash", "v2ray", "singbox", "sing-box", "nekobox", "mihomo", "shadowrocket", "hiddify", "flclash", "surge", "quantumult", "trojan", "wireguard", "tailscale", "proxy"), listOf("generic_app_proxy", "generic_tunnel")),
        DomainRule(listOf("翻译", "词典", "词霸", "translate", "dict", "dictionary", "deepl"), listOf("generic_app_translate", "generic_dictionary")),
        DomainRule(listOf("验证器", "令牌", "动态口令", "authenticator", "totp", "2fa", "aegis", "otp"), listOf("generic_app_authenticator", "generic_lock")),
        DomainRule(listOf("密码", "钥匙串", "password", "keepass", "bitwarden", "1password", "enpass", "vault"), listOf("generic_app_vault", "generic_key", "generic_lock")),
        DomainRule(listOf("终端", "代码", "编程", "开发", "脚本", "termux", "github", "gitlab", "ssh", "vscode", "code", "git", "python", "json", "http", "debug", "dev"), listOf("generic_app_code", "generic_terminal")),
        DomainRule(listOf("测速", "抓包", "网络诊断", "speedtest", "ping", "dns", "nettool", "wireshark", "packet", "wifi", "分析", "局域网"), listOf("generic_app_nettool", "generic_router")),
        DomainRule(listOf("录屏", "截屏", "截图", "screenrec", "recorder", "screenshot"), listOf("generic_app_screenrec")),
        DomainRule(listOf("投屏", "互传", "快传", "隔空", "localsend", "syncthing", "scrcpy", "transfer", "airdrop", "share", "adb"), listOf("generic_app_transfer", "generic_cloud")),
        DomainRule(listOf("远程", "向日葵", "todesk", "rdp", "vnc", "parsec", "moonlight", "sunshine", "anydesk", "teamviewer", "remote"), listOf("generic_app_remote_pc", "generic_monitor")),
        DomainRule(listOf("压缩", "解压", "归档", "zarchiver", "7zip", "winrar", "rar", "zip", "archive"), listOf("generic_app_archive", "generic_folder")),
        DomainRule(listOf("清理", "加速", "管家", "垃圾", "优化", "clean", "booster", "sdmaid", "ccleaner", "optimizer"), listOf("generic_app_cleaner", "generic_toolbag")),
        DomainRule(listOf("文件", "管理器", "网盘", "云盘", "存储", "nas", "webdav", "smb", "file", "explorer", "drive", "disk", "cloud", "alist", "openlist", "rclone", "pan"), listOf("generic_app_files", "generic_drive_blue", "generic_nas", "generic_folder")),
        DomainRule(listOf("蓝牙", "耳机", "降噪", "耳返", "earbud", "headset", "headphone", "audio_ctl", "tws", "pods", "buds"), listOf("generic_app_earbuds", "generic_headphones")),
        DomainRule(listOf("手表", "手环", "表盘", "watch", "wear", "band"), listOf("generic_watch")),
        DomainRule(listOf("智能家居", "米家", "家居", "扫地", "空调", "灯", "插座", "遥控", "摄像头", "监控", "homeassistant", "hass", "mijia", "smarthome", "tuya", "hue", "iot"), listOf("generic_app_smarthome", "generic_remote", "generic_router")),
        DomainRule(listOf("路由器", "路由", "openwrt", "asusrouter", "router"), listOf("generic_router")),
        DomainRule(listOf("输入法", "键盘", "keyboard", "ime", "rime", "fcitx", "trime", "gboard", "sogou"), listOf("generic_app_keyboard")),
        DomainRule(listOf("壁纸", "主题", "图标", "美化", "锁屏", "小组件", "wallpaper", "theme", "iconpack", "widget", "kwgt", "klwp"), listOf("generic_app_wallpaper", "generic_palette")),
        DomainRule(listOf("启动器", "桌面", "launcher", "nova", "lawnchair", "niagara", "smartlauncher"), listOf("generic_app_launcher")),
        DomainRule(listOf("浏览器", "上网", "browser", "chrome", "firefox", "edge", "webview", "via", "brave", "opera"), listOf("generic_app_browser", "generic_browser")),
        DomainRule(listOf("银行", "网银", "信用", "银行卡", "bank", "icbc", "cmb", "ccb", "abc", "boc"), listOf("generic_bankcard", "generic_bank_blue")),
        DomainRule(listOf("支付", "付款", "钱包", "收款", "pay", "wallet", "alipay"), listOf("generic_app_pay", "generic_wallet", "generic_purse")),
        DomainRule(listOf("记账", "理财", "基金", "股票", "证券", "金融", "账本", "预算", "finance", "stock", "invest", "money", "ledger", "expense"), listOf("generic_app_finance", "generic_stock", "generic_pig")),
        DomainRule(listOf("外卖", "送餐", "饿了么", "takeout", "delivery", "waimai"), listOf("generic_app_takeout", "generic_scooter")),
        DomainRule(listOf("点单", "点餐", "餐厅", "奶茶", "咖啡", "美食", "dining", "food", "coffee", "restaurant", "order", "tea"), listOf("generic_app_dining", "generic_coffee", "generic_pot")),
        DomainRule(listOf("购物", "商城", "超市", "买菜", "电商", "团购", "二手", "海淘", "快递", "菜鸟", "shop", "mall", "buy", "cart", "parcel", "express"), listOf("generic_app_shop", "generic_basket", "generic_parcel")),
        DomainRule(listOf("应用商店", "软件商店", "市场", "f-droid", "fdroid", "apkpure", "coolapk", "appstore", "market", "store"), listOf("generic_app_store", "generic_module")),
        DomainRule(listOf("直播", "斗鱼", "虎牙", "live", "stream", "twitch"), listOf("generic_app_live")),
        DomainRule(listOf("播客", "电台", "听书", "相声", "有声", "podcast", "radio", "fm", "audiobook"), listOf("generic_app_podcast", "generic_radio")),
        DomainRule(listOf("音乐", "听歌", "播放器", "无损", "歌词", "唱片", "音频", "music", "audio", "flac", "spotify", "mp3", "sound"), listOf("generic_app_music", "generic_record", "generic_headphones")),
        DomainRule(listOf("二次元", "追番", "番剧", "动漫", "漫画", "轻小说", "anime", "manga", "comic", "bangumi", "acg"), listOf("generic_app_anime", "generic_comic")),
        DomainRule(listOf("剪辑", "视频编辑", "混剪", "字幕", "配音", "videoedit", "capcut", "premiere", "davinci"), listOf("generic_app_video_edit", "generic_clapper", "generic_scissors")),
        DomainRule(listOf("视频", "影视", "电影", "剧场", "电视", "投播", "影院", "video", "movie", "cinema", "plex", "jellyfin", "emby", "mpv", "vlc", "potplayer"), listOf("generic_app_video", "generic_video_blue", "generic_film", "generic_tv"), shortPkgTokens = listOf("tv")),
        DomainRule(listOf("修图", "p图", "抠图", "美颜", "调色", "滤镜", "拼图", "lightroom", "snapseed", "photoshop", "photoedit"), listOf("generic_app_photo_edit", "generic_palette", "generic_brush")),
        DomainRule(listOf("相机", "拍照", "摄影", "gcam", "camera", "opencamera"), listOf("generic_camera")),
        DomainRule(listOf("相册", "图库", "照片", "gallery", "photo", "album", "immich"), listOf("generic_app_gallery", "generic_picture")),
        DomainRule(listOf("阅读", "电子书", "小说", "书城", "书架", "读书", "kindle", "koreader", "legado", "reader", "book", "novel", "epub", "pdf"), listOf("generic_app_reader", "generic_book")),
        DomainRule(listOf("笔记", "备忘", "便签", "日记", "手账", "清单", "待办", "obsidian", "notion", "logseq", "joplin", "note", "memo", "todo", "diary", "journal"), listOf("generic_app_note", "generic_journal", "generic_checklist")),
        DomainRule(listOf("邮件", "邮箱", "mail", "email", "gmail", "outlook", "thunderbird", "fairmail", "imap"), listOf("generic_app_mail", "generic_letter")),
        DomainRule(listOf("企业", "协同", "考勤", "打卡", "oa", "crm", "erp", "钉钉", "飞书", "企微", "work", "office", "corp", "slack", "teams", "zoom", "meeting"), listOf("generic_app_oa", "generic_app_docs")),
        DomainRule(listOf("文档", "表格", "演示", "办公", "扫描", "打印", "docs", "word", "excel", "ppt", "wps", "scanner", "printer", "sheet", "slide"), listOf("generic_app_docs", "generic_scanner", "generic_printer")),
        DomainRule(listOf("政务", "社保", "医保", "税务", "交管", "公安", "公积金", "市民", "12345", "12123", "gov", "tax", "civic"), listOf("generic_app_gov", "generic_badge")),
        DomainRule(listOf("医院", "挂号", "医疗", "诊所", "药", "体检", "问诊", "医保", "health", "hospital", "med", "clinic", "doctor", "pharmacy"), listOf("generic_app_hospital", "generic_firstaid", "generic_pills")),
        DomainRule(listOf("运动", "健身", "跑步", "计步", "睡眠", "心率", "体重", "瑜伽", "骑行", "fitness", "sport", "run", "step", "sleep", "heart", "workout"), listOf("generic_app_health", "generic_shoe", "generic_dumbbell", "generic_heart")),
        DomainRule(listOf("校园", "教务", "课表", "大学", "校友", "宿舍", "校园卡", "图书馆", "campus", "school", "univ", "edu", "class", "schedule"), listOf("generic_app_campus", "generic_graduate")),
        DomainRule(listOf("网课", "刷题", "驾考", "背单词", "学习", "课程", "考试", "题库", "course", "study", "learn", "quiz", "anki", "exam"), listOf("generic_app_course", "generic_cards", "generic_board")),
        DomainRule(listOf("模拟器", "retroarch", "ppsspp", "duckstation", "aether", "dolphin", "yuzu", "citra", "drastic", "gba", "nds", "emulator", "emu", "bios"), listOf("generic_app_emulator", "generic_joystick")),
        DomainRule(listOf("游戏盒", "游戏中心", "加速器", "steam", "epic", "taptap", "game", "play"), listOf("generic_app_gamebox", "generic_gamepad")),
        DomainRule(listOf("论坛", "贴吧", "社区", "问答", "bbs", "forum", "reddit", "discourse", "nga", "v2ex", "tieba", "community"), listOf("generic_app_forum", "generic_chat")),
        DomainRule(listOf("社交", "聊天", "消息", "短信", "电话", "通讯录", "交友", "chat", "msg", "sms", "message", "contact", "phone", "call", "social", "telegram", "discord", "qq"), listOf("generic_app_social", "generic_chat", "generic_contacts")),
        DomainRule(listOf("地图", "导航", "打车", "出行", "公交", "地铁", "火车", "高铁", "飞机", "机票", "酒店", "旅游", "停车", "充电", "加油", "map", "nav", "trip", "travel", "taxi", "bus", "train", "flight", "hotel", "metro"), listOf("generic_app_travel", "generic_map", "generic_train", "generic_bus")),
        DomainRule(listOf("汽车", "车载", "车机", "车控", "驾驶", "car", "auto", "tesla", "nio", "xpeng", "byd"), listOf("generic_car", "generic_wheel", "generic_charge")),
        DomainRule(listOf("大模型", "人工智能", "智能助手", "deepseek", "chatgpt", "gemini", "claude", "copilot", "qwen", "doubao", "kimi", "llm", "gpt", "ollama"), listOf("generic_app_ai", "generic_robot", "generic_brain"), shortPkgTokens = listOf("ai")),
        DomainRule(listOf("日历", "日程", "倒数日", "calendar", "event"), listOf("generic_schedule")),
        DomainRule(listOf("时钟", "闹钟", "计时", "秒表", "clock", "alarm", "timer", "stopwatch"), listOf("generic_alarm", "generic_timer")),
        DomainRule(listOf("天气", "气象", "温度", "weather", "forecast", "meteo"), listOf("generic_weather")),
        DomainRule(listOf("计算器", "换算", "汇率", "calc", "calculator"), listOf("generic_calculator")),
        DomainRule(listOf("手电", "照明", "flashlight", "torch"), listOf("generic_flashlight")),
        DomainRule(listOf("模块", "root", "magisk", "kernelsu", "lsposed", "shizuku", "xposed", "ksu", "apatch", "sui", "dhizuku"), listOf("generic_module", "generic_shield")),
        DomainRule(listOf("工具", "实用", "系统", "设置", "配置", "tool", "util", "setting", "config", "toolbox"), listOf("generic_toolbag", "generic_gear")),
    )

    // Android ApplicationInfo.category constants (API 26+)
    private val ANDROID_CATEGORY_GENERICS = mapOf(
        0 to listOf("generic_app_gamebox", "generic_gamepad"), // CATEGORY_GAME
        1 to listOf("generic_app_music", "generic_headphones"), // CATEGORY_AUDIO
        2 to listOf("generic_app_video", "generic_film"), // CATEGORY_VIDEO
        3 to listOf("generic_app_gallery", "generic_camera"), // CATEGORY_IMAGE
        4 to listOf("generic_app_social", "generic_chat"), // CATEGORY_SOCIAL
        5 to listOf("generic_app_reader", "generic_news"), // CATEGORY_NEWS
        6 to listOf("generic_app_travel", "generic_map"), // CATEGORY_MAPS
        7 to listOf("generic_app_docs", "generic_app_note"), // CATEGORY_PRODUCTIVITY
        8 to listOf("generic_toolbag", "generic_gear"), // CATEGORY_ACCESSIBILITY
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
        val genericById = fallbackGenericPool.second.associateBy { it.id }

        val orderedPacks = buildList {
            FALLBACK_STYLE_ORDER.forEach { sid -> catalog.packById[sid]?.let { add(it) } }
            catalog.packs.forEach { p -> if (none { it.id == p.id }) add(p) }
        }

        // Pre-index non-generic catalog items by normalized name & alias for fast variant matching.
        val nameIndex = HashMap<String, CatalogItem>()
        for (item in catalog.items) {
            if (item.isGeneric) continue
            val normName = normalizeAppName(item.name)
            if (normName.length >= 2) nameIndex.putIfAbsent(normName, item)
            item.aliases.forEach { raw ->
                raw.split(' ', ',', '，', '、', '/', '|').forEach { tok ->
                    val normTok = normalizeAppName(tok)
                    if (normTok.length >= 2) nameIndex.putIfAbsent(normTok, item)
                }
            }
        }

        val currentOverrides = recipe.overridesFor(primaryStyle)
        val newOverrides = LinkedHashMap<String, IconOverride>()
        var crossStyleCount = 0
        var nameMatchCount = 0
        var genericMatchCount = 0
        var categoryMatchCount = 0
        var remainingUnadaptedCount = 0

        for (app in installedApps) {
            if (currentOverrides.containsKey(app.flatComponent)) continue
            val resolved = CustomApkPacker.resolveSourceForApp(app, recipe, catalog, mapping)
            if (resolved !is ResolvedIconSource.Unadapted) continue

            // Pass 1: Cross-style exact match
            val drawableId = mapping.resolveDrawable(app.flatComponent, app.packageName)
            val mappedItem = drawableId?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
            if (mappedItem != null) {
                val fallbackPack = orderedPacks.firstOrNull { p -> p.id != primaryStyle && mappedItem.hasMainIn(p.bitIndex) }
                if (fallbackPack != null) {
                    newOverrides[app.flatComponent] = IconOverride.StyleIcon(fallbackPack.id, mappedItem.id, useSeries = false)
                    crossStyleCount++
                    continue
                }
            }

            // Pass 2: Normalized official-app name / variant match (e.g. "XX 极速版" -> "XX")
            val normLabel = normalizeAppName(app.label)
            val variantItem = if (normLabel.length >= 2) nameIndex[normLabel] else null
            if (variantItem != null) {
                val targetPack = if (primaryBit >= 0 && variantItem.hasMainIn(primaryBit)) {
                    primaryStyle
                } else {
                    orderedPacks.firstOrNull { p -> variantItem.hasMainIn(p.bitIndex) }?.id
                }
                if (targetPack != null) {
                    newOverrides[app.flatComponent] = IconOverride.StyleIcon(targetPack, variantItem.id, useSeries = false)
                    nameMatchCount++
                    continue
                }
            }

            // Pass 3: Full 200-generic alias + domain keyword scoring
            val matchedGeneric = matchGenericByRulesAndAliases(app, fallbackGenericPool.second, genericById)
            if (matchedGeneric != null) {
                val targetStyle = if (primaryBit >= 0 && matchedGeneric.hasMainIn(primaryBit)) primaryStyle else fallbackGenericPool.first
                newOverrides[app.flatComponent] = IconOverride.GenericIcon(targetStyle, matchedGeneric.id)
                genericMatchCount++
                continue
            }

            // Pass 4: Android ApplicationInfo.category fallback
            val catCandidates = ANDROID_CATEGORY_GENERICS[app.appCategory].orEmpty()
            val catGeneric = catCandidates.firstNotNullOfOrNull { genericById[it] }
            if (catGeneric != null) {
                val targetStyle = if (primaryBit >= 0 && catGeneric.hasMainIn(primaryBit)) primaryStyle else fallbackGenericPool.first
                newOverrides[app.flatComponent] = IconOverride.GenericIcon(targetStyle, catGeneric.id)
                categoryMatchCount++
                continue
            }

            remainingUnadaptedCount++
        }

        return AutoAdaptPlan(
            newOverrides = newOverrides,
            crossStyleCount = crossStyleCount,
            nameMatchCount = nameMatchCount,
            genericMatchCount = genericMatchCount,
            categoryMatchCount = categoryMatchCount,
            remainingUnadaptedCount = remainingUnadaptedCount,
            shouldEnableMask = false,
        )
    }

    /**
     * Suggests the best generic icon for an app (used to float the top pick in AppIconReplaceSheet).
     */
    fun suggestGenericForApp(
        app: InstalledAppEntry,
        primaryStyleId: String,
        catalog: CatalogData,
    ): CatalogItem? {
        val bit = catalog.packBitIndex(normalizeStyleId(primaryStyleId))
        val pool = catalog.genericItems.filter { bit < 0 || it.hasMainIn(bit) }.ifEmpty { catalog.genericItems }
        val byId = pool.associateBy { it.id }
        matchGenericByRulesAndAliases(app, pool, byId)?.let { return it }
        return ANDROID_CATEGORY_GENERICS[app.appCategory].orEmpty().firstNotNullOfOrNull { byId[it] }
    }

    private fun matchGenericByRulesAndAliases(
        app: InstalledAppEntry,
        pool: List<CatalogItem>,
        byId: Map<String, CatalogItem>,
    ): CatalogItem? {
        if (pool.isEmpty()) return null
        val labelLower = app.label.lowercase()
        val pkgLower = app.packageName.lowercase()
        val haystack = "$labelLower $pkgLower"
        val pkgSegments = pkgLower.split('.', '_', '-', ' ').filter { it.isNotEmpty() }.toSet()

        // 1) Domain rules covering all 48 generic_app_* and popular tool categories
        for (rule in DOMAIN_RULES) {
            val hitNormal = rule.appTokens.any { tok -> tok in haystack }
            val hitShort = rule.shortPkgTokens.any { tok ->
                tok in pkgSegments || Regex("(^|[^a-z])$tok([^a-z]|$)").containsMatchIn(labelLower)
            }
            if (hitNormal || hitShort) {
                val found = rule.preferredGenericIds.firstNotNullOfOrNull { byId[it] }
                if (found != null) return found
            }
        }

        // 2) Direct scoring against space-separated aliases & names of all 200 generic items
        var bestItem: CatalogItem? = null
        var bestScore = 0
        for (item in pool) {
            var score = 0
            val tokens = LinkedHashSet<String>()
            item.name.replace("通用", "").trim().takeIf { it.length >= 2 }?.let { tokens.add(it.lowercase()) }
            item.aliases.forEach { raw ->
                raw.split(' ', ',', '，', '、', '/', '|').forEach { part ->
                    val cleaned = part.replace("通用", "").trim().lowercase()
                    if (cleaned.length >= 2) tokens.add(cleaned)
                }
            }
            val idStem = item.id.removePrefix("generic_app_").removePrefix("generic_").lowercase()
            if (idStem.length >= 3) tokens.add(idStem)

            for (tok in tokens) {
                if (tok.all { it in 'a'..'z' || it in '0'..'9' }) {
                    if (tok in pkgSegments || Regex("(^|[^a-z])${Regex.escape(tok)}([^a-z]|$)").containsMatchIn(labelLower)) {
                        score += if (item.id.startsWith("generic_app_")) 6 else 4
                    }
                } else {
                    if (tok in labelLower) {
                        score += (if (item.id.startsWith("generic_app_")) 8 else 5) + tok.length
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestItem = item
            }
        }
        return if (bestScore > 0) bestItem else null
    }

    internal fun normalizeAppName(raw: String): String {
        var s = raw.lowercase().trim()
        s = s.replace(Regex("[\\s·•・\\-_()（）\\[\\]【】]+"), "")
        var changed = true
        while (changed) {
            changed = false
            for (suffix in STRIP_SUFFIXES) {
                if (s.endsWith(suffix) && s.length - suffix.length >= 2) {
                    s = s.removeSuffix(suffix)
                    changed = true
                }
            }
        }
        return s
    }
}
