package com.alice.tusi.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RecipeArchiveAndCleanupTest {
    @Test
    fun zipRecipeRoundTripsLocalIconsAndSkipsTraversalEntries() {
        val root = Files.createTempDirectory("recipe-zip-test").toFile()
        try {
            val repoDir = File(root, "recipes").apply { mkdirs() }
            val iconsDir = File(root, "local_icons").apply { mkdirs() }
            val repo = StudioRepository(baseDirOverride = repoDir)

            File(iconsDir, "local_keep.png").writeBytes(byteArrayOf(1, 2, 3, 4))
            File(iconsDir, "local_orphan.png").writeBytes(byteArrayOf(5, 6, 7, 8))
            File(iconsDir, "plate_user.png").writeBytes(byteArrayOf(9, 10))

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

            // Import into a clean second repo and verify local icon is restored.
            val dstRoot = Files.createTempDirectory("recipe-zip-dst").toFile()
            try {
                val dstRepo = StudioRepository(baseDirOverride = File(dstRoot, "recipes"))
                val imported = dstRepo.importRecipeStream(buf.toByteArray().inputStream()).getOrThrow()
                val ov = imported.overridesFor("glass")["com.foo/.Main"] as IconOverride.LocalImage
                assertTrue(dstRepo.localIconFile(ov.fileName)!!.isFile)
                assertEquals(listOf<Byte>(1, 2, 3, 4), dstRepo.localIconBytes(ov.fileName)!!.toList())
            } finally {
                dstRoot.deleteRecursively()
            }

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
