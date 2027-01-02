package com.alice.toast.assistant.vendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceVendorDetectorTest {
    @Test
    fun detectsVivoAndIqoo() {
        val iqoo = detectVendor(
            manufacturer = "vivo",
            brand = "iQOO",
            model = "V2304A",
            displayId = "PD2304",
            props = mapOf("ro.vivo.os.build.display.id" to "OriginOS 7"),
        )
        assertEquals(VendorId.VIVO, iqoo.vendorId)
        assertEquals("OriginOS 7", iqoo.osSummary)
        assertEquals(VendorAuthRequirement.REQUIRED_FOR_INSTALL, VendorRegistry.adapterFor(iqoo).authRequirement)
        assertTrue(VendorRegistry.adapterFor(iqoo).implemented)
    }

    @Test
    fun distinguishesHuaweiHarmonyOs4EmuiAndNext5To6() {
        val hmos4 = detectVendor(
            manufacturer = "HUAWEI",
            brand = "HUAWEI",
            model = "ALN-AL00",
            displayId = "ALN-AL00",
            props = mapOf("hw_sc.build.platform.version" to "4.2.0"),
        )
        assertEquals(VendorId.HUAWEI, hmos4.vendorId)
        assertFalse(hmos4.isHarmonyNext)
        assertEquals("鸿蒙 4", hmos4.osSummary)
        assertEquals(VendorAuthRequirement.NONE, VendorRegistry.adapterFor(hmos4).authRequirement)

        val emui12 = detectVendor(
            manufacturer = "HUAWEI",
            brand = "HUAWEI",
            model = "NOH-AN00",
            displayId = "NOH-AN00",
            props = mapOf("ro.build.version.emui" to "EmotionUI_12.0.0"),
        )
        assertEquals(VendorId.HUAWEI, emui12.vendorId)
        assertFalse(emui12.isHarmonyNext)
        assertEquals("EMUI 12", emui12.osSummary)

        val hmos5 = detectVendor(
            manufacturer = "HUAWEI",
            brand = "HUAWEI",
            model = "PURA-70",
            displayId = "OHOS",
            props = mapOf("hw_sc.build.platform.version" to "5.0.0"),
        )
        assertEquals(VendorId.HUAWEI, hmos5.vendorId)
        assertTrue(hmos5.isHarmonyNext)
        assertTrue(VendorRegistry.adapterFor(hmos5).statusSummary.contains("纯血鸿蒙"))

        val hmos6 = detectVendor(
            manufacturer = "HUAWEI",
            brand = "HUAWEI",
            model = "MATE-80",
            displayId = "OHOS",
            props = mapOf("hw_sc.build.platform.version" to "6.0.0"),
        )
        assertEquals(VendorId.HUAWEI, hmos6.vendorId)
        assertTrue(hmos6.isHarmonyNext)
        assertEquals("HarmonyOS NEXT 6.0.0", hmos6.osSummary)
    }

    @Test
    fun detectsHonorMagicOs10To11OppoColorOs17XiaomiHyperOs4AndGeneric() {
        val honor10 = detectVendor("HONOR", "HONOR", "BVL-AN16", "MagicOS", mapOf("ro.build.version.magic" to "MagicOS 10.0"))
        assertEquals(VendorId.HONOR, honor10.vendorId)
        assertEquals("MagicOS 10", honor10.osSummary)
        assertEquals(VendorAuthRequirement.OPTIONAL, VendorRegistry.adapterFor(honor10).authRequirement)

        val honor11 = detectVendor("HONOR", "hihonor", "PGT-AN20", "MagicOS", mapOf("ro.build.version.magic" to "11.0.1"))
        assertEquals(VendorId.HONOR, honor11.vendorId)
        assertEquals("MagicOS 11", honor11.osSummary)

        val oneplus = detectVendor("OnePlus", "OnePlus", "PJD110", "PJD110", mapOf("ro.build.version.oplusrom" to "15.0"))
        assertEquals(VendorId.OPPO, oneplus.vendorId)
        assertEquals("ColorOS 15.0", oneplus.osSummary)
        assertEquals(VendorAuthRequirement.NONE, VendorRegistry.adapterFor(oneplus).authRequirement)

        val oppo17 = detectVendor("OPPO", "OPPO", "PKB110", "PKB110", mapOf("ro.build.version.oplusrom" to "ColorOS 17.0"))
        assertEquals(VendorId.OPPO, oppo17.vendorId)
        assertEquals("ColorOS 17.0", oppo17.osSummary)

        val xiaomi = detectVendor("Xiaomi", "Redmi", "24090RA29C", "OS4", mapOf("ro.mi.os.version.name" to "OS4.0.1.0"))
        assertEquals(VendorId.XIAOMI, xiaomi.vendorId)
        assertEquals("OS4.0.1.0", xiaomi.osSummary)
        assertEquals(VendorAuthRequirement.OPTIONAL, VendorRegistry.adapterFor(xiaomi).authRequirement)

        val pixel = detectVendor("Google", "google", "Pixel 9", "AP4A", emptyMap())
        assertEquals(VendorId.GENERIC, pixel.vendorId)
        assertEquals(VendorAuthRequirement.NONE, VendorRegistry.adapterFor(pixel).authRequirement)
    }
}
