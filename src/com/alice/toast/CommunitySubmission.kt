package com.alice.toast

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.DisplayMetrics
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.regex.Pattern
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Creator profile, draft icons, safe ZIP import/export, and email submission builder
 * for community icon contributions.
 */
class CommunitySubmission private constructor() {
    class CreatorProfile(
        @JvmField val authorId: String,
        @JvmField val name: String,
        @JvmField val bio: String,
        @JvmField val hasAvatar: Boolean,
    )

    class DraftItem(
        @JvmField val id: String,
        @JvmField val appName: String,
        @JvmField val packageName: String,
        @JvmField val component: String,
        @JvmField val iconFile: File,
        @JvmField val note: String,
    ) {
        fun withMeta(nextAppName: String?, nextPkg: String?, nextComp: String?, nextNote: String?): DraftItem =
            DraftItem(
                id,
                CommunityPolicy.sanitizeAppName(nextAppName),
                nextPkg.orEmpty().trim { it <= ' ' },
                nextComp.orEmpty().trim { it <= ' ' },
                iconFile,
                CommunityPolicy.sanitizeNote(nextNote),
            )
    }

    class ZipImportResult(
        @JvmField val items: List<DraftItem>,
        @JvmField val importedAuthorName: String,
        @JvmField val importedAuthorBio: String,
        @JvmField val importedAvatarFile: File?,
        @JvmField val skippedCount: Int,
    )

