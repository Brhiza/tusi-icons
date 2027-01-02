package com.alice.tusi.packer

import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.studio.MixRecipe
import com.alice.tusi.studio.StudioRepository
import iconkit.ThemeArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

class OnlineThemeExporterTest {
    @Test
    fun defaultsAlignWithHyperOs4ColorOs17AndOriginOs7() {
        assertEquals(15, OnlineThemeExporter.defaultMiuiUiVersion(34))
        assertEquals(15, OnlineThemeExporter.defaultMiuiUiVersion(35))
        assertEquals(17, OnlineThemeExporter.defaultMiuiUiVersion(36))
        assertEquals(17, OnlineThemeExporter.defaultMiuiUiVersion(37))

        assertEquals("14000", OnlineThemeExporter.defaultColorEditorVersion(34))
        assertEquals("15000", OnlineThemeExporter.defaultColorEditorVersion(35))
        assertEquals("16000", OnlineThemeExporter.defaultColorEditorVersion(36))
        assertEquals("17000", OnlineThemeExporter.defaultColorEditorVersion(37))
        assertEquals(ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION, OnlineThemeExporter.defaultColorEditorVersion(33))

        assertTrue(OnlineThemeExporter.defaultVivoLegacy1x1ClockHands(36))
        assertFalse(OnlineThemeExporter.defaultVivoLegacy1x1ClockHands(37))

        assertEquals("17000", ThemeArchive.DEFAULT_COLOR_EDITOR_VERSION)
        assertEquals("3.3", ThemeArchive.miuiAdapterVersion(17))
        assertEquals("MagicOS 11", ThemeArchive.detectHonorOsLabel("MagicOS 11.0"))
        assertEquals("鸿蒙 6", ThemeArchive.detectHuaweiOsLabel("6.0.0", ""))
    }

    @Test
    fun detectsVendorTargetsAcrossAllFiveOems() {
        assertEquals(ThemeExportTarget.VIVO_ITZ, OnlineThemeExporter.detectDeviceTarget("iQOO", "vivo"))
        assertEquals(ThemeExportTarget.XIAOMI_MTZ, OnlineThemeExporter.detectDeviceTarget("Redmi", "Xiaomi"))
        assertEquals(ThemeExportTarget.XIAOMI_MTZ, OnlineThemeExporter.detectDeviceTarget("BlackShark", "BlackShark"))
        assertEquals(ThemeExportTarget.HONOR_HNT, OnlineThemeExporter.detectDeviceTarget("HONOR", "HONOR"))
        assertEquals(ThemeExportTarget.HUAWEI_HWT, OnlineThemeExporter.detectDeviceTarget("HUAWEI", "HUAWEI"))
        assertEquals(ThemeExportTarget.COLOR_THEME, OnlineThemeExporter.detectDeviceTarget("OnePlus", "OnePlus"))
        // Unknown / non-OEM brands must NOT default to vivo!
        assertEquals(ThemeExportTarget.CUSTOM_APK, OnlineThemeExporter.detectDeviceTarget("samsung", "samsung"))
        assertEquals(ThemeExportTarget.CUSTOM_APK, OnlineThemeExporter.detectDeviceTarget("google", "Google"))
        assertEquals(ThemeExportTarget.CUSTOM_APK, OnlineThemeExporter.detectDeviceTarget("unknown", "unknown"))

        // Default export target recommendations match launcher icon-pack capability.
        assertEquals(ThemeExportTarget.XIAOMI_MTZ, OnlineThemeExporter.defaultExportTargetForDevice("Redmi", "Xiaomi"))
        assertEquals(ThemeExportTarget.HUAWEI_HWT, OnlineThemeExporter.defaultExportTargetForDevice("HUAWEI", "HUAWEI"))
        assertEquals(ThemeExportTarget.HONOR_HNT, OnlineThemeExporter.defaultExportTargetForDevice("HONOR", "HONOR"))
        assertEquals(ThemeExportTarget.CUSTOM_APK, OnlineThemeExporter.defaultExportTargetForDevice("OnePlus", "OnePlus"))
        assertEquals(ThemeExportTarget.CUSTOM_APK, OnlineThemeExporter.defaultExportTargetForDevice("vivo", "vivo"))
        assertEquals(ThemeExportTarget.CUSTOM_APK, OnlineThemeExporter.defaultExportTargetForDevice("samsung", "samsung"))
        assertEquals(ThemeExportTarget.CUSTOM_APK, OnlineThemeExporter.defaultExportTargetForDevice("google", "Google"))
    }

    @Test
    fun resolveThemeIconKeysAppliesDialerPrimaryPriorityAndPackageOnlyMode() {
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "2027-01-01T00:00:00Z",
            componentToDrawable = mapOf(
                "com.android.contacts/com.android.contacts.PeopleActivity" to "ico_contacts",
                "com.android.contacts/com.android.contacts.TwelveKeyDialer" to "ico_dialer",
                "com.android.dialer/com.android.dialer.ShortcutActivity" to "ico_other",
                "com.android.dialer/com.android.dialer.DialtactsActivity" to "ico_phone",
                "com.miui.home/com.miui.home.launcher.Launcher" to "ico_home",
            ),
            packageToDrawable = emptyMap(),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )

