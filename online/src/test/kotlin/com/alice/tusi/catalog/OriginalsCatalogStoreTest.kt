package com.alice.tusi.catalog

import com.alice.tusi.packer.CustomApkPacker
import com.alice.tusi.packer.ResolvedIconSource
import com.alice.tusi.studio.IconOverride
import com.alice.tusi.studio.MixRecipe
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalsCatalogStoreTest {
    private val sampleWechatRef = "s_7c5bef4db09e4f29884bbba9eb28469c"
    private val sampleAltRef = "s_2612ee2ce67de846638dda119fefba9e"
    private val sampleIosRef = "s_b7a2ed0f09aea5e16686a30336e1a648"

    @After
    fun tearDown() {
        OriginalsCatalogStore.setTestPool("toast", null)
        OriginalsCatalogStore.setTestPool("crystal", null)
    }

    @Test
    fun gatesLabelsAndPoolsStrictlyByStyle() {
        assertEquals("锤子原版", OriginalsCatalogStore.originalsLabelForStyle("toast"))
        assertEquals("锤子原版", OriginalsCatalogStore.originalsLabelForStyle("light"))
        assertEquals("iOS 6 原版", OriginalsCatalogStore.originalsLabelForStyle("crystal"))
        assertEquals("iOS 6 原版", OriginalsCatalogStore.originalsLabelForStyle("ios6"))
        assertNull(OriginalsCatalogStore.originalsLabelForStyle("sugar"))
        assertNull(OriginalsCatalogStore.originalsLabelForStyle("fangwu"))
        assertNull(OriginalsCatalogStore.originalsLabelForStyle("glass"))
        assertNull(OriginalsCatalogStore.originalsLabelForStyle("voxel"))
        assertEquals("toast", OriginalsCatalogStore.originalsBranchForStyle("light"))
        assertEquals("ios6", OriginalsCatalogStore.originalsBranchForStyle("crystal"))
    }

    @Test
    fun parsesTsvAndEnforcesResolutionPriority() {
        val pool = OriginalsCatalogStore.parseTsv(
            """
            M	icon_wechat	$sampleWechatRef	微信	社交
            V	old_pkg	$sampleAltRef	旧应用	工具
            BAD	x	not_a_ref	坏行	工具
            """.trimIndent(),
        )
        assertEquals(1, pool.defaultByDrawable.size)
        assertEquals(2, pool.items.size)
        assertEquals(sampleWechatRef, pool.defaultByDrawable["icon_wechat"])
        OriginalsCatalogStore.setTestPool("toast", pool)

        val iosPool = OriginalsCatalogStore.parseTsv("M\ticon_amazon\t$sampleIosRef\tAmazon · iOS 6 原版\t购物\n")
        OriginalsCatalogStore.setTestPool("crystal", iosPool)

        val toastPack = CatalogPackMeta(
            id = "toast", name = "吐司拟物", shortName = "拟物", mode = "full",
            mainCount = 1, seriesCount = 1, expectedSeriesCount = 1,
            version = "1.0", downloadUrl = "", hasSeries = true,
            isGlass = false, isFangwu = false, needsDarkBg = false, bitIndex = 0,
        )
        val sugarPack = toastPack.copy(id = "sugar", name = "吐司方糖", shortName = "方糖", bitIndex = 1)
        val item = CatalogItem(
            id = "icon_wechat", name = "微信", category = "社交",
            packages = listOf("com.tencent.mm"), tier = "", aliases = emptyList(),
            mainMask = 3,
            series = CatalogSeriesRef("bank", "银行", "series_icon_wechat", 3),
            updatedAtSec = 0L,
        )
        val catalog = CatalogData(
            updatedAt = "",
            packs = listOf(toastPack, sugarPack),
            seriesGroups = listOf(SeriesGroupMeta("bank", "银行", 1)),
            categories = emptyList(),
            items = listOf(item),
        )
        val mapping = MappingBundle(
            schemaVersion = 1, updatedAt = "",
            componentToDrawable = mapOf("com.tencent.mm/.LauncherUI" to "icon_wechat"),
            packageToDrawable = mapOf("com.tencent.mm" to "icon_wechat"),
            aliases = emptyMap(),
            regionByPackage = mapOf(
                "com.tencent.mm" to RegionSeriesRule("com.tencent.mm", "icon_wechat", "粤", "广东微信"),
            ),
            brandColors = emptyMap(),
        )
        val app = InstalledAppEntry("com.tencent.mm", ".LauncherUI", "微信")

        // 1. preferOriginals on toast -> ORIGINAL
        val rPrefer = MixRecipe(id = "t", name = "t", primaryStyleId = "toast").withPreferOriginalsFor("toast", true)
        val srcOrig = CustomApkPacker.resolveSourceForApp(app, rPrefer, catalog, mapping) as ResolvedIconSource.RemoteAsset
        assertEquals(IconAssetKind.ORIGINAL, srcOrig.key.kind)
        assertEquals(sampleWechatRef, srcOrig.key.iconId)

        // 2. Enabled series beats preferOriginals
        val rSeries = rPrefer.withEnabledSeriesFor("toast", setOf("bank"))
        val srcSeries = CustomApkPacker.resolveSourceForApp(app, rSeries, catalog, mapping) as ResolvedIconSource.RemoteAsset
        assertEquals(IconAssetKind.SERIES, srcSeries.key.kind)

        // 3. Per-app opt-out from enabled series falls back (to preferOriginals if on)
        val rOptOut = rSeries.withOverridesFor("toast", mapOf(app.flatComponent to IconOverride.StyleIcon("toast", "icon_wechat", useSeries = false)))
        val srcOptOut = CustomApkPacker.resolveSourceForApp(app, rOptOut, catalog, mapping) as ResolvedIconSource.RemoteAsset
        assertEquals(IconAssetKind.MAIN, srcOptOut.key.kind)

        // 4. Manual OriginalIcon override beats enabled series
        val rManualOrig = rSeries.withOverridesFor("toast", mapOf(app.flatComponent to IconOverride.OriginalIcon("toast", sampleAltRef)))
        val srcManualOrig = CustomApkPacker.resolveSourceForApp(app, rManualOrig, catalog, mapping) as ResolvedIconSource.RemoteAsset
        assertEquals(IconAssetKind.ORIGINAL, srcManualOrig.key.kind)
        assertEquals(sampleAltRef, srcManualOrig.key.iconId)

        // 5. Non-original style ignores preferOriginals
        val rSugar = MixRecipe(id = "s", name = "s", primaryStyleId = "sugar", preferOriginalsByStyle = mapOf("sugar" to true))
        assertFalse(rSugar.preferOriginalsFor("sugar"))

        // 6. Per-app region override toggles independently of global flag
        val rRegionSingle = MixRecipe(id = "r", name = "r", primaryStyleId = "toast").withRegionBadgeForPackage("com.tencent.mm", true)
        assertTrue(rRegionSingle.isRegionBadgeEnabledFor("com.tencent.mm"))
        assertFalse(rRegionSingle.isRegionBadgeEnabledFor("com.other.pkg"))
        val srcRegion = CustomApkPacker.resolveSourceForApp(app, rRegionSingle, catalog, mapping) as ResolvedIconSource.RemoteAsset
        assertEquals("粤", srcRegion.regionBadge)
    }
}
