package com.alice.tusi.studio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RecipeArchiveAndCleanupTest {
    private val minimalPngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
    )

    @Test
    fun zipRecipeRoundTripsLocalIconsAndHardensImport() {
        val root = Files.createTempDirectory("recipe-zip-test").toFile()
        try {
            val repoDir = File(root, "recipes").apply { mkdirs() }
            val iconsDir = File(root, "local_icons").apply { mkdirs() }
            val repo = StudioRepository(baseDirOverride = repoDir)

            File(iconsDir, "local_keep.png").writeBytes(minimalPngBytes)
            File(iconsDir, "local_orphan.png").writeBytes(minimalPngBytes)
            File(iconsDir, "plate_user.png").writeBytes(minimalPngBytes)

            val recipe = repo.createRecipe("带图方案").copy(
                primaryStyleId = "glass",
                overridesByStyle = mapOf(
                    "glass" to mapOf("com.foo/.Main" to IconOverride.LocalImage("local_keep.png")),
                ),
            )
            repo.saveRecipe(recipe)

            val removed = repo.cleanupOrphanLocalIcons(repo.listRecipes())
            assertEquals(1, removed)
            assertTrue(File(iconsDir, "local_keep.png").isFile)
            assertFalse(File(iconsDir, "local_orphan.png").isFile)
            assertTrue(File(iconsDir, "plate_user.png").isFile)

            val buf = ByteArrayOutputStream()
            repo.exportRecipeZip(recipe, buf)

            // Import into a clean second repo and verify local icon is renamed to imp_*.png and restored.
            val dstRoot = Files.createTempDirectory("recipe-zip-dst").toFile()
            try {
                val dstRepo = StudioRepository(baseDirOverride = File(dstRoot, "recipes"))
                val imported = dstRepo.importRecipeStream(buf.toByteArray().inputStream()).getOrThrow()
                val ov = imported.overridesFor("glass")["com.foo/.Main"] as IconOverride.LocalImage
                assertTrue(ov.fileName.startsWith("imp_"))
                assertTrue(dstRepo.localIconFile(ov.fileName)!!.isFile)
                assertEquals(minimalPngBytes.toList(), dstRepo.localIconBytes(ov.fileName)!!.toList())
            } finally {
                dstRoot.deleteRecursively()
            }

            // plate_*.png inside ZIP must be renamed to imp_*.png; dangling LocalImage refs must be stripped.
            val plateAndDanglingZip = ByteArrayOutputStream()
            val mixJson = recipe.copy(
                overridesByStyle = mapOf(
                    "glass" to mapOf(
                        "com.plate/.Main" to IconOverride.LocalImage("plate_evil.png"),
                        "com.steal/.Main" to IconOverride.LocalImage("plate_user.png"),
                    ),
                ),
            ).toJsonString()
            ZipOutputStream(plateAndDanglingZip).use { zos ->
                zos.putNextEntry(ZipEntry("recipe.json"))
                zos.write(mixJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("icons/plate_evil.png"))
                zos.write(minimalPngBytes)
                zos.closeEntry()
            }
            val safeImported = repo.importRecipeStream(plateAndDanglingZip.toByteArray().inputStream()).getOrThrow()
            assertFalse(File(iconsDir, "plate_evil.png").exists())
            val remappedOv = safeImported.overridesFor("glass")["com.plate/.Main"] as IconOverride.LocalImage
            assertTrue(remappedOv.fileName.startsWith("imp_"))
            assertNull(safeImported.overridesFor("glass")["com.steal/.Main"])

            // Bad PNG magic must fail and roll back previously written icon files in the same batch.
            val beforeFiles = iconsDir.list()?.toSet().orEmpty()
            val badMagicZip = ByteArrayOutputStream()
            ZipOutputStream(badMagicZip).use { zos ->
                zos.putNextEntry(ZipEntry("icons/good.png"))
                zos.write(minimalPngBytes)
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("icons/bad.png"))
                zos.write("not-a-png".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("recipe.json"))
                zos.write(recipe.toJsonString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            assertTrue(repo.importRecipeStream(badMagicZip.toByteArray().inputStream()).isFailure)
            assertEquals(beforeFiles, iconsDir.list()?.toSet().orEmpty())

            // Missing recipe.json must fail and roll back written icon files.
            val noRecipeZip = ByteArrayOutputStream()
            ZipOutputStream(noRecipeZip).use { zos ->
                zos.putNextEntry(ZipEntry("icons/orphan.png"))
                zos.write(minimalPngBytes)
                zos.closeEntry()
            }
            assertTrue(repo.importRecipeStream(noRecipeZip.toByteArray().inputStream()).isFailure)
            assertEquals(beforeFiles, iconsDir.list()?.toSet().orEmpty())

            // Exceeding MAX_ZIP_ENTRIES must be rejected.
            val tooManyZip = ByteArrayOutputStream()
            ZipOutputStream(tooManyZip).use { zos ->
                repeat(130) { idx ->
                    zos.putNextEntry(ZipEntry("skip/$idx.txt"))
                    zos.write(byteArrayOf(1))
                    zos.closeEntry()
                }
                zos.putNextEntry(ZipEntry("recipe.json"))
                zos.write(recipe.toJsonString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            assertTrue(repo.importRecipeStream(tooManyZip.toByteArray().inputStream()).isFailure)

            // Standalone JSON import strips LocalImage overrides.
            val jsonImported = repo.importRecipeJson(recipe.toJsonString()).getOrThrow()
            assertNull(jsonImported.overridesFor("glass")["com.foo/.Main"])

            // Zip traversal entry must be ignored safely.
            val badZip = ByteArrayOutputStream()
            ZipOutputStream(badZip).use { zos ->
                zos.putNextEntry(ZipEntry("recipe.json"))
                zos.write(recipe.toJsonString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("icons/../escape.png"))
                zos.write(byteArrayOf(42))
                zos.closeEntry()
            }
            val importedSafe = repo.importRecipeStream(badZip.toByteArray().inputStream())
            assertTrue(importedSafe.isSuccess)
            assertFalse(File(root, "escape.png").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun validatesStudioIdsMergesDuplicateStylesAndUsesShaFingerprint() {
        assertNull(IconOverride.fromJson(JSONObject("""{"type":"style","styleId":"../../files/hub","iconId":"foo"}""")))
        assertNull(IconOverride.fromJson(JSONObject("""{"type":"style","styleId":"toast","iconId":"a/b"}""")))
        assertNull(IconOverride.fromJson(JSONObject("""{"type":"generic","styleId":"../x","genericId":"g1"}""")))
        assertNull(IconOverride.fromJson(JSONObject("""{"type":"local","fileName":"..\\evil.png"}""")))
        assertNotNull(IconOverride.fromJson(JSONObject("""{"type":"local","fileName":"local_ok.png"}""")))

        val mergedJson = """
            {
              "schemaVersion": 2,
              "id": "dup_test",
              "name": "测试\u202E\u0085方案${"x".repeat(50)}",
              "primaryStyleId": "crystal",
              "overridesByStyle": {
                "ios6": {
                  "com.a/.Main": {"type":"style","styleId":"toast","iconId":"icon_a"},
                  "com.shared/.Main": {"type":"style","styleId":"toast","iconId":"icon_old"}
                },
                "crystal": {
                  "com.shared/.Main": {"type":"style","styleId":"glass","iconId":"icon_new"}
                }
              },
              "backdrop": {
                "preset": "image_plate",
                "plateAssetId": "../../secret"
              }
            }
        """.trimIndent()
        val parsed = MixRecipe.fromJsonString(mergedJson)
        assertEquals(IconOverride.StyleIcon("toast", "icon_a", false), parsed.overridesFor("crystal")["com.a/.Main"])
        assertEquals(IconOverride.StyleIcon("glass", "icon_new", false), parsed.overridesFor("crystal")["com.shared/.Main"])
        assertEquals("", parsed.backdrop.plateAssetId)
        assertFalse(parsed.name.contains('\u202E'))
        assertFalse(parsed.name.contains('\u0085'))
        assertTrue(parsed.name.length <= 40)
        assertTrue(Regex("^[a-f0-9]{16}$").matches(parsed.fingerprint()))
    }

    @Test
    fun corruptRecipeJsonIsBackedUpAndReported() {
        val root = Files.createTempDirectory("recipe-corrupt-test").toFile()
        try {
            val recipesDir = File(root, "recipes").apply { mkdirs() }
            File(recipesDir, "broken.json").writeText("{not valid json", Charsets.UTF_8)
            val repo = StudioRepository(baseDirOverride = recipesDir)
            val list = repo.listRecipes()
            assertEquals(1, list.size)
            assertEquals(1, repo.consumeCorruptRecipeWarning())
            assertEquals(0, repo.consumeCorruptRecipeWarning())
            assertTrue(File(recipesDir, "broken.json.corrupt").isFile)
        } finally {
            root.deleteRecursively()
        }
    }
}