    companion object {
        private const val PREFS = "community_profile"
        private const val AVATAR_EDGE = 256
        private const val DRAFT_ICON_EDGE = 384
        private val PACKAGE_SEPARATOR = Pattern.compile("\\s+")

        private fun prefs(ctx: Context): SharedPreferences =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        @JvmStatic
        fun profileDir(ctx: Context): File = File(ctx.filesDir, "community-profile")

        @JvmStatic
        fun avatarFile(ctx: Context): File = File(profileDir(ctx), "avatar.png")

        @JvmStatic
        fun draftsDir(ctx: Context): File {
            val dir = File(ctx.cacheDir, "community-drafts")
            if (!dir.isDirectory) dir.mkdirs()
            return dir
        }

        private fun ensureAuthorId(ctx: Context): String {
            val prefs = prefs(ctx)
            val existing = prefs.getString("author_id", null)
            if (existing != null && CommunityPolicy.isValidAuthorId(existing)) return existing
            val randomBytes = ByteArray(6)
            SecureRandom().nextBytes(randomBytes)
            val created = buildString(12) {
                for (value in randomBytes) append(String.format(Locale.ROOT, "%02x", value.toInt() and 0xff))
            }
            prefs.edit().putString("author_id", created).apply()
            return created
        }

        @JvmStatic
        fun loadProfile(ctx: Context): CreatorProfile {
            val prefs = prefs(ctx)
            val id = ensureAuthorId(ctx)
            val name = CommunityPolicy.sanitizeAuthorName(prefs.getString("author_name", ""))
            val bio = CommunityPolicy.sanitizeBio(prefs.getString("author_bio", ""))
            val avatar = avatarFile(ctx)
            return CreatorProfile(id, name, bio, avatar.isFile && avatar.length() > 0)
        }

        @JvmStatic
        fun saveProfile(ctx: Context, rawName: String?, rawBio: String?): CreatorProfile {
            val id = ensureAuthorId(ctx)
            val name = CommunityPolicy.sanitizeAuthorName(rawName)
            val bio = CommunityPolicy.sanitizeBio(rawBio)
            prefs(ctx).edit().putString("author_name", name).putString("author_bio", bio).apply()
            val avatar = avatarFile(ctx)
            return CreatorProfile(id, name, bio, avatar.isFile && avatar.length() > 0)
        }

        @JvmStatic
        fun hasConsentedCurrentLicense(ctx: Context): Boolean =
            CommunityPolicy.COMMUNITY_LICENSE_ID == prefs(ctx).getString("consent_license", "")

        @JvmStatic
        fun saveConsent(ctx: Context, agreed: Boolean) {
            val editor = prefs(ctx).edit()
            if (agreed) {
                editor.putString("consent_license", CommunityPolicy.COMMUNITY_LICENSE_ID)
            } else {
                editor.remove("consent_license")
            }
            editor.apply()
        }

        @JvmStatic
        fun isReadyForOneTapUpload(ctx: Context): Boolean =
            loadProfile(ctx).name.isNotEmpty() && hasConsentedCurrentLicense(ctx)

        @JvmStatic
        @Throws(Exception::class)
        fun packLocalChoicesZip(
            ctx: Context,
            profile: CreatorProfile,
            apps: List<CustomUiApps.Entry>,
            uKeys: List<String?>,
        ): File {
            val drafts = ArrayList<DraftItem>()
            try {
                for (i in 0 until minOf(apps.size, uKeys.size)) {
                    val key = uKeys[i]
                    if (key == null || !key.startsWith("u/")) continue
                    drafts.add(createDraftFromLocalKey(ctx, apps[i], key))
                }
                if (drafts.isEmpty()) throw IOException("没有可上传的本机自选图标")
                return packSubmissionZip(ctx, profile, drafts)
            } finally {
                for (draft in drafts) draft.iconFile.delete()
            }
        }

        @JvmStatic
        fun loadAvatar(ctx: Context): Bitmap? {
            val file = avatarFile(ctx)
            if (!file.isFile) return null
            return BitmapFactory.decodeFile(file.absolutePath)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun saveAvatar(ctx: Context, uri: Uri): Bitmap {
            val raw: Bitmap? = LocalIcons.read(ctx, uri)
            if (raw == null) throw IOException("无法读取图片")
            try {
                return saveAvatarBitmap(ctx, raw)
            } finally {
                raw.recycle()
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        fun saveAvatarFromFile(ctx: Context, src: File): Bitmap {
            val raw = BitmapFactory.decodeFile(src.absolutePath) ?: throw IOException("无法解码头像")
            try {
                return saveAvatarBitmap(ctx, raw)
            } finally {
                raw.recycle()
            }
        }

        @Throws(IOException::class)
        private fun saveAvatarBitmap(ctx: Context, raw: Bitmap): Bitmap {
            val size = minOf(raw.width, raw.height)
            val x = maxOf(0, (raw.width - size) / 2)
            val y = maxOf(0, (raw.height - size) / 2)
            val square = Bitmap.createBitmap(raw, x, y, size, size)
            val scaled = Bitmap.createScaledBitmap(square, AVATAR_EDGE, AVATAR_EDGE, true)
            if (square !== raw && square !== scaled) square.recycle()
            val dir = profileDir(ctx)
            if (!dir.isDirectory && !dir.mkdirs()) {
                scaled.recycle()
                throw IOException("无法创建头像目录")
            }
            val target = avatarFile(ctx)
            val tmp = File(dir, "avatar.png.tmp")
            try {
                FileOutputStream(tmp).use { output ->
                    if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                        throw IOException("无法编码头像")
                    }
                }
            } catch (e: IOException) {
                tmp.delete()
                scaled.recycle()
                throw e
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                scaled.recycle()
                throw IOException("无法保存头像")
            }
            return scaled
        }

        @JvmStatic
        fun clearAvatar(ctx: Context) {
            avatarFile(ctx).delete()
        }

        @JvmStatic
        @Throws(IOException::class)
        fun createDraftFromLocalKey(ctx: Context, app: CustomUiApps.Entry, uKey: String?): DraftItem {
            val src = LocalIcons.file(ctx, uKey)
            if (!src.isFile) throw IOException("本地自选图已丢失")
            val raw = BitmapFactory.decodeFile(src.absolutePath) ?: throw IOException("本地自选图解码失败")
            try {
                val pkg = ComponentName.unflattenFromString(app.id)?.packageName.orEmpty()
                val dst = saveDraftBitmap(ctx, raw)
                return DraftItem(
                    UUID.randomUUID().toString(),
                    CommunityPolicy.sanitizeAppName(app.label),
                    pkg,
                    app.id,
                    dst,
                    "",
                )
            } finally {
                raw.recycle()
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        fun createDraftFromUri(
            ctx: Context,
            imageUri: Uri,
            appName: String?,
            pkg: String?,
            component: String?,
            note: String?,
        ): DraftItem {
            val raw: Bitmap? = LocalIcons.read(ctx, imageUri)
            if (raw == null) throw IOException("无法读取图片")
            try {
                val dst = saveDraftBitmap(ctx, raw)
                val cleanPkg = pkg.orEmpty().trim { it <= ' ' }.ifEmpty {
                    if (component != null) ComponentName.unflattenFromString(component)?.packageName.orEmpty() else ""
                }
                val cleanName = CommunityPolicy.sanitizeAppName(appName)
                    .ifEmpty { cleanPkg.ifEmpty { "未命名应用" } }
                return DraftItem(
                    UUID.randomUUID().toString(),
                    cleanName,
                    cleanPkg,
                    component.orEmpty().trim { it <= ' ' },
                    dst,
                    CommunityPolicy.sanitizeNote(note),
                )
            } finally {
                raw.recycle()
            }
        }

        @Throws(IOException::class)
        private fun saveDraftBitmap(ctx: Context, raw: Bitmap): File {
            val longest = maxOf(raw.width, raw.height)
            val target = if (longest > DRAFT_ICON_EDGE) {
                val scale = DRAFT_ICON_EDGE.toFloat() / longest
                val width = maxOf(1, Math.round(raw.width * scale))
                val height = maxOf(1, Math.round(raw.height * scale))
                Bitmap.createScaledBitmap(raw, width, height, true)
            } else {
                raw
            }
            val outFile = File(draftsDir(ctx), "${UUID.randomUUID()}.png")
            try {
                FileOutputStream(outFile).use { output ->
                    if (!target.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                        throw IOException("无法保存图标草稿")
                    }
                }
            } catch (e: IOException) {
                outFile.delete()
                throw e
            } finally {
                if (target !== raw) target.recycle()
            }
            return outFile
        }

        @JvmStatic
        @Throws(IOException::class)
        fun importFromZip(
            ctx: Context,
            zipUri: Uri,
            installedApps: List<CustomUiApps.Entry>?,
            library: List<ToastIconEntry>?,
        ): ZipImportResult {
            val appByPkg = HashMap<String, CustomUiApps.Entry>()
            if (installedApps != null) {
                for (entry in installedApps) {
                    val component = ComponentName.unflattenFromString(entry.id)
                    if (component != null) appByPkg.putIfAbsent(component.packageName, entry)
                }
            }
            val libNameByPkg = HashMap<String, String>()
            if (library != null) {
                for (item in library) {
                    val packages = item.packages
                    if (packages.isEmpty()) continue
                    for (pkg in PACKAGE_SEPARATOR.split(packages)) {
                        if (pkg.isNotEmpty()) libNameByPkg.putIfAbsent(pkg, item.name)
                    }
                }
            }

            val files = LinkedHashMap<String, ByteArray>()
            var entryCount = 0
            var totalBytes = 0L
            var skipped = 0
            ctx.contentResolver.openInputStream(zipUri).use { input ->
                if (input == null) throw IOException("无法打开所选压缩包")
                ZipInputStream(input).use { zip ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (++entryCount > CommunityPolicy.MAX_ZIP_ENTRIES) {
                            throw IOException("压缩包内文件过多（最多 ${CommunityPolicy.MAX_ZIP_ENTRIES} 项）")
                        }
                        val name = entry.name
                        if (!CommunityPolicy.isSafeZipEntryName(name)) {
                            skipped++
                            continue
                        }
                        if (entry.isDirectory || name.startsWith("__MACOSX/") || name.endsWith(".DS_Store")) continue
                        val lower = name.lowercase(Locale.ROOT)
                        val isManifest = name == "community-submission.json"
                        val isImage = lower.endsWith(".png") || lower.endsWith(".webp") ||
                            lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                        if (!isManifest && !isImage) {
                            skipped++
                            continue
                        }
                        val output = ByteArrayOutputStream()
                        var tooBig = false
                        while (true) {
                            val count = zip.read(buffer)
                            if (count == -1) break
                            totalBytes += count
                            if (totalBytes > CommunityPolicy.MAX_ZIP_TOTAL_BYTES) {
                                throw IOException("压缩包解压体积超过 40 MB 上限")
                            }
                            if (output.size() + count > CommunityPolicy.MAX_ICON_BYTES) {
                                tooBig = true
                                break
                            }
                            output.write(buffer, 0, count)
                        }
                        if (tooBig) {
                            skipped++
                            continue
                        }
                        files[name] = output.toByteArray()
                    }
                }
            }

            val drafts = ArrayList<DraftItem>()
            var importedName = ""
            var importedBio = ""
            var importedAvatar: File? = null

            val manifestBytes = files["community-submission.json"]
            if (manifestBytes != null) {
                try {
                    val doc = JSONObject(manifestBytes.toString(Charsets.UTF_8))
                    if (doc.optInt("schemaVersion", 0) == CommunityPolicy.SCHEMA_VERSION) {
                        val author = doc.optJSONObject("author")
                        if (author != null) {
                            importedName = CommunityPolicy.sanitizeAuthorName(author.optString("name", ""))
                            importedBio = CommunityPolicy.sanitizeBio(author.optString("bio", ""))
                            val avatarKey = author.optString("avatar", "")
                            val avatarBytes = if (avatarKey.isNotEmpty()) files[avatarKey] else null
                            val avatar = decodeBytesSafe(avatarBytes)
                            if (avatar != null) {
                                try {
                                    importedAvatar = saveDraftBitmap(ctx, avatar)
                                } finally {
                                    avatar.recycle()
                                }
                            }
                        }
                        val items = doc.optJSONArray("items")
                        if (items != null) {
                            for (i in 0 until items.length()) {
                                val item = items.optJSONObject(i) ?: continue
                                val image = decodeBytesSafe(files[item.optString("icon", "")])
                                if (image == null) {
                                    skipped++
                                    continue
                                }
                                val saved = try {
                                    saveDraftBitmap(ctx, image)
                                } finally {
                                    image.recycle()
                                }
                                val pkg = item.optString("packageName", "").trim { it <= ' ' }
                                val comp = item.optString("component", "").trim { it <= ' ' }
                                val appName = CommunityPolicy.sanitizeAppName(item.optString("appName", "")).ifEmpty {
                                    val match = appByPkg[pkg]
                                    if (match != null) match.label else libNameByPkg.getOrDefault(pkg, pkg)
                                }
                                drafts.add(
                                    DraftItem(
                                        UUID.randomUUID().toString(),
                                        appName.ifEmpty { "未命名应用" },
                                        pkg,
                                        comp,
                                        saved,
                                        CommunityPolicy.sanitizeNote(item.optString("note", "")),
                                    ),
                                )
                            }
                        }
                        return ZipImportResult(drafts, importedName, importedBio, importedAvatar, skipped)
                    }
                } catch (_: JSONException) {
                    // Fall back to direct image parsing below.
                }
            }

            for ((path, data) in files) {
                if (path == "community-submission.json" || path.startsWith("originals/") ||
                    path.equals("avatar.png", ignoreCase = true)
                ) {
                    continue
                }
                val image = decodeBytesSafe(data)
                if (image == null) {
                    skipped++
                    continue
                }
                val saved = try {
                    saveDraftBitmap(ctx, image)
                } finally {
                    image.recycle()
                }
                val pkg = CommunityPolicy.inferPackageFromFilename(path)
                val match = if (pkg != null) appByPkg[pkg] else null
                val appName = when {
                    match != null -> match.label
                    pkg != null -> libNameByPkg.getOrDefault(pkg, pkg)
                    else -> stripDirAndExt(path)
                }
                drafts.add(
                    DraftItem(
                        UUID.randomUUID().toString(),
                        CommunityPolicy.sanitizeAppName(appName).ifEmpty { "未命名应用" },
                        pkg.orEmpty(),
                        match?.id.orEmpty(),
                        saved,
                        "",
                    ),
                )
            }
            return ZipImportResult(drafts, importedName, importedBio, importedAvatar, skipped)
        }

        private fun decodeBytesSafe(data: ByteArray?): Bitmap? {
            if (data == null || data.isEmpty()) return null
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= DRAFT_ICON_EDGE) {
                sample *= 2
            }
            val options = BitmapFactory.Options()
            options.inSampleSize = sample
            options.inPreferredConfig = Bitmap.Config.ARGB_8888
            return BitmapFactory.decodeByteArray(data, 0, data.size, options)
        }

        private fun stripDirAndExt(path: String): String {
            val base = path.substringAfterLast('/')
            val dot = base.lastIndexOf('.')
            return if (dot > 0) base.substring(0, dot) else base
        }

        @JvmStatic
        @Throws(JSONException::class)
        fun buildSubmissionJson(
            ctx: Context,
            profile: CreatorProfile,
            items: List<DraftItem>,
            includeAvatar: Boolean,
        ): String {
            val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).format(Date())
            val author = JSONObject()
                .put("id", profile.authorId)
                .put("name", profile.name)
                .put("bio", profile.bio)
                .put("avatar", if (includeAvatar) "avatar.png" else JSONObject.NULL)

            val jsonItems = JSONArray()
            for ((index, item) in items.withIndex()) {
                val number = String.format(Locale.ROOT, "%04d", index + 1)
                jsonItems.put(
                    JSONObject()
                        .put("index", index + 1)
                        .put("appName", item.appName)
                        .put("packageName", item.packageName)
                        .put("component", item.component)
                        .put("note", item.note)
                        .put("icon", "icons/$number.png"),
                )
            }

            @Suppress("DEPRECATION")
            val appVersion = try {
                val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
                info.versionName ?: code.toString()
            } catch (_: PackageManager.NameNotFoundException) {
                "unknown"
            } catch (_: RuntimeException) {
                "unknown"
            }

            val licenseConsent = JSONObject()
                .put("agreed", true)
                .put("license", CommunityPolicy.COMMUNITY_LICENSE_ID)
                .put("repo", CommunityPolicy.REPO_URL)
                .put("summary", CommunityPolicy.COMMUNITY_LICENSE_SUMMARY)

            return JSONObject()
                .put("schemaVersion", CommunityPolicy.SCHEMA_VERSION)
                .put("type", "community_submission")
                .put("style", Product.STYLE)
                .put("styleName", Product.NAME)
                .put("appVersion", appVersion)
                .put("submittedAt", now)
                .put("author", author)
                .put("licenseConsent", licenseConsent)
                .put("items", jsonItems)
                .toString(2)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun packSubmissionZip(ctx: Context, profile: CreatorProfile, items: List<DraftItem>): File {
            val dir = FeedbackProvider.directory(ctx)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建临时目录")
            val old = dir.listFiles()
            if (old != null) {
                val cutoff = System.currentTimeMillis() - 86_400_000L
                for (file in old) {
                    if (file.name.startsWith("community-") && file.lastModified() < cutoff) file.delete()
                }
            }
            val outZip = File.createTempFile("community-", ".zip", dir)
            val avatar = avatarFile(ctx)
            val includeAvatar = profile.hasAvatar && avatar.isFile && avatar.length() > 0
            try {
                val manifest = JSONObject(buildSubmissionJson(ctx, profile, items, includeAvatar))
                val jsonItems = manifest.getJSONArray("items")
                val packageManager = ctx.packageManager
                ZipOutputStream(FileOutputStream(outZip)).use { zip ->
                    if (includeAvatar) {
                        zip.putNextEntry(ZipEntry("avatar.png"))
                        copyFile(avatar, zip)
                        zip.closeEntry()
                    }
                    for ((index, item) in items.withIndex()) {
                        if (!item.iconFile.isFile) {
                            throw IOException("草稿图标「${item.appName}」已丢失，请重新添加")
                        }
                        val number = String.format(Locale.ROOT, "%04d", index + 1)
                        zip.putNextEntry(ZipEntry("icons/$number.png"))
                        copyFile(item.iconFile, zip)
                        zip.closeEntry()

                        val original = tryReadOriginalIcon(packageManager, item.component, item.packageName)
                        if (original != null) {
                            val path = "originals/$number.png"
                            zip.putNextEntry(ZipEntry(path))
                            zip.write(original)
                            zip.closeEntry()
                            jsonItems.getJSONObject(index).put("original", path)
                        }
                    }
                    zip.putNextEntry(ZipEntry("community-submission.json"))
                    zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                return outZip
            } catch (e: Exception) {
                outZip.delete()
                throw e
            }
        }

        private fun tryReadOriginalIcon(pm: PackageManager, component: String?, pkg: String?): ByteArray? {
            return try {
                var drawable: Drawable? = null
                if (!component.isNullOrEmpty()) {
                    val name = ComponentName.unflattenFromString(component)
                    if (name != null) {
                        val info = pm.getActivityInfo(name, PackageManager.MATCH_DISABLED_COMPONENTS)
                        val id = info.iconResource
                        if (id != 0) {
                            drawable = pm.getResourcesForApplication(info.applicationInfo)
                                .getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null)
                        }
                        if (drawable == null) drawable = info.loadIcon(pm)
                    }
                }
                if (drawable == null && !pkg.isNullOrEmpty()) drawable = pm.getApplicationIcon(pkg)
                if (drawable == null) return null
                val bitmap = LocalIcons.render(drawable, 256)
                try {
                    val output = ByteArrayOutputStream()
                    if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else null
                } finally {
                    bitmap.recycle()
                }
            } catch (_: Exception) {
                null
            }
        }

        @Throws(IOException::class)
        private fun copyFile(src: File, output: OutputStream) {
            FileInputStream(src).use { input -> input.copyTo(output, 16_384) }
        }

        @JvmStatic
        fun suggestedZipFileName(profile: CreatorProfile): String =
            "toast-community-${Product.PREFIX}-${CommunityPolicy.safeFileSlug(profile.name)}.zip"

        @JvmStatic
        @Throws(IOException::class)
        fun copyZipToUri(ctx: Context, srcZip: File, dest: Uri) {
            try {
                FileInputStream(srcZip).use { input ->
                    ctx.contentResolver.openOutputStream(dest, "wt").use { output ->
                        if (output == null) throw IOException("保存位置无效")
                        input.copyTo(output, 32_768)
                    }
                }
            } finally {
                srcZip.delete()
            }
        }

        @JvmStatic
        fun buildMailIntent(ctx: Context, zipFile: File, profile: CreatorProfile, count: Int): Intent {
            val uri = Uri.Builder().scheme("content")
                .authority("${ctx.packageName}.feedback")
                .appendPath(zipFile.name).build()
            val subject = "[吐司适配投稿] ${Product.NAME} · ${profile.name} · $count 枚图标"
            val body = "风格：${Product.NAME}（${Product.STYLE}）\n" +
                "作者：${profile.name}" +
                (if (profile.bio.isEmpty()) "" else "（${profile.bio}）") + "\n" +
                "作者 ID：${profile.authorId}\n" +
                "投稿数量：$count 枚\n" +
                "开源项目：${CommunityPolicy.REPO_URL}\n" +
                "下载页：${Feedback.downloadUrl()}\n" +
                "授权声明：已确认 ${CommunityPolicy.COMMUNITY_LICENSE_ID}" +
                "（同意作为开源项目免费公开分发、署名展示并计入榜单，版权归原作者所有，随时可发邮件撤稿）。\n" +
                "投稿压缩包见附件，审核通过后将展示在「用户上传」与榜单中。"
            val send = Intent(Intent.ACTION_SEND)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(Feedback.EMAIL))
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, body)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("社区投稿压缩包", uri)
            return Intent.createChooser(send, "选择邮箱发送投稿", Updates.chosen(ctx))
        }

        @JvmStatic
        fun cleanupDraftFiles(ctx: Context) {
            val files = File(ctx.cacheDir, "community-drafts").listFiles() ?: return
            val cutoff = System.currentTimeMillis() - 86_400_000L
            for (file in files) {
                if (file.lastModified() < cutoff) file.delete()
            }
        }
    }
}
