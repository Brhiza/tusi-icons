package com.alice.tusi.feedback

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.DisplayMetrics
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

data class RedrawFeedbackItem(
    val iconId: String,
    val iconName: String,
    val reasons: List<String> = emptyList(),
    val note: String = "",
    val packageName: String = "",
    val activityName: String = "",
    val appLabel: String = "",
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
        const val MAX_REPORT_ITEMS = 1000
        const val MAX_ZIP_BYTES = 15_000_000L
        const val MAX_ZIP_UNCOMPRESSED = 20_000_000L
        const val MAX_ZIP_ENTRIES = MAX_REPORT_ITEMS + 1
        const val MAX_ICON_BYTES = 1_000_000
        private const val TOAST_SELF_PACKAGE = "com.alice.tusi"
        private const val TOAST_SELF_DRAWABLE = "toast_self"
        private val REDRAW_ICON_ID_RE = Regex("^[A-Za-z0-9_]{1,120}$")

        fun normalizeComponentClass(packageName: String, activityName: String): String {
            val pkg = packageName.trim()
            val cls = activityName.trim()
            return when {
                cls.isEmpty() -> ""
                cls.startsWith(".") && pkg.isNotEmpty() -> pkg + cls
                else -> cls
            }
        }

        fun waitlistKey(packageName: String, activityName: String): String {
            val pkg = packageName.trim()
            return "$pkg/${normalizeComponentClass(pkg, activityName)}"
        }

        fun isValidRedrawIconId(iconId: String): Boolean =
            REDRAW_ICON_ID_RE.matches(iconId.trim())

        fun resolveMainMatch(
            packageName: String,
            activityName: String,
            mapping: MappingBundle?,
        ): Pair<String, String?> {
            val pkg = packageName.trim()
            val normActivity = normalizeComponentClass(pkg, activityName)
            val flat = "$pkg/$normActivity"
            val compHit = mapping?.componentToDrawable?.get(flat)
            val pkgHit = mapping?.packageToDrawable?.get(pkg)
            return when {
                compHit != null -> "已匹配启动类" to mapping.resolveBaseDrawable(compHit)
                pkgHit != null -> "按包名" to mapping.resolveBaseDrawable(pkgHit)
                pkg == TOAST_SELF_PACKAGE -> "已匹配启动类" to TOAST_SELF_DRAWABLE
                else -> "未适配" to null
            }
        }

        fun deduplicateApps(apps: List<InstalledAppEntry>): List<InstalledAppEntry> {
            val seen = LinkedHashMap<String, InstalledAppEntry>()
            for (app in apps) {
                val pkg = app.packageName.trim()
                if (pkg.isEmpty()) continue
                val normActivity = normalizeComponentClass(pkg, app.activityName)
                val key = "$pkg/$normActivity"
                if (!seen.containsKey(key)) {
                    seen[key] = if (pkg == app.packageName && normActivity == app.activityName) {
                        app
                    } else {
                        app.copy(packageName = pkg, activityName = normActivity)
                    }
                }
            }
            return seen.values.toList()
        }

        fun deduplicateRedraws(redraws: List<RedrawFeedbackItem>): List<RedrawFeedbackItem> {
            val seen = LinkedHashMap<Triple<String, String, String>, RedrawFeedbackItem>()
            for (redraw in redraws) {
                val id = redraw.iconId.trim()
                if (!isValidRedrawIconId(id)) continue
                val pkg = redraw.packageName.trim()
                val normActivity = if (pkg.isNotEmpty()) normalizeComponentClass(pkg, redraw.activityName) else ""
                val key = Triple(id, pkg, normActivity)
                if (!seen.containsKey(key)) {
                    seen[key] = redraw.copy(iconId = id, packageName = pkg, activityName = normActivity)
                }
            }
            return seen.values.toList()
        }

        fun checkReportItemLimit(entryCount: Int, redrawCount: Int): String? {
            val total = entryCount + redrawCount
            return if (total > MAX_REPORT_ITEMS) {
                "单次反馈最多 $MAX_REPORT_ITEMS 项（当前 $total 项），请分批提交"
            } else {
                null
            }
        }

        internal fun iconSizeCandidatesFor(totalItems: Int): List<Int> =
            if (totalItems > RECOMMENDED_MAX_ENTRIES) listOf(192, 128) else listOf(256, 192, 128)

        internal fun computeFitCenterBounds(intrinsicWidth: Int, intrinsicHeight: Int, edge: Int): IntArray {
            val safeEdge = edge.coerceIn(16, 512)
            if (intrinsicWidth <= 0 || intrinsicHeight <= 0) {
                return intArrayOf(0, 0, safeEdge, safeEdge)
            }
            val iw = intrinsicWidth.toFloat()
            val ih = intrinsicHeight.toFloat()
            val scale = minOf(safeEdge / iw, safeEdge / ih)
            val drawW = (iw * scale).toInt().coerceIn(1, safeEdge)
            val drawH = (ih * scale).toInt().coerceIn(1, safeEdge)
            val left = (safeEdge - drawW) / 2
            val top = (safeEdge - drawH) / 2
            return intArrayOf(left, top, left + drawW, top + drawH)
        }

        fun classifyInstalledApps(
            installedApps: List<InstalledAppEntry>,
            styleId: String,
            catalog: CatalogData,
            mapping: MappingBundle,
        ): List<ScannedAppFeedbackRow> {
            val bitIdx = catalog.packBitIndex(normalizeStyleId(styleId))
            return installedApps.map { app ->
                val pkg = app.packageName.trim()
                val normAct = normalizeComponentClass(pkg, app.activityName)
                val rawDrawable = mapping.resolveDrawable("$pkg/$normAct", pkg)
                val item = rawDrawable?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
                val bucket = when {
                    rawDrawable == TOAST_SELF_DRAWABLE -> AppAdaptBucket.ADAPTED
                    rawDrawable == null || item == null -> AppAdaptBucket.UNADAPTED_ALL
                    bitIdx >= 0 && !item.hasMainIn(bitIdx) -> AppAdaptBucket.MISSING_IN_CURRENT_STYLE
                    else -> AppAdaptBucket.ADAPTED
                }
                ScannedAppFeedbackRow(app, bucket, rawDrawable)
            }
        }

        fun buildRomVersionString(display: String?, incremental: String?): String {
            val d = display?.trim().orEmpty()
            val inc = incremental?.trim().orEmpty()
            return when {
                d.isEmpty() -> inc
                inc.isEmpty() || d == inc || d.contains(inc) -> d
                else -> "$d ($inc)"
            }
        }

        /**
         * Pure JVM builder for a single feedback entry matching Feedback.java / feedback_mail.py schema.
         */
        fun buildEntryJson(
            label: String,
            packageName: String,
            activityName: String,
            version: String = "未知",
            versionCode: Long = 0L,
            appName: String = "",
            aliasTarget: String = "",
            isSystemApp: Boolean? = null,
            siblingActivities: List<String> = emptyList(),
            signers: JSONArray = JSONArray(),
            matchStatus: String = "未适配",
            matchedIconId: String? = null,
            isManual: Boolean = false,
        ): JSONObject {
            val pkg = packageName.trim()
            val normActivity = normalizeComponentClass(pkg, activityName)
            val normAlias = if (aliasTarget.isNotBlank()) normalizeComponentClass(pkg, aliasTarget) else ""
            val obj = JSONObject()
                .put("应用", label)
                .put("包名", pkg)
                .put("启动类", normActivity)
                .put("版本", version.ifBlank { "未知" })
                .put("签名证书SHA256", signers)
                .put("主包匹配", matchStatus)
                .put("手动指定", isManual)
            if (appName.isNotBlank()) obj.put("应用名称", appName)
            if (versionCode > 0L) obj.put("版本码", versionCode)
            if (normAlias.isNotBlank()) obj.put("别名目标", normAlias)
            if (isSystemApp != null) obj.put("系统应用", isSystemApp)
            val distinctSiblings = siblingActivities
                .map { normalizeComponentClass(pkg, it) }
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
            if (distinctSiblings.size >= 2) {
                val arr = JSONArray()
                distinctSiblings.forEach { arr.put(it) }
                obj.put("同包入口", arr)
                obj.put("同包入口数", distinctSiblings.size)
            }
            if (!matchedIconId.isNullOrBlank()) obj.put("主包图标", matchedIconId)
            return obj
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
            sdkInt: Int = 0,
            manufacturer: String = "",
            deviceModel: String = "",
            romVersion: String = "",
            defaultLauncher: String = "",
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
            if (sdkInt > 0) doc.put("SDK", sdkInt)
            if (manufacturer.isNotBlank()) doc.put("厂商", manufacturer)
            if (deviceModel.isNotBlank()) doc.put("型号", deviceModel)
            if (romVersion.isNotBlank()) doc.put("系统版本", romVersion)
            if (defaultLauncher.isNotBlank()) doc.put("默认桌面", defaultLauncher)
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
                val pkg = w.packageName.trim()
                val normAct = normalizeComponentClass(pkg, w.activityName)
                val drawable = mapping.resolveDrawable("$pkg/$normAct", pkg)
                val catItem = drawable?.let { catalog.itemById[it] ?: catalog.itemById[mapping.resolveBaseDrawable(it)] }
                val targetBit = catalog.packBitIndex(normalizeStyleId(w.requestedStyleId))
                val isArrived = targetBit >= 0 && (
                    drawable == TOAST_SELF_DRAWABLE || (catItem != null && catItem.hasMainIn(targetBit))
                )
                w.copy(packageName = pkg, activityName = normAct, arrived = isArrived)
            }
        }
    }

    fun loadWaitlist(): List<WaitlistItem> = synchronized(waitlistLock) {
        if (!waitlistFile.isFile) return@synchronized emptyList()
        runCatching {
            val arr = JSONArray(waitlistFile.readText(StandardCharsets.UTF_8))
            val dedup = LinkedHashMap<String, WaitlistItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pkg = o.optString("packageName").trim()
                if (pkg.isEmpty()) continue
                val normAct = normalizeComponentClass(pkg, o.optString("activityName"))
                val key = "$pkg/$normAct"
                val item = WaitlistItem(
                    packageName = pkg,
                    activityName = normAct,
                    label = o.optString("label", pkg),
                    requestedStyleId = normalizeStyleId(o.optString("requestedStyleId", "toast")),
                    requestedAtMs = o.optLong("requestedAtMs", 0L),
                    arrived = o.optBoolean("arrived", false),
                )
                val prev = dedup[key]
                if (prev == null || item.requestedAtMs >= prev.requestedAtMs) {
                    dedup[key] = item
                }
            }
            dedup.values.toList()
        }.getOrDefault(emptyList())
    }

    fun saveWaitlist(items: List<WaitlistItem>) = synchronized(waitlistLock) {
        waitlistFile.parentFile?.mkdirs()
        val arr = JSONArray()
        items.forEach { w ->
            val pkg = w.packageName.trim()
            val normAct = normalizeComponentClass(pkg, w.activityName)
            arr.put(
                JSONObject()
                    .put("packageName", pkg)
                    .put("activityName", normAct)
                    .put("label", w.label)
                    .put("requestedStyleId", normalizeStyleId(w.requestedStyleId))
                    .put("requestedAtMs", w.requestedAtMs)
                    .put("arrived", w.arrived),
            )
        }
        val tmp = File(waitlistFile.parentFile, "${waitlistFile.name}.tmp")
        try {
            tmp.writeText(arr.toString(), StandardCharsets.UTF_8)
            if (!tmp.renameTo(waitlistFile)) {
                tmp.copyTo(waitlistFile, overwrite = true)
            }
        } finally {
            if (tmp.exists()) {
                tmp.delete()
            }
        }
    }

    fun addToWaitlist(apps: List<InstalledAppEntry>, styleId: String): List<WaitlistItem> = synchronized(waitlistLock) {
        val existing = LinkedHashMap<String, WaitlistItem>()
        for (item in loadWaitlist()) {
            existing[waitlistKey(item.packageName, item.activityName)] = item
        }
        val normStyle = normalizeStyleId(styleId)
        val now = System.currentTimeMillis()
        for (app in apps) {
            val pkg = app.packageName.trim()
            if (pkg.isEmpty()) continue
            val normAct = normalizeComponentClass(pkg, app.activityName)
            val key = "$pkg/$normAct"
            val prev = existing[key]
            existing[key] = WaitlistItem(
                packageName = pkg,
                activityName = normAct,
                label = app.label.ifBlank { prev?.label ?: pkg },
                requestedStyleId = normStyle,
                requestedAtMs = now,
                arrived = false,
            )
        }
        val list = existing.values.sortedByDescending { it.requestedAtMs }
        saveWaitlist(list)
        list
    }

    fun removeFromWaitlist(packageName: String, activityName: String): List<WaitlistItem> = synchronized(waitlistLock) {
        val targetKey = waitlistKey(packageName, activityName)
        val list = loadWaitlist().filterNot { waitlistKey(it.packageName, it.activityName) == targetKey }
        saveWaitlist(list)
        list
    }

    fun removeFromWaitlist(packageName: String): List<WaitlistItem> = synchronized(waitlistLock) {
        val pkg = packageName.trim()
        val list = loadWaitlist().filterNot { it.packageName == pkg }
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
        mapping: MappingBundle? = null,
        allInstalledApps: List<InstalledAppEntry> = emptyList(),
        manualOverrideKeys: Set<String> = emptySet(),
        redraws: List<RedrawFeedbackItem> = emptyList(),
    ): Result<FeedbackPackResult> = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext Result.failure(IllegalStateException("Context unavailable"))
        runCatching {
            val dedupedApps = deduplicateApps(selectedApps)
            val dedupedRedraws = deduplicateRedraws(redraws)
            checkReportItemLimit(dedupedApps.size, dedupedRedraws.size)?.let { msg ->
                throw IllegalArgumentException(msg)
            }

            val dir = FeedbackFileProvider.directory(ctx)
            val cutoff = System.currentTimeMillis() - 86_400_000L
            dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }

            val pm = ctx.packageManager
            val totalItems = dedupedApps.size + dedupedRedraws.size
            val siblingsByPkg = HashMap<String, MutableSet<String>>()
            for (entry in allInstalledApps) {
                val pkg = entry.packageName.trim()
                val normAct = normalizeComponentClass(pkg, entry.activityName)
                if (pkg.isNotEmpty() && normAct.isNotEmpty()) {
                    siblingsByPkg.getOrPut(pkg) { LinkedHashSet() }.add(normAct)
                }
            }
            for (entry in dedupedApps) {
                if (entry.activityName.isNotEmpty()) {
                    siblingsByPkg.getOrPut(entry.packageName) { LinkedHashSet() }.add(entry.activityName)
                }
            }
            for (redraw in dedupedRedraws) {
                if (redraw.packageName.isNotEmpty() && redraw.activityName.isNotEmpty()) {
                    siblingsByPkg.getOrPut(redraw.packageName) { LinkedHashSet() }.add(redraw.activityName)
                }
            }

            val normalizedManualKeys = buildSet {
                for (rawKey in manualOverrideKeys) {
                    val trimmed = rawKey.trim()
                    if (trimmed.isEmpty()) continue
                    add(trimmed)
                    val slash = trimmed.indexOf('/')
                    if (slash > 0) {
                        add(waitlistKey(trimmed.substring(0, slash), trimmed.substring(slash + 1)))
                    }
                }
            }

            val pkgMetaCache = HashMap<String, PackageMeta>()
            val signersCache = HashMap<String, JSONArray>()
            val aliasCache = HashMap<String, String>()
            fun cachedMeta(pkg: String): PackageMeta = pkgMetaCache.getOrPut(pkg) { readPackageMeta(pm, pkg) }
            fun cachedSigners(pkg: String): JSONArray = signersCache.getOrPut(pkg) { readSignerDigests(pm, pkg) }
            fun cachedAlias(pkg: String, act: String): String =
                aliasCache.getOrPut("$pkg/$act") { readActivityAliasTarget(pm, pkg, act) }
            val defaultLauncher = readDefaultLauncherPackage(pm)
            val normStyleId = normalizeStyleId(styleId)

            val candidateSizes = iconSizeCandidatesFor(totalItems)
            var finalResult: FeedbackPackResult? = null
            for ((attemptIdx, iconSize) in candidateSizes.withIndex()) {
                val outFile = File.createTempFile("feedback-", ".zip", dir)
                var succeeded = false
                try {
                    val entries = JSONArray()
                    val redrawArr = JSONArray()
                    var iconIndex = 0
                    var uncompressedBytes = 0L
                    var zipEntryCount = 0
                    var overLimit = false

                    ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                        fun writeZipEntry(name: String, bytes: ByteArray): Boolean {
                            if (zipEntryCount + 1 > MAX_ZIP_ENTRIES ||
                                uncompressedBytes + bytes.size > MAX_ZIP_UNCOMPRESSED
                            ) {
                                overLimit = true
                                return false
                            }
                            zos.putNextEntry(ZipEntry(name))
                            zos.write(bytes)
                            zos.closeEntry()
                            zipEntryCount++
                            uncompressedBytes += bytes.size
                            return true
                        }

                        for (app in dedupedApps) {
                            val pkg = app.packageName
                            val act = app.activityName
                            val flat = "$pkg/$act"
                            val pkgMeta = cachedMeta(pkg)
                            val aliasTarget = cachedAlias(pkg, act)
                            val siblings = siblingsByPkg[pkg]?.toList().orEmpty()
                            val (matchStatus, matchedIconId) = resolveMainMatch(pkg, act, mapping)
                            val isManual = normalizedManualKeys.contains(flat) ||
                                normalizedManualKeys.contains(pkg)
                            val item = buildEntryJson(
                                label = app.label,
                                packageName = pkg,
                                activityName = act,
                                version = pkgMeta.versionName,
                                versionCode = pkgMeta.versionCode,
                                appName = pkgMeta.appName,
                                aliasTarget = aliasTarget,
                                isSystemApp = pkgMeta.isSystemApp,
                                siblingActivities = siblings,
                                signers = cachedSigners(pkg),
                                matchStatus = matchStatus,
                                matchedIconId = matchedIconId,
                                isManual = isManual,
                            )
                            val (png, iconSource) = renderComponentIconPng(pm, pkg, act, iconSize)
                            if (png != null && png.size <= MAX_ICON_BYTES) {
                                val name = "icons/${String.format(Locale.ROOT, "%04d", ++iconIndex)}.png"
                                if (!writeZipEntry(name, png)) break
                                item.put("原图标", name)
                                item.put("图标来源", iconSource)
                            } else {
                                item.put("原图标", JSONObject.NULL)
                                item.put("原图标状态", if (png != null) "单图超限" else "读取失败")
                            }
                            entries.put(item)
                        }

                        if (!overLimit) {
                            for (redraw in dedupedRedraws) {
                                val reasonsArr = JSONArray()
                                redraw.reasons.forEach { if (it.isNotBlank()) reasonsArr.put(it.trim()) }
                                val obj = JSONObject()
                                    .put("图标ID", redraw.iconId)
                                    .put("图标名称", redraw.iconName.ifBlank { redraw.iconId })
                                    .put("原因", reasonsArr)
                                    .put("说明", redraw.note)
                                if (redraw.packageName.isNotEmpty()) {
                                    val pkg = redraw.packageName
                                    val act = redraw.activityName
                                    val pkgMeta = cachedMeta(pkg)
                                    val aliasTarget = cachedAlias(pkg, act)
                                    val siblings = siblingsByPkg[pkg]?.toList().orEmpty()
                                        .filter { it.isNotEmpty() }
                                        .distinct()
                                        .sorted()
                                    obj.put("包名", pkg)
                                    obj.put("启动类", act)
                                    obj.put("版本", pkgMeta.versionName)
                                    obj.put("签名证书SHA256", cachedSigners(pkg))
                                    if (pkgMeta.appName.isNotBlank()) obj.put("应用名称", pkgMeta.appName)
                                    if (pkgMeta.versionCode > 0L) obj.put("版本码", pkgMeta.versionCode)
                                    if (aliasTarget.isNotBlank()) obj.put("别名目标", aliasTarget)
                                    if (pkgMeta.isSystemApp != null) obj.put("系统应用", pkgMeta.isSystemApp)
                                    if (siblings.size >= 2) {
                                        val sibArr = JSONArray()
                                        siblings.forEach { sibArr.put(it) }
                                        obj.put("同包入口", sibArr)
                                        obj.put("同包入口数", siblings.size)
                                    }
                                    val (png, iconSource) = renderComponentIconPng(pm, pkg, act, iconSize)
                                    if (png != null && png.size <= MAX_ICON_BYTES) {
                                        val name = "icons/${String.format(Locale.ROOT, "%04d", ++iconIndex)}.png"
                                        if (!writeZipEntry(name, png)) break
                                        obj.put("原图标", name)
                                        obj.put("图标来源", iconSource)
                                    } else {
                                        obj.put("原图标", JSONObject.NULL)
                                        obj.put("原图标状态", if (png != null) "单图超限" else "读取失败")
                                    }
                                }
                                redrawArr.put(obj)
                            }
                        }

                        if (!overLimit) {
                            val doc = buildReportJson(
                                assistantVersion = assistantVersion,
                                styleDisplayName = styleDisplayName,
                                styleKey = normStyleId,
                                updateSlug = updateSlug,
                                androidRelease = Build.VERSION.RELEASE.orEmpty(),
                                brand = Build.BRAND.orEmpty(),
                                entries = entries,
                                redraws = redrawArr,
                                sdkInt = Build.VERSION.SDK_INT,
                                manufacturer = Build.MANUFACTURER.orEmpty(),
                                deviceModel = Build.MODEL.orEmpty(),
                                romVersion = buildRomVersionString(Build.DISPLAY, Build.VERSION.INCREMENTAL),
                                defaultLauncher = defaultLauncher,
                            )
                            val jsonBytes = doc.toString(2).toByteArray(StandardCharsets.UTF_8)
                            writeZipEntry("toast-feedback.json", jsonBytes)
                        }
                    }

                    val zipLen = outFile.length()
                    if (!overLimit &&
                        zipLen <= MAX_ZIP_BYTES &&
                        uncompressedBytes <= MAX_ZIP_UNCOMPRESSED &&
                        zipEntryCount <= MAX_ZIP_ENTRIES
                    ) {
                        succeeded = true
                        if (dedupedApps.isNotEmpty()) {
                            addToWaitlist(dedupedApps, normStyleId)
                        }
                        finalResult = FeedbackPackResult(
                            zipFile = outFile,
                            entryCount = dedupedApps.size,
                            redrawCount = redrawArr.length(),
                            sizeBytes = zipLen,
                        )
                        break
                    }
                    if (attemptIdx == candidateSizes.lastIndex) {
                        throw IllegalStateException(
                            "反馈压缩包超过大小限制（单次最大 ${MAX_ZIP_BYTES / 1_000_000} MB / 解压后 ${MAX_ZIP_UNCOMPRESSED / 1_000_000} MB），请减少选择数量并分批提交",
                        )
                    }
                } finally {
                    if (!succeeded && outFile.exists()) {
                        outFile.delete()
                    }
                }
            }
            finalResult ?: throw IllegalStateException("打包反馈失败，请重试")
        }
    }

    private fun buildRawSendIntent(result: FeedbackPackResult, styleDisplayName: String): Intent {
        val ctx = appContext ?: error("Context unavailable")
        val uri = FeedbackFileProvider.contentUri(ctx, result.zipFile)
        val subject = "${styleDisplayName}图标适配反馈（${result.entryCount} 个入口）"
        val body = "适配反馈及所选应用的原图标见附件。\n由「吐司图标」统一收集。"
        return Intent(Intent.ACTION_SEND).apply {
            type = FeedbackFileProvider.MIME_ZIP
            putExtra(Intent.EXTRA_EMAIL, arrayOf(FEEDBACK_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("反馈附件", uri)
        }
    }

    fun canHandleSendZipIntent(result: FeedbackPackResult, styleDisplayName: String): Boolean {
        val ctx = appContext ?: return false
        val send = buildRawSendIntent(result, styleDisplayName)
        return runCatching {
            ctx.packageManager.queryIntentActivities(send, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        }.getOrDefault(false)
    }

    fun hasMailtoHandler(): Boolean {
        val ctx = appContext ?: return false
        val mailto = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$FEEDBACK_EMAIL"))
        return runCatching {
            ctx.packageManager.queryIntentActivities(mailto, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        }.getOrDefault(false)
    }

    fun buildMailIntent(result: FeedbackPackResult, styleDisplayName: String): Intent =
        Intent.createChooser(buildRawSendIntent(result, styleDisplayName), "选择邮箱发送反馈")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private data class PackageMeta(
        val versionName: String,
        val versionCode: Long,
        val appName: String,
        val isSystemApp: Boolean?,
    )

    @Suppress("DEPRECATION")
    private fun packageVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()

    private fun readPackageMeta(pm: PackageManager, pkg: String): PackageMeta = runCatching {
        val info = pm.getPackageInfo(pkg, 0)
        val code = packageVersionCode(info)
        val appInfo = info.applicationInfo
        val isSystem = appInfo?.let {
            (it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        }
        val appLabel = appInfo?.let { runCatching { it.loadLabel(pm).toString() }.getOrDefault("") }.orEmpty()
        PackageMeta(
            versionName = info.versionName?.takeIf { it.isNotBlank() } ?: if (code > 0L) "版本码 $code" else "未知",
            versionCode = code,
            appName = appLabel,
            isSystemApp = isSystem,
        )
    }.getOrDefault(PackageMeta("未知", 0L, "", null))

    private fun readActivityAliasTarget(pm: PackageManager, pkg: String, activityName: String): String {
        val normActivity = normalizeComponentClass(pkg, activityName)
        if (normActivity.isEmpty()) return ""
        return runCatching {
            val component = ComponentName(pkg, normActivity)
            val target = pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS).targetActivity
                ?.trim().orEmpty()
            normalizeComponentClass(pkg, target)
        }.getOrDefault("")
    }

    private fun readDefaultLauncherPackage(pm: PackageManager): String = runCatching {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName.orEmpty()
    }.getOrDefault("")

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
                val primary = si?.apkContentsSigners
                if (primary != null && primary.isNotEmpty()) primary
                else si?.signingCertificateHistory ?: emptyArray()
            } else {
                info.signatures ?: emptyArray()
            }
            val md = MessageDigest.getInstance("SHA-256")
            sigs.map { s ->
                md.reset()
                md.digest(s.toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
            }.distinct().sorted().forEach { arr.put(it) }
        }
        return arr
    }

    private fun renderComponentIconPng(
        pm: PackageManager,
        pkg: String,
        activityName: String,
        edge: Int,
    ): Pair<ByteArray?, String> {
        val safeEdge = edge.coerceIn(16, 512)
        val normActivity = normalizeComponentClass(pkg, activityName)
        val candidates = ArrayList<Pair<Drawable, String>>(3)
        if (normActivity.isNotEmpty()) {
            val component = ComponentName(pkg, normActivity)
            val info = runCatching {
                pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
            }.getOrNull()
            if (info != null) {
                val resId = info.iconResource
                if (resId != 0) {
                    val rawRes = runCatching {
                        pm.getResourcesForApplication(info.applicationInfo)
                            .getDrawableForDensity(resId, DisplayMetrics.DENSITY_XXXHIGH, null)
                    }.getOrNull()
                    if (rawRes != null) {
                        candidates.add(rawRes to if (info.icon != 0) "启动组件资源" else "应用资源")
                    }
                }
                val loaded = runCatching { info.loadIcon(pm) }.getOrNull()
                if (loaded != null) {
                    candidates.add(loaded to "系统加载，可能受主题影响")
                }
            }
        }
        val appIcon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
        if (appIcon != null) {
            candidates.add(appIcon to "应用图标（非标准入口）")
        }
        var lastSource = "应用图标（非标准入口）"
        for ((drawable, source) in candidates) {
            lastSource = source
            val png = renderDrawableToPng(drawable, safeEdge)
            if (png != null) return png to source
        }
        return null to lastSource
    }

    private fun renderDrawableToPng(rawDrawable: Drawable, safeEdge: Int): ByteArray? = runCatching {
        val drawable = rawDrawable.constantState?.newDrawable()?.mutate() ?: rawDrawable.mutate()
        val bounds = computeFitCenterBounds(drawable.intrinsicWidth, drawable.intrinsicHeight, safeEdge)
        val bmp = Bitmap.createBitmap(safeEdge, safeEdge, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            drawable.setBounds(bounds[0], bounds[1], bounds[2], bounds[3])
            drawable.draw(canvas)
            if (isBitmapCompletelyTransparent(bmp)) {
                return@runCatching null
            }
            val out = ByteArrayOutputStream(16 * 1024)
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    private fun isBitmapCompletelyTransparent(bmp: Bitmap): Boolean {
        val width = bmp.width
        val height = bmp.height
        if (width <= 0 || height <= 0) return true
        val row = IntArray(width)
        for (y in 0 until height) {
            bmp.getPixels(row, 0, width, 0, y, width, 1)
            for (px in row) {
                if ((px ushr 24) != 0) return false
            }
        }
        return true
    }
}
