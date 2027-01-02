package com.alice.tusi.packer

import com.alice.tusi.catalog.MappingBundle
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
}
