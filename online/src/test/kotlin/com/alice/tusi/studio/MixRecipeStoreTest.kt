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

    @Test
    fun isolatesAppearanceCodeAndMaskPerStyleAndMigratesLegacyRecipe() {
        val legacyJson = """
            {
              "schemaVersion": 2,
              "id": "legacy",
              "name": "旧方案",
              "primaryStyleId": "glass",
              "appearanceCode": "TR1-GLASS_ONLY",
              "unadaptedMask": true
            }
        """.trimIndent()
        val migrated = MixRecipe.fromJsonString(legacyJson)
        assertEquals("TR1-GLASS_ONLY", migrated.appearanceCodeFor("glass"))
        assertEquals("", migrated.appearanceCodeFor("toast"))
        assertTrue(migrated.unadaptedMaskFor("glass"))
        assertTrue(!migrated.unadaptedMaskFor("toast"))

        val switchedToToast = migrated.withPrimaryStyle("toast")
        assertEquals("toast", switchedToToast.primaryStyleId)
        assertEquals("", switchedToToast.appearanceCode)
        assertTrue(!switchedToToast.unadaptedMask)

        val editedToast = switchedToToast
            .withAppearanceCodeFor("toast", "TR1-TOAST_WARM")
            .withUnadaptedMaskFor("toast", false)
        val backToGlass = editedToast.withPrimaryStyle("glass")
        assertEquals("TR1-GLASS_ONLY", backToGlass.appearanceCode)
        assertTrue(backToGlass.unadaptedMask)
        assertEquals("TR1-TOAST_WARM", backToGlass.appearanceCodeFor("toast"))
        assertEquals("TR1-GLASS_ONLY", MixRecipe.fromJsonString(backToGlass.toJsonString()).appearanceCodeFor("glass"))
        assertEquals("TR1-TOAST_WARM", MixRecipe.fromJsonString(backToGlass.toJsonString()).appearanceCodeFor("toast"))
    }

    @Test
    fun scopesBackdropSupportAndCuratedPresetsPerStyle() {
        val backdropStyles = listOf(
            "glass", "clear", "line", "dotmatrix", "sketch", "sticker",
            "mac84", "clearvoxel", "win95", "plush", "origami",
        )
        for (style in backdropStyles) {
            assertTrue("backdrop style $style must enable backdrop", com.alice.toast.ToastAppearanceBridge.supportsBackdrop(style))
        }
        val solidStyles = listOf(
            "toast", "sugar", "voxel", "light", "fangwu", "liuli", "crystal",
            "kcute", "blackgold", "braun", "ios6", "minimal", "spatial",
        )
        for (solid in solidStyles) {
            assertTrue("solid style $solid must not enable backdrop", !com.alice.toast.ToastAppearanceBridge.supportsBackdrop(solid))
        }

        val bannedIds = setOf(
            "bd_riso", "bd_halftone", "bd_gouache", "bd_extrude", "bd_dunhuang",
            "pop_comic", "pop_newspaper", "ds_riso", "ds_halftone", "ds_gouache",
            "ds_extrude", "ds_bayer", "tone_ink", "tone_phosphor",
        )

        com.alice.toast.GlassPresetGroup.entries.forEach { group ->
            val specs = com.alice.toast.curatedGlassPresetSpecs(group)
            assertTrue("group ${group.name} must not be empty", specs.isNotEmpty())
            specs.forEach { (id, _) ->
                assertTrue("group ${group.name} must exclude destructive id $id", id !in bannedIds)
            }
        }
        val featuredIds = com.alice.toast.curatedGlassPresetSpecs(com.alice.toast.GlassPresetGroup.FEATURED).map { it.first }.toSet()
        val glassGroupIds = com.alice.toast.curatedGlassPresetSpecs(com.alice.toast.GlassPresetGroup.GLASS).map { it.first }.toSet()
        assertTrue("FEATURED must include crystal bubble preset", "glass_crystal_bubble" in featuredIds)
        assertTrue("GLASS must include crystal bubble preset", "glass_crystal_bubble" in glassGroupIds)
        assertTrue("FEATURED must include glass preset", "clear_original" in featuredIds)
        assertTrue("FEATURED must include jade/porcelain preset", "plate_jade_white" in featuredIds && "plate_porcelain_blue" in featuredIds)
        assertTrue("FEATURED must include material preset", "plate_leather_gold" in featuredIds && "plate_carbon_titanium" in featuredIds)
        assertTrue("FEATURED must include hardware preset", "keycap_dark" in featuredIds && "bezel_gold" in featuredIds)

        val glassPresets = com.alice.toast.curatedPresetSpecsForStyle("glass", hasBackdrop = true)
        assertTrue("glass preset count should be rich", glassPresets.size >= 80)
        glassPresets.forEach { (id, _) ->
            assertTrue("glass must exclude destructive id $id", id !in bannedIds)
        }

        for (style in listOf("line", "sticker", "sketch", "dotmatrix", "mac84", "clearvoxel", "win95", "plush", "origami")) {
            val specs = com.alice.toast.curatedPresetSpecsForStyle(style, hasBackdrop = true)
            assertTrue("$style curated presets must be substantial", specs.size >= 12)
            specs.forEach { (id, _) ->
                assertTrue("$style must exclude destructive id $id", id !in bannedIds)
            }
        }

        val toastPresets = com.alice.toast.curatedPresetSpecsForStyle("toast", hasBackdrop = false)
        val fangwuPresets = com.alice.toast.curatedPresetSpecsForStyle("fangwu", hasBackdrop = false)
        assertEquals(18, toastPresets.size)
        assertEquals(18, fangwuPresets.size)
        assertTrue("solid packs must include crystal bubble and gloss overlay presets", toastPresets.any { it.first == "tone_crystal_bubble" } && toastPresets.any { it.first == "tone_water_droplet" } && toastPresets.any { it.first == "tone_gloss_arc" })
    }
}
