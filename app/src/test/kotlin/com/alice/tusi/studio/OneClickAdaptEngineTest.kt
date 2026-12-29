package com.alice.tusi.studio

import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.CatalogItem
import com.alice.tusi.catalog.CatalogPackMeta
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneClickAdaptEngineTest {
    private fun sampleCatalog(): CatalogData {
        val toastPack = CatalogPackMeta(
            id = "toast",
            name = "吐司拟物",
            shortName = "拟物",
            mode = "full",
            mainCount = 10,
            seriesCount = 0,
            expectedSeriesCount = 0,
            version = "1.0",
            downloadUrl = "",
            hasSeries = false,
            isGlass = false,
            isFangwu = false,
            needsDarkBg = false,
            bitIndex = 0,
        )
        val glassPack = toastPack.copy(
            id = "glass",
            name = "吐司玻璃",
            shortName = "玻璃",
            mode = "on_demand",
            needsDarkBg = true,
            bitIndex = 1,
        )
        val items = listOf(
            CatalogItem(
                id = "app_only_toast",
                name = "仅拟物应用",
                category = "app",
                packages = listOf("com.example.onlytoast"),
                tier = "t2",
                aliases = emptyList(),
                mainMask = 1 shl 0, // only toast
                series = null,
                updatedAtSec = 0L,
            ),
            CatalogItem(
                id = "generic_music_blue",
                name = "通用音乐",
                category = "generic",
                packages = emptyList(),
                tier = "t1",
                aliases = listOf("music"),
                mainMask = (1 shl 0) or (1 shl 1), // both toast & glass
                series = null,
                updatedAtSec = 0L,
            ),
        )
        return CatalogData(
            updatedAt = "2026-12-29",
            packs = listOf(toastPack, glassPack),
            seriesGroups = emptyList(),
            categories = emptyList(),
            items = items,
        )
    }

    private fun sampleMapping(): MappingBundle = MappingBundle(
        schemaVersion = 1,
        updatedAt = "2026-12-29",
        componentToDrawable = mapOf("com.example.onlytoast/.Main" to "app_only_toast"),
        packageToDrawable = mapOf("com.example.onlytoast" to "app_only_toast"),
        aliases = emptyMap(),
        regionByPackage = emptyMap(),
        brandColors = emptyMap(),
    )

    @Test
    fun fillsCrossStyleAndGenericAndEnablesMaskForRemainder() {
        val apps = listOf(
            InstalledAppEntry("com.example.onlytoast", ".Main", "仅拟物应用"),
            InstalledAppEntry("com.example.indieplayer", ".Main", "小众音乐盒"),
            InstalledAppEntry("com.example.mystery", ".Main", "完全未知工具XYZ"),
            InstalledAppEntry("com.example.manual", ".Main", "手动保留音乐"),
        )
        val recipe = MixRecipe(
            id = "r1",
            name = "默认",
            primaryStyleId = "glass",
            overrides = mapOf("com.example.manual/.Main" to IconOverride.KeepOriginal),
        )

        val plan = OneClickAdaptEngine.planAutoAdapt(apps, recipe, sampleCatalog(), sampleMapping())

        assertEquals(1, plan.crossStyleCount)
        assertEquals(1, plan.genericMatchCount)
        assertEquals(1, plan.remainingUnadaptedCount)
        assertTrue(plan.shouldEnableMask)
        assertEquals(
            IconOverride.StyleIcon("toast", "app_only_toast", useSeries = false),
            plan.newOverrides["com.example.onlytoast/.Main"],
        )
        assertEquals(
            IconOverride.GenericIcon("glass", "generic_music_blue"),
            plan.newOverrides["com.example.indieplayer/.Main"],
        )
        assertFalse(plan.newOverrides.containsKey("com.example.manual/.Main"))
    }

    @Test
    fun doesNotMatchShortAiInsideMailOrMain() {
        val aiGeneric = CatalogItem(
            id = "generic_ai_spark",
            name = "通用AI助手",
            category = "generic",
            packages = emptyList(),
            tier = "t1",
            aliases = listOf("ai"),
            mainMask = 1 shl 0,
            series = null,
            updatedAtSec = 0L,
        )
        val cat = CatalogData(
            updatedAt = "2026-12-29",
            packs = sampleCatalog().packs,
            seriesGroups = emptyList(),
            categories = emptyList(),
            items = listOf(aiGeneric),
        )
        val apps = listOf(
            InstalledAppEntry("com.example.daily", ".Main", "DailyTracker"),
        )
        val recipe = MixRecipe(id = "r2", name = "默认", primaryStyleId = "toast")
        val plan = OneClickAdaptEngine.planAutoAdapt(apps, recipe, cat, sampleMapping())
        assertEquals(0, plan.genericMatchCount)
        assertEquals(1, plan.remainingUnadaptedCount)
    }
}
