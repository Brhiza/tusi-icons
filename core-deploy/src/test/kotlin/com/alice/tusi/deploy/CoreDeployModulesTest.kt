package com.alice.tusi.deploy

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreDeployModulesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun toastEcosystemHasAll31StylesWithoutDuplicates() {
        assertEquals(31, ToastEcosystem.PACK_STYLES.size)
        assertEquals(ToastEcosystem.PACK_STYLES.size, ToastEcosystem.PACK_STYLES.toSet().size)
        assertEquals(63, ToastEcosystem.KNOWN_PACK_AND_CUSTOM_PACKAGES.size)
        assertEquals(
            ToastEcosystem.KNOWN_PACK_AND_CUSTOM_PACKAGES.size,
            ToastEcosystem.KNOWN_PACK_AND_CUSTOM_PACKAGES.toSet().size,
        )
        assertTrue(ToastEcosystem.KNOWN_PACK_AND_CUSTOM_PACKAGES.contains("com.alice.toast.blackgold"))
        assertTrue(ToastEcosystem.KNOWN_PACK_AND_CUSTOM_PACKAGES.contains("com.alice.toast.win95"))
        assertTrue(ToastEcosystem.KNOWN_PACK_AND_CUSTOM_PACKAGES.contains("com.alice.tusi.custom"))
    }

    @Test
    fun oemBrandDetectorCoversAllSupportedVendors() {
        assertEquals(OemBrand.VIVO, OemBrandDetector.detect("iQOO", "vivo"))
        assertEquals(OemBrand.VIVO, OemBrandDetector.detect("vivo", "vivo"))
        assertEquals(OemBrand.XIAOMI, OemBrandDetector.detect("Redmi", "Xiaomi"))
        assertEquals(OemBrand.XIAOMI, OemBrandDetector.detect("BlackShark", "BlackShark"))
        assertEquals(OemBrand.HONOR, OemBrandDetector.detect("HONOR", "HONOR"))
        assertEquals(OemBrand.HUAWEI, OemBrandDetector.detect("HUAWEI", "HUAWEI"))
        assertEquals(OemBrand.OPPO, OemBrandDetector.detect("OnePlus", "OnePlus"))
        assertEquals(OemBrand.OPPO, OemBrandDetector.detect("realme", "OPPO"))
        assertEquals(OemBrand.SAMSUNG, OemBrandDetector.detect("samsung", "samsung"))
        assertEquals(OemBrand.GENERIC, OemBrandDetector.detect("google", "Google"))
    }

    @Test
    fun zipSecurityBlocksTraversalAndStripsUtf8Bom() {
        assertFalse(ZipSecurity.isSafeZipPath("../escape.png"))
        assertFalse(ZipSecurity.isSafeZipPath("/abs.png"))
        assertFalse(ZipSecurity.isSafeZipPath("C:\nevil.png"))
        assertFalse(ZipSecurity.isSafeZipPath("c:/evil.png"))
        assertFalse(ZipSecurity.isSafeZipPath("a\rb.png"))
        assertTrue(ZipSecurity.isSafeZipPath("icons/com.tencent.mm.png"))

        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), '<'.code.toByte(), 'x'.code.toByte())
        assertArrayEquals(byteArrayOf('<'.code.toByte(), 'x'.code.toByte()), ZipSecurity.stripUtf8Bom(bom))
    }

    @Test
    fun themeArchiveValidatorChecksHuaweiHonorScreenTagTraversalAndMissingMeta() {
        val innerIcons = ByteArrayOutputStream().use { bos ->
            ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(ZipEntry("com.tencent.mm.png"))
                zos.write(byteArrayOf(1, 2, 3))
                zos.closeEntry()
            }
            bos.toByteArray()
        }

        val hwt = writeZip(
            "valid.hwt",
            mapOf(
                "description.xml" to "<HwTheme><title-cn>吐司</title-cn><version>1.0</version></HwTheme>".toByteArray(),
                "icons" to innerIcons,
            ),
        )
        val hwtReport = ThemeArchiveValidator.inspect(hwt, VendorThemeFormat.HWT)
        assertFalse(hwtReport.hasFatalError)
        assertTrue(hwtReport.issues.isEmpty())
        assertEquals(1, hwtReport.iconCount)
        assertEquals("吐司", hwtReport.displayTitle)

        val hnt = writeZip(
            "valid.hnt",
            mapOf(
                "description.xml" to "<HnTheme><title>荣耀吐司</title><version>2.0</version></HnTheme>".toByteArray(),
                "icons" to innerIcons,
            ),
        )
        val hntReport = ThemeArchiveValidator.inspect(hnt, VendorThemeFormat.HNT)
        assertFalse(hntReport.hasFatalError)
        assertTrue(hntReport.issues.isEmpty())

        val hntScreen = writeZip(
            "screen.hnt",
            mapOf(
                "description.xml" to "<HnTheme><title>荣耀</title><screen>1080x2400</screen></HnTheme>".toByteArray(),
                "icons" to innerIcons,
            ),
        )
        val screenReport = ThemeArchiveValidator.inspect(hntScreen, VendorThemeFormat.HNT)
        assertFalse(screenReport.hasFatalError)
        assertTrue(screenReport.issues.any { it.message.contains("<screen>") })

        val missingMeta = writeZip("nometa.hwt", mapOf("icons" to innerIcons))
        assertTrue(
            ThemeArchiveValidator.inspect(missingMeta, VendorThemeFormat.HWT)
                .issues.any { it.message.contains("description.xml") },
        )

        val traversal = writeZip("evil.hwt", mapOf("../evil.txt" to "x".toByteArray()))
        assertTrue(ThemeArchiveValidator.inspect(traversal, VendorThemeFormat.HWT).hasFatalError)
    }

    private fun writeZip(name: String, entries: Map<String, ByteArray>): File {
        val file = File(tempFolder.root, name)
        ZipOutputStream(file.outputStream()).use { zos ->
            for ((path, data) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return file
    }
}
