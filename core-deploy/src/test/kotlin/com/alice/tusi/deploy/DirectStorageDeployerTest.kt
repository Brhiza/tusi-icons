package com.alice.tusi.deploy

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class DirectStorageDeployerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sanitizeFileNameRemovesTraversalAndNonAscii() {
        assertEquals(
            "tusi_fangtang.hwt",
            DirectStorageDeployer.sanitizeFileName("tusi_fangtang.hwt", "hwt", asciiOnly = true),
        )
        assertEquals(
            "evil.theme.hnt",
            DirectStorageDeployer.sanitizeFileName("../../evil..theme.HNT", ".HNT", asciiOnly = true),
        )
        assertEquals(
            "a_b.hwt",
            DirectStorageDeployer.sanitizeFileName("a/吐司\\b", "hwt", asciiOnly = true),
        )
        assertEquals(
            "toast_theme.hwt",
            DirectStorageDeployer.sanitizeFileName("///吐司图标///", "hwt", asciiOnly = true),
        )
    }

    @Test
    fun writeFileToDirectDirectoryCreatesOverwritesAndRejectsTraversal() {
        val root = tempFolder.newFolder("storage")
        val srcV1 = tempFolder.newFile("v1.hwt").apply { writeBytes("hw-v1".toByteArray()) }
        val srcV2 = tempFolder.newFile("v2.hwt").apply { writeBytes("hw-v2-updated".toByteArray()) }

        val r1 = DirectStorageDeployer.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = DirectStorageDeployer.HUAWEI_THEMES_DIR,
            sourceFile = srcV1,
            rawFileName = "toast.hwt",
            extension = "hwt",
        )
        assertTrue(r1.ok)
        assertEquals("Huawei/Themes/toast.hwt", r1.relativePath)
        val dest = File(root, "Huawei/Themes/toast.hwt")
        assertArrayEquals(srcV1.readBytes(), dest.readBytes())

        val r2 = DirectStorageDeployer.writeFileToDirectDirectory(
            storageRoot = root,
            relativeDir = DirectStorageDeployer.HUAWEI_THEMES_DIR,
            sourceFile = srcV2,
            rawFileName = "toast.hwt",
            extension = "hwt",
        )
        assertTrue(r2.ok)
        assertArrayEquals(srcV2.readBytes(), dest.readBytes())
        assertTrue(File(root, "Huawei/Themes").listFiles().orEmpty().none { it.name.startsWith(".tmp_") })

        assertFalse(
            DirectStorageDeployer.writeFileToDirectDirectory(
                root, "../escape", srcV1, "a.hwt", "hwt",
            ).ok,
        )
        assertFalse(
            DirectStorageDeployer.writeFileToDirectDirectory(
                root, "Huawei/../../escape", srcV1, "a.hwt", "hwt",
            ).ok,
        )
        assertFalse(
            DirectStorageDeployer.writeFileToDirectDirectory(
                root, DirectStorageDeployer.HONOR_THEMES_DIR, File(tempFolder.root, "missing.hnt"), "a.hnt", "hnt",
            ).ok,
        )
    }

    @Test
    fun copyStreamWithLimitAndSha256VerifiesHashAndDeletesOnOverflow() {
        val data = "toast-stream-payload-12345".toByteArray()
        val expectedSha = MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) }
        val okDest = File(tempFolder.root, "sub/ok.bin")
        val actualSha = StreamSecurityIo.copyStreamWithLimitAndSha256(
            ByteArrayInputStream(data),
            okDest,
            maxBytes = data.size.toLong(),
            subject = "测试包",
        )
        assertEquals(expectedSha, actualSha)
        assertArrayEquals(data, okDest.readBytes())

        val failDest = File(tempFolder.root, "sub/overflow.bin")
        var threw = false
        try {
            StreamSecurityIo.copyStreamWithLimitAndSha256(
                ByteArrayInputStream(data),
                failDest,
                maxBytes = (data.size - 1).toLong(),
                subject = "测试包",
            )
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(failDest.exists())
    }
}