        val contacts = OnlineThemeExporter.resolveThemeIconKeys(
            listOf(
                OnlineThemeExporter.ThemeKeyCandidate("com.android.contacts", "com.android.contacts.PeopleActivity", "r:contacts"),
                OnlineThemeExporter.ThemeKeyCandidate("com.android.contacts", "com.android.contacts.TwelveKeyDialer", "r:dialer"),
            ),
            mapping,
            supportsActivityNames = true,
        )
        assertEquals("r:contacts", contacts["com.android.contacts.PeopleActivity"])
        assertEquals("r:dialer", contacts["com.android.contacts.TwelveKeyDialer"])
        assertEquals("r:contacts", contacts["com.android.contacts"])

        val dialer = OnlineThemeExporter.resolveThemeIconKeys(
            listOf(
                OnlineThemeExporter.ThemeKeyCandidate("com.android.dialer", "com.android.dialer.ShortcutActivity", "r:other"),
                OnlineThemeExporter.ThemeKeyCandidate("com.android.dialer", "com.android.dialer.DialtactsActivity", "r:phone"),
            ),
            mapping,
            supportsActivityNames = true,
        )
        assertEquals("r:phone", dialer["com.android.dialer"])
        assertEquals("r:other", dialer["com.android.dialer.ShortcutActivity"])
        assertEquals("r:phone", dialer["com.android.dialer.DialtactsActivity"])

