package com.alice.toast.assistant.itz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ThemeZipComplianceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun mergeOutputUsesDosAttributesNoDataDescriptorExplicitDirsAndStoredPng() {
        val base = createZip("base.itz") {
            put("description.xml", "<theme><title>Placeholder</title></theme>".toByteArray(Charsets.UTF_8))
            put("key", byteArrayOf(1, 2, 3, 4))
            put("launcher/iconsize.xml", "<ICONSIZE/>".toByteArray(Charsets.UTF_8))
        }
        val source = createZip("source.itz") {
            put("description.xml", "<theme><title>Source</title></theme>".toByteArray(Charsets.UTF_8))
            put("icons/com.tencent.mm.png", fakePngPayload(512))
            put("launcher/custom.xml", "<cfg>".repeat(50).toByteArray(Charsets.UTF_8))
        }
        val output = File(tempFolder.root, "merged.itz")

        val report = ItzMerger.merge(source, base, output)
        assertEquals(1, report.includedIconCount)
        assertTrue(output.exists())

        val bytes = output.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // Check all local file headers: no data descriptor (bit 3 == 0)
        var pos = 0
        val localMethods = LinkedHashMap<String, Int>()
        while (pos + 30 <= bytes.size && buf.getInt(pos) == 0x04034B50) {
            val flags = buf.getShort(pos + 6).toInt() and 0xFFFF
            val method = buf.getShort(pos + 8).toInt() and 0xFFFF
            val nameLen = buf.getShort(pos + 26).toInt() and 0xFFFF
            val extraLen = buf.getShort(pos + 28).toInt() and 0xFFFF
            val compSize = buf.getInt(pos + 18).toLong() and 0xFFFFFFFFL
            val name = String(bytes, pos + 30, nameLen, Charsets.UTF_8)
            assertEquals("Data descriptor must be off for $name", 0, flags and 0x08)
            localMethods[name] = method
            pos += 30 + nameLen + extraLen + compSize.toInt()
        }

        // Verify explicit directories exist
        assertTrue("Expected icons/ directory entry", "icons/" in localMethods)
        assertTrue("Expected launcher/ directory entry", "launcher/" in localMethods)
        // PNGs must be STORED (0), XMLs must be DEFLATED (8) when compressible
        assertEquals(0, localMethods["icons/com.tencent.mm.png"])
        assertEquals(8, localMethods["launcher/custom.xml"])

        // Check Central Directory versionMadeBy == 0x0014 (DOS/FAT + ZIP 2.0)
        var cdCount = 0
        while (pos + 46 <= bytes.size && buf.getInt(pos) == 0x02014B50) {
            val madeBy = buf.getShort(pos + 4).toInt() and 0xFFFF
            val nameLen = buf.getShort(pos + 28).toInt() and 0xFFFF
            val extraLen = buf.getShort(pos + 30).toInt() and 0xFFFF
            val commentLen = buf.getShort(pos + 32).toInt() and 0xFFFF
            assertEquals(0x0014, madeBy)
            cdCount++
            pos += 46 + nameLen + extraLen + commentLen
        }
        assertEquals(localMethods.size, cdCount)
        assertEquals(0x06054B50, buf.getInt(pos))
    }

    @Test
    fun mergeCapsStaticIconsAt2000() {
        val base = createZip("base_cap.itz") {
            put("description.xml", "<theme><title>Base</title></theme>".toByteArray(Charsets.UTF_8))
        }
        val source = createZip("source_many.itz") {
            put("description.xml", "<theme><title>Many</title></theme>".toByteArray(Charsets.UTF_8))
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            for (i in 1..2015) {
                put("icons/com.example.app$i.png", png)
            }
        }
        val output = File(tempFolder.root, "capped.itz")
        val report = ItzMerger.merge(source, base, output)
        assertEquals(2000, report.includedIconCount)
        assertEquals(15, report.skippedIconCount)
        assertFalse(ItzInspector.inspect(output).hasFatalError)
    }

    @Test
    fun shouldDeflateStoresNestedModuleZipsAndDeflatesTextXml() {
        assertFalse(iconkit.ThemeZip.shouldDeflate("vivo"))
        assertFalse(iconkit.ThemeZip.shouldDeflate("lockscreen"))
        assertFalse(iconkit.ThemeZip.shouldDeflate("com.vivo.card"))
        assertFalse(iconkit.ThemeZip.shouldDeflate("com.android.systemui"))
        assertFalse(iconkit.ThemeZip.shouldDeflate("icons/com.tencent.mm.png"))
        assertFalse(iconkit.ThemeZip.shouldDeflate("wallpaper/default_wallpaper.jpg"))
        assertTrue(iconkit.ThemeZip.shouldDeflate("description.xml"))
        assertTrue(iconkit.ThemeZip.shouldDeflate("launcher/iconsize.xml"))
        assertTrue(iconkit.ThemeZip.shouldDeflate("assets/theme/theme.json"))
    }

    @Test
    fun mergePlacesIconsBeforeLockscreenAndPassesBbkCompliance() {
        val base = createZip("base_order.itz") {
            put("description.xml", "<theme><title>Placeholder</title></theme>".toByteArray(Charsets.UTF_8))
            put("vivo", fakePngPayload(256))
            put("key", byteArrayOf(9, 8, 7))
        }
        val source = createZip("source_order.itz") {
            put("description.xml", "<theme><title>Source</title></theme>".toByteArray(Charsets.UTF_8))
            put("lockscreen/1720.zip", fakePngPayload(128))
            put("fonts/test.ttf", fakePngPayload(128))
            put("vivo", fakePngPayload(199))
            put("icons/com.tencent.mm.png", fakePngPayload(512))
        }
        val output = File(tempFolder.root, "ordered.itz")
        ItzMerger.merge(source, base, output)
        assertEquals(null, ItzMerger.verifyBBKThemeCompliance(output, base))
        java.util.zip.ZipFile(output).use { zf ->
            val names = zf.entries().asSequence().map { it.name }.toList()
            val iconIdx = names.indexOfFirst { it.startsWith("icons/") }
            val lockIdx = names.indexOfFirst { it.startsWith("lockscreen/") }
            val fontIdx = names.indexOfFirst { it.startsWith("fonts/") }
            assertTrue("Expected icons/ before lockscreen/", iconIdx in 0 until lockIdx)
            assertTrue("Expected icons/ before fonts/", iconIdx in 0 until fontIdx)
        }
    }

    @Test
    fun standaloneExportStripsVivoByDefaultAndKeepsIconsFirst() {
        val source = createZip("standalone_src.itz") {
            put("description.xml", "<theme><title>Standalone</title></theme>".toByteArray(Charsets.UTF_8))
            put("lockscreen/1720.zip", fakePngPayload(128))
            put("com.android.systemui", fakePngPayload(128))
            put("vivo", fakePngPayload(256))
            put("icons/com.tencent.mm.png", fakePngPayload(512))
        }
        val strippedOut = File(tempFolder.root, "standalone_stripped.itz")
        ItzMerger.exportStandaloneItz(source, strippedOut)
        assertEquals(null, ItzMerger.verifyBBKThemeCompliance(strippedOut, null))
        java.util.zip.ZipFile(strippedOut).use { zf ->
            assertEquals(null, zf.getEntry("vivo"))
            val names = zf.entries().asSequence().map { it.name }.toList()
            assertTrue(names.indexOfFirst { it.startsWith("icons/") } < names.indexOfFirst { it.startsWith("lockscreen/") })
        }

        val keptOut = File(tempFolder.root, "standalone_kept.itz")
        ItzMerger.exportStandaloneItz(source, keptOut, ItzMergeOptions(stripVivoModule = false))
        java.util.zip.ZipFile(keptOut).use { zf ->
            assertTrue(zf.getEntry("vivo") != null)
        }
    }

    @Test
    fun verifyBbkComplianceAllowsNoIconsMergeAndRejectsLockscreenBeforeIcons() {
        val base = createZip("base_sb_only.itz") {
            put("description.xml", "<theme><title>Placeholder</title></theme>".toByteArray(Charsets.UTF_8))
            put("vivo", fakePngPayload(256))
        }
        val sysUiBytes = createZip("inner_sysui.zip") {
            put("res/drawable-xxhdpi/stat_sys_wifi_signal_4.png", fakePngPayload(64))
        }.readBytes()
        val source = createZip("source_sb_only.itz") {
            put("description.xml", "<theme><title>Source</title></theme>".toByteArray(Charsets.UTF_8))
            put("com.android.systemui", sysUiBytes)
            put("icons/com.tencent.mm.png", fakePngPayload(256))
        }
        val sbOnlyOut = File(tempFolder.root, "sb_only_out.itz")
        ItzMerger.merge(
            source,
            base,
            sbOnlyOut,
            ItzMergeOptions(selectedModules = setOf(ItzModule.STATUS_BAR)),
        )
        assertEquals(null, ItzMerger.verifyBBKThemeCompliance(sbOnlyOut, base))
        java.util.zip.ZipFile(sbOnlyOut).use { zf ->
            assertTrue("Expected icons/.keep sentinel for non-icon merge", zf.getEntry("icons/.keep") != null)
            val names = zf.entries().asSequence().map { it.name }.toList()
            val firstIconIdx = names.indexOfFirst { it.startsWith("icons/") }
            val keepIdx = names.indexOf("icons/.keep")
            assertTrue("Expected icons/ or icons/.keep first, got: $names", firstIconIdx in 0..keepIdx && (names[firstIconIdx] == "icons/" || names[firstIconIdx] == "icons/.keep"))
        }

        val noIcons = createZip("no_icons.itz") {
            put("description.xml", "<theme><title>Placeholder</title></theme>".toByteArray(Charsets.UTF_8))
            put("vivo", base.let { java.util.zip.ZipFile(it).use { z -> z.getInputStream(z.getEntry("vivo")).readBytes() } })
            put("widget/demo.zip", fakePngPayload(64))
        }
        val noIconsErr = ItzMerger.verifyBBKThemeCompliance(noIcons, base)
        assertTrue("Expected missing icons/ error, got: $noIconsErr", noIconsErr != null && noIconsErr.contains("缺少 icons/"))

        val baseWithoutVivo = createZip("base_no_vivo.itz") {
            put("description.xml", "<theme><title>Placeholder No Vivo</title></theme>".toByteArray(Charsets.UTF_8))
        }
        val injectedVivo = createZip("injected_vivo.itz") {
            put("description.xml", "<theme><title>Placeholder No Vivo</title></theme>".toByteArray(Charsets.UTF_8))
            put("icons/com.tencent.mm.png", fakePngPayload(64))
            put("vivo", fakePngPayload(128))
        }
        val injectedVivoErr = ItzMerger.verifyBBKThemeCompliance(injectedVivo, baseWithoutVivo)
        assertTrue(
            "Expected unexpected vivo error when base has no vivo, got: $injectedVivoErr",
            injectedVivoErr != null && injectedVivoErr.contains("不得写入源主题的 vivo"),
        )

        val badOrder = createZip("bad_order.itz") {
            put("description.xml", "<theme><title>Placeholder</title></theme>".toByteArray(Charsets.UTF_8))
            put("vivo", base.let { java.util.zip.ZipFile(it).use { z -> z.getInputStream(z.getEntry("vivo")).readBytes() } })
            put("lockscreen/1720.zip", fakePngPayload(64))
            put("icons/com.tencent.mm.png", fakePngPayload(64))
        }
        val err = ItzMerger.verifyBBKThemeCompliance(badOrder, base)
        assertTrue("Expected order error for lockscreen before icons, got: $err", err != null && err.contains("顺序异常"))
    }

    @Test
    fun verifyBbkComplianceRejectsUnsafePathsAndUppercaseIconsGetsSentinel() {
        val unsafe = createZip("unsafe_compliance.itz") {
            put("description.xml", "<theme><title>Unsafe</title></theme>".toByteArray(Charsets.UTF_8))
            put("../escape.png", fakePngPayload(16))
            put("icons/com.tencent.mm.png", fakePngPayload(32))
        }
        val unsafeErr = ItzMerger.verifyBBKThemeCompliance(unsafe, null)
        assertTrue("Expected unsafe path rejection, got: $unsafeErr", unsafeErr != null && unsafeErr.contains("不安全路径"))

        val upperIconsSrc = createZip("upper_icons.itz") {
            put("description.xml", "<theme><title>Upper</title></theme>".toByteArray(Charsets.UTF_8))
            put("Icons/com.tencent.mm.png", fakePngPayload(32))
            put("lockscreen/1720.zip", fakePngPayload(64))
        }
        val upperOut = File(tempFolder.root, "upper_icons_out.itz")
        ItzMerger.exportStandaloneItz(upperIconsSrc, upperOut)
        assertEquals(null, ItzMerger.verifyBBKThemeCompliance(upperOut, null))
        java.util.zip.ZipFile(upperOut).use { zf ->
            assertTrue("Expected icons/.keep sentinel for uppercase Icons/ source", zf.getEntry("icons/.keep") != null)
        }

        val unsafeBase = createZip("unsafe_base.itz") {
            put("description.xml", "<theme><title>Base</title></theme>".toByteArray(Charsets.UTF_8))
            put("../bad.txt", byteArrayOf(1))
        }
        val okSrc = createZip("ok_src.itz") {
            put("description.xml", "<theme><title>Src</title></theme>".toByteArray(Charsets.UTF_8))
            put("icons/com.tencent.mm.png", fakePngPayload(32))
        }
        val mergeOut = File(tempFolder.root, "should_fail.itz")
        val failed = runCatching { ItzMerger.merge(okSrc, unsafeBase, mergeOut) }
        assertTrue("Expected merge failure on unsafe baseTemplate path", failed.isFailure)
        assertFalse(mergeOut.exists())
    }

    private fun fakePngPayload(size: Int): ByteArray = ByteArray(size) { (it * 31).toByte() }

    private fun createZip(name: String, block: MutableMap<String, ByteArray>.() -> Unit): File {
        val map = LinkedHashMap<String, ByteArray>().apply(block)
        val out = File(tempFolder.root, name)
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            for ((k, v) in map) {
                zos.putNextEntry(ZipEntry(k))
                zos.write(v)
                zos.closeEntry()
            }
        }
        return out
    }
}
