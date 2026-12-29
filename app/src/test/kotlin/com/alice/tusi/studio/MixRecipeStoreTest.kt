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
                        preset = StudioBackdropPreset.LIQUID_GLASS,
                        foregroundScalePercent = 78,
                        shape = StudioPlateShape.TEARDROP,
                        cornerPercent = 30,
                        customColorArgb = 0xFF0EA5E9.toInt(),
                        overlay = StudioPlateOverlay.WATER_DROPLET,
                        overlayStrength = 84,
                    ),
                    unadaptedMask = true,
                    overrides = mapOf(
                        "com.tencent.mm/.LauncherUI" to IconOverride.StyleIcon("toast", "icon_wechat", useSeries = true),
                        "com.example.app/.Main" to IconOverride.LocalImage("local_abc.png"),
                        "com.example.mask/.Main" to IconOverride.MaskedOriginal,
                        "com.other.app/.Main" to IconOverride.KeepOriginal,
                    ),
                ),
            )

            val exported = repo.exportRecipeJson(updated)
            val importedRes = repo.importRecipeJson(exported)
            assertTrue(importedRes.isSuccess)
            val imported = importedRes.getOrThrow()
            assertEquals("夜间玻璃", imported.name)
            assertEquals("glass", imported.primaryStyleId)
            assertEquals(setOf("bank", "video"), imported.enabledSeries)
            assertTrue(imported.enableRegionBadge)
            assertTrue(imported.unadaptedMask)
            assertEquals(StudioBackdropPreset.LIQUID_GLASS, imported.backdrop.preset)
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
            assertEquals(IconOverride.StyleIcon("toast", "icon_wechat", true), imported.overrides["com.tencent.mm/.LauncherUI"])
            assertEquals(IconOverride.MaskedOriginal, imported.overrides["com.example.mask/.Main"])
            assertEquals(IconOverride.KeepOriginal, imported.overrides["com.other.app/.Main"])
        } finally {
            dir.deleteRecursively()
        }
    }
}
