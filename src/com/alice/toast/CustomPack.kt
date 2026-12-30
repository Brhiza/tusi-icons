package com.alice.toast

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import iconkit.ApkV2Signer
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer
import javax.security.auth.x500.X500Principal

/** Called on a worker thread after the user picks a document destination. */
class CustomPack {
    enum class Conflict { NONE, SIGNATURE_MISMATCH, VERSION_DOWNGRADE }

    class InstalledInfo(
        @JvmField val packageName: String,
        @JvmField val label: String,
        @JvmField val versionName: String,
        @JvmField val versionCode: Long,
        @JvmField val conflict: Conflict,
    )

    companion object {
        private const val KEY = "toast-custom-pack-v1"
        private const val STALE_TEMP_MS = 3600L * 1000L

        @JvmStatic
        fun packageName(context: Context): String = context.packageName + ".custom"

        @JvmStatic
        fun appDetailsIntent(context: Context): Intent =
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName(context)))

        @Suppress("DEPRECATION")
        private fun legacySignatureFlag(): Int = PackageManager.GET_SIGNATURES

        @Suppress("DEPRECATION")
        private fun legacySignatures(info: PackageInfo): Array<Signature?>? = info.signatures

        @Suppress("DEPRECATION")
        private fun packageVersionCode(info: PackageInfo): Long =
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

        @JvmStatic
        fun inspectInstalled(context: Context): InstalledInfo? {
            val pkg = packageName(context)
            val pm = context.packageManager
            val info = try {
                val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else legacySignatureFlag()
                pm.getPackageInfo(pkg, flags)
            } catch (_: Exception) {
                return null
            }
            val appInfo = info.applicationInfo
            val label = if (appInfo != null) appInfo.loadLabel(pm).toString() else Product.CUSTOM
            val versionName = info.versionName.orEmpty()
            val installedCode = packageVersionCode(info)
            val conflict = try {
                val signers = if (Build.VERSION.SDK_INT >= 28) {
                    val signingInfo = info.signingInfo
                    when {
                        signingInfo == null -> null
                        signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                        else -> signingInfo.signingCertificateHistory
                    }
                } else {
                    legacySignatures(info)
                }
                val store = KeyStore.getInstance("AndroidKeyStore")
                store.load(null)
                if (!store.containsAlias(KEY)) {
                    Conflict.SIGNATURE_MISMATCH
                } else {
                    val expected = store.getCertificate(KEY)?.encoded
                    val matched = expected != null && signers?.any { signature ->
                        signature != null && expected.contentEquals(signature.toByteArray())
                    } == true
                    when {
                        !matched -> Conflict.SIGNATURE_MISMATCH
                        installedCode > packageVersionCode(pm.getPackageInfo(context.packageName, 0)) ->
                            Conflict.VERSION_DOWNGRADE
                        else -> Conflict.NONE
                    }
                }
            } catch (_: Exception) {
                Conflict.SIGNATURE_MISMATCH
            }
            return InstalledInfo(pkg, label, versionName, installedCode, conflict)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun tempDir(cacheDir: File?): File {
            val dir = File(cacheDir, "export-tmp")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建导出临时目录，请检查存储空间")
            return dir
        }

        @JvmStatic
        fun cleanupTempFiles(cacheDir: File?) {
            if (cacheDir == null) return
            val cutoff = System.currentTimeMillis() - STALE_TEMP_MS
            File(cacheDir, "export-tmp").listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) file.delete()
            }
            for (file in cacheDir.listFiles() ?: return) {
                val name = file.name
                val isLegacyTemp = (name.startsWith("toast-custom-") || name.startsWith("toast-theme-") ||
                    name.startsWith("toast-signed-") || name.startsWith("toast-zip-")) && name.endsWith(".tmp")
                val isNestedTemp = (name.startsWith("toast-icons-") || name.startsWith("toast-wall-")) && name.endsWith(".zip")
                if ((isLegacyTemp || isNestedTemp) && file.lastModified() < cutoff) file.delete()
            }
        }

        @JvmStatic
        fun deleteQuietly(context: Context?, uri: Uri?) {
            try {
                DocumentsContract.deleteDocument(context!!.contentResolver, uri!!)
            } catch (_: Exception) {
            }
        }

        @Throws(Exception::class)
        private fun signingStore(): KeyStore {
            try {
                val store = KeyStore.getInstance("AndroidKeyStore")
                store.load(null)
                if (!store.containsAlias(KEY)) {
                    val notBefore = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.time
                    val notAfter = Calendar.getInstance().apply { add(Calendar.YEAR, 30) }.time
                    val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
                    generator.initialize(
                        KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN)
                            .setCertificateSubject(X500Principal("CN=${Product.PREFIX}-custom, O=Toast Icon Pack"))
                            .setCertificateSerialNumber(BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE))
                            .setCertificateNotBefore(notBefore)
                            .setCertificateNotAfter(notAfter)
                            .setDigests(KeyProperties.DIGEST_SHA256)
                            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                            .setKeySize(2048)
                            .build(),
                    )
                    generator.generateKeyPair()
                }
                val key = store.getKey(KEY, null)
                val certificate = store.getCertificate(KEY)
                if (key !is PrivateKey || certificate == null) {
                    throw IOException("本机签名密钥损坏或不可用，请在系统设置中清除应用数据后重试")
                }
                return store
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                throw IOException("本机签名密钥初始化或读取失败，请清除应用数据或重启设备后重试", e)
            }
        }

        @Throws(Exception::class)
        private fun buildAndSign(
            context: Context,
            destination: OutputStream,
            deviceOnly: Boolean,
            smartisanFirst: Boolean,
            seriesOverrides: Map<String, String>?,
            choices: Map<String, String?>?,
            tone: IconTone.Profile?,
            maskMode: UnadaptedIconMask.Mode?,
            onProgress: Consumer<String>?,
            cancelled: AtomicBoolean?,
        ): Int {
            val progress = onProgress ?: Consumer { }
            cleanupTempFiles(context.cacheDir)
            progress.accept("正在核对本机应用入口")
            val tmp = File.createTempFile("toast-custom-", ".tmp", tempDir(context.cacheDir))
            try {
                val store = signingStore()
                val labels = CustomUiApps.launchers(context, false)
                val useOriginals = Product.SMARTISAN && smartisanFirst
                val safeChoices = if (!Product.SMARTISAN && choices != null) {
                    choices.filterTo(LinkedHashMap()) { (_, value) -> value != null && !value.startsWith("s/") }
                } else {
                    choices
                }
                CustomUiApps.supplementChoices(context, labels, safeChoices?.keys)
                val regionRenderer = PackWriter.RegionRenderer { _, baseStream, badge, key, transform, out ->
                    val base = BitmapFactory.decodeStream(baseStream)
                        ?: throw IOException("地区系列底图损坏，请重新安装图标包")
                    var styled: Bitmap? = null
                    var badged: Bitmap? = null
                    try {
                        val profile = transform as? IconTone.Profile
                        val active = profile?.resolve(key)
                        val backdrop = profile?.resolveBackdrop(key)
                        styled = IconTone.applyBitmap(base, active, backdrop, IconTone.CUSTOM_PACK_SIZE)
                        badged = RegionBadge.apply(styled, badge)
                        if (!badged!!.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            throw IOException("地区铭牌合成失败，请检查存储空间")
                        }
                    } finally {
                        if (badged != null && badged !== styled) badged.recycle()
                        if (styled != null && styled !== base) styled.recycle()
                        base.recycle()
                    }
                }
                val maskSpec = buildMaskSpec(context, labels.entries.keys, tone, maskMode ?: UnadaptedIconMask.Mode.OFF)
                val iconCount = PackWriter(labels).build(
                    context.applicationInfo.sourceDir, tmp, useOriginals, seriesOverrides, safeChoices,
                    labels.entries.keys, progress, IconTone.Profile.forCustomExport(tone), LocalIcons.directory(context),
                    cancelled, deviceOnly, regionRenderer, maskSpec,
                )
                if (cancelled?.get() == true) throw InterruptedIOException("已取消导出")
                progress.accept("正在使用本机密钥签名并保存")
                BufferedOutputStream(destination, 131072).use { out ->
                    ApkV2Signer.sign(tmp, out, store.getKey(KEY, null) as PrivateKey, store.getCertificate(KEY).encoded) {
                        cancelled?.get() == true
                    }
                }
                return iconCount
            } finally {
                tmp.delete()
            }
        }

        private fun buildMaskSpec(
            context: Context,
            launcherIds: Set<String>,
            tone: IconTone.Profile?,
            mode: UnadaptedIconMask.Mode,
        ): PackWriter.MaskSpec? {
            if (mode == UnadaptedIconMask.Mode.OFF) return null
            val globalBg = if (Product.BACKDROP) tone?.backdrop else null
            val globalTone = tone?.global
            val accent = 0
            val staticLayers = if (mode.includesStatic()) {
                UnadaptedIconMask.renderStaticLayers(context, IconTone.CUSTOM_PACK_SIZE, Product.STYLE, globalBg, globalTone, accent)
            } else {
                null
            }
            var unadapted: Set<String>? = null
            var renderer: PackWriter.UnadaptedRenderer? = null
            if (mode.includesLocal()) {
                val selfPkg = context.packageName
                val customPkg = packageName(context)
                unadapted = launcherIds.filterTo(LinkedHashSet()) { flat ->
                    val slash = flat.indexOf('/')
                    val pkg = if (slash > 0) flat.substring(0, slash) else flat
                    pkg != selfPkg && pkg != customPkg
                }
                val pm = context.packageManager
                renderer = PackWriter.UnadaptedRenderer { flatComponent, out ->
                    val component = ComponentName.unflattenFromString(flatComponent) ?: return@UnadaptedRenderer false
                    val raw = UnadaptedIconMask.loadAppIconBitmap(pm, component, IconTone.CUSTOM_PACK_SIZE)
                        ?: return@UnadaptedRenderer false
                    var styled: Bitmap? = null
                    try {
                        styled = UnadaptedIconMask.stylizeAppIcon(
                            context, raw, IconTone.CUSTOM_PACK_SIZE, 0, Product.STYLE, globalBg, globalTone, accent,
                        )
                        styled?.compress(Bitmap.CompressFormat.PNG, 100, out) ?: false
                    } finally {
                        if (styled != null && styled !== raw && !styled.isRecycled) styled.recycle()
                        if (!raw.isRecycled) raw.recycle()
                    }
                }
            }
            return PackWriter.MaskSpec(
                staticLayers?.backPng, staticLayers?.maskPng, staticLayers?.uponPng,
                staticLayers?.scaleFactorString(), unadapted, renderer,
            )
        }

        // Both Java and Kotlin callers take the same class monitor for export.
        @JvmStatic
        @Throws(Exception::class)
        fun export(
            context: Context,
            destination: Uri,
            smartisanFirst: Boolean,
            choices: Map<String, String?>?,
            tone: IconTone.Profile?,
            onProgress: Consumer<String>?,
            cancelled: AtomicBoolean?,
        ) = synchronized(CustomPack::class.java) {
            export(context, destination, smartisanFirst, emptyMap(), choices, tone, onProgress, cancelled)
        }

        @JvmStatic
        @Throws(Exception::class)
        fun export(
            context: Context,
            destination: Uri,
            smartisanFirst: Boolean,
            seriesOverrides: Map<String, String>?,
            choices: Map<String, String?>?,
            tone: IconTone.Profile?,
            onProgress: Consumer<String>?,
            cancelled: AtomicBoolean?,
        ) {
            synchronized(CustomPack::class.java) {
                export(context, destination, false, smartisanFirst, seriesOverrides, choices, tone, onProgress, cancelled)
            }
        }

        @JvmStatic
        @Throws(Exception::class)
        fun export(
            context: Context,
            destination: Uri,
            deviceOnly: Boolean,
            smartisanFirst: Boolean,
            seriesOverrides: Map<String, String>?,
            choices: Map<String, String?>?,
            tone: IconTone.Profile?,
            onProgress: Consumer<String>?,
            cancelled: AtomicBoolean?,
        ): Int = synchronized(CustomPack::class.java) {
            export(
                context, destination, deviceOnly, smartisanFirst, seriesOverrides, choices, tone,
                UnadaptedIconMask.Mode.OFF, onProgress, cancelled,
            )
        }

        @JvmStatic
        @Throws(Exception::class)
        fun export(
            context: Context,
            destination: Uri,
            deviceOnly: Boolean,
            smartisanFirst: Boolean,
            seriesOverrides: Map<String, String>?,
            choices: Map<String, String?>?,
            tone: IconTone.Profile?,
            maskMode: UnadaptedIconMask.Mode?,
            onProgress: Consumer<String>?,
            cancelled: AtomicBoolean?,
        ): Int = synchronized(CustomPack::class.java) {
            var saved = false
            try {
                context.contentResolver.openOutputStream(destination, "wt").use { stream ->
                    if (stream == null) throw IOException("无法写入，请选择其他保存位置")
                    val count = buildAndSign(context, stream, deviceOnly, smartisanFirst, seriesOverrides, choices, tone, maskMode, onProgress, cancelled)
                    saved = true
                    count
                }
            } finally {
                if (!saved) deleteQuietly(context, destination)
            }
        }

        @JvmStatic
        @Throws(Exception::class)
        fun exportToFile(
            context: Context,
            destination: File,
            deviceOnly: Boolean,
            smartisanFirst: Boolean,
            seriesOverrides: Map<String, String>?,
            choices: Map<String, String?>?,
            tone: IconTone.Profile?,
            onProgress: Consumer<String>?,
            cancelled: AtomicBoolean?,
        ): Int = synchronized(CustomPack::class.java) {
            exportToFile(
                context, destination, deviceOnly, smartisanFirst, seriesOverrides, choices, tone,
                UnadaptedIconMask.Mode.OFF, onProgress, cancelled,
            )
        }

        @JvmStatic
        @Throws(Exception::class)
        fun exportToFile(
            context: Context,
            destination: File,
            deviceOnly: Boolean,
            smartisanFirst: Boolean,
            seriesOverrides: Map<String, String>?,
            choices: Map<String, String?>?,
            tone: IconTone.Profile?,
            maskMode: UnadaptedIconMask.Mode?,
            onProgress: Consumer<String>?,
            cancelled: AtomicBoolean?,
        ): Int = synchronized(CustomPack::class.java) {
            val parent = destination.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
                throw IOException("无法创建缓存目录，请检查存储空间")
            }
            val tmpSigned = File.createTempFile("toast-signed-", ".tmp", parent ?: tempDir(context.cacheDir))
            try {
                val count = FileOutputStream(tmpSigned).use { dest ->
                    buildAndSign(context, dest, deviceOnly, smartisanFirst, seriesOverrides, choices, tone, maskMode, onProgress, cancelled)
                }
                if (!tmpSigned.renameTo(destination)) {
                    val fallback = File.createTempFile("toast-copy-", ".tmp", parent ?: tempDir(context.cacheDir))
                    try {
                        copyFile(tmpSigned, fallback)
                        if (!fallback.renameTo(destination)) copyFile(fallback, destination)
                    } finally {
                        if (fallback.exists()) fallback.delete()
                    }
                }
                count
            } finally {
                if (tmpSigned.exists()) tmpSigned.delete()
            }
        }

        private fun copyFile(source: File, destination: File) {
            FileInputStream(source).use { input ->
                FileOutputStream(destination).use { out -> input.copyTo(out, 65536) }
            }
        }
    }
}
