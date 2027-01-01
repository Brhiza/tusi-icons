package com.alice.tusi.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Persists multiple named MixRecipes and imported local single-icon PNGs inside app filesDir.
 */
class StudioRepository(
    context: Context? = null,
    baseDirOverride: File? = null,
) {
    private val appContext = context?.applicationContext
    private val recipesDir: File = (baseDirOverride ?: File(appContext!!.filesDir, "recipes")).apply { mkdirs() }
    private val localIconsDir: File = File(recipesDir.parentFile ?: recipesDir, "local_icons").apply { mkdirs() }
    private val activeIdFile = File(recipesDir, ".active_id")

    companion object {
        const val DEFAULT_RECIPE_ID = "default"
        private const val LOCAL_ICON_EDGE = 288
        private const val MAX_IMPORT_IMAGE_BYTES = 12L * 1024L * 1024L
        const val MAX_RECIPE_IMPORT_BYTES = 2 * 1024 * 1024
        private val SAFE_ICON_FILE_RE = Regex("^[A-Za-z0-9_-]+\\.png$")
    }

    @Volatile
    var lastCorruptRecipeCount: Int = 0
        private set

    fun listRecipes(): List<MixRecipe> {
        var corruptCount = 0
        val loaded = recipesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.mapNotNull { file ->
                runCatching {
                    MixRecipe.fromJsonString(file.readText(StandardCharsets.UTF_8), file.nameWithoutExtension)
                }.getOrElse {
                    corruptCount++
                    runCatching {
                        val backup = File(recipesDir, "${file.name}.corrupt")
                        file.renameTo(backup)
                    }
                    null
                }
            }
            ?.sortedByDescending { it.updatedAtMs }
            .orEmpty()
        if (corruptCount > 0) lastCorruptRecipeCount = corruptCount
        if (loaded.isNotEmpty()) return loaded
        val def = MixRecipe(id = DEFAULT_RECIPE_ID, name = "默认方案", primaryStyleId = "toast")
        saveRecipe(def)
        setActiveRecipeId(def.id)
        return listOf(def)
    }

    fun consumeCorruptRecipeWarning(): Int {
        val c = lastCorruptRecipeCount
        lastCorruptRecipeCount = 0
        return c
    }

    fun getActiveRecipeId(): String {
        val id = if (activeIdFile.isFile) {
            runCatching { activeIdFile.readText(StandardCharsets.UTF_8).trim() }.getOrDefault("")
        } else {
            ""
        }
        return id.ifEmpty { DEFAULT_RECIPE_ID }
    }

    fun setActiveRecipeId(id: String) {
        activeIdFile.writeText(sanitizeId(id), StandardCharsets.UTF_8)
    }

    fun saveRecipe(recipe: MixRecipe): MixRecipe {
        val safeId = sanitizeId(recipe.id)
        val normalized = recipe.copy(id = safeId, updatedAtMs = System.currentTimeMillis())
        val dest = File(recipesDir, "$safeId.json")
        val tmp = File(recipesDir, "$safeId.json.tmp")
        tmp.writeText(normalized.toJsonString(), StandardCharsets.UTF_8)
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
        return normalized
    }

    fun createRecipe(name: String, base: MixRecipe? = null): MixRecipe {
        val newId = "r_${UUID.randomUUID().toString().replace("-", "").take(8)}"
        val recipe = (base ?: MixRecipe(id = newId, name = name)).copy(
            id = newId,
            name = name.trim().ifEmpty { "新方案" },
            updatedAtMs = System.currentTimeMillis(),
        )
        return saveRecipe(recipe)
    }

    fun deleteRecipe(id: String): Boolean {
        val all = listRecipes()
        if (all.size <= 1) return false
        val safeId = sanitizeId(id)
        val deleted = File(recipesDir, "$safeId.json").delete()
        if (deleted && getActiveRecipeId() == safeId) {
            listRecipes().firstOrNull()?.let { setActiveRecipeId(it.id) }
        }
        return deleted
    }

    fun exportRecipeJson(recipe: MixRecipe): String = recipe.toJsonString()

    fun collectReferencedLocalIcons(recipes: List<MixRecipe>): Set<String> {
        val refs = LinkedHashSet<String>()
        for (r in recipes) {
            r.overrides.values.forEach { if (it is IconOverride.LocalImage) refs.add(it.fileName) }
            r.overridesByStyle.values.forEach { map ->
                map.values.forEach { if (it is IconOverride.LocalImage) refs.add(it.fileName) }
            }
        }
        return refs
    }

    fun exportRecipeZip(recipe: MixRecipe, out: OutputStream) {
        val refs = collectReferencedLocalIcons(listOf(recipe))
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("recipe.json"))
            zos.write(recipe.toJsonString().toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            for (name in refs) {
                val f = localIconFile(name) ?: continue
                zos.putNextEntry(ZipEntry("icons/$name"))
                f.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
    }

    fun importRecipeJson(jsonText: String): Result<MixRecipe> = runCatching {
        if (jsonText.toByteArray(StandardCharsets.UTF_8).size > MAX_RECIPE_IMPORT_BYTES) {
            throw IllegalArgumentException("方案文件过大（超过 2 MB）")
        }
        val parsed = MixRecipe.fromJsonString(jsonText)
        val newId = "imp_${UUID.randomUUID().toString().replace("-", "").take(8)}"
        saveRecipe(parsed.copy(id = newId))
    }

    fun importRecipeStream(input: InputStream): Result<MixRecipe> = runCatching {
        val header = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > 24L * 1024L * 1024L) throw IllegalArgumentException("方案文件过大")
            header.write(buf, 0, n)
        }
        val raw = header.toByteArray()
        val isZip = raw.size >= 4 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte()
        if (!isZip) {
            if (raw.size > MAX_RECIPE_IMPORT_BYTES) throw IllegalArgumentException("方案文件过大（超过 2 MB）")
            return@runCatching importRecipeJson(String(raw, StandardCharsets.UTF_8)).getOrThrow()
        }
        var recipeJson: String? = null
        val importedIcons = HashMap<String, String>()
        ZipInputStream(raw.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && !name.contains("..") && !name.contains('\\')) {
                    if (name == "recipe.json") {
                        val bos = ByteArrayOutputStream()
                        val chunk = ByteArray(8 * 1024)
                        var sz = 0
                        while (true) {
                            val r = zis.read(chunk)
                            if (r <= 0) break
                            sz += r
                            if (sz > MAX_RECIPE_IMPORT_BYTES) throw IllegalArgumentException("方案 JSON 过大")
                            bos.write(chunk, 0, r)
                        }
                        recipeJson = String(bos.toByteArray(), StandardCharsets.UTF_8)
                    } else if (name.startsWith("icons/")) {
                        val baseName = name.removePrefix("icons/")
                        if (SAFE_ICON_FILE_RE.matches(baseName)) {
                            val bos = ByteArrayOutputStream()
                            val chunk = ByteArray(8 * 1024)
                            var sz = 0L
                            while (true) {
                                val r = zis.read(chunk)
                                if (r <= 0) break
                                sz += r
                                if (sz > MAX_IMPORT_IMAGE_BYTES) throw IllegalArgumentException("内嵌图片过大")
                                bos.write(chunk, 0, r)
                            }
                            val savedName = if (File(localIconsDir, baseName).exists()) {
                                val newName = "imp_${UUID.randomUUID().toString().replace("-", "").take(10)}.png"
                                File(localIconsDir, newName).writeBytes(bos.toByteArray())
                                newName
                            } else {
                                File(localIconsDir, baseName).writeBytes(bos.toByteArray())
                                baseName
                            }
                            importedIcons[baseName] = savedName
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val jsonText = recipeJson ?: throw IllegalArgumentException("方案压缩包缺少 recipe.json")
        val parsed = MixRecipe.fromJsonString(jsonText)
        fun remapMap(map: Map<String, IconOverride>): Map<String, IconOverride> =
            map.mapValues { (_, ov) ->
                if (ov is IconOverride.LocalImage) {
                    val mapped = importedIcons[ov.fileName]
                    if (mapped != null) IconOverride.LocalImage(mapped) else ov
                } else {
                    ov
                }
            }
        val remapped = parsed.copy(
            id = "imp_${UUID.randomUUID().toString().replace("-", "").take(8)}",
            overrides = remapMap(parsed.overrides),
            overridesByStyle = parsed.overridesByStyle.mapValues { (_, m) -> remapMap(m) },
        )
        saveRecipe(remapped)
    }

    fun cleanupOrphanLocalIcons(allRecipes: List<MixRecipe>): Int {
        val referenced = collectReferencedLocalIcons(allRecipes)
        var removed = 0
        localIconsDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name
            if (name.startsWith("plate_")) return@forEach
            if ((name.startsWith("local_") || name.startsWith("comm_") || name.startsWith("imp_")) &&
                name.endsWith(".png") && name !in referenced
            ) {
                if (file.delete()) removed++
            }
        }
        return removed
    }

    fun listCustomBackdropIds(): List<String> =
        localIconsDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("plate_") && it.name.endsWith(".png") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { "custom:${it.name}" }
            .orEmpty()

    fun localIconFile(fileName: String): File? {
        if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) {
            return null
        }
        val f = File(localIconsDir, fileName)
        return if (f.isFile) f else null
    }

    fun localIconBytes(fileName: String): ByteArray? =
        localIconFile(fileName)?.let { runCatching { it.readBytes() }.getOrNull() }

    suspend fun importLocalIconBytes(bytes: ByteArray, prefix: String = "comm"): Result<String> = withContext(Dispatchers.IO) {
        runCatching { normalizeAndSavePng(bytes, prefix) }
    }

    suspend fun importLocalIconFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext Result.failure(IllegalStateException("Context unavailable"))
        runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { ins ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_IMPORT_IMAGE_BYTES) throw IllegalArgumentException("图片超过 12 MB 上限")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } ?: throw IllegalArgumentException("无法读取所选图片")
            normalizeAndSavePng(bytes, "local")
        }
    }

    private fun normalizeAndSavePng(bytes: ByteArray, prefix: String): String {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalArgumentException("图片格式不支持或已损坏")
        val canvasBmp = Bitmap.createBitmap(LOCAL_ICON_EDGE, LOCAL_ICON_EDGE, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(canvasBmp)
            val ratio = minOf(LOCAL_ICON_EDGE.toFloat() / src.width, LOCAL_ICON_EDGE.toFloat() / src.height)
            val w = src.width * ratio
            val h = src.height * ratio
            val left = (LOCAL_ICON_EDGE - w) / 2f
            val top = (LOCAL_ICON_EDGE - h) / 2f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(src, null, RectF(left, top, left + w, top + h), paint)
            val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifEmpty { "local" }
            val fileName = "${safePrefix}_${UUID.randomUUID().toString().replace("-", "").take(10)}.png"
            val dest = File(localIconsDir, fileName)
            FileOutputStream(dest).use { fos ->
                if (!canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                    throw IllegalStateException("PNG 编码失败")
                }
            }
            fileName
        } finally {
            canvasBmp.recycle()
            src.recycle()
        }
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").ifEmpty { DEFAULT_RECIPE_ID }
}
