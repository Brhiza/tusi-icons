package com.alice.toast.assistant.vivo

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.provider.OpenableColumns
import com.alice.toast.assistant.itz.CloneBadgeRenderer
import com.alice.toast.assistant.itz.ItzInspector
import com.alice.toast.assistant.itz.ItzReport
import com.alice.toast.assistant.itz.ToastApkSynthesizer
import com.alice.toast.assistant.privilege.PrivilegeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ImportThemeOutcome(
    val item: LibraryThemeItem,
    val alreadyExisted: Boolean,
)

private data class CachedReport(
    val length: Long,
    val lastModified: Long,
    val report: ItzReport,
)

private data class CachedSha256(
    val length: Long,
    val lastModified: Long,
    val sha256: String,
)

data class LibraryThemeItem(
    val id: String,
    val file: File,
    val report: ItzReport,
    val previewFile: File?,
    val importedAtMs: Long,
)

data class BackupRecord(
    val id: String,
    val remotePath: String,
    val targetFileName: String,
    val backupFileName: String?,
    val existedBefore: Boolean,
    val createdAtMs: Long,
    val originalBytes: Long,
    val lastDeployedBytes: Long = 0L,
    val lastDeployedTitle: String = "",
    val lastDeployedAtMs: Long = 0L,
    val lastDeployedSha256: String = "",
)

data class InstalledToastPack(
    val packageName: String,
    val label: String,
    val versionName: String,
    val sourceDir: String = "",
    val isCustomPack: Boolean = false,
    val canDirectSynthesize: Boolean = false,
)

class VivoThemeRepository(private val context: Context) {
    private val appContext = context.applicationContext
    private val libraryDir = File(appContext.filesDir, "library").apply { mkdirs() }
    private val previewsDir = File(appContext.filesDir, "previews").apply { mkdirs() }
    val backupsDir: File = File(appContext.filesDir, "backups").apply { mkdirs() }
    private val backupsIndexFile = File(backupsDir, "backups.json")
    private val customCloneBadgeDir = File(appContext.filesDir, "clone_badge_custom")
    private val backupsLock = Any()
    private val cloneBadgeLock = Any()
    private val reportCache = ConcurrentHashMap<String, CachedReport>()
    private val sha256Cache = ConcurrentHashMap<String, CachedSha256>()
    @Volatile
    private var backupsCorruptWarning: String? = null
    @Volatile
    private var lastCorruptIndexSha: String? = null

    fun consumeBackupsWarning(): String? {
        val msg = backupsCorruptWarning
        backupsCorruptWarning = null
        return msg
    }

    companion object {
        internal const val MAX_IMPORT_BYTES = 300L * 1024 * 1024
        private const val MAX_CLONE_BADGE_BYTES = 10L * 1024 * 1024
        private const val CLONE_BADGE_PREVIEW_FILE = "preview.png"
        private const val CLONE_BADGE_PREVIEW_SIZE = 128
        private const val CLONE_BADGE_MAX_DECODE_DIM = 1024
        internal val STALE_TEMP_PREFIXES = listOf(
            "merged_",
            "import_",
            "synth_",
            "sb-",
            "toast-stream-",
            "toast-zip-",
            "toast-digits-",
            "vendor_",
        )
    }

    fun cleanupStaleTempFiles(maxAgeMs: Long = 10 * 60 * 1000L): Int {
        return cleanupStaleTempFilesInDir(appContext.cacheDir, maxAgeMs)
    }

