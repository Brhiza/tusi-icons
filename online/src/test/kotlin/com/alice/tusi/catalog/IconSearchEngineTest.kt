package com.alice.tusi.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconSearchEngineTest {
    private fun sampleCatalog(extraItems: List<CatalogItem> = emptyList()): CatalogData {
        val packs = listOf(
            CatalogPackMeta("toast", "吐司拟物", "拟物", "full", 10, 0, 0, "1.0", "", true, false, false, false, 0),
            CatalogPackMeta("fangwu", "吐司方物", "方物", "on_demand", 5, 0, 0, "1.0", "", true, false, true, false, 1),
        )
        val items = listOf(
            CatalogItem("icon_wechat", "微信", "社交", listOf("com.tencent.mm"), "T1", listOf("vx", "wechat"), 0b11, null, 1L),
            CatalogItem("icon_wechat_pay", "微信支付商家版", "金融", listOf("com.tencent.wcpay"), "", emptyList(), 0b11, null, 1L),
            CatalogItem("icon_fq", "番茄免费小说", "阅读", listOf("com.dragon.read"), "T1", listOf("番茄小说"), 0b01, null, 1L),
            CatalogItem("icon_hg_dj", "红果免费短剧", "影音", listOf("com.phoenix.read"), "", listOf("红果短剧"), 0b01, null, 1L),
            CatalogItem("icon_dy", "抖音", "影音", listOf("com.ss.android.ugc.aweme"), "T1", listOf("douyin"), 0b11, null, 1L),
            CatalogItem("icon_dss", "抖省省", "购物", listOf("com.ss.android.ugc.doushengsheng"), "", emptyList(), 0b01, null, 1L),
            CatalogItem("icon_bili", "哔哩哔哩", "影音", listOf("tv.danmaku.bili"), "T1", listOf("b站"), 0b11, null, 1L),
            CatalogItem("generic_video", "通用视频", "通用", emptyList(), "", listOf("播放器"), 0b01, null, 1L),
        ) + extraItems
        return CatalogData("2027-01-01T00:00:00Z", packs, emptyList(), emptyList(), items)
    }

    @Test
    fun ranksExactBeforePrefixAndMatchesAliasesPinyinPackagesAndMultiToken() {
        val catalog = sampleCatalog()
        val index = IconSearchEngine.buildIndex(catalog)

        // Exact > prefix
        val wechatHits = index.searchLibrary("微信", chosenBit = 0).inStyle
        assertEquals(listOf("icon_wechat", "icon_wechat_pay"), wechatHits.map { it.id })

        // Pinyin initials (including extra chars like 番/茄/抖/哔/哩)
        assertEquals("icon_wechat", index.searchLibrary("wx", chosenBit = 0).inStyle.first().id)
        assertEquals("icon_fq", index.searchLibrary("fq", chosenBit = 0).inStyle.first().id)
        assertEquals("icon_dy", index.searchLibrary("dy", chosenBit = 0).inStyle.first().id)
        assertEquals("icon_dss", index.searchLibrary("dss", chosenBit = 0).inStyle.first().id)
        assertEquals("icon_bili", index.searchLibrary("blbl", chosenBit = 0).inStyle.first().id)

        // Full-width / uppercase normalization + alias
        assertEquals("icon_wechat", index.searchLibrary("ＶＸ", chosenBit = 0).inStyle.first().id)

        // Package name substring
        assertEquals("icon_fq", index.searchLibrary("dragon.read", chosenBit = 0).inStyle.first().id)

        // Multi-token query
        assertEquals("icon_hg_dj", index.searchLibrary("红果 短剧", chosenBit = 0).inStyle.first().id)

        // Category query
        assertEquals("icon_fq", index.searchLibrary("阅读", chosenBit = 0).inStyle.first().id)
    }

    @Test
    fun doesNotTruncateInStyleResultsAt120AndSurfacesOtherStyleMatches() {
        val many = (1..150).map { i ->
            CatalogItem("icon_tool_$i", "测试工具$i", "工具", listOf("com.tool.t$i"), "", emptyList(), 0b11, null, 1L)
        }
        val catalog = sampleCatalog(many)
        val index = IconSearchEngine.buildIndex(catalog)

        val resAll = index.searchLibrary("测试工具", chosenBit = 0)
        assertEquals(150, resAll.inStyle.size)
        assertTrue(resAll.otherStyleMatches.isEmpty())

        // fangwu (bit 1) lacks icon_fq and icon_dss; toast (bit 0) should be suggested
        val fangwuRes = index.searchLibrary("番茄", chosenBit = 1)
        assertTrue(fangwuRes.inStyle.isEmpty())
        assertEquals(1, fangwuRes.otherStyleMatches.size)
        assertEquals("icon_fq", fangwuRes.otherStyleMatches.first().item.id)
        assertEquals("toast", fangwuRes.otherStyleMatches.first().fallbackStyleId)
        assertEquals("拟物", fangwuRes.otherStyleMatches.first().fallbackStyleShortName)
    }

    @Test
    fun matchesInstalledAppsByCatalogChineseNameAliasAndPinyin() {
        val catalog = sampleCatalog()
        val index = IconSearchEngine.buildIndex(catalog)
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "",
            componentToDrawable = mapOf("com.tencent.mm/ui.LauncherUI" to "icon_wechat"),
            packageToDrawable = mapOf("tv.danmaku.bili" to "icon_bili"),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )
        val apps = listOf(
            InstalledAppEntry("com.tencent.mm", "ui.LauncherUI", "WeChat"),
            InstalledAppEntry("tv.danmaku.bili", "Main", "bilibili"),
            InstalledAppEntry("com.other.app", "Main", "Calculator"),
        )
        assertEquals(listOf("com.tencent.mm"), IconSearchEngine.searchInstalledApps(apps, "微信", catalog, mapping, index).map { it.packageName })
        assertEquals(listOf("com.tencent.mm"), IconSearchEngine.searchInstalledApps(apps, "wx", catalog, mapping, index).map { it.packageName })
        assertEquals(listOf("tv.danmaku.bili"), IconSearchEngine.searchInstalledApps(apps, "b站", catalog, mapping, index).map { it.packageName })
    }

    @Test
    fun searchesGenericAndOriginalsWithoutTruncation() {
        val catalog = sampleCatalog()
        val index = IconSearchEngine.buildIndex(catalog)
        assertEquals(listOf("generic_video"), index.searchGeneric("播放器", targetBit = 0).map { it.id })

        val originals = (1..140).map { i -> OriginalIconItem("orig_$i", "经典图标$i", "系统", null) }
        assertEquals(140, IconSearchEngine.searchOriginals(originals, "经典").size)
        assertEquals("orig_1", IconSearchEngine.searchOriginals(originals, "jdtb1").first().ref)
    }
}
