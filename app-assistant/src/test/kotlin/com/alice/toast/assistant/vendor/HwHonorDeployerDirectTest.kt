package com.alice.toast.assistant.vendor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HwHonorDeployerDirectTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun vendorPathsAndExtensionsMatchSpec() {
        assertEquals("Huawei/Themes", HwHonorDeployer.relativeDirFor(VendorId.HUAWEI))
        assertEquals("Honor/Themes", HwHonorDeployer.relativeDirFor(VendorId.HONOR))
        assertEquals("hwt", HwHonorDeployer.extensionFor(VendorId.HUAWEI))
        assertEquals("hnt", HwHonorDeployer.extensionFor(VendorId.HONOR))
    }

    @Test
    fun writeFileToDirectDirectoryCreatesWritesAndOverwritesCleanly() {
        val root = tempFolder.newFolder("storage")
        val srcV1 = tempFolder.newFile("theme_v1.hwt").apply { writeBytes("hw-v1".toByteArray()) }
        val srcV2 = tempFolder.newFile("theme_v2.hwt").apply { writeBytes("hw-v2-updated".toByteArray()) }
        val honorSrc = tempFolder.newFile("theme.hnt").apply { writeBytes("hn-v1".toByteArray()) }

        val res1 = HwHonorDeployer.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = HwHonorDeployer.relativeDirFor(VendorId.HUAWEI),
            sourceFile = srcV1,
            rawFileName = "toast.sugar.hwt",
            extension = HwHonorDeployer.extensionFor(VendorId.HUAWEI),
        )
        assertTrue(res1.isSuccess)
        assertEquals("toast.sugar.hwt", res1.getOrNull())
        val hwFile = File(root, "Huawei/Themes/toast.sugar.hwt")
        assertArrayEquals(srcV1.readBytes(), hwFile.readBytes())

        val res2 = HwHonorDeployer.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = HwHonorDeployer.relativeDirFor(VendorId.HUAWEI),
            sourceFile = srcV2,
            rawFileName = "toast.sugar.hwt",
            extension = HwHonorDeployer.extensionFor(VendorId.HUAWEI),
        )
        assertTrue(res2.isSuccess)
        assertArrayEquals(srcV2.readBytes(), hwFile.readBytes())
        assertTrue(
            "No .tmp_ leftovers expected",
            File(root, "Huawei/Themes").listFiles().orEmpty().none { it.name.startsWith(".tmp_") },
        )

        val honorRes = HwHonorDeployer.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = HwHonorDeployer.relativeDirFor(VendorId.HONOR),
            sourceFile = honorSrc,
            rawFileName = "吐司/方糖.hnt",
            extension = HwHonorDeployer.extensionFor(VendorId.HONOR),
        )
        assertTrue(honorRes.isSuccess)
        val savedName = honorRes.getOrThrow()
        assertTrue(savedName.endsWith(".hnt"))
        assertArrayEquals(honorSrc.readBytes(), File(root, "Honor/Themes/$savedName").readBytes())
    }

    @Test
    fun writeFileToDirectDirectoryRejectsTraversalAndMissingSource() {
        val root = tempFolder.newFolder("storage_sec")
        val src = tempFolder.newFile("valid.hwt").apply { writeBytes("ok".toByteArray()) }

        assertTrue(
            HwHonorDeployer.writeFileToDirectDirectory(
                storageRoot = root,
                relativeDir = "../escape",
                sourceFile = src,
                rawFileName = "t.hwt",
                extension = "hwt",
            ).isFailure,
        )
        assertTrue(
            HwHonorDeployer.writeFileToDirectDirectory(
                storageRoot = root,
                relativeDir = HwHonorDeployer.relativeDirFor(VendorId.HUAWEI),
                sourceFile = File(tempFolder.root, "missing.hwt"),
                rawFileName = "t.hwt",
                extension = "hwt",
            ).isFailure,
        )
    }
}