        val pkgOnly = OnlineThemeExporter.resolveThemeIconKeys(
            listOf(
                OnlineThemeExporter.ThemeKeyCandidate("com.miui.home", "com.miui.home.launcher.Launcher", "r:home"),
            ),
            mapping,
            supportsActivityNames = false,
        )
        assertFalse("com.miui.home.launcher.Launcher" in pkgOnly)
        assertEquals("r:home", pkgOnly["com.miui.home"])
    }

    @Test
    fun resolveThemeIconKeysIsolatesPartialManualOverrideNullAndUnemittableSiblings() {
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "2027-01-01T00:00:00Z",
            componentToDrawable = mapOf(
                "com.demo.dual/com.demo.dual.A" to "ico_same",
                "com.demo.dual/com.demo.dual.B" to "ico_same",
                "com.demo.keep/com.demo.keep.A" to "ico_same",
                "com.demo.keep/com.demo.keep.B" to "ico_same",
                "com.demo.unemit/com.demo.unemit.A" to "ico_same",
                "com.demo.unemit/com.unity3d.player.UnityPlayerActivity" to "ico_same",
            ),
            packageToDrawable = emptyMap(),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )
        val resolved = OnlineThemeExporter.resolveThemeIconKeys(
            listOf(
                OnlineThemeExporter.ThemeKeyCandidate("com.demo.dual", "com.demo.dual.A", "r:custom"),
                OnlineThemeExporter.ThemeKeyCandidate("com.demo.dual", "com.demo.dual.B", "r:orig"),
                OnlineThemeExporter.ThemeKeyCandidate("com.demo.keep", "com.demo.keep.A", "r:custom"),
                OnlineThemeExporter.ThemeKeyCandidate("com.demo.keep", "com.demo.keep.B", null),
                OnlineThemeExporter.ThemeKeyCandidate("com.demo.unemit", "com.demo.unemit.A", "r:custom"),
                OnlineThemeExporter.ThemeKeyCandidate("com.demo.unemit", "com.unity3d.player.UnityPlayerActivity", "r:orig"),
            ),
            mapping,
            supportsActivityNames = true,
        )
        assertEquals("r:custom", resolved["com.demo.dual.A"])
        assertEquals("r:orig", resolved["com.demo.dual.B"])
        assertEquals("r:custom", resolved["com.demo.keep.A"])
        assertFalse("com.demo.keep" in resolved)
        assertEquals("r:custom", resolved["com.demo.unemit.A"])
        assertEquals("r:orig", resolved["com.demo.unemit"])
        assertFalse("com.unity3d.player.UnityPlayerActivity" in resolved)
    }

    @Test
    fun writeThemeArchivePreservesProtectedSdkPrefixedPackagesAndCountsBlockedActivities() {
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "2027-01-01T00:00:00Z",
            componentToDrawable = mapOf(
                "com.unity3d.player.custompkg/com.unity3d.player.custompkg.Main" to "ico_unity_pkg",
            ),
            packageToDrawable = mapOf(
                "io.dcloud.uniapp.custompkg" to "ico_uni_pkg",
            ),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )
        val protectedPkgs = OnlineThemeExporter.buildProtectedPackages(
            rawInstalledPackages = setOf("com.unity3d.player.custompkg"),
            mapping = mapping,
        )
        val icons = linkedMapOf(
            "com.unity3d.player.custompkg" to "r:u",
            "io.dcloud.uniapp.custompkg" to "r:d",
            "com.unity3d.player.UnityPlayerActivity" to "r:blocked1",
            "io.dcloud.uniapp.UniAppActivity" to "r:blocked2",
        )
        val stubRenderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4))
            }
            override fun preview(o: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(byteArrayOf(5, 6, 7, 8))
            }
        }
        val out = ByteArrayOutputStream()
        val result = OnlineThemeExporter.writeThemeArchive(
            out = out,
            format = ThemeArchive.Format.ITZ,
            title = "ProtTest",
            asciiTitle = "ProtTest",
            author = "Tusi",
            version = "1.0.0",
            options = ThemeExportOptions(),
            iconKeys = icons,
            renderer = stubRenderer,
            archiveDir = null,
            cancelled = AtomicBoolean(false),
            protectedPackages = protectedPkgs,
        )
        val entries = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            generateSequence { zis.nextEntry?.name }.toSet()
        }
        assertTrue("icons/com.unity3d.player.custompkg.png" in entries)
        assertTrue("icons/io.dcloud.uniapp.custompkg.png" in entries)
        assertFalse("icons/com.unity3d.player.UnityPlayerActivity.png" in entries)
        assertFalse("icons/io.dcloud.uniapp.UniAppActivity.png" in entries)
        assertEquals(2, result.sdkSkipped)
    }

    @Test
    fun resolveThemeIconKeysBlocksSharedCrossNamespaceUnadaptedAndShortClasses() {
        val mapping = MappingBundle(
            schemaVersion = 1,
            updatedAt = "2027-01-01T00:00:00Z",
            componentToDrawable = mapOf(
                "com.ss.android.ugc.aweme/com.ss.android.ugc.aweme.splash.SplashActivity" to "cn_douyin",
                "com.ss.android.ugc.lifeservices/com.ss.android.ugc.aweme.splash.SplashActivity" to "icon5e408534",
                "com.dragon.read/com.dragon.read.pages.splash.SplashActivity" to "icon4d69d827",
                "com.phoenix.read/com.dragon.read.pages.splash.SplashActivity" to "cn_hongguo",
                "com.kylin.read/com.dragon.read.pages.splash.SplashActivity" to "toast_red_comic",
                "com.xs.fm.lite/com.dragon.read.pages.splash.MainFragmentActivityAliasV1" to "toast_new02",
                "com.UCMobile/com.UCMobile.main.UCMobile" to "icon34c816c3",
                "com.ucmobile.lite/com.UCMobile.main.Activity18thLaunch" to "rank_b2eee66150",
            ),
            packageToDrawable = emptyMap(),
            aliases = emptyMap(),
            regionByPackage = emptyMap(),
            brandColors = emptyMap(),
        )

        // 1. Both Douyin + DouShengSheng and Fanqie + Hongguo installed together.
        val allInstalled = listOf(
            OnlineThemeExporter.ThemeKeyCandidate("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.splash.SplashActivity", "r:douyin"),
            OnlineThemeExporter.ThemeKeyCandidate("com.ss.android.ugc.lifeservices", "com.ss.android.ugc.aweme.splash.SplashActivity", "r:doushengsheng"),
            OnlineThemeExporter.ThemeKeyCandidate("com.dragon.read", "com.dragon.read.pages.splash.SplashActivity", "r:fanqie"),
            OnlineThemeExporter.ThemeKeyCandidate("com.phoenix.read", "com.dragon.read.pages.splash.SplashActivity", "r:hongguo"),
            OnlineThemeExporter.ThemeKeyCandidate("com.kylin.read", "com.dragon.read.pages.splash.SplashActivity", "r:hongguo_comic"),
            OnlineThemeExporter.ThemeKeyCandidate("com.xs.fm.lite", "com.dragon.read.pages.splash.MainFragmentActivityAliasV1", "r:fm_lite"),
            OnlineThemeExporter.ThemeKeyCandidate("com.ucmobile.lite", "com.UCMobile.main.Activity18thLaunch", "r:uc_lite"),
            OnlineThemeExporter.ThemeKeyCandidate("com.topjohnwu.magisk", "a.c", "r:magisk"),
            OnlineThemeExporter.ThemeKeyCandidate("com.adapted.one", "com.shared.custom.EntryActivity", "r:adapted"),
            OnlineThemeExporter.ThemeKeyCandidate("com.unadapted.sibling", "com.shared.custom.EntryActivity", null),
            OnlineThemeExporter.ThemeKeyCandidate("com.android.contacts", "com.android.contacts.PeopleActivity", "r:contacts"),
            OnlineThemeExporter.ThemeKeyCandidate("com.android.contacts", "com.android.contacts.TwelveKeyDialer", "r:dialer"),
            OnlineThemeExporter.ThemeKeyCandidate("io.legado.app.release", "io.legado.app.ui.welcome.WelcomeActivity", "r:legado"),
            OnlineThemeExporter.ThemeKeyCandidate("com.alice.toast.sugar", "com.alice.toast.MainActivity", "r:sugar"),
            OnlineThemeExporter.ThemeKeyCandidate("com.solo.unique", "com.solo.unique.MainActivity", "r:solo"),
            OnlineThemeExporter.ThemeKeyCandidate("com.byd.aeri.caranywhere", "com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity", "r:byd_dynasty"),
            OnlineThemeExporter.ThemeKeyCandidate("com.byd.aeri.caranywhere", "com.byd.aeri.splash.module_splash.activity.SeaLaunchActivity", "r:byd_sea"),
        )
        val resolved = OnlineThemeExporter.resolveThemeIconKeys(allInstalled, mapping, supportsActivityNames = true)
        assertEquals("r:douyin", resolved["com.ss.android.ugc.aweme"])
        assertEquals("r:doushengsheng", resolved["com.ss.android.ugc.lifeservices"])
        assertFalse("com.ss.android.ugc.aweme.splash.SplashActivity" in resolved)

        assertEquals("r:fanqie", resolved["com.dragon.read"])
        assertEquals("r:hongguo", resolved["com.phoenix.read"])
        assertEquals("r:hongguo_comic", resolved["com.kylin.read"])
        assertFalse("com.dragon.read.pages.splash.SplashActivity" in resolved)

        assertEquals("r:fm_lite", resolved["com.xs.fm.lite"])
        assertFalse("com.dragon.read.pages.splash.MainFragmentActivityAliasV1" in resolved)
        assertEquals("r:uc_lite", resolved["com.ucmobile.lite"])
        assertFalse("com.UCMobile.main.Activity18thLaunch" in resolved)
        assertEquals("r:magisk", resolved["com.topjohnwu.magisk"])
        assertFalse("a.c" in resolved)
        assertEquals("r:adapted", resolved["com.adapted.one"])
        assertFalse("com.shared.custom.EntryActivity" in resolved)

        // Single-icon apps emit only package names (no redundant activity classes).
        assertEquals("r:legado", resolved["io.legado.app.release"])
        assertFalse("io.legado.app.ui.welcome.WelcomeActivity" in resolved)
        assertEquals("r:sugar", resolved["com.alice.toast.sugar"])
        assertFalse("com.alice.toast.MainActivity" in resolved)
        assertEquals("r:solo", resolved["com.solo.unique"])
        assertFalse("com.solo.unique.MainActivity" in resolved)

        // Safe multi-entry packages keep package name + safe activity classes.
        assertEquals("r:contacts", resolved["com.android.contacts"])
        assertEquals("r:contacts", resolved["com.android.contacts.PeopleActivity"])
        assertEquals("r:dialer", resolved["com.android.contacts.TwelveKeyDialer"])
        assertEquals("r:byd_dynasty", resolved["com.byd.aeri.caranywhere"])
        assertEquals("r:byd_dynasty", resolved["com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity"])
        assertEquals("r:byd_sea", resolved["com.byd.aeri.splash.module_splash.activity.SeaLaunchActivity"])

        // 2. Only Douyin installed (DouShengSheng absent), mapping still lists both -> still blocked.
        val onlyDouyin = listOf(
            OnlineThemeExporter.ThemeKeyCandidate("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.splash.SplashActivity", "r:douyin"),
        )
        val singleResolved = OnlineThemeExporter.resolveThemeIconKeys(onlyDouyin, mapping, supportsActivityNames = true)
        assertEquals("r:douyin", singleResolved["com.ss.android.ugc.aweme"])
        assertFalse("com.ss.android.ugc.aweme.splash.SplashActivity" in singleResolved)
    }

    @Test
    fun writeThemeArchiveEmitsVendorStaticMasksAcrossAllFormats() {
        val sampleIcons = linkedMapOf("com.example.demo" to "r:demo")
        val maskBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)
        val backBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 2)
        val uponBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 3)
        val disabledRenderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4))
            }
            override fun preview(o: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(byteArrayOf(5, 6, 7, 8))
            }
        }
        val enabledRenderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4))
            }
            override fun preview(o: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(byteArrayOf(5, 6, 7, 8))
            }
            override fun renderUnadaptedMaskAsset(slot: String?, size: Int): ByteArray? = when (slot) {
                "mask" -> maskBytes
                "back" -> backBytes
                "upon" -> uponBytes
                else -> null
            }
        }

        fun readZipEntries(bytes: ByteArray): Map<String, ByteArray> {
            val map = LinkedHashMap<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    map[entry.name] = zis.readBytes()
                }
            }
            return map
        }

        fun export(fmt: ThemeArchive.Format, renderer: ThemeArchive.Renderer): Map<String, ByteArray> {
            val out = ByteArrayOutputStream()
            OnlineThemeExporter.writeThemeArchive(
                out = out,
                format = fmt,
                title = "MaskTest",
                asciiTitle = "MaskTest",
                author = "Tusi",
                version = "1.0.0",
                options = ThemeExportOptions(),
                iconKeys = sampleIcons,
                renderer = renderer,
                archiveDir = null,
                cancelled = AtomicBoolean(false),
                protectedPackages = setOf("com.example.demo"),
            )
            return readZipEntries(out.toByteArray())
        }

        // Disabled renderer omits optional vendor mask layers
        val mtzOff = readZipEntries(export(ThemeArchive.Format.MTZ, disabledRenderer)["icons"]!!)
        assertFalse("res/drawable-xxhdpi/icon_mask.png" in mtzOff)
        assertFalse("res/drawable-xxhdpi/icon_background.png" in mtzOff)

        // MTZ
        val mtzOn = readZipEntries(export(ThemeArchive.Format.MTZ, enabledRenderer)["icons"]!!)
        assertTrue(maskBytes.contentEquals(mtzOn["res/drawable-xxhdpi/icon_mask.png"]))
        assertTrue(backBytes.contentEquals(mtzOn["res/drawable-xxhdpi/icon_pattern.png"]))
        assertTrue(backBytes.contentEquals(mtzOn["res/drawable-xxhdpi/icon_background.png"]))
        assertTrue(uponBytes.contentEquals(mtzOn["res/drawable-xxhdpi/icon_border.png"]))

        // COLOR
        val colorOn = readZipEntries(export(ThemeArchive.Format.COLOR, enabledRenderer)["icons"]!!)
        assertTrue(maskBytes.contentEquals(colorOn["res/drawable-xxhdpi/icon_mask.png"]))
        assertTrue(backBytes.contentEquals(colorOn["res/drawable-xxhdpi/icon_bg.png"]))
        assertTrue(uponBytes.contentEquals(colorOn["res/drawable-xxhdpi/icon_border.png"]))

        // HWT & HNT
        for (fmt in listOf(ThemeArchive.Format.HWT, ThemeArchive.Format.HNT)) {
            val inner = readZipEntries(export(fmt, enabledRenderer)["icons"]!!)
            assertTrue("$fmt mask", maskBytes.contentEquals(inner["icon_mask.png"]))
            assertTrue("$fmt back", backBytes.contentEquals(inner["icon_background.png"]))
            assertTrue("$fmt upon", uponBytes.contentEquals(inner["icon_border.png"]))
        }

        // ITZ
        val itzOn = export(ThemeArchive.Format.ITZ, enabledRenderer)
        assertTrue(maskBytes.contentEquals(itzOn["launcher/icon_mask.png"]))
        assertTrue(backBytes.contentEquals(itzOn["launcher/icon_bg_default.png"]))
        assertTrue(backBytes.contentEquals(itzOn["launcher/icon_bg_one.png"]))
        assertTrue(backBytes.contentEquals(itzOn["launcher/icon_pattern.png"]))
        assertTrue(uponBytes.contentEquals(itzOn["launcher/icon_cover.png"]))
    }

    @Test
    fun planThemeCompressionBalancesQualityAndVendorLimits() {
        // Online small export keeps lossless RGBA everywhere.
        val onlineHnt = OnlineThemeExporter.planThemeCompression(
            format = ThemeArchive.Format.HNT,
            installedUniqueCount = 150,
            extraUniqueCount = 300,
            includeFullCatalog = false,
        )
        assertFalse(onlineHnt.compressInstalled)
        assertFalse(onlineHnt.compressExtras)

        // Expanded online common extras (>600) compress extras while keeping installed lossless.
        val expandedOnline = OnlineThemeExporter.planThemeCompression(
            format = ThemeArchive.Format.MTZ,
            installedUniqueCount = 150,
            extraUniqueCount = 1_200,
            includeFullCatalog = false,
        )
        assertFalse(expandedOnline.compressInstalled)
        assertTrue(expandedOnline.compressExtras)

        // Offline full catalog keeps installed lossless while compressing extras into PNG8.
        for (fmt in listOf(
            ThemeArchive.Format.HNT,
            ThemeArchive.Format.HWT,
            ThemeArchive.Format.MTZ,
            ThemeArchive.Format.COLOR,
            ThemeArchive.Format.MAGISK,
        )) {
            val plan = OnlineThemeExporter.planThemeCompression(
                format = fmt,
                installedUniqueCount = 180,
                extraUniqueCount = 9_000,
                includeFullCatalog = true,
            )
            assertFalse("Expected lossless installed for $fmt", plan.compressInstalled)
            assertTrue("Expected PNG8 extras for $fmt", plan.compressExtras)
        }

        // Extreme installed count on Honor 96 MiB switches installed icons to PNG8 too.
        val hugeInstalledHnt = OnlineThemeExporter.planThemeCompression(
            format = ThemeArchive.Format.HNT,
            installedUniqueCount = 1_500,
            extraUniqueCount = 8_000,
            includeFullCatalog = true,
        )
        assertTrue(hugeInstalledHnt.compressInstalled)
        assertTrue(hugeInstalledHnt.compressExtras)
    }

    @Test
    fun writeThemeArchiveCapsItzAt2000AndSkipsEmptyRenderedPng() {
        val icons = linkedMapOf<String, String>()
        icons["com.example.empty"] = "empty_key"
        for (i in 0 until 2_050) {
            icons["com.example.app$i"] = "ok_key"
        }
        val tinyPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)
        val renderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                if (key == "ok_key") out.write(tinyPng)
            }
            override fun preview(o: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(tinyPng)
            }
        }
        val out = ByteArrayOutputStream()
        val result = OnlineThemeExporter.writeThemeArchive(
            out = out,
            format = ThemeArchive.Format.ITZ,
            title = "ItzCap",
            asciiTitle = "ItzCap",
            author = "Tusi",
            version = "1.0.0",
            options = ThemeExportOptions(),
            iconKeys = icons,
            renderer = renderer,
            archiveDir = null,
            cancelled = AtomicBoolean(false),
            protectedPackages = icons.keys,
        )
        assertEquals(2_000, result.written)
        val entries = LinkedHashMap<String, Int>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes().size
            }
        }
        assertFalse("Empty rendered icon must be skipped", "icons/com.example.empty.png" in entries)
        assertTrue("First valid icon should stay", "icons/com.example.app0.png" in entries)
        assertTrue("2000th valid icon should be included", "icons/com.example.app1999.png" in entries)
        assertFalse("2001st valid icon must be capped", "icons/com.example.app2000.png" in entries)
    }

    @Test
    fun planCoreExtrasForThemeCapsToMaxIconsBeforeFetch() {
        val deduped = linkedMapOf(
            "com.installed.a" to "r:a",
            "com.installed.b" to "r:b",
        )
        val extras = (0 until 3_000).map { i ->
            CoreExtraEntry(
                itemId = "item_$i",
                key = com.alice.tusi.catalog.IconAssetKey(
                    styleId = "toast",
                    kind = com.alice.tusi.catalog.IconAssetKind.MAIN,
                    iconId = "item_$i",
                ),
                brandHex = null,
                components = emptyList(),
                packages = listOf("com.extra.app$i"),
            )
        }
        val itzPlanned = OnlineThemeExporter.planCoreExtrasForTheme(
            dedupedKeys = deduped,
            coreExtras = extras,
            maxThemeEntries = ThemeArchive.Format.ITZ.maxIcons(),
        )
        assertEquals(ThemeArchive.Format.ITZ.maxIcons() - deduped.size, itzPlanned.size)
        assertEquals(listOf("com.extra.app0"), itzPlanned.first().second)

        val mtzPlanned = OnlineThemeExporter.planCoreExtrasForTheme(
            dedupedKeys = deduped,
            coreExtras = extras,
            maxThemeEntries = ThemeArchive.Format.MTZ.maxIcons(),
        )
        assertEquals(3_000, mtzPlanned.size)
    }

    @Test
    fun themeIdentityAndFileNameSupportCoexistenceAndInPlaceUpdate() {
        val def = MixRecipe(id = StudioRepository.DEFAULT_RECIPE_ID, name = "默认方案", primaryStyleId = "toast")
        assertEquals("tusi-toast.hwt", ThemeExportTarget.HUAWEI_HWT.suggestedFileName(def))
        assertEquals("tusi-toast", OnlineThemeExporter.resolveThemeAsciiTitle(def))

        val zh = def.copy(exportAppLabel = "暗夜玻璃")
        val en = def.copy(exportAppLabel = "Glass Dark")
        val zhName = ThemeExportTarget.HUAWEI_HWT.suggestedFileName(zh)
        val enName = ThemeExportTarget.HUAWEI_HWT.suggestedFileName(en)
        assertEquals(zhName, DirectThemeDirectoryWriter.sanitizeDirectFileName(zhName, "hwt"))
        assertEquals(enName, DirectThemeDirectoryWriter.sanitizeDirectFileName(enName, "hwt"))
        assertTrue(zhName != enName)
        assertTrue(zhName != ThemeExportTarget.HUAWEI_HWT.suggestedFileName(def))
        assertEquals(zhName, ThemeExportTarget.HUAWEI_HWT.suggestedFileName(zh.copy()))
        assertTrue(OnlineThemeExporter.resolveThemeAsciiTitle(zh) != OnlineThemeExporter.resolveThemeAsciiTitle(en))

        val r1 = MixRecipe(id = "r_one", name = "方案一", primaryStyleId = "toast")
        val r2 = MixRecipe(id = "r_two", name = "方案二", primaryStyleId = "toast")
        assertTrue(ThemeExportTarget.HUAWEI_HWT.suggestedFileName(r1) != ThemeExportTarget.HUAWEI_HWT.suggestedFileName(r2))
        assertTrue(OnlineThemeExporter.resolveThemeAsciiTitle(r1) != OnlineThemeExporter.resolveThemeAsciiTitle(r2))
    }

    @Test
    fun writeThemeArchiveUsesStableVendorIdsAndDistinctMagiskIds() {
        val tinyPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)
        val renderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                out.write(tinyPng)
            }
            override fun preview(o: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(tinyPng)
            }
        }
        val icons = linkedMapOf("com.example.demo" to "r:demo")

        fun readEntries(
            format: ThemeArchive.Format,
            title: String,
            asciiTitle: String,
            themeIdKey: String?,
        ): Map<String, String> {
            val out = ByteArrayOutputStream()
            OnlineThemeExporter.writeThemeArchive(
                out = out,
                format = format,
                title = title,
                asciiTitle = asciiTitle,
                author = "Tusi",
                version = "1.0.0",
                options = ThemeExportOptions(),
                iconKeys = icons,
                renderer = renderer,
                archiveDir = null,
                cancelled = AtomicBoolean(false),
                protectedPackages = setOf("com.example.demo"),
                themeIdKey = themeIdKey,
            )
            val map = LinkedHashMap<String, String>()
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    if (e.name.endsWith(".xml") || e.name == "module.prop") {
                        map[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }
            return map
        }

        val tagValue = { xml: String, tag: String ->
            Regex("<$tag>([^<]+)</$tag>").find(xml)?.groupValues?.get(1)
        }

        val itzA1 = readEntries(ThemeArchive.Format.ITZ, "暗夜A", "tusi-toast-v1234567", "tusi-toast-v1234567")["description.xml"]!!
        val itzA2 = readEntries(ThemeArchive.Format.ITZ, "暗夜A", "tusi-toast-v1234567", "tusi-toast-v1234567")["description.xml"]!!
        val itzB = readEntries(ThemeArchive.Format.ITZ, "暗夜B", "tusi-toast-v7654321", "tusi-toast-v7654321")["description.xml"]!!
        assertEquals(tagValue(itzA1, "id"), tagValue(itzA2, "id"))
        assertEquals(tagValue(itzA1, "id"), tagValue(itzA1, "id3"))
        assertEquals(tagValue(itzA1, "id"), tagValue(itzA1, "uid"))
        assertTrue(tagValue(itzA1, "id") != tagValue(itzB, "id"))

        val colorA1 = readEntries(ThemeArchive.Format.COLOR, "暗夜A", "tusi-toast-v1234567", "tusi-toast-v1234567")["themeInfo.xml"]!!
        val colorA2 = readEntries(ThemeArchive.Format.COLOR, "暗夜A", "tusi-toast-v1234567", "tusi-toast-v1234567")["themeInfo.xml"]!!
        val colorB = readEntries(ThemeArchive.Format.COLOR, "暗夜B", "tusi-toast-v7654321", "tusi-toast-v7654321")["themeInfo.xml"]!!
        assertEquals(tagValue(colorA1, "UUID"), tagValue(colorA2, "UUID"))
        assertEquals(tagValue(colorA1, "UUID"), tagValue(colorA1, "PackageName"))
        assertTrue(tagValue(colorA1, "UUID") != tagValue(colorB, "UUID"))

        val hwt = readEntries(ThemeArchive.Format.HWT, "暗夜玻璃", "tusi-toast-v1234567", "tusi-toast-v1234567")["description.xml"]!!
        assertEquals("tusi-toast-v1234567", tagValue(hwt, "title"))
        assertEquals("暗夜玻璃", tagValue(hwt, "title-cn"))

        val magiskA = readEntries(ThemeArchive.Format.MAGISK, "暗夜A", "tusi-toast-v1234567", "tusi-toast-v1234567")["module.prop"]!!
        val magiskB = readEntries(ThemeArchive.Format.MAGISK, "暗夜B", "tusi-toast-v7654321", "tusi-toast-v7654321")["module.prop"]!!
        val idA = magiskA.lineSequence().first { it.startsWith("id=") }
        val idB = magiskB.lineSequence().first { it.startsWith("id=") }
        assertTrue(idA != idB)
    }

    @Test
    fun planCoreExtrasForThemePrioritizesPrimaryPackagesForTightCaps() {
        val deduped = linkedMapOf("com.installed.a" to "r:a")
        val extras = listOf(
            CoreExtraEntry(
                itemId = "it_1",
                key = com.alice.tusi.catalog.IconAssetKey("toast", com.alice.tusi.catalog.IconAssetKind.MAIN, "it_1"),
                brandHex = null,
                components = emptyList(),
                packages = listOf("com.app1.main", "com.app1.alt", "com.app1.third"),
            ),
            CoreExtraEntry(
                itemId = "it_2",
                key = com.alice.tusi.catalog.IconAssetKey("toast", com.alice.tusi.catalog.IconAssetKind.MAIN, "it_2"),
                brandHex = null,
                components = emptyList(),
                packages = listOf("com.app2.main", "com.app2.alt"),
            ),
            CoreExtraEntry(
                itemId = "it_3",
                key = com.alice.tusi.catalog.IconAssetKey("toast", com.alice.tusi.catalog.IconAssetKind.MAIN, "it_3"),
                brandHex = null,
                components = emptyList(),
                packages = listOf("com.app3.main"),
            ),
        )
        val planned = OnlineThemeExporter.planCoreExtrasForTheme(
            dedupedKeys = deduped,
            coreExtras = extras,
            maxThemeEntries = 5,
        )
        assertEquals(3, planned.size)
        // Pass 1 takes primary pkg from all 3 apps; Pass 2 adds the 2nd pkg of app1 to hit 5 total entries.
        assertEquals(listOf("com.app1.main", "com.app1.alt"), planned[0].second)
        assertEquals(listOf("com.app2.main"), planned[1].second)
        assertEquals(listOf("com.app3.main"), planned[2].second)
    }

    @Test
    fun estimateSafeExtraIconBudgetCapsHonorAndLeavesMagiskUnbounded() {
        val hntBudget = OnlineThemeExporter.estimateSafeExtraIconBudget(
            format = ThemeArchive.Format.HNT,
            installedUniqueCount = 200,
            includeFullCatalog = true,
        )
        assertTrue("Honor 96 MiB budget should be positive and below 9000, got $hntBudget", hntBudget in 1..8_999)
        assertEquals(
            Int.MAX_VALUE,
            OnlineThemeExporter.estimateSafeExtraIconBudget(
                format = ThemeArchive.Format.MAGISK,
                installedUniqueCount = 200,
                includeFullCatalog = true,
            ),
        )

        val extras = (0 until 10).map { i ->
            CoreExtraEntry(
                itemId = "u_$i",
                key = com.alice.tusi.catalog.IconAssetKey("toast", com.alice.tusi.catalog.IconAssetKind.MAIN, "u_$i"),
                brandHex = null,
                components = emptyList(),
                packages = listOf("com.unique.app$i"),
            )
        }
        val capped = OnlineThemeExporter.planCoreExtrasForTheme(
            dedupedKeys = emptyMap(),
            coreExtras = extras,
            maxThemeEntries = 100,
            maxUniqueExtras = 4,
        )
        assertEquals(4, capped.size)
    }

    @Test
    fun keepOriginalBlocksSupplementSystemSlotsAndAliasReinjection() {
        val excludedItz = ThemeArchive.expandExcludedKeys(
            ThemeArchive.Format.ITZ,
            setOf("com.bbk.calendar", "com.vivo.weather"),
        )
        assertTrue("com.bbk.calendar" in excludedItz)
        assertTrue("com.android.calendar" in excludedItz)
        assertTrue("com.vivo.weather" in excludedItz)
        assertTrue("com.vivo.weather.weathermain" in excludedItz)

        val supplemented = ThemeArchive.supplementSystemSlots(
            ThemeArchive.Format.ITZ,
            emptyMap(),
            { it },
            setOf("com.bbk.calendar", "com.vivo.weather", "com.vivo.browser"),
            excludedItz,
        )
        assertTrue("com.vivo.browser" in supplemented)
        assertFalse("com.bbk.calendar" in supplemented)
        assertFalse("com.vivo.weather" in supplemented)

        val excludedMtz = ThemeArchive.expandExcludedKeys(
            ThemeArchive.Format.MTZ,
            setOf("com.xiaomi.calendar"),
        )
        assertTrue("com.android.calendar" in excludedMtz)
        val tinyPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)
        val renderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                out.write(tinyPng)
            }
            override fun preview(o: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(tinyPng)
            }
        }
        val out = ByteArrayOutputStream()
        OnlineThemeExporter.writeThemeArchive(
            out = out,
            format = ThemeArchive.Format.MTZ,
            title = "KeepOrigTest",
            asciiTitle = "tusi-toast",
            author = "Tusi",
            version = "1.0.0",
            options = ThemeExportOptions(),
            iconKeys = linkedMapOf(
                "com.android.calendar" to "r:cal",
                "com.example.ok" to "r:ok",
            ),
            renderer = renderer,
            archiveDir = null,
            cancelled = AtomicBoolean(false),
            protectedPackages = setOf("com.example.ok"),
            excludedIconKeys = excludedMtz,
        )
        val innerIcons = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            var innerBytes: ByteArray? = null
            while (true) {
                val e = zis.nextEntry ?: break
                if (e.name == "icons") {
                    innerBytes = zis.readBytes()
                    break
                }
            }
            ZipInputStream(ByteArrayInputStream(innerBytes!!)).use { inner ->
                generateSequence { inner.nextEntry?.name }.toSet()
            }
        }
        assertTrue("res/drawable-xxhdpi/com.example.ok.png" in innerIcons)
        assertFalse("res/drawable-xxhdpi/com.android.calendar.png" in innerIcons)
        assertFalse("res/drawable-xxhdpi/com.xiaomi.calendar.png" in innerIcons)
    }

    @Test
    fun resolveDynamicSlotAllowFlagsDisablesOverriddenAndKeepOriginalSlots() {
        val def = MixRecipe(id = "r1", name = "默认", primaryStyleId = "toast")
        val allOn = OnlineThemeExporter.resolveDynamicSlotAllowFlags(def)
        assertTrue(allOn.calendar)
        assertTrue(allOn.clock)
        assertTrue(allOn.weather)

        val partial = def.copy(
            overridesByStyle = mapOf(
                "toast" to mapOf(
                    "com.bbk.calendar/com.bbk.calendar.MainActivity" to com.alice.tusi.studio.IconOverride.KeepOriginal,
                    "com.vivo.weather/com.vivo.weather.WeatherMain" to com.alice.tusi.studio.IconOverride.StyleIcon("toast", "custom_w"),
                ),
            ),
        )
        val flags = OnlineThemeExporter.resolveDynamicSlotAllowFlags(partial)
        assertFalse(flags.calendar)
        assertTrue(flags.clock)
        assertFalse(flags.weather)

        val originals = def.copy(
            preferOriginalsByStyle = mapOf("toast" to true),
        )
        val origFlags = OnlineThemeExporter.resolveDynamicSlotAllowFlags(originals)
        assertFalse(origFlags.calendar)
        assertFalse(origFlags.clock)
        assertFalse(origFlags.weather)
    }

    @Test
    fun writeThemeArchiveRespectsIncludeDynamicIconsAndSlotAllowFlags() {
        val tinyPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)
        val dynKeys = setOf(
            "dynamic/meta.json",
            "dynamic/digits.ttf",
            "dynamic/calendar_bg.png",
            "dynamic/clock_dial.png",
            "dynamic/clock_hour.png",
            "dynamic/clock_minute.png",
            "dynamic/clock_second.png",
        )
        val renderer = object : ThemeArchive.Renderer {
            override fun icon(key: String, out: OutputStream) {
                out.write(tinyPng)
            }
            override fun preview(o: Int, c: Int, r: Int, w: Int, h: Int, png: Boolean, out: OutputStream) {
                out.write(tinyPng)
            }
            override fun allowDynamicSlot(slot: String?): Boolean = slot == "clock"
            override fun hasDynamicAsset(relPath: String?): Boolean = relPath in dynKeys
            override fun readDynamicMeta(): ByteArray = "{}".toByteArray(Charsets.UTF_8)
            override fun readDynamicFont(): ByteArray = ByteArray(128)
            override fun dynamicAsset(relPath: String, size: Int, inset: Int, out: OutputStream) {
                out.write(tinyPng)
            }
        }
        val icons = linkedMapOf("com.example.ok" to "r:ok")

        val outOn = ByteArrayOutputStream()
        val resOn = OnlineThemeExporter.writeThemeArchive(
            out = outOn,
            format = ThemeArchive.Format.MTZ,
            title = "DynOn",
            asciiTitle = "tusi-toast",
            author = "Tusi",
            version = "1.0.0",
            options = ThemeExportOptions(includeDynamicIcons = true),
            iconKeys = icons,
            renderer = renderer,
            archiveDir = null,
            cancelled = AtomicBoolean(false),
            protectedPackages = setOf("com.example.ok"),
        )
        assertTrue("Expected dynamic clock group written, got ${resOn.dynamicWritten}", resOn.dynamicWritten > 0)
        val innerOn = ZipInputStream(ByteArrayInputStream(outOn.toByteArray())).use { zis ->
            var innerBytes: ByteArray? = null
            while (true) {
                val e = zis.nextEntry ?: break
                if (e.name == "icons") {
                    innerBytes = zis.readBytes()
                    break
                }
            }
            ZipInputStream(ByteArrayInputStream(innerBytes!!)).use { inner ->
                generateSequence { inner.nextEntry?.name }.toSet()
            }
        }
        assertTrue(innerOn.any { it.startsWith("fancy_icons/com.android.deskclock/") })
        assertFalse(innerOn.any { it.startsWith("fancy_icons/com.android.calendar/") })

        val outOff = ByteArrayOutputStream()
        val resOff = OnlineThemeExporter.writeThemeArchive(
            out = outOff,
            format = ThemeArchive.Format.MTZ,
            title = "DynOff",
            asciiTitle = "tusi-toast",
            author = "Tusi",
            version = "1.0.0",
            options = ThemeExportOptions(includeDynamicIcons = false),
            iconKeys = icons,
            renderer = renderer,
            archiveDir = null,
            cancelled = AtomicBoolean(false),
            protectedPackages = setOf("com.example.ok"),
        )
        assertEquals(0, resOff.dynamicWritten)
    }
}
