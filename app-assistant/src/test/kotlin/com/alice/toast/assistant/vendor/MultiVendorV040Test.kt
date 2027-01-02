package com.alice.toast.assistant.vendor

import com.alice.toast.assistant.itz.ItzIssueSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MultiVendorV040Test {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun inspectorValidatesHuaweiHwtAndHonorHntAndColorTheme() {
        val hwt = createZip("sample.hwt") {
            put(
                "description.xml",
                """<HwTheme><title>Toast</title><title-cn>吐司华为</title-cn><version>12.0.0</version></HwTheme>""".toByteArray(),
            )
            put("icons", buildZipBytes(mapOf("com.tencent.mm.png" to byteArrayOf(1), "com.huawei.camera.png" to byteArrayOf(2))))
        }
        val hwtReport = VendorThemeArchiveInspector.inspect(hwt)
        assertFalse(hwtReport.hasFatalError)
        assertEquals(VendorArchiveFormat.HWT, hwtReport.format)
        assertEquals("吐司华为", hwtReport.displayTitle)
        assertEquals("12.0.0", hwtReport.version)
        assertEquals(2, hwtReport.iconCount)
        assertTrue(hwtReport.issues.isEmpty())

        val hntWithScreen = createZip("sample.hnt") {
            put(
                "description.xml",
                """<HnTheme><title>荣耀测试</title><version>12.0.0</version><screen>1080x2400</screen></HnTheme>""".toByteArray(),
            )
            put("icons", buildZipBytes(mapOf("com.tencent.mm.png" to byteArrayOf(1))))
        }
        val hntReport = VendorThemeArchiveInspector.inspect(hntWithScreen)
        assertFalse(hntReport.hasFatalError)
        assertEquals(VendorArchiveFormat.HNT, hntReport.format)
        assertEquals(1, hntReport.iconCount)
        assertTrue(hntReport.issues.any { it.severity == ItzIssueSeverity.WARNING && it.message.contains("<screen>") })

        val colorTheme = createZip("sample.theme") {
            put(
                "themeInfo.xml",
                """<OplusSmartPhoneThemeInfo><Description>吐司 ColorOS</Description><VersionName>1.0.0</VersionName><EditorVersion>15000</EditorVersion></OplusSmartPhoneThemeInfo>""".toByteArray(),
            )
            put(
                "icons",
                buildZipBytes(
                    mapOf(
                        "allApps.xml" to "<iconinfo/>".toByteArray(),
                        "res/drawable-xxhdpi/icon_1.png" to byteArrayOf(1),
                        "res/drawable-xxhdpi/icon_2.png" to byteArrayOf(2),
                        "res/drawable-xxhdpi/icon_3.png" to byteArrayOf(3),
                    ),
                ),
            )
        }
        val colorReport = VendorThemeArchiveInspector.inspect(colorTheme)
        assertFalse(colorReport.hasFatalError)
        assertEquals(VendorArchiveFormat.COLOR_THEME, colorReport.format)
        assertEquals("吐司 ColorOS", colorReport.displayTitle)
        assertEquals("15000", colorReport.editorVersion)
        assertEquals(3, colorReport.iconCount)
        assertTrue(colorReport.issues.isEmpty())
    }

    @Test
    fun inspectorRejectsZipSlipInOuterAndNestedIcons() {
        val evilOuter = createZip("evil.hwt") {
            put("../escape.txt", "boom".toByteArray())
        }
        assertTrue(VendorThemeArchiveInspector.inspect(evilOuter).hasFatalError)

        val evilInner = createZip("evil_inner.hnt") {
            put("description.xml", "<HnTheme><title>Bad</title></HnTheme>".toByteArray())
            put("icons", buildZipBytes(mapOf("../../bad.png" to byteArrayOf(1))))
        }
        assertTrue(VendorThemeArchiveInspector.inspect(evilInner).hasFatalError)
    }

    @Test
    fun colorOsEditorVersionAndSafInitialUriAndRegistryStatuses() {
        assertEquals("15000", ColorOsHelper.readColorOsEditorVersion("15000"))
        assertEquals("16000", ColorOsHelper.readColorOsEditorVersion("16000"))
        assertEquals("17000", ColorOsHelper.readColorOsEditorVersion("17000"))
        assertEquals("17000", ColorOsHelper.readColorOsEditorVersion("bad"))
        assertEquals("17000", ColorOsHelper.readColorOsEditorVersion(""))
        assertEquals("17000", ColorOsHelper.resolveColorOsEditorVersion("17000", "V15.0.0", "", isOplusDevice = true, sdkInt = 35))
        assertEquals("15000", ColorOsHelper.resolveColorOsEditorVersion("", "V15.0.0", "", isOplusDevice = true, sdkInt = 34))
        assertEquals("17000", ColorOsHelper.resolveColorOsEditorVersion("", "", "ColorOS 17", isOplusDevice = true, sdkInt = 36))
        assertEquals("14000", ColorOsHelper.resolveColorOsEditorVersion("", "", "", isOplusDevice = true, sdkInt = 34))
        assertEquals("16000", ColorOsHelper.resolveColorOsEditorVersion("", "", "", isOplusDevice = true, sdkInt = 36))
        assertEquals("17000", ColorOsHelper.resolveColorOsEditorVersion("", "", "", isOplusDevice = true, sdkInt = 37))
        assertEquals("17000", ColorOsHelper.resolveColorOsEditorVersion("", "", "", isOplusDevice = false, sdkInt = 34))

        assertEquals(
            "content://com.android.externalstorage.documents/document/primary%3AHuawei%2FThemes",
            buildInitialTreeUriString(HwHonorDeployer.HUAWEI_RELATIVE_DIR),
        )
        assertEquals(
            "content://com.android.externalstorage.documents/document/primary%3AHonor%2FThemes",
            buildInitialTreeUriString(HwHonorDeployer.HONOR_RELATIVE_DIR),
        )

        assertTrue(VendorRegistry.adapterForId(VendorId.VIVO).implemented)
        assertTrue(VendorRegistry.adapterForId(VendorId.HUAWEI).implemented)
        assertTrue(VendorRegistry.adapterForId(VendorId.HONOR).implemented)
        assertTrue(VendorRegistry.adapterForId(VendorId.OPPO).implemented)
        assertFalse(VendorRegistry.adapterForId(VendorId.XIAOMI).implemented)
        assertFalse(
            VendorRegistry.adapterFor(
                DetectedDeviceVendor(VendorId.HUAWEI, "HUAWEI", "HUAWEI", "PURA", "HarmonyOS NEXT 5.0", isHarmonyNext = true),
            ).implemented,
        )
    }

    @Test
    fun inspectorHandlesUtf8BomMetadataXml() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val hntBom = createZip("bom.hnt") {
            put(
                "description.xml",
                bom + """<HnTheme><title>荣耀BOM</title><version>12.0.0</version></HnTheme>""".toByteArray(),
            )
            put("icons", buildZipBytes(mapOf("com.tencent.mm.png" to byteArrayOf(1))))
        }
        val report = VendorThemeArchiveInspector.inspect(hntBom)
        assertFalse(report.hasFatalError)
        assertEquals("荣耀BOM", report.displayTitle)
        assertTrue(report.issues.isEmpty())
    }

    private fun createZip(name: String, block: MutableMap<String, ByteArray>.() -> Unit): File {
        val out = File(tempFolder.root, name)
        FileOutputStream(out).use { it.write(buildZipBytes(LinkedHashMap<String, ByteArray>().apply(block))) }
        return out
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((k, v) in entries) {
                zos.putNextEntry(ZipEntry(k))
                zos.write(v)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