    suspend fun listLibraryThemes(): List<LibraryThemeItem> = withContext(Dispatchers.IO) {
        libraryDir.listFiles()
            ?.filter { it.isFile && it.name.lowercase().endsWith(".itz") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { buildLibraryItem(it) }
            .orEmpty()
    }

    suspend fun importThemeFromUri(uri: Uri): Result<ImportThemeOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveDisplayName(uri) ?: "theme_${System.currentTimeMillis()}.itz"
            val safeName = VivoPaths.sanitizeItzFileName(rawName)
            val tmpFile = File(appContext.cacheDir, "import_${UUID.randomUUID().toString().replace("-", "")}_$safeName")
            try {
                val sha256 = copyUriToFileWithSha256(uri, tmpFile)
                val report = ItzInspector.inspect(tmpFile)
                if (report.hasFatalError) {
                    val msg = report.issues.firstOrNull()?.message ?: "无效的 .itz 主题包"
                    throw IllegalArgumentException(msg)
                }
                val tmpLen = tmpFile.length()
                val existingMatch = libraryDir.listFiles()
                    ?.firstOrNull { f ->
                        f.isFile &&
                            f.name.lowercase().endsWith(".itz") &&
                            f.length() == tmpLen &&
                            computeOrGetSha256(f) == sha256
                    }
                if (existingMatch != null) {
                    return@runCatching ImportThemeOutcome(
                        item = buildLibraryItem(existingMatch),
                        alreadyExisted = true,
                    )
                }
                val dest = uniqueFile(libraryDir, safeName)
                if (!tmpFile.renameTo(dest)) {
                    tmpFile.copyTo(dest, overwrite = true)
                    tmpFile.delete()
                }
                val finalReport = report.copy(fileName = dest.name)
                val mod = dest.lastModified()
                reportCache[dest.name] = CachedReport(dest.length(), mod, finalReport)
                sha256Cache[dest.name] = CachedSha256(dest.length(), mod, sha256)
                ImportThemeOutcome(
                    item = buildLibraryItem(dest, finalReport),
                    alreadyExisted = false,
                )
            } finally {
                if (tmpFile.exists()) tmpFile.delete()
            }
        }
    }

    suspend fun importSynthesizedFile(
        tempFile: File,
        stableFileName: String,
    ): Result<ImportThemeOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = VivoPaths.sanitizeItzFileName(stableFileName)
            val report = ItzInspector.inspect(tempFile)
            if (report.hasFatalError) {
                val msg = report.issues.firstOrNull()?.message ?: "合成的 .itz 主题包无效"
                throw IllegalArgumentException(msg)
            }
            val dest = File(libraryDir, safeName)
            val replaced = dest.exists()
            val staging = File(libraryDir, "$safeName.__tmp_${UUID.randomUUID().toString().replace("-", "")}__")
            var moved = false
            try {
                tempFile.copyTo(staging, overwrite = true)
                if (staging.renameTo(dest)) {
                    moved = true
                } else {
                    staging.copyTo(dest, overwrite = true)
                    staging.delete()
                    moved = true
                }
            } finally {
                if (!moved && staging.exists()) staging.delete()
            }
            reportCache.remove(dest.name)
            sha256Cache.remove(dest.name)
            deleteStalePreviews(dest.nameWithoutExtension, keepName = null)
            val finalReport = report.copy(fileName = dest.name)
            val mod = dest.lastModified()
            reportCache[dest.name] = CachedReport(dest.length(), mod, finalReport)
            val sha = computeOrGetSha256(dest)
            sha256Cache[dest.name] = CachedSha256(dest.length(), mod, sha)
            ImportThemeOutcome(
                item = buildLibraryItem(dest, finalReport),
                alreadyExisted = replaced,
            )
        }
    }

    fun deleteTheme(item: LibraryThemeItem) {
        reportCache.remove(item.file.name)
        sha256Cache.remove(item.file.name)
        deleteStalePreviews(item.file.nameWithoutExtension, keepName = null)
        item.file.delete()
        item.previewFile?.delete()
    }

    fun listBackups(): List<BackupRecord> = synchronized(backupsLock) {
        readBackupsUnlocked()
    }

    fun findBackupForRemotePath(remotePath: String): BackupRecord? = synchronized(backupsLock) {
        readBackupsUnlocked().firstOrNull { it.remotePath == remotePath }
    }

    fun saveBackupRecord(record: BackupRecord) {
        synchronized(backupsLock) {
            val current = readBackupsUnlocked().filterNot { it.id == record.id }.toMutableList()
            current.add(0, record)
            writeBackupsIndexUnlocked(current)
        }
    }

    fun replaceBackupRecord(oldRecord: BackupRecord, newRecord: BackupRecord) {
        var staleBackupName: String? = null
        synchronized(backupsLock) {
            val current = readBackupsUnlocked()
                .filterNot { it.id == oldRecord.id || it.id == newRecord.id }
                .toMutableList()
            current.add(0, newRecord)
            writeBackupsIndexUnlocked(current)
            val oldName = oldRecord.backupFileName
            if (oldName != null && oldName != newRecord.backupFileName && isSafeBackupFileName(oldName)) {
                staleBackupName = oldName
            }
        }
        staleBackupName?.let { resolveSafeBackupChild(backupsDir, it)?.delete() }
    }

    fun updateBackupDeployment(
        remotePath: String,
        deployedBytes: Long,
        deployedTitle: String,
        deployedAtMs: Long,
        deployedSha256: String,
    ) {
        if (deployedBytes <= 0L) return
        synchronized(backupsLock) {
            val existing = readBackupsUnlocked()
            var updated = false
            val next = existing.map { rec ->
                if (rec.remotePath == remotePath) {
                    updated = true
                    rec.copy(
                        lastDeployedBytes = deployedBytes,
                        lastDeployedTitle = deployedTitle.trim(),
                        lastDeployedAtMs = deployedAtMs,
                        lastDeployedSha256 = deployedSha256.trim().lowercase(),
                    )
                } else {
                    rec
                }
            }
            if (updated) {
                writeBackupsIndexUnlocked(next)
            }
        }
    }

    fun removeBackupRecord(record: BackupRecord) {
        synchronized(backupsLock) {
            val remaining = readBackupsUnlocked().filterNot { it.id == record.id }
            writeBackupsIndexUnlocked(remaining)
        }
        record.backupFileName?.let { resolveSafeBackupChild(backupsDir, it)?.delete() }
    }

    fun resolveBackupFile(record: BackupRecord): File? {
        val name = record.backupFileName ?: return null
        return resolveSafeBackupChild(backupsDir, name)?.takeIf { it.exists() && it.isFile }
    }

    suspend fun saveCustomCloneBadge(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val rawTmp = File(appContext.cacheDir, "import_clone_badge_${System.nanoTime()}.tmp")
            val stagedFiles = LinkedHashMap<File, File>()
            var decoded: Bitmap? = null
            var previewBitmap: Bitmap? = null
            val badgeBitmaps = LinkedHashMap<Int, Bitmap>()
            var committed = false
            try {
                val input = try {
                    appContext.contentResolver.openInputStream(uri)
                } catch (t: Throwable) {
                    if (uri.scheme == "file" || t is SecurityException || t.message?.contains("EACCES", ignoreCase = true) == true) {
                        throw IllegalStateException("系统限制直接读取此图片，请通过系统文件选择器选择", t)
                    }
                    throw t
                } ?: throw IllegalStateException("无法打开所选图片，请重新授权或更换图片")
                input.use { src ->
                    copyStreamWithLimitAndSha256(src, rawTmp, MAX_CLONE_BADGE_BYTES, subject = "分身角标图片")
                }

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(rawTmp.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    throw IllegalArgumentException("所选文件不是有效图片，请选择 PNG/JPEG/WebP 图片")
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, CLONE_BADGE_MAX_DECODE_DIM)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val srcBitmap = BitmapFactory.decodeFile(rawTmp.absolutePath, decodeOpts)
                    ?: throw IllegalArgumentException("图片解码失败，请换用其他图片重试")
                decoded = srcBitmap

                if (!customCloneBadgeDir.exists() && !customCloneBadgeDir.mkdirs()) {
                    throw IllegalStateException("无法创建分身角标存储目录")
                }

                val preview = renderCircularBadgeBitmap(srcBitmap, CLONE_BADGE_PREVIEW_SIZE)
                previewBitmap = preview
                val previewTarget = File(customCloneBadgeDir, CLONE_BADGE_PREVIEW_FILE)
                val previewTmp = File(customCloneBadgeDir, "$CLONE_BADGE_PREVIEW_FILE.__tmp__")
                writeBitmapPng(preview, previewTmp)
                stagedFiles[previewTmp] = previewTarget

                for (spec in CloneBadgeRenderer.SPECS) {
                    val badge = badgeBitmaps.getOrPut(spec.badgeSize) {
                        renderCircularBadgeBitmap(srcBitmap, spec.badgeSize)
                    }
                    val canvasBitmap = Bitmap.createBitmap(spec.width, spec.height, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(canvasBitmap)
                        canvas.drawBitmap(badge, spec.badgeX.toFloat(), spec.badgeY.toFloat(), null)
                        val target = File(customCloneBadgeDir, spec.fileName)
                        val tmp = File(customCloneBadgeDir, "${spec.fileName}.__tmp__")
                        writeBitmapPng(canvasBitmap, tmp)
                        stagedFiles[tmp] = target
                    } finally {
                        canvasBitmap.recycle()
                    }
                }

                synchronized(cloneBadgeLock) {
                    for ((tmp, target) in stagedFiles) {
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                    }
                }
                committed = true
                previewTarget
            } finally {
                if (rawTmp.exists()) rawTmp.delete()
                if (!committed) {
                    stagedFiles.keys.forEach { if (it.exists()) it.delete() }
                }
                badgeBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
                previewBitmap?.let { if (!it.isRecycled) it.recycle() }
                decoded?.let { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    fun loadCustomCloneBadgeOverlays(): Map<String, ByteArray> = synchronized(cloneBadgeLock) {
        val result = LinkedHashMap<String, ByteArray>(CloneBadgeRenderer.SPECS.size)
        for (spec in CloneBadgeRenderer.SPECS) {
            val file = File(customCloneBadgeDir, spec.fileName)
            if (!file.exists() || !file.isFile || file.length() <= 0L) {
                return@synchronized emptyMap()
            }
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@synchronized emptyMap()
            if (!hasMatchingPngDimensions(bytes, spec.width, spec.height)) return@synchronized emptyMap()
            result[spec.entryPath] = bytes
        }
        result
    }

    fun customCloneBadgePreviewFile(): File? = synchronized(cloneBadgeLock) {
        val allOverlaysValid = CloneBadgeRenderer.SPECS.all { spec ->
            val f = File(customCloneBadgeDir, spec.fileName)
            hasMatchingPngDimensions(f, spec.width, spec.height)
        }
        if (!allOverlaysValid) return@synchronized null
        val preview = File(customCloneBadgeDir, CLONE_BADGE_PREVIEW_FILE)
        preview.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    private fun hasMatchingPngDimensions(file: File, expectedWidth: Int, expectedHeight: Int): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 24L) return false
        val header = ByteArray(24)
        val read = runCatching {
            file.inputStream().use { input ->
                var pos = 0
                while (pos < header.size) {
                    val n = input.read(header, pos, header.size - pos)
                    if (n <= 0) break
                    pos += n
                }
                pos
            }
        }.getOrDefault(0)
        return read == header.size && hasMatchingPngDimensions(header, expectedWidth, expectedHeight)
    }

    private fun hasMatchingPngDimensions(bytes: ByteArray, expectedWidth: Int, expectedHeight: Int): Boolean {
        if (bytes.size < 24) return false
        val width = ItzInspector.readPngWidth(bytes) ?: return false
        val height = java.nio.ByteBuffer.wrap(bytes, 20, 4).int
        return width == expectedWidth && height == expectedHeight
    }

    fun clearCustomCloneBadge() = synchronized(cloneBadgeLock) {
        customCloneBadgeDir.listFiles()?.forEach { f ->
            if (f.isFile) f.delete()
        }
    }

    suspend fun scanInstalledToastPacks(
        privilegeManager: PrivilegeManager? = null,
    ): List<InstalledToastPack> = withContext(Dispatchers.IO) {
        val pm = appContext.packageManager
        val candidateNames = LinkedHashSet<String>()

        // 1. Direct lookup of known Toast pack & custom IDs (works without QUERY_ALL_PACKAGES dialog)
        candidateNames.addAll(VivoPaths.KNOWN_TOAST_PACKAGES)

        // 2. Discover icon packs advertising ADW THEMES intent (catches custom/future Toast derivatives)
        runCatching {
            val themeIntent = Intent("org.adw.launcher.THEMES")
            pm.queryIntentActivities(themeIntent, 0).forEach { resolveInfo ->
                val pkg = resolveInfo.activityInfo?.packageName ?: return@forEach
                if (VivoPaths.isToastPackPackage(pkg)) {
                    candidateNames.add(pkg)
                }
            }
        }

        // 3. Optional privileged fallback via Shizuku / Wireless ADB shell
        val executor = privilegeManager?.activeExecutor()
        if (executor != null) {
            runCatching {
                val res = executor.exec("pm list packages com.alice.toast")
                if (res.ok) {
                    res.stdout.lineSequence()
                        .map { it.trim().removePrefix("package:") }
                        .filter { VivoPaths.isToastPackPackage(it) }
                        .forEach { candidateNames.add(it) }
                }
            }
        }

        val found = LinkedHashMap<String, InstalledToastPack>()
        for (pkg in candidateNames) {
            if (!VivoPaths.isToastPackPackage(pkg)) continue
            val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: continue
            val appInfo = info.applicationInfo
            if (appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
            val label = runCatching {
                if (appInfo != null) pm.getApplicationLabel(appInfo).toString() else pkg
            }.getOrDefault(pkg)
            val sourceDir = appInfo?.sourceDir.orEmpty()
            val caps = if (sourceDir.isNotBlank()) {
                ToastApkSynthesizer.inspectApk(File(sourceDir), pkg)
            } else {
                com.alice.toast.assistant.itz.ToastApkCapabilities(isCustomPack = pkg.endsWith(".custom"))
            }
            found[pkg] = InstalledToastPack(
                packageName = pkg,
                label = label,
                versionName = info.versionName ?: "",
                sourceDir = sourceDir,
                isCustomPack = caps.isCustomPack,
                canDirectSynthesize = caps.canSynthesize,
            )
        }
        found.values.sortedBy { it.label }
    }

    private fun readBackupsUnlocked(): List<BackupRecord> {
        if (!backupsIndexFile.exists()) return emptyList()
        return try {
            parseBackupRecordsJson(backupsIndexFile.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            val sha = runCatching { computeFileSha256(backupsIndexFile) }.getOrNull()
            val backupCopy = if (sha != null && sha == lastCorruptIndexSha) {
                null
            } else {
                lastCorruptIndexSha = sha
                preserveCorruptBackupsIndex(backupsIndexFile)
            }
            if (backupsCorruptWarning == null || backupCopy != null) {
                backupsCorruptWarning = if (backupCopy != null) {
                    "备份索引已损坏，已留存副本 ${backupCopy.name}，请核查本地备份"
                } else {
                    "备份索引已损坏，请核查本地 backups.json.corrupt.* 副本"
                }
            }
            emptyList()
        }
    }

    private fun writeBackupsIndexUnlocked(records: List<BackupRecord>) {
        writeTextAtomically(backupsIndexFile, encodeBackupRecordsJson(records))
    }

    private fun buildLibraryItem(file: File, precomputed: ItzReport? = null): LibraryThemeItem {
        val len = file.length()
        val mod = file.lastModified()
        val report = precomputed ?: run {
            val cached = reportCache[file.name]
            if (cached != null && cached.length == len && cached.lastModified == mod) {
                cached.report
            } else {
                ItzInspector.inspect(file).also { reportCache[file.name] = CachedReport(len, mod, it) }
            }
        }
        val previewEntry = report.previewEntries.firstOrNull()
        val previewFile = if (previewEntry != null) {
            val ext = previewEntry.substringAfterLast('.', "jpg")
            val cached = File(previewsDir, "${file.nameWithoutExtension}_${mod}.$ext")
            if (!cached.exists()) {
                deleteStalePreviews(file.nameWithoutExtension, keepName = cached.name)
                ItzInspector.extractPreview(file, previewEntry, cached)
            }
            cached.takeIf { it.exists() }
        } else {
            null
        }
        return LibraryThemeItem(
            id = file.name,
            file = file,
            report = report,
            previewFile = previewFile,
            importedAtMs = mod,
        )
    }

    private fun deleteStalePreviews(stem: String, keepName: String?) {
        val prefix = "${stem}_"
        previewsDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith(prefix) && f.name != keepName) {
                f.delete()
            }
        }
    }

    private fun computeOrGetSha256(file: File): String {
        val len = file.length()
        val mod = file.lastModified()
        val cached = sha256Cache[file.name]
        if (cached != null && cached.length == len && cached.lastModified == mod) {
            return cached.sha256
        }
        val hex = computeFileSha256(file)
        sha256Cache[file.name] = CachedSha256(len, mod, hex)
        return hex
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            runCatching {
                appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return c.getString(idx)
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun copyUriToFileWithSha256(uri: Uri, dest: File): String {
        val input = try {
            appContext.contentResolver.openInputStream(uri)
        } catch (t: Throwable) {
            if (uri.scheme == "file" || t is SecurityException || t.message?.contains("EACCES", ignoreCase = true) == true) {
                throw IllegalStateException("系统限制直接读取此路径，请点「导入 .itz」通过系统文件选择器导入", t)
            }
            throw t
        } ?: throw IllegalStateException("无法打开所选文件，请重新授权或更换文件管理器")
        return input.use { src ->
            copyStreamWithLimitAndSha256(src, dest, MAX_IMPORT_BYTES)
        }
    }

    private fun uniqueFile(dir: File, desiredName: String): File {
        val candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val stem = desiredName.removeSuffix(".itz")
        var idx = 1
        while (idx < 100) {
            val next = File(dir, "${stem}_$idx.itz")
            if (!next.exists()) return next
            idx++
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}.itz")
    }
}

internal fun parseBackupRecordsJson(jsonText: String): List<BackupRecord> {
    val arr = JSONArray(jsonText)
    return buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val rawBackupName = if (obj.isNull("backupFileName")) "" else obj.optString("backupFileName", "")
            val rawTitle = if (obj.isNull("lastDeployedTitle")) "" else obj.optString("lastDeployedTitle", "")
            val rawSha = if (obj.isNull("lastDeployedSha256")) "" else obj.optString("lastDeployedSha256", "")
            add(
                BackupRecord(
                    id = obj.getString("id"),
                    remotePath = obj.getString("remotePath"),
                    targetFileName = obj.getString("targetFileName"),
                    backupFileName = rawBackupName.takeIf { it.isNotEmpty() },
                    existedBefore = obj.optBoolean("existedBefore", false),
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    originalBytes = obj.optLong("originalBytes", 0L),
                    lastDeployedBytes = obj.optLong("lastDeployedBytes", 0L),
                    lastDeployedTitle = rawTitle,
                    lastDeployedAtMs = obj.optLong("lastDeployedAtMs", 0L),
                    lastDeployedSha256 = rawSha,
                ),
            )
        }
    }.sortedByDescending { it.createdAtMs }
}

internal fun encodeBackupRecordsJson(records: List<BackupRecord>): String {
    val arr = JSONArray()
    records.forEach { rec ->
        arr.put(
            JSONObject().apply {
                put("id", rec.id)
                put("remotePath", rec.remotePath)
                put("targetFileName", rec.targetFileName)
                put("backupFileName", rec.backupFileName ?: "")
                put("existedBefore", rec.existedBefore)
                put("createdAtMs", rec.createdAtMs)
                put("originalBytes", rec.originalBytes)
                put("lastDeployedBytes", rec.lastDeployedBytes)
                put("lastDeployedTitle", rec.lastDeployedTitle)
                put("lastDeployedAtMs", rec.lastDeployedAtMs)
                put("lastDeployedSha256", rec.lastDeployedSha256)
            },
        )
    }
    return arr.toString(2)
}

internal fun computeFileSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(64 * 1024)
    FileInputStream(file).use { input ->
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun computeSampleSize(width: Int, height: Int, maxDim: Int): Int {
    if (width <= 0 || height <= 0 || maxDim <= 0) return 1
    val target = maxDim.toLong() * 2L
    val w = width.toLong()
    val h = height.toLong()
    var sample = 1
    while (sample < (Int.MAX_VALUE / 2) && (w / sample > target || h / sample > target)) {
        sample *= 2
    }
    return sample
}

internal fun isSafeBackupFileName(fileName: String): Boolean {
    if (fileName.isBlank()) return false
    if (fileName != fileName.trim()) return false
    if (fileName.any { it == '/' || it == '\\' || it == '\u0000' || it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) {
        return false
    }
    if (fileName == "." || fileName == ".." || fileName.contains("..")) return false
    return true
}

internal fun resolveSafeBackupChild(backupsDir: File, fileName: String): File? {
    if (!isSafeBackupFileName(fileName)) return null
    val baseCanonical = runCatching { backupsDir.canonicalFile }.getOrNull() ?: return null
    val target = File(backupsDir, fileName)
    val targetCanonical = runCatching { target.canonicalFile }.getOrNull() ?: return null
    return if (targetCanonical.parentFile == baseCanonical) target else null
}

internal fun preserveCorruptBackupsIndex(indexFile: File): File? {
    if (!indexFile.exists() || !indexFile.isFile) return null
    val parent = indexFile.parentFile ?: return null
    val copy = File(parent, "backups.json.corrupt.${System.currentTimeMillis()}_${UUID.randomUUID().toString().replace("-", "").take(8)}")
    return runCatching {
        indexFile.copyTo(copy, overwrite = false)
        copy
    }.getOrNull()
}

private fun renderCircularBadgeBitmap(source: Bitmap, sizePx: Int): Bitmap {
    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val minSide = minOf(source.width, source.height).coerceAtLeast(1)
    val cropLeft = (source.width - minSide) / 2f
    val cropTop = (source.height - minSide) / 2f
    val scale = sizePx.toFloat() / minSide.toFloat()
    val matrix = Matrix().apply {
        setTranslate(-cropLeft, -cropTop)
        postScale(scale, scale)
    }
    val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(matrix)
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.shader = shader
    }
    val radius = sizePx / 2f
    canvas.drawCircle(radius, radius, radius, paint)
    return out
}

private fun writeBitmapPng(bitmap: Bitmap, dest: File) {
    dest.parentFile?.mkdirs()
    FileOutputStream(dest, false).use { out ->
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
            throw IllegalStateException("保存分身角标 PNG 失败")
        }
        out.flush()
        out.fd.sync()
    }
}

internal fun copyStreamWithLimitAndSha256(
    src: InputStream,
    dest: File,
    maxBytes: Long = VivoThemeRepository.MAX_IMPORT_BYTES,
    subject: String = "主题包",
): String = com.alice.tusi.deploy.StreamSecurityIo.copyStreamWithLimitAndSha256(
    src = src,
    dest = dest,
    maxBytes = maxBytes,
    subject = subject,
)

internal fun cleanupStaleTempFilesInDir(
    dir: File,
    maxAgeMs: Long,
    nowMs: Long = System.currentTimeMillis(),
): Int {
    if (!dir.exists() || !dir.isDirectory) return 0
    val safeMaxAgeMs = maxAgeMs.coerceAtLeast(0L)
    val files = dir.listFiles() ?: return 0
    var removed = 0
    for (file in files) {
        if (!file.isFile) continue
        if (VivoThemeRepository.STALE_TEMP_PREFIXES.none { file.name.startsWith(it) }) continue
        val ageMs = nowMs - file.lastModified()
        if (ageMs > safeMaxAgeMs && file.delete()) {
            removed++
        }
    }
    return removed
}

internal fun writeTextAtomically(target: File, text: String) {
    val parent = target.parentFile
    if (parent != null && !parent.exists()) {
        parent.mkdirs()
    }
    val tmp = File(parent ?: File("."), "${target.name}.__tmp_${UUID.randomUUID().toString().replace("-", "").take(12)}__")
    var moved = false
    try {
        FileOutputStream(tmp, false).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            moved = true
        } catch (_: Throwable) {
            if (tmp.renameTo(target)) {
                moved = true
            } else {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                moved = true
            }
        }
    } finally {
        if (!moved && tmp.exists()) {
            tmp.delete()
        }
    }
}
