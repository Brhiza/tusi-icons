package com.alice.tusi.feedback

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import com.alice.tusi.catalog.CatalogData
import com.alice.tusi.catalog.InstalledAppEntry
import com.alice.tusi.catalog.MappingBundle
import com.alice.tusi.catalog.normalizeStyleId
import com.alice.tusi.provider.FeedbackFileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class WaitlistItem(
    val packageName: String,
    val activityName: String,
    val label: String,
    val requestedStyleId: String,
    val requestedAtMs: Long,
    val arrived: Boolean = false,
)

enum class AppAdaptBucket {
    UNADAPTED_ALL,
    MISSING_IN_CURRENT_STYLE,
    ADAPTED,
}

data class ScannedAppFeedbackRow(
    val app: InstalledAppEntry,
    val bucket: AppAdaptBucket,
    val drawableId: String?,
)

data class FeedbackPackResult(
    val zipFile: File,
    val entryCount: Int,
    val redrawCount: Int,
    val sizeBytes: Long,
)

/**
 * Unified adaptation scanner, standard feedback ZIP builder (100% compatible with
 * tusi-icons/src/com/alice/toast/Feedback.java parser), and "waitlist arrived" tracker.
 */
class UnifiedFeedbackManager(
    context: Context? = null,
    baseDirOverride: File? = null,
) {
    private val appContext = context?.applicationContext
    private val waitlistFile: File = File(
        baseDirOverride ?: File(appContext!!.filesDir, "hub").apply { mkdirs() },
        "waitlist.json",
    )
    private val waitlistLock = Any()

    companion object {
        const val FEEDBACK_EMAIL = "tusiicon@163.com"
        const val RECOMMENDED_MAX_ENTRIES = 50

        fun classifyInstalledApps(
            installedApps: List<InstalledAppEntry>,
            styleId: String,
            catalog: CatalogData,
            mapping: MappingBundle,
        ): List<ScannedAppFeedbackRow> {
            val bitIdx = catalog.packBitIndex(normalizeStyleId(styleId))
            return installedApps.map { app ->
                val rawDrawable = mapping.resolveDrawable(app.flatComponent, app.packageName)
                val item = rawDrawable?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
                val bucket = when {
                    rawDrawable == "toast_self" -> AppAdaptBucket.ADAPTED
                    rawDrawable == null || item == null -> AppAdaptBucket.UNADAPTED_ALL
                    bitIdx >= 0 && !item.hasMainIn(bitIdx) -> AppAdaptBucket.MISSING_IN_CURRENT_STYLE
                    else -> AppAdaptBucket.ADAPTED
                }
                ScannedAppFeedbackRow(app, bucket, rawDrawable)
            }
        }

        /**
         * Pure JVM builder producing toast-feedback.json strictly matching Feedback.java schema.
         */
        fun buildReportJson(
            assistantVersion: String,
            styleDisplayName: String,
            styleKey: String,
            updateSlug: String,
            androidRelease: String,
            brand: String,
            entries: JSONArray,
            redraws: JSONArray = JSONArray(),
        ): JSONObject {
            val doc = JSONObject()
                .put("吐司版本", assistantVersion)
                .put("风格", styleDisplayName)
                .put("风格键", styleKey)
                .put("更新标识", updateSlug)
                .put("下载页", "https://tusi.cc/download/$updateSlug")
                .put("Android", androidRelease)
                .put("品牌", brand)
                .put("入口", entries)
            if (redraws.length() > 0) {
                doc.put("重绘建议", redraws)
            }
            return doc
        }

        /**
         * Re-checks waitlist entries against the latest remote catalog & mapping bundle.
         */
        fun reconcileWaitlist(
            items: List<WaitlistItem>,
            catalog: CatalogData,
            mapping: MappingBundle,
        ): List<WaitlistItem> {
            return items.map { w ->
                val drawable = mapping.resolveDrawable("${w.packageName}/${w.activityName}", w.packageName)
                    ?: mapping.packageToDrawable[w.packageName]
                val catItem = drawable?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
                val targetBit = catalog.packBitIndex(normalizeStyleId(w.requestedStyleId))
                val isArrived = drawable == "toast_self" || (catItem != null && (targetBit < 0 || catItem.hasMainIn(targetBit)))
                w.copy(arrived = isArrived)
            }
        }
    }

    fun loadWaitlist(): List<WaitlistItem> {
        if (!waitlistFile.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(waitlistFile.readText(StandardCharsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val pkg = o.optString("packageName").trim()
                    if (pkg.isEmpty()) continue
                    add(
                        WaitlistItem(
                            packageName = pkg,
                            activityName = o.optString("activityName"),
                            label = o.optString("label", pkg),
                            requestedStyleId = o.optString("requestedStyleId", "toast"),
                            requestedAtMs = o.optLong("requestedAtMs", 0L),
                            arrived = o.optBoolean("arrived", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveWaitlist(items: List<WaitlistItem>) = synchronized(waitlistLock) {
        waitlistFile.parentFile?.mkdirs()
        val arr = JSONArray()
        items.forEach { w ->
            arr.put(
                JSONObject()
                    .put("packageName", w.packageName)
                    .put("activityName", w.activityName)
                    .put("label", w.label)
                    .put("requestedStyleId", w.requestedStyleId)
                    .put("requestedAtMs", w.requestedAtMs)
                    .put("arrived", w.arrived),
            )
        }
        val tmp = File(waitlistFile.parentFile, "${waitlistFile.name}.tmp")
        tmp.writeText(arr.toString(), StandardCharsets.UTF_8)
        if (!tmp.renameTo(waitlistFile)) {
            tmp.copyTo(waitlistFile, overwrite = true)
            tmp.delete()
        }
    }

    fun addToWaitlist(apps: List<InstalledAppEntry>, styleId: String): List<WaitlistItem> = synchronized(waitlistLock) {
        val existing = loadWaitlist().associateBy { it.packageName }.toMutableMap()
        val now = System.currentTimeMillis()
        for (app in apps) {
            if (!existing.containsKey(app.packageName)) {
                existing[app.packageName] = WaitlistItem(
                    packageName = app.packageName,
                    activityName = app.activityName,
                    label = app.label,
                    requestedStyleId = normalizeStyleId(styleId),
                    requestedAtMs = now,
                    arrived = false,
                )
            }
        }
        val list = existing.values.sortedByDescending { it.requestedAtMs }
        saveWaitlist(list)
        list
    }

    fun removeFromWaitlist(packageName: String): List<WaitlistItem> = synchronized(waitlistLock) {
        val list = loadWaitlist().filterNot { it.packageName == packageName }
        saveWaitlist(list)
        list
    }

    fun reconcileAndSaveWaitlist(catalog: CatalogData, mapping: MappingBundle): List<WaitlistItem> = synchronized(waitlistLock) {
        val latest = loadWaitlist()
        if (latest.isEmpty()) return@synchronized latest
        val updated = reconcileWaitlist(latest, catalog, mapping)
        saveWaitlist(updated)
        updated
    }

    suspend fun packFeedbackZip(
        selectedApps: List<InstalledAppEntry>,
        styleId: String,
        styleDisplayName: String,
        updateSlug: String,
        assistantVersion: String,
    ): Result<FeedbackPackResult> = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext Result.failure(IllegalStateException("Context unavailable"))
        runCatching {
            val dir = FeedbackFileProvider.directory(ctx)
            val cutoff = System.currentTimeMillis() - 86_400_000L
            dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }

            val outFile = File.createTempFile("feedback-", ".zip", dir)
            val pm = ctx.packageManager
            val iconSize = if (selectedApps.size > RECOMMENDED_MAX_ENTRIES) 192 else 256
            val entries = JSONArray()
            var iconIndex = 0
            try {
                ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                    for (app in selectedApps) {
                        val item = JSONObject()
                            .put("应用名", app.label)
                            .put("包名", app.packageName)
                            .put("启动类", app.activityName)
                            .put("版本", readAppVersion(pm, app.packageName))
                            .put("签名证书SHA256", readSignerDigests(pm, app.packageName))
                            .put("主包匹配", "未适配")
                            .put("手动指定", false)
                        val png = renderAppIconPng(pm, app.packageName, iconSize)
                        if (png != null) {
                            val name = "icons/${String.format(Locale.ROOT, "%04d", ++iconIndex)}.png"
                            zos.putNextEntry(ZipEntry(name))
                            zos.write(png)
                            zos.closeEntry()
                            item.put("原图标", name)
                            item.put("图标来源", "应用图标")
                        } else {
                            item.put("原图标", JSONObject.NULL)
                            item.put("原图标状态", "读取失败")
                        }
                        entries.put(item)
                    }
                    val doc = buildReportJson(
                        assistantVersion = assistantVersion,
                        styleDisplayName = styleDisplayName,
                        styleKey = normalizeStyleId(styleId),
                        updateSlug = updateSlug,
                        androidRelease = Build.VERSION.RELEASE.orEmpty(),
                        brand = Build.BRAND.orEmpty(),
                        entries = entries,
                    )
                    zos.putNextEntry(ZipEntry("toast-feedback.json"))
                    zos.write(doc.toString(2).toByteArray(StandardCharsets.UTF_8))
                    zos.closeEntry()
                }
                addToWaitlist(selectedApps, styleId)
                FeedbackPackResult(
                    zipFile = outFile,
                    entryCount = selectedApps.size,
                    redrawCount = 0,
                    sizeBytes = outFile.length(),
                )
            } catch (e: Exception) {
                outFile.delete()
                throw e
            }
        }
    }

    fun buildMailIntent(result: FeedbackPackResult, styleDisplayName: String): Intent {
        val ctx = appContext ?: error("Context unavailable")
        val uri = FeedbackFileProvider.contentUri(ctx, result.zipFile)
        val subject = "${styleDisplayName}图标适配反馈（${result.entryCount} 个入口）"
        val body = "适配反馈及所选应用的原图标见附件。\n由「吐司图标」统一收集。"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = FeedbackFileProvider.MIME_ZIP
            putExtra(Intent.EXTRA_EMAIL, arrayOf(FEEDBACK_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("反馈附件", uri)
        }
        return Intent.createChooser(send, "选择邮箱发送反馈").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun readAppVersion(pm: PackageManager, pkg: String): String =
        runCatching { pm.getPackageInfo(pkg, 0).versionName.orEmpty() }.getOrDefault("")

    @Suppress("DEPRECATION")
    private fun readSignerDigests(pm: PackageManager, pkg: String): JSONArray {
        val arr = JSONArray()
        runCatching {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val info = pm.getPackageInfo(pkg, flags)
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val si = info.signingInfo
                if (si == null) emptyArray()
                else if (si.hasMultipleSigners()) si.apkContentsSigners
                else si.signingCertificateHistory
            } else {
                info.signatures ?: emptyArray()
            }
            val md = MessageDigest.getInstance("SHA-256")
            sigs.forEach { s ->
                val hex = md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
                arr.put(hex)
            }
        }
        return arr
    }

    private fun renderAppIconPng(pm: PackageManager, pkg: String, edge: Int): ByteArray? = runCatching {
        val drawable: Drawable = pm.getApplicationIcon(pkg)
        val bmp = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, edge, edge)
            drawable.draw(canvas)
            val out = ByteArrayOutputStream(16 * 1024)
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } finally {
            bmp.recycle()
        }
    }.getOrNull()
}
