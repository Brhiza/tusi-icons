package com.alice.tusi.packer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DirectThemeDirectoryWriterTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun onlyHuaweiAndHonorSupportDirectDirectoryExport() {
        assertEquals("Huawei/Themes", DirectThemeDirectoryWriter.directRelativeDirFor(ThemeExportTarget.HUAWEI_HWT))
        assertEquals("Honor/Themes", DirectThemeDirectoryWriter.directRelativeDirFor(ThemeExportTarget.HONOR_HNT))
        assertTrue(DirectThemeDirectoryWriter.supportsDirectDirectoryExport(ThemeExportTarget.HUAWEI_HWT))
        assertTrue(DirectThemeDirectoryWriter.supportsDirectDirectoryExport(ThemeExportTarget.HONOR_HNT))

        val unsupported = listOf(
            ThemeExportTarget.VIVO_ITZ,
            ThemeExportTarget.XIAOMI_MTZ,
            ThemeExportTarget.COLOR_THEME,
            ThemeExportTarget.CUSTOM_APK,
            ThemeExportTarget.MAGISK,
            ThemeExportTarget.PNG_ZIP,
        )
        for (target in unsupported) {
            assertNull("Expected null dir for $target", DirectThemeDirectoryWriter.directRelativeDirFor(target))
            assertFalse("Expected false for $target", DirectThemeDirectoryWriter.supportsDirectDirectoryExport(target))
        }
    }

    @Test
    fun sanitizeDirectFileNameStripsTraversalAndNonAscii() {
        assertEquals(
            "tusi_fangtang.hwt",
            DirectThemeDirectoryWriter.sanitizeDirectFileName("tusi_fangtang.hwt", "hwt"),
        )
        assertEquals(
            "evil.theme.hnt",
            DirectThemeDirectoryWriter.sanitizeDirectFileName("../../evil..theme.HNT", ".HNT"),
        )
        assertEquals(
            "a_b.hwt",
            DirectThemeDirectoryWriter.sanitizeDirectFileName("a/吐司\\b", "hwt"),
        )
        assertEquals(
            "toast_theme.hwt",
            DirectThemeDirectoryWriter.sanitizeDirectFileName("///吐司图标///", "hwt"),
        )
    }

    @Test
    fun writeFileToDirectDirectoryCreatesDirsWritesAndOverwritesCleanly() {
        val root = tempFolder.newFolder("storage")
        val srcV1 = tempFolder.newFile("src_v1.hwt").apply { writeBytes("huawei-theme-v1".toByteArray()) }
        val srcV2 = tempFolder.newFile("src_v2.hwt").apply { writeBytes("huawei-theme-v2-longer-content".toByteArray()) }
        val srcHonor = tempFolder.newFile("src.hnt").apply { writeBytes("honor-theme".toByteArray()) }

        val res1 = DirectThemeDirectoryWriter.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = DirectThemeDirectoryWriter.HUAWEI_THEMES_DIR,
            sourceFile = srcV1,
            rawFileName = "tusi-sugar.hwt",
            extension = "hwt",
        )
        assertTrue(res1.ok)
        assertEquals("Huawei/Themes/tusi-sugar.hwt", res1.relativePath)
        assertEquals(srcV1.length(), res1.writtenBytes)
        val hwFile = File(root, "Huawei/Themes/tusi-sugar.hwt")
        assertTrue(hwFile.isFile)
        assertArrayEquals(srcV1.readBytes(), hwFile.readBytes())

        val res2 = DirectThemeDirectoryWriter.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = DirectThemeDirectoryWriter.HUAWEI_THEMES_DIR,
            sourceFile = srcV2,
            rawFileName = "tusi-sugar.hwt",
            extension = "hwt",
        )
        assertTrue(res2.ok)
        assertEquals(srcV2.length(), res2.writtenBytes)
        assertArrayEquals(srcV2.readBytes(), hwFile.readBytes())
        assertTrue(
            "No .tmp_ leftovers expected",
            File(root, "Huawei/Themes").listFiles().orEmpty().none { it.name.startsWith(".tmp_") },
        )

        val honorRes = DirectThemeDirectoryWriter.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = DirectThemeDirectoryWriter.HONOR_THEMES_DIR,
            sourceFile = srcHonor,
            rawFileName = "tusi-voxel.hnt",
            extension = "hnt",
        )
        assertTrue(honorRes.ok)
        assertEquals("Honor/Themes/tusi-voxel.hnt", honorRes.relativePath)
        assertArrayEquals(srcHonor.readBytes(), File(root, "Honor/Themes/tusi-voxel.hnt").readBytes())
    }

    @Test
    fun writeFileToDirectDirectoryRejectsTraversalAndMissingSource() {
        val root = tempFolder.newFolder("storage_sec")
        val src = tempFolder.newFile("valid.hwt").apply { writeBytes("ok".toByteArray()) }

        val traversal = DirectThemeDirectoryWriter.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = "../escape",
            sourceFile = src,
            rawFileName = "tusi.hwt",
            extension = "hwt",
        )
        assertFalse(traversal.ok)
        assertFalse(File(root.parentFile, "escape").exists())

        val nestedTraversal = DirectThemeDirectoryWriter.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = "Huawei/../../escape",
            sourceFile = src,
            rawFileName = "tusi.hwt",
            extension = "hwt",
        )
        assertFalse(nestedTraversal.ok)

        val missing = DirectThemeDirectoryWriter.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = DirectThemeDirectoryWriter.HUAWEI_THEMES_DIR,
            sourceFile = File(tempFolder.root, "does-not-exist.hwt"),
            rawFileName = "tusi.hwt",
            extension = "hwt",
        )
        assertFalse(missing.ok)
    }
}
