package com.alice.tusi.packer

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
}
