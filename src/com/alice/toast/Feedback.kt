package com.alice.toast

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.DisplayMetrics
import com.alice.toast.CustomUiApps.Entry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Pure offline feedback report builder, ZIP packer, and mail intent helper. */
class Feedback private constructor() {
    class PackResult(file: File?, @JvmField val missingIcons: Int, @JvmField val sizeBytes: Long) {
        // A packed ZIP always has a file. Keep the legacy Java constructors' nullable input.
        @JvmField val file: File = legacyFieldValue(file)

        constructor(file: File?, missingIcons: Int) : this(file, missingIcons, file?.length() ?: 0L)

        @Suppress("UNCHECKED_CAST")
        private fun <T> legacyFieldValue(value: T?): T = value as T
    }

    companion object {
        const val EMAIL = "tusiicon@163.com"
        private const val DOWNLOAD_BASE = "https://tusi.cc/download/"
        private const val PREVIEW_TEXT_LIMIT = 60000
        private const val PREVIEW_ITEM_LIMIT = 20
        const val RECOMMENDED_MAX_ENTRIES = 50
        const val LARGE_ZIP_BYTES = 8L * 1024L * 1024L

        @JvmStatic
        fun isLargeAttachment(sizeBytes: Long): Boolean = sizeBytes >= LARGE_ZIP_BYTES

        @JvmStatic
        fun downloadUrl(): String = DOWNLOAD_BASE + Product.UPDATES

        @JvmStatic
        fun entryStatus(e: Entry): String = when {
            e.auto -> "按包名"
            e.toast == null -> "待适配"
            else -> "已匹配启动类"
        }

        @Suppress("DEPRECATION")
        private fun packageVersionCode(info: PackageInfo): Long =
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

        @Suppress("DEPRECATION")
        private fun packageSignatures(pm: PackageManager, pkg: String): Array<Signature>? {
            val info = pm.getPackageInfo(
                pkg,
                if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
                else PackageManager.GET_SIGNATURES,
            )
            return if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners
            else info.signatures
        }

        private fun version(ctx: Context, pkg: String): String {
            return try {
                val info = ctx.packageManager.getPackageInfo(pkg, 0)
                val code = packageVersionCode(info)
                info.versionName ?: "版本码 $code"
            } catch (_: PackageManager.NameNotFoundException) {
                "未知"
            } catch (_: SecurityException) {
                "未知"
            }
        }

        private fun signerDigests(ctx: Context, pkg: String): JSONArray {
            val result = JSONArray()
            try {
                val signatures = packageSignatures(ctx.packageManager, pkg)
                if (signatures == null) return result
                val hashes = ArrayList<String>()
                val md = MessageDigest.getInstance("SHA-256")
                for (signature in signatures) {
                    md.reset()
                    val digest = md.digest(signature.toByteArray())
                    val hex = StringBuilder(64)
                    for (b in digest) hex.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xff))
                    hashes.add(hex.toString())
                }
                hashes.sort()
                for (hash in hashes) result.put(hash)
            } catch (_: PackageManager.NameNotFoundException) {
                return JSONArray()
            } catch (_: RuntimeException) {
                return JSONArray()
            } catch (_: NoSuchAlgorithmException) {
                return JSONArray()
            }
            return result
        }

        @Throws(JSONException::class)
        private fun describe(ctx: Context, component: ComponentName, label: String): JSONObject {
            val pkg = component.packageName
            val item = JSONObject()
                .put("应用", label)
                .put("包名", pkg)
                .put("启动类", component.className)
                .put("版本", "未知")
            val pm = ctx.packageManager
            try {
                val info = pm.getPackageInfo(pkg, 0)
                val code = packageVersionCode(info)
                item.put("版本码", code).put("版本", info.versionName ?: "版本码 $code")
                val appInfo = info.applicationInfo
                if (appInfo != null) {
                    item.put("应用名称", java.lang.String.valueOf(appInfo.loadLabel(pm)))
                }
                val activity = pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
                if (activity.targetActivity != null) item.put("别名目标", activity.targetActivity)
            } catch (_: PackageManager.NameNotFoundException) {
            } catch (_: RuntimeException) {
            }
            return item
        }

        @Throws(PackageManager.NameNotFoundException::class, JSONException::class)
        private fun launcherIcon(pm: PackageManager, component: ComponentName, item: JSONObject): Drawable? {
            try {
                val info = pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
                val id = info.iconResource
                if (id != 0) {
                    try {
                        val icon = pm.getResourcesForApplication(info.applicationInfo)
                            .getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null)
                        if (icon != null) {
                            item.put("图标来源", if (info.icon != 0) "启动组件资源" else "应用资源")
                            return icon
                        }
                    } catch (_: PackageManager.NameNotFoundException) {
                    } catch (_: RuntimeException) {
                    }
                }
                item.put("图标来源", "系统加载，可能受主题影响")
                return info.loadIcon(pm)
            } catch (_: PackageManager.NameNotFoundException) {
                item.put("图标来源", "应用图标（非标准入口）")
                return pm.getApplicationIcon(component.packageName)
            } catch (_: RuntimeException) {
                item.put("图标来源", "应用图标（非标准入口）")
                return pm.getApplicationIcon(component.packageName)
            }
        }

        private fun readComponentIcon(
            pm: PackageManager,
            component: ComponentName,
            item: JSONObject,
            iconSize: Int,
        ): ByteArray? {
            try {
                val icon = launcherIcon(pm, component, item) ?: throw IOException("图标为空")
                val bitmap = LocalIcons.render(icon, iconSize)
                try {
                    val bytes = ByteArrayOutputStream()
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)) throw IOException("无法编码图标")
                    return bytes.toByteArray()
                } finally {
                    bitmap.recycle()
                }
            } catch (_: PackageManager.NameNotFoundException) {
                return null
            } catch (_: JSONException) {
                return null
            } catch (_: IOException) {
                return null
            } catch (_: RuntimeException) {
                return null
            }
        }

        @JvmStatic
        @Throws(JSONException::class)
        fun buildReportJson(
            ctx: Context,
            apps: List<Entry>,
            redraws: List<RedrawStore.Item>,
            choices: Map<String, String>,
            prefer: Boolean,
        ): String = buildReportJson(ctx, apps, redraws, choices, prefer, emptySet())

        @JvmStatic
        @Throws(JSONException::class)
        fun buildReportJson(
            ctx: Context,
            apps: List<Entry>,
            redraws: List<RedrawStore.Item>,
            choices: Map<String, String>,
            prefer: Boolean,
            enabledSeries: Set<String>?,
        ): String {
            val entries = JSONArray()
            for (e in apps) {
                val component = ComponentName.unflattenFromString(e.id) ?: continue
                entries.put(describe(ctx, component, e.label)
                    .put("签名证书SHA256", signerDigests(ctx, component.packageName))
                    .put("主包匹配", entryStatus(e))
                    .put("主包图标", e.toast)
                    .put("自选方案图标", choices.getOrDefault(e.id, e.key(prefer, enabledSeries)))
                    .put("手动指定", choices.containsKey(e.id)))
            }
            val redrawArr = JSONArray()
            for (item in redraws) {
                val reasons = JSONArray()
                for (reason in item.reasons) reasons.put(reason)
                val obj = JSONObject()
                    .put("图标ID", item.iconId)
                    .put("图标名称", item.iconName)
                    .put("原因", reasons)
                    .put("说明", item.note)
                if (item.component.isNotEmpty()) {
                    val component = ComponentName.unflattenFromString(item.component)
                    if (component != null) {
                        val desc = describe(ctx, component, if (item.appLabel.isEmpty()) item.iconName else item.appLabel)
                        obj.put("包名", desc.optString("包名"))
                        obj.put("启动类", desc.optString("启动类"))
                        obj.put("版本", desc.optString("版本"))
                        obj.put("签名证书SHA256", signerDigests(ctx, component.packageName))
                    }
                }
                redrawArr.put(obj)
            }
            val doc = JSONObject()
                .put("吐司版本", version(ctx, ctx.packageName))
                .put("风格", Product.NAME)
                .put("风格键", Product.PREFIX)
                .put("更新标识", Product.UPDATES)
                .put("下载页", downloadUrl())
                .put("Android", Build.VERSION.RELEASE)
                .put("品牌", Build.BRAND)
                .put("入口", entries)
            if (redrawArr.length() > 0) doc.put("重绘建议", redrawArr)
            return doc.toString(2)
        }

        @JvmStatic
        fun buildPreviewText(fullReport: String): String {
            if (fullReport.length <= PREVIEW_TEXT_LIMIT) return fullReport
            try {
                val doc = JSONObject(fullReport)
                val entries = doc.optJSONArray("入口")
                if (entries == null || entries.length() <= PREVIEW_ITEM_LIMIT) return fullReport
                val head = JSONArray()
                for (i in 0 until PREVIEW_ITEM_LIMIT) head.put(entries.get(i))
                val slim = JSONObject()
                    .put("吐司版本", doc.optString("吐司版本"))
                    .put("风格", doc.optString("风格"))
                    .put("Android", doc.optString("Android"))
                    .put("品牌", doc.optString("品牌"))
                    .put("入口总数", entries.length())
                    .put("预览前项", head)
                if (doc.has("更新标识")) slim.put("更新标识", doc.optString("更新标识"))
                if (doc.has("下载页")) slim.put("下载页", doc.optString("下载页"))
                val redraws = doc.optJSONArray("重绘建议")
                if (redraws != null && redraws.length() > 0) slim.put("重绘建议", redraws)
                return slim.toString(2) + "\n\n（共 ${entries.length()} 个入口，仅预览前 " +
                    "$PREVIEW_ITEM_LIMIT 项，完整内容将写入 ZIP。）"
            } catch (_: JSONException) {
                return fullReport
            }
        }

        @JvmStatic
        @Throws(Exception::class)
        fun packZip(ctx: Context, report: String): PackResult = packZip(ctx, report, null)

        @JvmStatic
        @Throws(Exception::class)
        fun packZip(ctx: Context, report: String, cancelled: AtomicBoolean?): PackResult {
            val dir = FeedbackProvider.directory(ctx)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建缓存目录")
            val old = dir.listFiles()
            if (old != null) {
                val cutoff = System.currentTimeMillis() - 86400000L
                for (f in old) {
                    if (f.lastModified() < cutoff) f.delete()
                }
            }
            val file = File.createTempFile("feedback-", ".zip", dir)
            try {
                val data = JSONObject(report)
                val items = data.getJSONArray("入口")
                val redraws = data.optJSONArray("重绘建议")
                val totalIcons = items.length() + (redraws?.length() ?: 0)
                val iconSize = if (totalIcons > RECOMMENDED_MAX_ENTRIES) 192 else 256
                var missing = 0
                var iconIndex = 0
                val pm = ctx.packageManager
                ZipOutputStream(FileOutputStream(file)).use { zip ->
                    for (i in 0 until items.length()) {
                        if (cancelled?.get() == true || Thread.currentThread().isInterrupted) {
                            throw InterruptedIOException("已取消打包反馈")
                        }
                        val item = items.getJSONObject(i)
                        val component = ComponentName(item.getString("包名"), item.getString("启动类"))
                        val png = readComponentIcon(pm, component, item, iconSize)
                        if (png != null) {
                            val name = "icons/" + String.format(Locale.ROOT, "%04d", ++iconIndex) + ".png"
                            zip.putNextEntry(ZipEntry(name))
                            zip.write(png)
                            zip.closeEntry()
                            item.put("原图标", name)
                        } else {
                            item.put("原图标", JSONObject.NULL)
                            item.put("原图标状态", "读取失败")
                            missing++
                        }
                    }
                    if (redraws != null) {
                        for (i in 0 until redraws.length()) {
                            if (cancelled?.get() == true || Thread.currentThread().isInterrupted) {
                                throw InterruptedIOException("已取消打包反馈")
                            }
                            val redraw = redraws.getJSONObject(i)
                            val pkg = redraw.optString("包名", "")
                            val cls = redraw.optString("启动类", "")
                            if (pkg.isEmpty() || cls.isEmpty()) continue
                            val png = readComponentIcon(pm, ComponentName(pkg, cls), redraw, iconSize)
                            if (png != null) {
                                val name = "icons/" + String.format(Locale.ROOT, "%04d", ++iconIndex) + ".png"
                                zip.putNextEntry(ZipEntry(name))
                                zip.write(png)
                                zip.closeEntry()
                                redraw.put("原图标", name)
                            } else {
                                redraw.put("原图标", JSONObject.NULL)
                                redraw.put("原图标状态", "读取失败")
                                missing++
                            }
                        }
                    }
                    zip.putNextEntry(ZipEntry("toast-feedback.json"))
                    zip.write(data.toString(2).toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                return PackResult(file, missing, file.length())
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }

        @JvmStatic
        fun subjectText(appCount: Int, redrawCount: Int): String {
            if (appCount > 0 && redrawCount > 0) {
                return Product.NAME + "图标反馈（$appCount 个入口 · $redrawCount 枚重绘建议）"
            }
            if (redrawCount > 0) return Product.NAME + "图标重绘建议（$redrawCount 枚）"
            return Product.NAME + "图标适配反馈（$appCount 个入口）"
        }

        @JvmStatic
        fun buildMailIntent(ctx: Context, file: File, appCount: Int, redrawCount: Int): Intent {
            val uri = Uri.Builder().scheme("content").authority(ctx.packageName + ".feedback")
                .appendPath(file.name).build()
            val description = when {
                appCount > 0 && redrawCount > 0 -> "适配反馈、重绘建议及对应原图标见附件。"
                redrawCount > 0 -> "图标重绘建议及对应原图标见附件。"
                else -> "适配反馈及所选应用的原图标见附件。"
            }
            val body = description + "\n所属图标包：" + Product.NAME + "（" + downloadUrl() + "）"
            val send = Intent(Intent.ACTION_SEND).setType("application/zip")
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL))
                .putExtra(Intent.EXTRA_SUBJECT, subjectText(appCount, redrawCount))
                .putExtra(Intent.EXTRA_TEXT, body)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("反馈附件", uri)
            return Intent.createChooser(send, "选择邮箱发送反馈", Updates.chosen(ctx))
        }

        @JvmStatic
        fun buildShareZipIntent(ctx: Context, zipUri: Uri?): Intent {
            val send = Intent(Intent.ACTION_SEND).setType("application/zip")
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL))
                .putExtra(Intent.EXTRA_SUBJECT, Product.NAME + "图标反馈")
                .putExtra(Intent.EXTRA_TEXT, "反馈 ZIP 附件，收件邮箱：" + EMAIL +
                    "\n所属图标包：" + Product.NAME + "（" + downloadUrl() + "）")
                .putExtra(Intent.EXTRA_STREAM, zipUri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri("反馈附件", zipUri)
            return Intent.createChooser(send, "选择邮箱发送反馈")
        }

        @JvmStatic
        @Throws(IOException::class)
        fun copyZipToUri(ctx: Context, file: File, dest: Uri) {
            FileInputStream(file).use { input ->
                ctx.contentResolver.openOutputStream(dest, "wt").use { output ->
                    if (output == null) throw IOException("保存位置无效")
                    val buf = ByteArray(32768)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        output.write(buf, 0, n)
                    }
                }
            }
            file.delete()
            Updates.requested(ctx)
        }
    }
}
