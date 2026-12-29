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
                    tone = StudioToneConfig(scalePercent = 94, brightness = 6, saturation = 112, warmth = -5),
                    backdrop = StudioBackdropConfig(preset = StudioBackdropPreset.DARK_CHARCOAL, foregroundScalePercent = 78),
                    unadaptedMask = true,
                    overrides = mapOf(
                        "com.tencent.mm/.LauncherUI" to IconOverride.StyleIcon("toast", "icon_wechat", useSeries = true),
                        "com.example.app/.Main" to IconOverride.LocalImage("local_abc.png"),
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
            assertEquals(StudioBackdropPreset.DARK_CHARCOAL, imported.backdrop.preset)
            assertEquals(94, imported.tone.scalePercent)
            assertEquals(IconOverride.StyleIcon("toast", "icon_wechat", true), imported.overrides["com.tencent.mm/.LauncherUI"])
            assertEquals(IconOverride.KeepOriginal, imported.overrides["com.other.app/.Main"])
        } finally {
            dir.deleteRecursively()
        }
    }
}
