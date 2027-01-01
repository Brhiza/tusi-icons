package com.alice.tusi.packer

import com.alice.tusi.catalog.MappingBundle
import iconkit.ThemeArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun assignThemeKeysKeepsActivitiesAndAppliesDialerAndPrimaryPriority() {
        val keys = LinkedHashMap<String, String>()
        val prio = HashMap<String, Int>()
        OnlineThemeExporter.assignThemeKeys(
            keys, prio, "com.android.contacts", "com.android.contacts.PeopleActivity", "r:contacts", true,
        )
        OnlineThemeExporter.assignThemeKeys(
            keys, prio, "com.android.contacts", "com.android.contacts.TwelveKeyDialer", "r:dialer", true,
        )
        assertEquals("r:contacts", keys["com.android.contacts.PeopleActivity"])
        assertEquals("r:dialer", keys["com.android.contacts.TwelveKeyDialer"])
        assertEquals("r:contacts", keys["com.android.contacts"])

        val dKeys = LinkedHashMap<String, String>()
        val dPrio = HashMap<String, Int>()
        OnlineThemeExporter.assignThemeKeys(
            dKeys, dPrio, "com.android.dialer", "com.android.dialer.ShortcutActivity", "r:other", true,
        )
        OnlineThemeExporter.assignThemeKeys(
            dKeys, dPrio, "com.android.dialer", "com.android.dialer.DialtactsActivity", "r:phone", true,
        )
        assertEquals("r:phone", dKeys["com.android.dialer"])
        assertEquals("r:other", dKeys["com.android.dialer.ShortcutActivity"])
        assertEquals("r:phone", dKeys["com.android.dialer.DialtactsActivity"])

        val mtzKeys = LinkedHashMap<String, String>()
        OnlineThemeExporter.assignThemeKeys(
            mtzKeys, HashMap(), "com.miui.home", "com.miui.home.launcher.Launcher", "r:home", false,
        )
        assertFalse("com.miui.home.launcher.Launcher" in mtzKeys)
        assertEquals("r:home", mtzKeys["com.miui.home"])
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
            OnlineThemeExporter.ThemeKeyCandidate("com.byd.aeri.caranywhere", "com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity", "r:byd"),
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

        // Safe multi-entry & unique alias classes stay intact.
        assertEquals("r:contacts", resolved["com.android.contacts"])
        assertEquals("r:contacts", resolved["com.android.contacts.PeopleActivity"])
        assertEquals("r:dialer", resolved["com.android.contacts.TwelveKeyDialer"])
        assertEquals("r:byd", resolved["com.byd.aeri.splash.module_splash.activity.DynastyLaunchActivity"])

        // 2. Only Douyin installed (DouShengSheng absent), mapping still lists both -> still blocked.
        val onlyDouyin = listOf(
            OnlineThemeExporter.ThemeKeyCandidate("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.splash.SplashActivity", "r:douyin"),
        )
        val singleResolved = OnlineThemeExporter.resolveThemeIconKeys(onlyDouyin, mapping, supportsActivityNames = true)
        assertEquals("r:douyin", singleResolved["com.ss.android.ugc.aweme"])
        assertFalse("com.ss.android.ugc.aweme.splash.SplashActivity" in singleResolved)
    }
}
