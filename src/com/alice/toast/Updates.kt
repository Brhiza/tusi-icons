package com.alice.toast

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.function.Consumer
import org.json.JSONObject

class Updates : BroadcastReceiver() {
    class CheckResult(
        @JvmField val updateData: JSONObject?,
        @JvmField val message: String?,
        @JvmField val manual: Boolean,
    )

    override fun onReceive(context: Context, intent: Intent?) {
        requested(context)
    }

    companion object {
        private fun prefs(context: Context): SharedPreferences =
            context.getSharedPreferences("updates", Context.MODE_PRIVATE)

        @JvmStatic
        fun chosen(context: Context): IntentSender {
            val intent = Intent(context, Updates::class.java)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE).intentSender
        }

        @Suppress("DEPRECATION")
        private fun versionCode(info: PackageInfo): Int =
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode

        @JvmStatic
        fun requested(context: Context) {
            prefs(context).edit().putInt("pending", versionCode(installed(context))).apply()
        }

        private fun installed(context: Context): PackageInfo {
            try {
                return context.packageManager.getPackageInfo(context.packageName, 0)
            } catch (e: PackageManager.NameNotFoundException) {
                throw IllegalStateException(e)
            }
        }

        @JvmStatic
        fun versionName(context: Context): String {
            val local = installed(context)
            return local.versionName ?: versionCode(local).toString()
        }

        @JvmStatic
        fun isAutomatic(context: Context): Boolean = prefs(context).getBoolean("auto", false)

        @JvmStatic
        fun setAutomatic(context: Context, on: Boolean) {
            prefs(context).edit().putBoolean("auto", on).apply()
        }

        @JvmStatic
        fun hasPending(context: Context): Boolean {
            val prefs = prefs(context)
            val localCode = versionCode(installed(context))
            val pending = prefs.getInt("pending", 0)
            if (pending > 0 && pending < localCode) {
                prefs.edit().remove("pending").apply()
                return false
            }
            return pending > 0
        }

        @JvmStatic
        fun setPending(context: Context, on: Boolean) {
            prefs(context).edit().putInt("pending", if (on) versionCode(installed(context)) else 0).apply()
        }

        @JvmStatic
        fun shouldAutoCheck(context: Context): Boolean {
            val prefs = prefs(context)
            val localCode = versionCode(installed(context))
            var pending = prefs.getInt("pending", 0)
            if (pending > 0 && pending < localCode) {
                prefs.edit().remove("pending").apply()
                pending = 0
            }
            return UpdatePolicy.due(isAutomatic(context), pending, localCode,
                prefs.getLong("last", 0), System.currentTimeMillis())
        }

        @JvmStatic
        fun checkAsync(context: Context, appId: String, manual: Boolean, callback: Consumer<CheckResult>) {
            val app = context.applicationContext
            val main = Handler(Looper.getMainLooper())
            Thread({
                val response = try {
                    fetch(appId, app.packageName)
                } catch (_: Exception) {
                    null
                }
                main.post {
                    val prefs = prefs(app)
                    val local = installed(app)
                    if (response == null) {
                        val message = if (manual) "检查失败，请检查网络或稍后重试" else null
                        callback.accept(CheckResult(null, message, manual))
                        return@post
                    }
                    prefs.edit().putLong("last", System.currentTimeMillis()).apply()
                    val code = response.optInt("versionCode", 0)
                    val installedCode = versionCode(local)
                    if (code <= installedCode) {
                        val message = when {
                            !manual -> null
                            code == 0 -> "暂无正式版"
                            else -> "暂无更新，当前版本 " + versionName(app)
                        }
                        callback.accept(CheckResult(null, message, manual))
                        return@post
                    }
                    if (!manual && !UpdatePolicy.notify(installedCode, code, isAutomatic(app),
                            prefs.getInt("pending", 0), prefs.getInt("shown", 0))
                    ) {
                        callback.accept(CheckResult(null, null, false))
                        return@post
                    }
                    prefs.edit().putInt("shown", code).remove("pending").apply()
                    callback.accept(CheckResult(response, null, manual))
                }
            }, "toast-updates").start()
        }

        private fun localPreview(): Boolean = Product.DEVELOPMENT

        @JvmStatic
        @Throws(Exception::class)
        fun fetch(id: String, pkg: String): JSONObject {
            val endpoints = UpdatePolicy.manifestEndpoints(id)
            var lastError: Exception? = null
            val deadlineMs = System.currentTimeMillis() + 15_000L
            var saw404 = false
            var sawNon404Failure = false
            for (round in 0 until 2) {
                for (url in endpoints) {
                    val remaining = deadlineMs - System.currentTimeMillis()
                    if (remaining <= 0) break
                    val connection = URL(url).openConnection() as HttpURLConnection
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    connection.connectTimeout = minOf(5000L, remaining).toInt()
                    connection.readTimeout = minOf(7000L, remaining).toInt()
                    connection.setRequestProperty("Accept", "application/json")
                    try {
                        val status = connection.responseCode
                        if (status == 404 && localPreview()) {
                            saw404 = true
                            lastError = IOException("HTTP 404")
                            continue
                        }
                        val contentType = connection.contentType
                        if (status != 200 || contentType == null ||
                            !contentType.lowercase(Locale.ROOT).startsWith("application/json")
                        ) {
                            sawNon404Failure = true
                            lastError = IOException("HTTP " + status)
                            continue
                        }
                        connection.inputStream.use { input ->
                            ByteArrayOutputStream().use { out ->
                                val block = ByteArray(4096)
                                while (true) {
                                    val count = input.read(block)
                                    if (count == -1) break
                                    if (System.currentTimeMillis() > deadlineMs) throw IOException("timeout")
                                    if (out.size() + count > 65536) throw IOException()
                                    out.write(block, 0, count)
                                }
                                val data = JSONObject(out.toString(Charsets.UTF_8.name()))
                                val rawSize = data.get("apkSize")
                                val validSize = rawSize is Int || rawSize is Long
                                if (1 != data.get("schemaVersion") || data.getString("channel") != "latest"
                                    || data.getString("platform") != "android" || data.get("versionCode") !is Int
                                    || !validSize
                                    || !UpdatePolicy.validMetadata(data.getLong("apkSize"), data.getString("sha256"))
                                    || !UpdatePolicy.valid(id, pkg, data.getString("appId"), data.getString("packageName"),
                                        data.getString("version"), data.getString("fileName"), data.getString("apkUrl"),
                                        data.getInt("versionCode"))
                                ) {
                                    throw IOException()
                                }
                                return data
                            }
                        }
                    } catch (e: Exception) {
                        sawNon404Failure = true
                        lastError = e
                    } finally {
                        connection.disconnect()
                    }
                }
                if (System.currentTimeMillis() >= deadlineMs) break
            }
            if (localPreview() && saw404 && !sawNon404Failure) return JSONObject()
            throw lastError ?: IOException()
        }
    }
}
