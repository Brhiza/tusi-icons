package com.alice.toast.assistant.itz

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ItzStatusBarMergerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun recognizesAllRequiredStatusBarImagePrefixesAndXmlKeys() {
        val validImages = listOf(
            "res/drawable-xxhdpi/vivo_battery_100.png",
            "res/drawable-xxhdpi/vivo_battery_fos4_100.png",
            "res/drawable-xxhdpi/vivo_battery_inside_80.png",
            "res/drawable-xxhdpi/vivo_save_mode_battery_50.png",
            "res/drawable-xxhdpi/vivo_superx_battery_charging.png",
            "res/drawable-xxhdpi/vivo_vertical_battery_60.png",
            "res/drawable-xxhdpi/vivo_wifi_4.png",
            "res/drawable-xxhdpi/vivo_double_wifi_3.png",
            "res/drawable-xxhdpi/vivo_triple_wifi_4.png",
            "res/drawable-xxhdpi/vivo_triple_merge_wifi_2.png",
            "res/drawable-xxhdpi/vivo_unavailable_wifi_1.png",
            "res/drawable-xxhdpi/vivo_digital_wifi_5.png",
            "res/drawable-xxhdpi/vivo_deputy_wifi_2.png",
            "res/drawable-xxhdpi/vivo_deputy_merge_wifi_1.png",
            "res/drawable-xxhdpi/vivo_vowifi_1.png",
            "res/drawable-xxhdpi/vivo_signal_5g.png",
            "res/drawable-xxhdpi/vivo_virtual_signal_4.png",
            "res/drawable-xxhdpi/stat_sys_signal_4.png",
            "res/drawable-xxhdpi/vivo_stat_sys_data_5g.png",
            "res/drawable-xxhdpi/ic_5g_mobiledata.png",
            "res/drawable-xxhdpi/vivo_ic_5g_mobiledata.png",
        )
        validImages.forEach { assertTrue("Expected status bar image: $it", ItzStatusBarMerger.isStatusBarImage(it)) }

        assertFalse(ItzStatusBarMerger.isStatusBarImage("res/drawable-xxhdpi/qs_tile_bg.png"))
        assertFalse(ItzStatusBarMerger.isStatusBarImage("res/drawable-xxhdpi/vivo_battery_100.xml"))

        assertTrue(ItzStatusBarMerger.isStatusBarValueKey("vivo_battery_text_color"))
        assertTrue(ItzStatusBarMerger.isStatusBarValueKey("vivo_statusbar_battery_style"))
        assertTrue(ItzStatusBarMerger.isStatusBarValueKey("vivo_status_bar_icon_size"))
        assertFalse(ItzStatusBarMerger.isStatusBarValueKey("qs_bg_color"))
    }

    @Test
    fun mergeOutputsThemeZipCompliantArchiveWithSelectiveOverlayAndXmlMerge() {
        val source = createZip(
            "src_sysui.zip",
            mapOf(
                "res/drawable-xxhdpi/vivo_battery_100.png" to "src-battery".repeat(8).toByteArray(),
                "res/drawable-xxhdpi/ic_lte_mobiledata.png" to "src-mobile".toByteArray(),
                "res/drawable-xxhdpi/qs_panel_bg.png" to "drop-src-qs".toByteArray(),
                "theme_values.xml" to """
                    <vivo_theme_values>
                        <color name="vivo_battery_color">#ff00ff00</color>
                        <integer name="vivo_statusbar_battery_style">2</integer>
                        <dimen name="vivo_status_bar_icon_size">18dp</dimen>
                        <color name="qs_panel_color">#ff999999</color>
                    </vivo_theme_values>
                """.trimIndent().toByteArray(Charsets.UTF_8),
            ),
        )
        val current = createZip(
            "cur_sysui.zip",
            mapOf(
                "res/drawable-xxhdpi/vivo_battery_50.png" to "old-battery".toByteArray(),
                "res/drawable-xxhdpi/qs_keep.png" to "keep-qs".toByteArray(),
                "theme_values.xml" to """
                    <vivo_theme_values>
                        <color name="vivo_battery_color">#ffffffff</color>
                        <color name="qs_panel_color">#ff123456</color>
                    </vivo_theme_values>
                """.trimIndent().toByteArray(Charsets.UTF_8),
            ),
        )
        val out = File(tempFolder.root, "merged_sysui.zip")
        val result = ItzStatusBarMerger.merge(source, current, out)
        assertEquals(2, result.imageCount)
        assertEquals(3, result.valueKeyCount)
        assertTrue(out.exists())

        ZipFile(out).use { zip ->
            assertArrayEquals("src-battery".repeat(8).toByteArray(), zip.getInputStream(zip.getEntry("res/drawable-xxhdpi/vivo_battery_100.png")).readBytes())
            assertArrayEquals("src-mobile".toByteArray(), zip.getInputStream(zip.getEntry("res/drawable-xxhdpi/ic_lte_mobiledata.png")).readBytes())
            assertArrayEquals("keep-qs".toByteArray(), zip.getInputStream(zip.getEntry("res/drawable-xxhdpi/qs_keep.png")).readBytes())
            assertNull(zip.getEntry("res/drawable-xxhdpi/vivo_battery_50.png"))
            assertNull(zip.getEntry("res/drawable-xxhdpi/qs_panel_bg.png"))

            val xml = zip.getInputStream(zip.getEntry("theme_values.xml")).readBytes().toString(Charsets.UTF_8)
            assertTrue(xml.contains("#ff00ff00"))
            assertTrue(xml.contains("vivo_statusbar_battery_style"))
            assertTrue(xml.contains("18dp"))
            assertTrue(xml.contains("#ff123456"))
            assertFalse(xml.contains("#ffffffff"))
            assertFalse(xml.contains("#ff999999"))
        }

        // Verify ThemeZip format: no data descriptor, DOS versionMadeBy=0x0014, PNG stored, XML deflated
        val bytes = out.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 0
        val methods = LinkedHashMap<String, Int>()
        while (pos + 30 <= bytes.size && buf.getInt(pos) == 0x04034B50) {
            val flags = buf.getShort(pos + 6).toInt() and 0xFFFF
            val method = buf.getShort(pos + 8).toInt() and 0xFFFF
            val nameLen = buf.getShort(pos + 26).toInt() and 0xFFFF
            val extraLen = buf.getShort(pos + 28).toInt() and 0xFFFF
            val compSize = buf.getInt(pos + 18).toLong() and 0xFFFFFFFFL
            val name = String(bytes, pos + 30, nameLen, Charsets.UTF_8)
            assertEquals("Data descriptor must be off for $name", 0, flags and 0x08)
            methods[name] = method
            pos += 30 + nameLen + extraLen + compSize.toInt()
        }
        assertEquals(0, methods["res/drawable-xxhdpi/vivo_battery_100.png"])
        assertEquals(8, methods["theme_values.xml"])
        while (pos + 46 <= bytes.size && buf.getInt(pos) == 0x02014B50) {
            assertEquals(0x0014, buf.getShort(pos + 4).toInt() and 0xFFFF)
            val nameLen = buf.getShort(pos + 28).toInt() and 0xFFFF
            val extraLen = buf.getShort(pos + 30).toInt() and 0xFFFF
            val commentLen = buf.getShort(pos + 32).toInt() and 0xFFFF
            pos += 46 + nameLen + extraLen + commentLen
        }
        assertEquals(0x06054B50, buf.getInt(pos))
    }

    @Test
    fun mergeAcceptsResourcesRootTagAndOutputsVivoThemeValues() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val source = createZip(
            "resources_root.zip",
            mapOf(
                "theme_values.xml" to (bom + """
                    <resources>
                        <dimen name="vivo_status_bar_icon_size">22dp</dimen>
                        <color name="ignored_key">#ff000000</color>
                    </resources>
                """.trimIndent().toByteArray(Charsets.UTF_8)),
            ),
        )
        val out = File(tempFolder.root, "out_resources_root.zip")
        val result = ItzStatusBarMerger.merge(source, null, out)
        assertEquals(0, result.imageCount)
        assertEquals(1, result.valueKeyCount)
        assertTrue(ItzStatusBarMerger.hasStatusBarContent(source))
        ZipFile(out).use { zip ->
            val xml = zip.getInputStream(zip.getEntry("theme_values.xml")).readBytes().toString(Charsets.UTF_8)
            assertTrue(xml.contains("<vivo_theme_values>"))
            assertTrue(xml.contains("22dp"))
            assertFalse(xml.contains("ignored_key"))
        }
    }

    @Test
    fun mergeWorksWithoutCurrentBaseAndRejectsEmptyOrUnsafeSource() {
        val valid = createZip(
            "only_src.zip",
            mapOf("res/drawable-xxhdpi/vivo_wifi_3.png" to byteArrayOf(1, 2, 3)),
        )
        val outValid = File(tempFolder.root, "out_no_base.zip")
        val r = ItzStatusBarMerger.merge(valid, null, outValid)
        assertEquals(1, r.imageCount)
        assertEquals(0, r.valueKeyCount)
        assertTrue(ItzStatusBarMerger.hasStatusBarContent(valid))
        ZipFile(outValid).use { zip ->
            assertNotNull(zip.getEntry("res/drawable-xxhdpi/vivo_wifi_3.png"))
        }

        val noArtwork = createZip(
            "no_sb.zip",
            mapOf("res/drawable-xxhdpi/other.png" to byteArrayOf(1)),
        )
        assertFalse(ItzStatusBarMerger.hasStatusBarContent(noArtwork))
        val outFail = File(tempFolder.root, "out_fail.zip")
        try {
            ItzStatusBarMerger.merge(noArtwork, null, outFail, requireArtwork = true)
            fail("Expected failure when no status bar artwork is present")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("状态栏"))
            assertFalse(outFail.exists())
        }

        val unsafe = createZip(
            "unsafe_sb.zip",
            mapOf("../evil.png" to byteArrayOf(1)),
        )
        val outUnsafe = File(tempFolder.root, "out_unsafe.zip")
        try {
            ItzStatusBarMerger.merge(unsafe, null, outUnsafe)
            fail("Expected Zip Slip rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("不安全路径"))
            assertFalse(outUnsafe.exists())
        }
    }

    @Test
    fun mergeRejectsOversizedDecompressedStatusBarEntry() {
        val bigPayload = ByteArray(16 * 1024 * 1024 + 64)
        val bomb = createZip(
            "bomb_sb.zip",
            mapOf("res/drawable-xxhdpi/vivo_battery_100.png" to bigPayload),
        )
        val out = File(tempFolder.root, "out_bomb.zip")
        try {
            ItzStatusBarMerger.merge(bomb, null, out)
            fail("Expected oversized entry rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("超限") || e.message.orEmpty().contains("上限"))
            assertFalse(out.exists())
        }
    }

    private fun createZip(name: String, entries: Map<String, ByteArray>): File {
        val out = File(tempFolder.root, name)
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            for ((k, v) in entries) {
                zos.putNextEntry(ZipEntry(k))
                zos.write(v)
                zos.closeEntry()
            }
        }
        return out
    }
}
