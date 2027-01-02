package com.alice.toast.assistant.itz

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ItzMergerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun mergeReplacesEntireThemeWhileKeepingOfficialSkeletonAndClearingBackdrop() {
        val source = writeZipFile(
            "toast.itz",
            mapOf(
                "description.xml" to "<theme><title>源主题</title></theme>".toByteArray(),
                "key" to "wrong-key".toByteArray(),
                "icons/com.tencent.mm.png" to "toast-icon".toByteArray(),
                "launcher/iconsize.xml" to "toast-size".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "official_base.itz",
            mapOf(
                "description.xml" to "<theme><title>官方底包</title></theme>".toByteArray(),
                "key" to "official-key".toByteArray(),
                "Style/sub/icons/old.png" to "drop-me".toByteArray(),
                "icons/old.png" to "old-icon".toByteArray(),
                "launcher/icon_mask.png" to "keep-mask".toByteArray(),
                "launcher/icon_mask_4x7_rectangle_big_1x1.png" to "drop-4x7".toByteArray(),
                "launcher/icon_mask_5x9_rectangle_small_1x1.png" to "drop-5x9".toByteArray(),
                "launcher/xxxhdpi/icon_mask.png" to "drop-3x-mask".toByteArray(),
                "launcher/icon_mask_two.png" to "drop-mask-two".toByteArray(),
                "launcher/icon_bg_one.png" to "white-plate".toByteArray(),
                "launcher/iconsize.xml" to "old-size".toByteArray(),
                "preview/orig.jpg" to "orig-preview".toByteArray(),
                "wallpaper/orig.jpg" to "orig-wall".toByteArray(),
                "lockscreen" to "orig-lock".toByteArray(),
                "com.android.systemui" to "orig-sysui".toByteArray(),
                "com.bbk.launcher2" to "orig-launcher".toByteArray(),
                "vivo" to "orig-vivo".toByteArray(),
            ),
        )
        val outFile = File(tempFolder.root, "out_minimal.itz")
        val report = ItzMerger.merge(
            sourceItz = source,
            baseTemplate = base,
            outputFile = outFile,
        )
        assertEquals(1, report.includedIconCount)
        assertEquals(0, report.skippedIconCount)

        ZipFile(outFile).use { zOut ->
            assertEquals(
                "<theme><title>官方底包</title></theme>",
                zOut.getInputStream(zOut.getEntry("description.xml")).readBytes().toString(Charsets.UTF_8),
            )
            assertEquals("official-key", zOut.getInputStream(zOut.getEntry("key")).readBytes().toString(Charsets.UTF_8))
            assertArrayEquals("toast-icon".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.tencent.mm.png")).readBytes())
            assertArrayEquals("toast-size".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/iconsize.xml")).readBytes())
            assertArrayEquals("keep-mask".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/icon_mask.png")).readBytes())
            assertNull(zOut.getEntry("launcher/icon_mask_4x7_rectangle_big_1x1.png"))
            assertNull(zOut.getEntry("launcher/icon_mask_5x9_rectangle_small_1x1.png"))
            assertNull(zOut.getEntry("launcher/xxxhdpi/icon_mask.png"))
            assertNull(zOut.getEntry("launcher/icon_mask_two.png"))
            // Source had no preview/, so placeholder preview is kept for iTheme thumbnail safety.
            assertArrayEquals("orig-preview".toByteArray(), zOut.getInputStream(zOut.getEntry("preview/orig.jpg")).readBytes())
            // Placeholder modules and Style/ are always stripped.
            assertNull(zOut.getEntry("icons/old.png"))
            assertNull(zOut.getEntry("Style/sub/icons/old.png"))
            assertNull(zOut.getEntry("wallpaper/orig.jpg"))
            assertNull(zOut.getEntry("lockscreen"))
            assertNull(zOut.getEntry("com.android.systemui"))
            assertNull(zOut.getEntry("com.bbk.launcher2"))
            // Base `vivo` is preserved as part of T/ placeholder MD5 checksum skeleton.
            assertArrayEquals("orig-vivo".toByteArray(), zOut.getInputStream(zOut.getEntry("vivo")).readBytes())
            assertFalse(ItzModule.SYSTEM_UI in report.appliedModules)
            // Standard backdrop entries are always cleared to fully transparent 168x168 RGBA PNGs.
            assertTrue(isFullyTransparentPng(zOut.getInputStream(zOut.getEntry("launcher/icon_bg_one.png")).readBytes()))
            for (slot in ItzEntryClassifier.STANDARD_BACKDROP_ENTRIES) {
                val entry = zOut.getEntry(slot)
                assertNotNull("Missing transparent backdrop $slot", entry)
                assertTrue(
                    "Backdrop $slot is not fully transparent",
                    isFullyTransparentPng(zOut.getInputStream(entry).readBytes()),
                )
            }
        }
    }

    @Test
    fun mergeFiltersInstalledPackagesPreservesSystemAliasesAndTogglesDynamicIcons() {
        val source = writeZipFile(
            "toast_full.itz",
            mapOf(
                "icons/com.ss.android.ugc.aweme.png" to "douyin".toByteArray(),
                "icons/com.ss.android.ugc.aweme.splash.SplashActivity.png" to "douyin-act".toByteArray(),
                "icons/com.bbk.calendar.png" to "cal-static".toByteArray(),
                "icons/com.bbk.calendar_1x2.png" to "cal-1x2".toByteArray(),
                "icons/com.android.dialer.png" to "dialer".toByteArray(),
                "icons/com.android.dialer.BBKTwelveKeyDialer.png" to "dialer-bbk".toByteArray(),
                "icons/com.bbk.calculator.png" to "calc-bbk".toByteArray(),
                "icons/com.vivo.notes.png" to "notes-vivo".toByteArray(),
                "icons/com.android.VideoPlayer.png" to "video-android".toByteArray(),
                "icons/com.uninstalled.app.png" to "drop-app".toByteArray(),
                "icons/generic_folder.png" to "keep-generic".toByteArray(),
                "icons/dynamic_icon/com.bbk.calendar/1.png" to "dyn-cal".toByteArray(),
                "icons/dynamic_icon/com.uninstalled.clock/clock_dial.png" to "dyn-drop".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "base.itz",
            mapOf(
                "description.xml" to "<theme><title>底包</title></theme>".toByteArray(),
                "icons/old.png" to "old".toByteArray(),
            ),
        )

        val installed = setOf(
            "com.ss.android.ugc.aweme",
            "com.bbk.calendar",
            "com.android.contacts",
            "com.android.bbkcalculator",
            "com.android.notes",
            "com.vivo.video",
        )
        val outDefault = File(tempFolder.root, "out_installed_default.itz")
        val rDefault = ItzMerger.merge(
            source,
            base,
            outDefault,
            ItzMergeOptions(installedPackages = installed),
        )
        assertFalse(ItzMergeOptions().includeDynamicIcons)
        assertEquals(10, rDefault.includedIconCount)
        assertEquals(1, rDefault.skippedIconCount)
        assertEquals(0, rDefault.includedDynamicCount)
        assertEquals(2, rDefault.skippedDynamicCount)
        ZipFile(outDefault).use { zOut ->
            assertNotNull(zOut.getEntry("icons/com.ss.android.ugc.aweme.png"))
            assertNotNull(zOut.getEntry("icons/com.ss.android.ugc.aweme.splash.SplashActivity.png"))
            assertNotNull(zOut.getEntry("icons/com.bbk.calendar.png"))
            assertNotNull(zOut.getEntry("icons/com.bbk.calendar_1x2.png"))
            assertNotNull(zOut.getEntry("icons/com.android.dialer.png"))
            assertNotNull(zOut.getEntry("icons/com.android.dialer.BBKTwelveKeyDialer.png"))
            assertNotNull(zOut.getEntry("icons/com.bbk.calculator.png"))
            assertNotNull(zOut.getEntry("icons/com.vivo.notes.png"))
            assertNotNull(zOut.getEntry("icons/com.android.VideoPlayer.png"))
            assertNotNull(zOut.getEntry("icons/generic_folder.png"))
            assertNull(zOut.getEntry("icons/dynamic_icon/com.bbk.calendar/1.png"))
            assertNull(zOut.getEntry("icons/com.uninstalled.app.png"))
            assertNull(zOut.getEntry("icons/dynamic_icon/com.uninstalled.clock/clock_dial.png"))
            assertNotNull(zOut.getEntry("launcher/icon_mask.png"))
        }

        val outWithDyn = File(tempFolder.root, "out_installed_dyn.itz")
        val rWithDyn = ItzMerger.merge(
            source,
            base,
            outWithDyn,
            ItzMergeOptions(
                includeDynamicIcons = true,
                installedPackages = installed,
            ),
        )
        assertEquals(1, rWithDyn.includedDynamicCount)
        assertEquals(1, rWithDyn.skippedDynamicCount)
        ZipFile(outWithDyn).use { zOut ->
            assertNotNull(zOut.getEntry("icons/com.bbk.calendar.png"))
            assertNotNull(zOut.getEntry("icons/dynamic_icon/com.bbk.calendar/1.png"))
            assertNull(zOut.getEntry("icons/dynamic_icon/com.uninstalled.clock/clock_dial.png"))
        }
    }

    @Test
    fun systemPackageAliasesMatchClockAndCalendarBidirectionally() {
        val installedReverse = setOf("com.android.deskclock", "com.android.calendar")
        assertTrue(ItzEntryClassifier.matchesInstalledPackage("icons/dynamic_icon/com.android.BBKClock/clock.xml", installedReverse))
        assertTrue(ItzEntryClassifier.matchesInstalledPackage("icons/dynamic_icon/com.bbk.calendar/1.png", installedReverse))

        val installedVivo = setOf("com.android.bbkclock", "com.bbk.calendar")
        assertTrue(ItzEntryClassifier.matchesInstalledPackage("icons/dynamic_icon/com.android.deskclock/clock.xml", installedVivo))
        assertTrue(ItzEntryClassifier.matchesInstalledPackage("icons/dynamic_icon/com.android.calendar/1.png", installedVivo))
        // OriginOS 7 colortone dynamic icons and dark dynamic icon variants
        assertTrue(ItzEntryClassifier.isDynamicIconEntry("icons/cold/dynamic_icon/com.bbk.calendar/1.png"))
        assertFalse(ItzEntryClassifier.isStaticIconFile("icons/monster/dynamic_icon/com.bbk.calendar/1.png"))
        assertTrue(ItzEntryClassifier.matchesInstalledPackage("icons/warm/dynamic_icon/com.bbk.calendar/1.png", installedVivo))
        assertFalse(ItzEntryClassifier.matchesInstalledPackage("icons/neutral/dynamic_icon/com.uninstalled.app/1.png", installedVivo))
        // OriginOS 7 dialer dynamic icon directory maps to com.android.contacts / com.android.dialer.
        assertTrue(
            ItzEntryClassifier.matchesInstalledPackage(
                "icons/dynamic_icon/com.android.dialer.TwelveKeyDialer/single_2x2_0.png",
                setOf("com.android.contacts"),
            ),
        )
        assertTrue(
            ItzEntryClassifier.matchesInstalledPackage(
                "style/1/icons/dynamic_icon/com.android.dialer.TwelveKeyDialer/dark/single_2x2_0.png",
                setOf("com.android.dialer"),
            ),
        )
        assertFalse(
            ItzEntryClassifier.matchesInstalledPackage(
                "icons/dynamic_icon/com.android.dialer.TwelveKeyDialer/single_2x2_0.png",
                installedVivo,
            ),
        )
        assertTrue(ItzEntryClassifier.isDarkIconEntry("icons/dynamic_icon/com.bbk.calendar/dark/1.png"))
        assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_1x1_0"))
        assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_1x2_1"))
    }

    @Test
    fun mergeFullThemeSelectiveModulesDropsUnselectedAndInjectsFallbackMask() {
        val source = writeZipFile(
            "full_theme_src.itz",
            mapOf(
                "description.xml" to "<theme><title>源完整主题</title></theme>".toByteArray(),
                "icons/com.android.camera.png" to "cam-icon".toByteArray(),
                "wallpaper/default_wallpaper.jpg" to "src-wall".toByteArray(),
                "preview/p0.jpg" to "src-preview".toByteArray(),
                "lockscreen" to "src-lock".toByteArray(),
                "com.android.systemui" to "src-sysui".toByteArray(),
                "vivo" to "src-vivo".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "base_no_mask.itz",
            mapOf(
                "description.xml" to "<theme><title>官方占位</title></theme>".toByteArray(),
                "key" to "keep-key".toByteArray(),
                "style/1/icons/old.png" to "drop-style-1".toByteArray(),
                "icons/old.png" to "old-icon".toByteArray(),
                "preview/base_preview.jpg" to "base-preview".toByteArray(),
                "lockscreen" to "base-lock".toByteArray(),
            ),
        )
        val outFile = File(tempFolder.root, "out_selective.itz")
        val report = ItzMerger.merge(
            source,
            base,
            outFile,
            ItzMergeOptions(selectedModules = setOf(ItzModule.ICONS, ItzModule.SYSTEM_UI)),
        )
        assertEquals(setOf(ItzModule.ICONS, ItzModule.SYSTEM_UI), report.appliedModules)

        ZipFile(outFile).use { zOut ->
            assertEquals("keep-key", zOut.getInputStream(zOut.getEntry("key")).readBytes().toString(Charsets.UTF_8))
            assertNull(zOut.getEntry("style/1/icons/old.png"))
            assertNull(zOut.getEntry("icons/old.png"))
            assertArrayEquals("cam-icon".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.android.camera.png")).readBytes())
            assertArrayEquals("src-sysui".toByteArray(), zOut.getInputStream(zOut.getEntry("com.android.systemui")).readBytes())
            assertNull(zOut.getEntry("vivo"))
            assertNull(zOut.getEntry("wallpaper/default_wallpaper.jpg"))
            assertNull(zOut.getEntry("lockscreen"))
            // PREVIEW entries are always copied from source regardless of HOME_WALLPAPER selection.
            assertArrayEquals("src-preview".toByteArray(), zOut.getInputStream(zOut.getEntry("preview/p0.jpg")).readBytes())
            assertNull(zOut.getEntry("preview/base_preview.jpg"))

            val maskEntry = zOut.getEntry("launcher/icon_mask.png")
            assertNotNull(maskEntry)
            val maskBytes = zOut.getInputStream(maskEntry).readBytes()
            assertEquals(168, ItzInspector.readPngWidth(maskBytes))
            assertEquals(168, ByteBuffer.wrap(maskBytes, 20, 4).int)
            assertFalse(isFullyTransparentPng(maskBytes))
        }
    }

    @Test
    fun mergeFullThemeReplacesSourcePreviewAndWallpaperWithoutKeepingBase() {
        val source = writeZipFile(
            "full_all.itz",
            mapOf(
                "icons/com.android.camera.png" to "cam-icon".toByteArray(),
                "wallpaper/default_wallpaper.jpg" to "src-wall".toByteArray(),
                "preview/p0.jpg" to "src-preview".toByteArray(),
                "lockscreen" to "src-lock".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "base_all.itz",
            mapOf(
                "description.xml" to "<theme><title>官方占位</title></theme>".toByteArray(),
                "key" to "keep-key".toByteArray(),
                "wallpaper/base.jpg" to "base-wall".toByteArray(),
                "preview/base_preview.jpg" to "base-preview".toByteArray(),
                "lockscreen" to "base-lock".toByteArray(),
            ),
        )
        val outFile = File(tempFolder.root, "out_all.itz")
        ItzMerger.merge(source, base, outFile)

        ZipFile(outFile).use { zOut ->
            assertArrayEquals("src-wall".toByteArray(), zOut.getInputStream(zOut.getEntry("wallpaper/default_wallpaper.jpg")).readBytes())
            assertArrayEquals("src-preview".toByteArray(), zOut.getInputStream(zOut.getEntry("preview/p0.jpg")).readBytes())
            assertArrayEquals("src-lock".toByteArray(), zOut.getInputStream(zOut.getEntry("lockscreen")).readBytes())
            assertNull(zOut.getEntry("wallpaper/base.jpg"))
            assertNull(zOut.getEntry("preview/base_preview.jpg"))
            assertNull(zOut.getEntry("compatMix"))
        }
    }

    @Test
    fun mergeSplitsHomeAndLockWallpaperAndHandlesCloneFlag() {
        val source = writeZipFile(
            "split_wall.itz",
            mapOf(
                "icons/com.tencent.mm.png" to "mm".toByteArray(),
                "launcher/clone_flag_badge.png" to "clone-badge".toByteArray(),
                "launcher/workspace_cfg.xml" to "<ws/>".toByteArray(),
                "wallpaper/default_wallpaper.jpg" to "home-wall".toByteArray(),
                "wallpaper/default_lock_wallpaper.png" to "lock-wall".toByteArray(),
                "preview/p0.jpg" to "src-preview".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "split_base.itz",
            mapOf(
                "description.xml" to "<theme><title>底包</title></theme>".toByteArray(),
                "preview/base_preview.jpg" to "base-preview".toByteArray(),
            ),
        )

        val lockOnly = File(tempFolder.root, "lock_only.itz")
        ItzMerger.merge(
            source,
            base,
            lockOnly,
            ItzMergeOptions(selectedModules = setOf(ItzModule.LOCK_WALLPAPER)),
        )
        ZipFile(lockOnly).use { zOut ->
            assertNotNull(zOut.getEntry("wallpaper/default_lock_wallpaper.png"))
            assertNull(zOut.getEntry("wallpaper/default_wallpaper.jpg"))
            assertNotNull(zOut.getEntry("preview/p0.jpg"))
            assertNull(zOut.getEntry("preview/base_preview.jpg"))
            assertNull(zOut.getEntry("launcher/clone_flag_badge.png"))
            assertNull(zOut.getEntry("compatMix"))
        }

        val iconsOnly = File(tempFolder.root, "icons_clone.itz")
        ItzMerger.merge(
            source,
            base,
            iconsOnly,
            ItzMergeOptions(
                selectedModules = setOf(ItzModule.ICONS, ItzModule.HOME_WALLPAPER),
                cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME,
            ),
        )
        ZipFile(iconsOnly).use { zOut ->
            assertNotNull(zOut.getEntry("launcher/clone_flag_badge.png"))
            assertNull(zOut.getEntry("launcher/workspace_cfg.xml"))
            assertNotNull(zOut.getEntry("wallpaper/default_wallpaper.jpg"))
            assertNull(zOut.getEntry("wallpaper/default_lock_wallpaper.png"))
            assertNotNull(zOut.getEntry("preview/p0.jpg"))
            assertNull(zOut.getEntry("preview/base_preview.jpg"))
            assertNull(zOut.getEntry("compatMix"))
        }

        val launcherOnly = File(tempFolder.root, "launcher_only.itz")
        ItzMerger.merge(
            source,
            base,
            launcherOnly,
            ItzMergeOptions(selectedModules = setOf(ItzModule.LAUNCHER)),
        )
        ZipFile(launcherOnly).use { zOut ->
            assertNull(zOut.getEntry("launcher/clone_flag_badge.png"))
            assertNotNull(zOut.getEntry("launcher/workspace_cfg.xml"))
            val compat = zOut.getEntry("compatMix")
            assertNotNull(compat)
            assertEquals(0L, compat.size)
        }
    }

    @Test
    fun mergePromotesStyle1IconsRespectsDarkToggleAndProtectsSizeVariants() {
        val source = writeZipFile(
            "style_dark_variants.itz",
            mapOf(
                "icons/com.tencent.mm.png" to "direct-mm".toByteArray(),
                "icons/dark/com.tencent.mm.png" to "dark-mm".toByteArray(),
                "icons/com.foo_bar.app_1x1.png" to "fb-1x1".toByteArray(),
                "icons/com.foo_bar.app_single_1x1.png" to "fb-s1".toByteArray(),
                "icons/com.foo_bar.app_single_2x2.png" to "fb-s2".toByteArray(),
                "icons/com.uninstalled.pkg_single_1x1.png" to "drop-s1".toByteArray(),
                "style/1/icons/com.tencent.mm.png" to "style-mm-should-lose".toByteArray(),
                "style/1/icons/com.eg.android.AlipayGphone.png" to "style-alipay".toByteArray(),
                "style/1/icons/dark/com.eg.android.AlipayGphone.png" to "style-dark-alipay".toByteArray(),
                "style/1/launcher/drop_me.xml" to "<drop/>".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "base_style.itz",
            mapOf(
                "description.xml" to "<theme><title>底包</title></theme>".toByteArray(),
                "style/1/icons/base_old.png" to "drop-base-style".toByteArray(),
                "Style/2/icons/base_old2.png" to "drop-base-style2".toByteArray(),
            ),
        )
        val installed = setOf("com.tencent.mm", "com.foo_bar.app", "com.eg.android.AlipayGphone")

        val keepDark = File(tempFolder.root, "keep_dark.itz")
        val keepReport = ItzMerger.merge(
            source,
            base,
            keepDark,
            ItzMergeOptions(installedPackages = installed, preserveDarkIcons = true),
        )
        assertEquals(7, keepReport.includedIconCount)
        assertEquals(1, keepReport.skippedIconCount)
        ZipFile(keepDark).use { zOut ->
            assertArrayEquals("direct-mm".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.tencent.mm.png")).readBytes())
            assertArrayEquals("dark-mm".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/dark/com.tencent.mm.png")).readBytes())
            assertArrayEquals("style-alipay".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.eg.android.AlipayGphone.png")).readBytes())
            assertArrayEquals("style-dark-alipay".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/dark/com.eg.android.AlipayGphone.png")).readBytes())
            assertNotNull(zOut.getEntry("icons/com.foo_bar.app_1x1.png"))
            assertNotNull(zOut.getEntry("icons/com.foo_bar.app_single_1x1.png"))
            assertNotNull(zOut.getEntry("icons/com.foo_bar.app_single_2x2.png"))
            assertNull(zOut.getEntry("icons/com.uninstalled.pkg_single_1x1.png"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_b_s0_2x2"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_single_2x1"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_single_1x2"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_single"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_2x1"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_1x2"))
            assertEquals("com.foo_bar.app", ItzEntryClassifier.stripSizeVariantSuffix("com.foo_bar.app_2x2"))
            val allNames = zOut.entries().toList().map { it.name.lowercase() }
            assertFalse("Output must not retain style/ entries", allNames.any { it.startsWith("style/") })
        }

        val stripDark = File(tempFolder.root, "strip_dark.itz")
        val stripReport = ItzMerger.merge(
            source,
            base,
            stripDark,
            ItzMergeOptions(installedPackages = installed, preserveDarkIcons = false),
        )
        assertEquals(5, stripReport.includedIconCount)
        assertEquals(1, stripReport.skippedIconCount)
        ZipFile(stripDark).use { zOut ->
            assertNull(zOut.getEntry("icons/dark/com.tencent.mm.png"))
            assertNull(zOut.getEntry("icons/dark/com.eg.android.AlipayGphone.png"))
            assertNotNull(zOut.getEntry("icons/com.eg.android.AlipayGphone.png"))
        }
    }

    @Test
    fun mergeStatusBarIsMutuallyExclusiveWithSystemUiAndInjectsCompatMix() {
        val srcSysUi = buildZipBytes(
            mapOf(
                "res/drawable-xxhdpi/vivo_battery_100.png" to "src-bat".toByteArray(),
                "res/drawable-xxhdpi/qs_tile.png" to "src-qs".toByteArray(),
                "theme_values.xml" to "<vivo_theme_values><color name=\"vivo_battery_color\">#ff00ff00</color><color name=\"qs_bg\">#ff111111</color></vivo_theme_values>".toByteArray(),
            ),
        )
        val baseSysUi = buildZipBytes(
            mapOf(
                "res/drawable-xxhdpi/vivo_battery_100.png" to "base-bat".toByteArray(),
                "res/drawable-xxhdpi/qs_keep.png" to "base-qs".toByteArray(),
                "theme_values.xml" to "<vivo_theme_values><color name=\"vivo_battery_color\">#ffffffff</color><color name=\"qs_bg\">#ff222222</color></vivo_theme_values>".toByteArray(),
            ),
        )
        val source = writeZipFile(
            "sb_source.itz",
            mapOf(
                "com.android.systemui" to srcSysUi,
                "vivo" to "src-vivo".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "sb_base.itz",
            mapOf(
                "description.xml" to "<theme><title>底包</title></theme>".toByteArray(),
                "com.android.systemui" to baseSysUi,
            ),
        )

        // Default excludes STATUS_BAR
        assertFalse(ItzModule.STATUS_BAR in ItzMergeOptions().selectedModules)
        // Selecting both SYSTEM_UI and STATUS_BAR keeps SYSTEM_UI and drops STATUS_BAR
        val bothOptions = ItzMergeOptions(selectedModules = setOf(ItzModule.SYSTEM_UI, ItzModule.STATUS_BAR))
        assertEquals(
            setOf(ItzModule.SYSTEM_UI),
            bothOptions.effectiveModules(setOf(ItzModule.SYSTEM_UI, ItzModule.STATUS_BAR)),
        )
        val bothOut = File(tempFolder.root, "both_sysui.itz")
        val bothReport = ItzMerger.merge(source, base, bothOut, bothOptions)
        assertEquals(setOf(ItzModule.SYSTEM_UI), bothReport.appliedModules)
        ZipFile(bothOut).use { zOut ->
            val sysUiEntry = zOut.getEntry("com.android.systemui")
            assertEquals(ZipEntry.STORED, sysUiEntry.method)
            assertArrayEquals(srcSysUi, zOut.getInputStream(sysUiEntry).readBytes())
            assertNull(zOut.getEntry("vivo"))
            assertEquals(0L, zOut.getEntry("compatMix").size)
        }

        // Selecting STATUS_BAR only merges nested com.android.systemui and skips full SYSTEM_UI
        val sbOut = File(tempFolder.root, "sb_only.itz")
        val sbReport = ItzMerger.merge(
            source,
            base,
            sbOut,
            ItzMergeOptions(selectedModules = setOf(ItzModule.STATUS_BAR)),
        )
        assertEquals(setOf(ItzModule.STATUS_BAR), sbReport.appliedModules)
        ZipFile(sbOut).use { zOut ->
            assertNull(zOut.getEntry("vivo"))
            assertEquals(0L, zOut.getEntry("compatMix").size)
            val nestedFile = tempFolder.newFile("nested_out.zip")
            nestedFile.writeBytes(zOut.getInputStream(zOut.getEntry("com.android.systemui")).readBytes())
            ZipFile(nestedFile).use { nested ->
                assertArrayEquals("src-bat".toByteArray(), nested.getInputStream(nested.getEntry("res/drawable-xxhdpi/vivo_battery_100.png")).readBytes())
                assertArrayEquals("base-qs".toByteArray(), nested.getInputStream(nested.getEntry("res/drawable-xxhdpi/qs_keep.png")).readBytes())
                assertNull(nested.getEntry("res/drawable-xxhdpi/qs_tile.png"))
                val xml = nested.getInputStream(nested.getEntry("theme_values.xml")).readBytes().toString(Charsets.UTF_8)
                assertTrue(xml.contains("#ff00ff00"))
                assertTrue(xml.contains("#ff222222"))
                assertFalse(xml.contains("#ff111111"))
            }
        }
    }

    @Test
    fun exportStandaloneItzKeepsSourceSkeletonNormalizesStyle1ClearsBackdropAndExtractsStatusBar() {
        val srcSysUi = buildZipBytes(
            mapOf(
                "res/drawable-xxhdpi/vivo_battery_80.png" to "src-bat-80".toByteArray(),
                "res/drawable-xxhdpi/qs_drop.png" to "drop-qs".toByteArray(),
                "theme_values.xml" to "<vivo_theme_values><color name=\"vivo_battery_color\">#ff00ccff</color><color name=\"qs_bg\">#ff111111</color></vivo_theme_values>".toByteArray(),
            ),
        )
        val source = writeZipFile(
            "standalone_src.itz",
            mapOf(
                "description.xml" to "<theme><title>独立源包</title></theme>".toByteArray(),
                "key" to "source-key".toByteArray(),
                "icons/com.tencent.mm.png" to "mm".toByteArray(),
                "icons/dark/com.tencent.mm.png" to "mm-dark".toByteArray(),
                "style/1/icons/com.eg.android.AlipayGphone.png" to "alipay-style".toByteArray(),
                "style/1/launcher/iconsize.xml" to "<iconsize><width>168</width><height>168</height></iconsize>".toByteArray(),
                "style/1/launcher/icon_mask.png" to "style-mask".toByteArray(),
                "style/1/launcher/clone_flag_normal.png" to "style-clone".toByteArray(),
                "style/1/launcher/workspace_drop.xml" to "<drop/>".toByteArray(),
                "launcher/icon_bg_one.png" to "white-plate".toByteArray(),
                "preview/p0.jpg" to "src-prev".toByteArray(),
                "com.android.systemui" to srcSysUi,
                "com.android.keyguard/lock.xml" to "<lock/>".toByteArray(),
                "wallpapers/default_lock_wallpaper.png" to "lock-wp".toByteArray(),
                "font/custom.ttf" to byteArrayOf(7, 8),
            ),
        )
        val out = File(tempFolder.root, "standalone_out.itz")
        val report = ItzMerger.exportStandaloneItz(
            sourceItz = source,
            outputFile = out,
            options = ItzMergeOptions(
                selectedModules = setOf(
                    ItzModule.ICONS,
                    ItzModule.STATUS_BAR,
                    ItzModule.LOCKSCREEN,
                    ItzModule.LOCK_WALLPAPER,
                    ItzModule.FONTS,
                ),
                preserveDarkIcons = false,
                cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME,
            ),
        )
        assertEquals(2, report.includedIconCount)
        assertTrue(ItzModule.STATUS_BAR in report.appliedModules)
        assertFalse(ItzModule.SYSTEM_UI in report.appliedModules)
        assertTrue(ItzModule.LOCKSCREEN in report.appliedModules)
        assertTrue(ItzModule.LOCK_WALLPAPER in report.appliedModules)
        assertTrue(ItzModule.FONTS in report.appliedModules)

        ZipFile(out).use { zOut ->
            assertEquals("<theme><title>独立源包</title></theme>", zOut.getInputStream(zOut.getEntry("description.xml")).readBytes().toString(Charsets.UTF_8))
            assertEquals("source-key", zOut.getInputStream(zOut.getEntry("key")).readBytes().toString(Charsets.UTF_8))
            assertNotNull(zOut.getEntry("icons/com.tencent.mm.png"))
            assertNull(zOut.getEntry("icons/dark/com.tencent.mm.png"))
            assertArrayEquals("alipay-style".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.eg.android.AlipayGphone.png")).readBytes())
            assertArrayEquals("style-mask".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/icon_mask.png")).readBytes())
            assertArrayEquals("style-clone".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal.png")).readBytes())
            assertNotNull(zOut.getEntry("launcher/iconsize.xml"))
            assertNull(zOut.getEntry("launcher/workspace_drop.xml"))
            assertTrue(isFullyTransparentPng(zOut.getInputStream(zOut.getEntry("launcher/icon_bg_one.png")).readBytes()))
            assertNotNull(zOut.getEntry("preview/p0.jpg"))
            assertNotNull(zOut.getEntry("com.android.keyguard/lock.xml"))
            assertNotNull(zOut.getEntry("wallpapers/default_lock_wallpaper.png"))
            assertNotNull(zOut.getEntry("font/custom.ttf"))
            assertEquals(0L, zOut.getEntry("compatMix").size)
            assertFalse(zOut.entries().toList().any { it.name.lowercase().startsWith("style/") })

            val nestedFile = tempFolder.newFile("standalone_nested.zip")
            nestedFile.writeBytes(zOut.getInputStream(zOut.getEntry("com.android.systemui")).readBytes())
            ZipFile(nestedFile).use { nested ->
                assertNotNull(nested.getEntry("res/drawable-xxhdpi/vivo_battery_80.png"))
                assertNull(nested.getEntry("res/drawable-xxhdpi/qs_drop.png"))
                val xml = nested.getInputStream(nested.getEntry("theme_values.xml")).readBytes().toString(Charsets.UTF_8)
                assertTrue(xml.contains("#ff00ccff"))
                assertFalse(xml.contains("#ff111111"))
            }
        }

        // Failure cleans up partial output file
        val badSource = writeZipFile("bad_standalone.itz", mapOf("../escape.txt" to "boom".toByteArray()))
        val badOut = File(tempFolder.root, "bad_standalone_out.itz")
        var failed = false
        try {
            ItzMerger.exportStandaloneItz(badSource, badOut)
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        assertFalse(badOut.exists())
    }

    @Test
    fun mergePrefersRootLauncherFilesOverStyle1Launcher() {
        val source = writeZipFile(
            "style_launcher_priority.itz",
            mapOf(
                "icons/com.tencent.mm.png" to "mm".toByteArray(),
                "launcher/icon_mask.png" to "root-mask".toByteArray(),
                "style/1/launcher/icon_mask.png" to "style-mask-loses".toByteArray(),
                "style/1/launcher/clone_flag_normal.png" to "style-clone-wins".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "style_launcher_base.itz",
            mapOf("description.xml" to "<theme><title>底包</title></theme>".toByteArray()),
        )
        val out = File(tempFolder.root, "style_launcher_out.itz")
        ItzMerger.merge(source, base, out, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME))
        ZipFile(out).use { zOut ->
            assertArrayEquals("root-mask".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/icon_mask.png")).readBytes())
            assertArrayEquals("style-clone-wins".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal.png")).readBytes())
            assertFalse(zOut.entries().toList().any { it.name.lowercase().startsWith("style/") })
        }
    }

    @Test
    fun mergeAlwaysPreservesBaseVivoWhileStandaloneExportWritesSourceVivo() {
        val source = writeZipFile(
            "vivo_src.itz",
            mapOf(
                "description.xml" to "<theme><title>源主题</title></theme>".toByteArray(),
                "icons/com.tencent.mm.png" to "src-mm".toByteArray(),
                "vivo" to "src-vivo".toByteArray(),
            ),
        )
        val base = writeZipFile(
            "vivo_base.itz",
            mapOf(
                "description.xml" to "<theme><title>官方占位</title></theme>".toByteArray(),
                "key" to "base-key".toByteArray(),
                "vivo" to "base-vivo".toByteArray(),
            ),
        )

        val iconsOnlyOut = File(tempFolder.root, "vivo_icons_only.itz")
        val iconsOnlyReport = ItzMerger.merge(
            source,
            base,
            iconsOnlyOut,
            ItzMergeOptions(selectedModules = setOf(ItzModule.ICONS)),
        )
        assertFalse(ItzModule.SYSTEM_UI in iconsOnlyReport.appliedModules)
        ZipFile(iconsOnlyOut).use { zOut ->
            assertArrayEquals("base-vivo".toByteArray(), zOut.getInputStream(zOut.getEntry("vivo")).readBytes())
            assertNull(zOut.getEntry("compatMix"))
        }

        val allOut = File(tempFolder.root, "vivo_all.itz")
        ItzMerger.merge(source, base, allOut, ItzMergeOptions(selectedModules = ItzModule.entries.toSet()))
        ZipFile(allOut).use { zOut ->
            assertArrayEquals("base-vivo".toByteArray(), zOut.getInputStream(zOut.getEntry("vivo")).readBytes())
        }

        val baseNoVivo = writeZipFile(
            "vivo_base_absent.itz",
            mapOf(
                "description.xml" to "<theme><title>无 vivo 官方占位</title></theme>".toByteArray(),
                "key" to "base-key-no-vivo".toByteArray(),
            ),
        )
        val noVivoOut = File(tempFolder.root, "vivo_dropped_for_absent_base.itz")
        ItzMerger.merge(source, baseNoVivo, noVivoOut, ItzMergeOptions(selectedModules = ItzModule.entries.toSet()))
        assertEquals(null, ItzMerger.verifyBBKThemeCompliance(noVivoOut, baseNoVivo))
        ZipFile(noVivoOut).use { zOut ->
            assertNull(zOut.getEntry("vivo"))
        }

        val standaloneOut = File(tempFolder.root, "vivo_standalone.itz")
        val standaloneReport = ItzMerger.exportStandaloneItz(
            source,
            standaloneOut,
            ItzMergeOptions(selectedModules = setOf(ItzModule.ICONS, ItzModule.SYSTEM_UI)),
        )
        assertFalse(ItzModule.SYSTEM_UI in standaloneReport.appliedModules)
        ZipFile(standaloneOut).use { zOut ->
            assertNull(zOut.getEntry("vivo"))
        }

        val standaloneKeepVivo = File(tempFolder.root, "vivo_standalone_keep.itz")
        val keepReport = ItzMerger.exportStandaloneItz(
            source,
            standaloneKeepVivo,
            ItzMergeOptions(
                selectedModules = setOf(ItzModule.ICONS, ItzModule.SYSTEM_UI),
                stripVivoModule = false,
            ),
        )
        assertTrue(ItzModule.SYSTEM_UI in keepReport.appliedModules)
        ZipFile(standaloneKeepVivo).use { zOut ->
            assertArrayEquals("src-vivo".toByteArray(), zOut.getInputStream(zOut.getEntry("vivo")).readBytes())
        }
    }

    @Test
    fun mergeAndExportUnpackStandaloneIconsZipWithoutEmittingRawNestedZip() {
        val iconsZip = buildZipBytes(
            mapOf(
                "icons/com.tencent.mm.png" to "nested-mm-loses".toByteArray(),
                "icons/com.eg.android.AlipayGphone.png" to "nested-alipay".toByteArray(),
                "icons/dark/com.eg.android.AlipayGphone.png" to "nested-dark-alipay".toByteArray(),
                "style/1/icons/com.ss.android.ugc.aweme.png" to "nested-style-douyin".toByteArray(),
                "style/1/launcher/clone_flag_normal.png" to "nested-clone".toByteArray(),
                "launcher/icon_bg_one.png" to "white-plate".toByteArray(),
            ),
        )
        val source = writeZipFile(
            "standalone_icon_src.itz",
            mapOf(
                "description.xml" to "<theme><id>1800001</id><title>独立图标源</title></theme>".toByteArray(),
                "key" to "src-key".toByteArray(),
                "icons/com.tencent.mm.png" to "root-mm-wins".toByteArray(),
                "themeicon/icons.zip" to iconsZip,
            ),
        )
        val base = writeZipFile(
            "standalone_icon_base.itz",
            mapOf(
                "description.xml" to "<theme><id>100001</id><title>占位T</title></theme>".toByteArray(),
                "key" to "base-key".toByteArray(),
                "vivo" to "base-vivo".toByteArray(),
            ),
        )

        val mergedOut = File(tempFolder.root, "unpacked_merged.itz")
        val mergedReport = ItzMerger.merge(
            source,
            base,
            mergedOut,
            ItzMergeOptions(
                selectedModules = setOf(ItzModule.ICONS),
                installedPackages = setOf("com.tencent.mm", "com.eg.android.AlipayGphone", "com.ss.android.ugc.aweme"),
                preserveDarkIcons = false,
                cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME,
            ),
        )
        assertEquals(3, mergedReport.includedIconCount)
        ZipFile(mergedOut).use { zOut ->
            assertNull(zOut.getEntry("themeicon/icons.zip"))
            assertFalse(zOut.entries().toList().any { it.name.lowercase().startsWith("style/") })
            assertArrayEquals("root-mm-wins".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.tencent.mm.png")).readBytes())
            assertArrayEquals("nested-alipay".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.eg.android.AlipayGphone.png")).readBytes())
            assertNull(zOut.getEntry("icons/dark/com.eg.android.AlipayGphone.png"))
            assertArrayEquals("nested-style-douyin".toByteArray(), zOut.getInputStream(zOut.getEntry("icons/com.ss.android.ugc.aweme.png")).readBytes())
            assertArrayEquals("nested-clone".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal.png")).readBytes())
            assertTrue(isFullyTransparentPng(zOut.getInputStream(zOut.getEntry("launcher/icon_bg_one.png")).readBytes()))
            assertArrayEquals("base-vivo".toByteArray(), zOut.getInputStream(zOut.getEntry("vivo")).readBytes())
        }

        val standaloneOut = File(tempFolder.root, "unpacked_standalone.itz")
        val standaloneReport = ItzMerger.exportStandaloneItz(
            source,
            standaloneOut,
            ItzMergeOptions(selectedModules = setOf(ItzModule.ICONS), preserveDarkIcons = true),
        )
        assertEquals(4, standaloneReport.includedIconCount)
        ZipFile(standaloneOut).use { zOut ->
            assertNull(zOut.getEntry("themeicon/icons.zip"))
            assertNotNull(zOut.getEntry("icons/dark/com.eg.android.AlipayGphone.png"))
            assertEquals("src-key", zOut.getInputStream(zOut.getEntry("key")).readBytes().toString(Charsets.UTF_8))
        }
    }

    @Test
    fun mergeAndExportApplyCloneBadgeModesAndOverrideStandaloneIconsZip() {
        val iconsZip = buildZipBytes(
            mapOf(
                "icons/com.eg.android.AlipayGphone.png" to "nested-alipay".toByteArray(),
                "style/1/launcher/clone_flag_normal.png" to "nested-clone".toByteArray(),
            ),
        )
        val source = writeZipFile(
            "clone_badge_src.itz",
            mapOf(
                "description.xml" to "<theme><title>分身角标源</title></theme>".toByteArray(),
                "icons/com.tencent.mm.png" to "mm".toByteArray(),
                "launcher/clone_flag_normal.png" to "src-clone".toByteArray(),
                "launcher/clone_flag_custom_extra.png" to "src-extra-clone".toByteArray(),
                "style/1/launcher/clone_flag_normal_2_2_b_s0_2x2.png" to "src-style-clone".toByteArray(),
                "themeicon/icons.zip" to iconsZip,
            ),
        )
        val base = writeZipFile(
            "clone_badge_base.itz",
            mapOf(
                "description.xml" to "<theme><title>占位T</title></theme>".toByteArray(),
                "key" to "base-key".toByteArray(),
                "vivo" to "base-vivo".toByteArray(),
            ),
        )

        // FOLLOW_THEME preserves source clone_flag_* entries verbatim.
        val followOut = File(tempFolder.root, "clone_follow.itz")
        ItzMerger.merge(source, base, followOut, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME))
        ZipFile(followOut).use { zOut ->
            assertArrayEquals("src-clone".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal.png")).readBytes())
            assertArrayEquals("src-extra-clone".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_custom_extra.png")).readBytes())
            assertArrayEquals("src-style-clone".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal_2_2_b_s0_2x2.png")).readBytes())
        }

        // HIDDEN strips source/style/nested clone_flag_* and writes 4 STORED transparent PNGs.
        val hiddenOut = File(tempFolder.root, "clone_hidden.itz")
        ItzMerger.merge(source, base, hiddenOut, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.HIDDEN))
        ZipFile(hiddenOut).use { zOut ->
            assertNull(zOut.getEntry("launcher/clone_flag_custom_extra.png"))
            val expectedHidden = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.HIDDEN)
            for (spec in CloneBadgeRenderer.SPECS) {
                val entry = zOut.getEntry(spec.entryPath)
                assertNotNull("Missing ${spec.entryPath}", entry)
                assertEquals(ZipEntry.STORED, entry.method)
                assertArrayEquals(expectedHidden.getValue(spec.entryPath), zOut.getInputStream(entry).readBytes())
            }
        }

        // TOAST_ORANGE overrides themeicon/icons.zip clone flags in standalone export too.
        val orangeOut = File(tempFolder.root, "clone_orange.itz")
        ItzMerger.exportStandaloneItz(source, orangeOut, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.TOAST_ORANGE))
        ZipFile(orangeOut).use { zOut ->
            assertNull(zOut.getEntry("launcher/clone_flag_custom_extra.png"))
            assertNull(zOut.getEntry("themeicon/icons.zip"))
            val expectedOrange = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.TOAST_ORANGE)
            for (spec in CloneBadgeRenderer.SPECS) {
                val entry = zOut.getEntry(spec.entryPath)
                assertNotNull(entry)
                assertEquals(ZipEntry.STORED, entry.method)
                assertArrayEquals(expectedOrange.getValue(spec.entryPath), zOut.getInputStream(entry).readBytes())
            }
        }

        // CUSTOM writes provided overlays and rejects missing overlays with cleanup.
        val customPng = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.FROSTED_WHITE)
        val customOut = File(tempFolder.root, "clone_custom.itz")
        ItzMerger.merge(
            source,
            base,
            customOut,
            ItzMergeOptions(
                cloneBadgeMode = CloneBadgeMode.CUSTOM,
                customCloneBadgeOverlays = customPng,
            ),
        )
        ZipFile(customOut).use { zOut ->
            for (spec in CloneBadgeRenderer.SPECS) {
                assertArrayEquals(customPng.getValue(spec.entryPath), zOut.getInputStream(zOut.getEntry(spec.entryPath)).readBytes())
            }
        }

        val badCustomOut = File(tempFolder.root, "clone_custom_bad.itz")
        var caught = false
        try {
            ItzMerger.exportStandaloneItz(
                source,
                badCustomOut,
                ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.CUSTOM, customCloneBadgeOverlays = emptyMap()),
            )
        } catch (e: IllegalArgumentException) {
            caught = e.message == "请先选择自定义分身角标图片"
        }
        assertTrue(caught)
        assertFalse(badCustomOut.exists())
        assertTrue(ItzEntryClassifier.isCloneFlagEntry("launcher/clone_flag_normal.png"))
        assertTrue(ItzEntryClassifier.isCloneFlagEntry("style/1/launcher/clone_flag_normal.png"))
        assertFalse(ItzEntryClassifier.isCloneFlagEntry("launcher/icon_mask.png"))
    }

    @Test
    fun followThemeCloneBadgeHandlesSourceBaseAndFrostedWhiteFallback() {
        val iconsOnlySource = writeZipFile(
            "no_clone_src.itz",
            mapOf(
                "description.xml" to "<theme><title>无角标源</title></theme>".toByteArray(),
                "icons/com.tencent.mm.png" to "mm".toByteArray(),
            ),
        )
        val sourceWithClone = writeZipFile(
            "with_clone_src.itz",
            mapOf(
                "description.xml" to "<theme><title>有角标源</title></theme>".toByteArray(),
                "icons/com.tencent.mm.png" to "mm".toByteArray(),
                "launcher/clone_flag_normal.png" to "src-clone-flag".toByteArray(),
            ),
        )
        val baseWithClone = writeZipFile(
            "with_clone_base.itz",
            mapOf(
                "description.xml" to "<theme><title>有角标底包</title></theme>".toByteArray(),
                "launcher/clone_flag_normal.png" to "base-clone-flag".toByteArray(),
            ),
        )
        val baseWithoutClone = writeZipFile(
            "no_clone_base.itz",
            mapOf("description.xml" to "<theme><title>无角标底包</title></theme>".toByteArray()),
        )

        // 1. Source ships clone_flag_normal.png -> keeps source, does not overwrite with base or fallback.
        val outSourceWins = File(tempFolder.root, "cf_src_wins.itz")
        ItzMerger.merge(sourceWithClone, baseWithClone, outSourceWins, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME))
        ZipFile(outSourceWins).use { zOut ->
            assertArrayEquals("src-clone-flag".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal.png")).readBytes())
        }

        // 2. Only base ships clone_flag_normal.png -> keeps base in FOLLOW_THEME, drops base in HIDDEN.
        val outBaseWins = File(tempFolder.root, "cf_base_wins.itz")
        ItzMerger.merge(iconsOnlySource, baseWithClone, outBaseWins, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME))
        ZipFile(outBaseWins).use { zOut ->
            assertArrayEquals("base-clone-flag".toByteArray(), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal.png")).readBytes())
        }
        val outBaseOverridden = File(tempFolder.root, "cf_base_overridden.itz")
        ItzMerger.merge(iconsOnlySource, baseWithClone, outBaseOverridden, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.HIDDEN))
        ZipFile(outBaseOverridden).use { zOut ->
            val hidden = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.HIDDEN)
            assertArrayEquals(hidden.getValue("launcher/clone_flag_normal.png"), zOut.getInputStream(zOut.getEntry("launcher/clone_flag_normal.png")).readBytes())
        }

        // 3. Neither source nor base ships clone_flag_normal.png -> injects 4 STORED OFFICIAL overlays.
        val outFallback = File(tempFolder.root, "cf_fallback.itz")
        ItzMerger.merge(iconsOnlySource, baseWithoutClone, outFallback, ItzMergeOptions(cloneBadgeMode = CloneBadgeMode.FOLLOW_THEME))
        ZipFile(outFallback).use { zOut ->
            val expected = CloneBadgeRenderer.renderOverlays(CloneBadgeMode.OFFICIAL)
            for (spec in CloneBadgeRenderer.SPECS) {
                val entry = zOut.getEntry(spec.entryPath)
                assertNotNull("Missing fallback ${spec.entryPath}", entry)
                assertEquals(ZipEntry.STORED, entry.method)
                assertArrayEquals(expected.getValue(spec.entryPath), zOut.getInputStream(entry).readBytes())
            }
        }

        // 4. Default ItzMergeOptions() uses OFFICIAL 256x256 clone badge.
        assertEquals(CloneBadgeMode.OFFICIAL, ItzMergeOptions().cloneBadgeMode)
        val outDefault = File(tempFolder.root, "cf_default_official.itz")
        ItzMerger.merge(iconsOnlySource, baseWithoutClone, outDefault)
        ZipFile(outDefault).use { zOut ->
            val entry = zOut.getEntry("launcher/clone_flag_normal.png")
            assertNotNull(entry)
            assertEquals(ZipEntry.STORED, entry.method)
            val bytes = zOut.getInputStream(entry).readBytes()
            assertEquals(256, ItzInspector.readPngWidth(bytes))
            assertEquals(256, ByteBuffer.wrap(bytes, 20, 4).int)
            assertArrayEquals(CloneBadgeRenderer.renderOverlays(CloneBadgeMode.OFFICIAL).getValue("launcher/clone_flag_normal.png"), bytes)
        }
    }

    private fun isFullyTransparentPng(bytes: ByteArray): Boolean {
        if (bytes.size < 33) return false
        val width = ItzInspector.readPngWidth(bytes) ?: return false
        val height = ByteBuffer.wrap(bytes, 20, 4).int
        val idat = ByteArrayOutputStream()
        var offset = 8
        while (offset + 8 <= bytes.size) {
            val len = ByteBuffer.wrap(bytes, offset, 4).int
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            if (type == "IDAT") idat.write(bytes, offset + 8, len)
            if (type == "IEND") break
            offset += 12 + len
        }
        val inflater = Inflater()
        inflater.setInput(idat.toByteArray())
        val raw = ByteArray(height * (1 + width * 4))
        val outLen = inflater.inflate(raw)
        inflater.end()
        if (outLen != raw.size) return false
        for (b in raw) {
            if (b.toInt() != 0) return false
        }
        return true
    }

    private fun writeZipFile(name: String, entries: Map<String, ByteArray>): File {
        val file = tempFolder.newFile(name)
        FileOutputStream(file).use { it.write(buildZipBytes(entries)) }
        return file
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((k, v) in entries) {
                zos.putNextEntry(ZipEntry(k))
                zos.write(v)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
