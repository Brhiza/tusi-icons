package com.alice.tusi.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class MixRecipeStoreTest {
    @Test
    fun persistsAndRoundTripsRecipesAndOverrides() {
        val dir = Files.createTempDirectory("mix-recipe-test").toFile()
        try {
            val repo = StudioRepository(baseDirOverride = dir)
            val initial = repo.listRecipes()
            assertEquals(1, initial.size)

            val created = repo.createRecipe("夜间玻璃")
            val updated = repo.saveRecipe(
                created.copy(
                    primaryStyleId = "glass",
                    enabledSeries = setOf("bank", "video"),
                    enableRegionBadge = true,
                    regionOverrides = mapOf("com.example.region" to false),
                    preferOriginalsByStyle = mapOf("toast" to true, "sugar" to true),
                    appearanceCode = "TR1-TEST_CODE",
                    tone = StudioToneConfig(
                        scalePercent = 94,
                        brightness = 6,
                        saturation = 112,
                        warmth = -5,
                        contrast = 10,
                        hueShift = -24,
                        opacityPercent = 92,
                        fgEffect = StudioFgEffect.DUOTONE_GOLD,
                        fgAccentArgb = 0xFFEA580C.toInt(),
                        emboss = 36,
                        glow = 28,
                        shadow = 22,
                        harmony = StudioColorHarmony.FUJI,
                        harmonyStrength = 80,
                    ),
                    backdrop = StudioBackdropConfig(
                        preset = StudioBackdropPreset.IMAGE_PLATE,
                        foregroundScalePercent = 78,
                        shape = StudioPlateShape.TEARDROP,
                        cornerPercent = 30,
                        customColorArgb = 0xFF0EA5E9.toInt(),
                        plateAssetId = "blue_porcelain",
                        overlay = StudioPlateOverlay.WATER_DROPLET,
                        overlayStrength = 84,
                    ),
                    unadaptedMask = true,
                    overridesByStyle = mapOf(
                        "glass" to mapOf(
                            "com.tencent.mm/.LauncherUI" to IconOverride.StyleIcon("toast", "icon_wechat", useSeries = true),
                            "com.example.app/.Main" to IconOverride.LocalImage("local_abc.png"),
                            "com.example.mask/.Main" to IconOverride.MaskedOriginal,
                            "com.other.app/.Main" to IconOverride.KeepOriginal,
                        ),
                        "toast" to mapOf(
                            "com.other.app/.Main" to IconOverride.StyleIcon("sugar", "icon_other", useSeries = false),
                            "com.tencent.mm/.LauncherUI" to IconOverride.OriginalIcon("toast", "s_7c5bef4db09e4f29884bbba9eb28469c"),
                        ),
                    ),
                    enabledSeriesByStyle = mapOf(
                        "glass" to setOf("bank", "video"),
                        "toast" to setOf("music"),
                    ),
                ),
            )

            val exported = repo.exportRecipeJson(updated)
            val importedRes = repo.importRecipeJson(exported)
            assertTrue(importedRes.isSuccess)
            val imported = importedRes.getOrThrow()
            assertEquals("夜间玻璃", imported.name)
            assertEquals("glass", imported.primaryStyleId)
            assertEquals(setOf("bank", "video"), imported.enabledSeriesFor("glass"))
            assertEquals(setOf("music"), imported.enabledSeriesFor("toast"))
            assertTrue(imported.enableRegionBadge)
            assertTrue(imported.unadaptedMask)
            assertEquals(StudioBackdropPreset.IMAGE_PLATE, imported.backdrop.preset)
            assertEquals("blue_porcelain", imported.backdrop.plateAssetId)
            assertEquals(StudioPlateShape.TEARDROP, imported.backdrop.shape)
            assertEquals(StudioPlateOverlay.WATER_DROPLET, imported.backdrop.overlay)
            assertEquals(30, imported.backdrop.cornerPercent)
            assertEquals(94, imported.tone.scalePercent)
            assertEquals(10, imported.tone.contrast)
            assertEquals(-24, imported.tone.hueShift)
            assertEquals(StudioFgEffect.DUOTONE_GOLD, imported.tone.fgEffect)
            assertEquals(StudioColorHarmony.FUJI, imported.tone.harmony)
            assertEquals(36, imported.tone.emboss)
            assertEquals(28, imported.tone.glow)
            assertEquals(IconOverride.StyleIcon("toast", "icon_wechat", true), imported.overridesFor("glass")["com.tencent.mm/.LauncherUI"])
            assertEquals(IconOverride.MaskedOriginal, imported.overridesFor("glass")["com.example.mask/.Main"])
            assertEquals(IconOverride.KeepOriginal, imported.overridesFor("glass")["com.other.app/.Main"])
            assertEquals(IconOverride.StyleIcon("sugar", "icon_other", false), imported.overridesFor("toast")["com.other.app/.Main"])
            assertEquals(
                IconOverride.OriginalIcon("toast", "s_7c5bef4db09e4f29884bbba9eb28469c"),
                imported.overridesFor("toast")["com.tencent.mm/.LauncherUI"],
            )
            assertTrue(imported.preferOriginalsFor("toast"))
            assertTrue(!imported.preferOriginalsFor("sugar"))
            assertTrue(!imported.isRegionBadgeEnabledFor("com.example.region"))
            assertTrue(imported.isRegionBadgeEnabledFor("com.other.region"))
            assertEquals("TR1-TEST_CODE", imported.appearanceCode)
        } finally {
            dir.deleteRecursively()
        }
    }
}
