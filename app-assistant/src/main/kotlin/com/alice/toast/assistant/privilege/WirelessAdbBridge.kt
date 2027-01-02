package com.alice.toast.assistant.privilege

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.system.Os
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.LocalServices
import io.github.muntashirakon.adb.android.AdbMdns
import io.github.muntashirakon.adb.android.AndroidUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.math.BigInteger
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class WirelessAdbStatus(
    val connected: Boolean = false,
    val pairingRequired: Boolean = false,
    val discoveredPairingPort: Int? = null,
    val lastHost: String = "127.0.0.1",
)

private class LocalAdbConnectionManager(
    context: Context,
) : AbsAdbConnectionManager() {
    private val keyDir = File(context.filesDir, "adb_identity").apply { mkdirs() }
    private val privateKeyFile = File(keyDir, "adb.pk8")
    private val certFile = File(keyDir, "adb.der")

    private val privateKeyValue: PrivateKey
    private val certValue: Certificate

    init {
        api = Build.VERSION.SDK_INT
        val pair = loadOrGenerateIdentity()
        privateKeyValue = pair.first
        certValue = pair.second
    }

    override fun getPrivateKey(): PrivateKey = privateKeyValue

    override fun getCertificate(): Certificate = certValue

    override fun getDeviceName(): String = "ToastThemeAssistant"

    private fun loadOrGenerateIdentity(): Pair<PrivateKey, Certificate> {
        if (privateKeyFile.exists() && certFile.exists()) {
            enforcePrivateKeyMode(privateKeyFile)
            val loaded = runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privateKeyFile.readBytes()))
                val cf = CertificateFactory.getInstance("X.509")
                val cert = certFile.inputStream().use { cf.generateCertificate(it) }
                priv to cert
            }.getOrNull()
            if (loaded != null) return loaded
        }

        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val kp = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 60 * 60 * 1000)
        val notAfter = Date(now + 10L * 365 * 24 * 60 * 60 * 1000)
        val subject = X500Name("CN=ToastThemeAssistant")
        val serial = BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE)

        val builder = JcaX509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            subject,
            kp.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

        writeBytesAtomically(privateKeyFile, kp.private.encoded, mode = 0x180)
        writeBytesAtomically(certFile, cert.encoded, mode = 0x1A4)
        return kp.private to cert
    }

    private fun writeBytesAtomically(target: File, data: ByteArray, mode: Int) {
        val parent = target.parentFile ?: keyDir
        parent.mkdirs()
        val tmp = File(parent, "${target.name}.__tmp_${ShellEscaping.randomToken()}__")
        var moved = false
        try {
            if (!tmp.createNewFile()) throw IOException("无法创建临时密钥文件")
            runCatching { Os.chmod(tmp.absolutePath, mode) }
            if (mode == 0x180) enforcePrivateKeyMode(tmp)
            FileOutputStream(tmp, false).use { out ->
                out.write(data)
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                throw IOException("无法原子写入密钥文件：${target.name}")
            }
            moved = true
            if (mode == 0x180) enforcePrivateKeyMode(target)
        } finally {
            if (!moved) tmp.delete()
        }
    }

    private fun enforcePrivateKeyMode(file: File) {
        val ok = runCatching { Os.chmod(file.absolutePath, 0x180) }.isSuccess
        if (!ok) {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
    }
}

class WirelessAdbBridge(
    private val context: Context,
    private val onStateChanged: () -> Unit,
) : ShellExecutor {
    override val channel: ChannelKind = ChannelKind.WIRELESS_ADB

    companion object {
        internal const val FILE_TRANSFER_TIMEOUT_MS = 120_000L
        internal const val MAX_PULL_BYTES = 300L * 1024 * 1024
    }

    private val mutex = Mutex()
    @Volatile
    private var manager: LocalAdbConnectionManager? = null
    @Volatile
    private var pairingMdns: AdbMdns? = null
    @Volatile
    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile
    private var pairingRequired: Boolean = false
    @Volatile
    private var discoveredPairingPort: Int? = null
    @Volatile
    private var discoveredPairingHost: String? = null
    @Volatile
    private var lastHost: String = "127.0.0.1"

    private fun getManager(): LocalAdbConnectionManager {
        manager?.let { return it }
        return synchronized(this) {
            manager ?: LocalAdbConnectionManager(context.applicationContext).also { manager = it }
        }
    }

    private fun resolveHost(): String {
        val candidates = runCatching {
            val list = ArrayList<HostInterfaceCandidate>()
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching emptyList()
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                val ipv4 = ArrayList<String>()
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.takeIf { it.isNotBlank() }?.let { ipv4 += it }
                    }
                }
                list += HostInterfaceCandidate(
                    name = nif.name.orEmpty(),
                    isUp = runCatching { nif.isUp }.getOrDefault(false),
                    isLoopback = runCatching { nif.isLoopback }.getOrDefault(false),
                    ipv4Addresses = ipv4,
                )
            }
            list
        }.getOrDefault(emptyList())
        val fallback = runCatching { AndroidUtils.getHostIpAddress(context) }.getOrNull()
        val host = pickPreferredHostAddress(candidates, fallback)
        lastHost = host
        return host
    }

    fun isConnected(): Boolean = runCatching { manager?.isConnected == true }.getOrDefault(false)

    fun currentStatus(): WirelessAdbStatus = WirelessAdbStatus(
        connected = isConnected(),
        pairingRequired = pairingRequired,
        discoveredPairingPort = discoveredPairingPort,
        lastHost = lastHost,
    )

    fun startPairingPortDiscovery() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        stopPairingPortDiscovery()
        runCatching {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null) {
                val lock = wifiManager.createMulticastLock("toast_adb_mdns").apply {
                    setReferenceCounted(false)
                    acquire()
                }
                multicastLock = lock
            }
        }
        runCatching {
            val mdns = AdbMdns(context, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { hostAddress, port ->
                if (port > 0) {
                    discoveredPairingPort = port
                    val discoveredIp = hostAddress?.hostAddress?.takeIf { it.isNotBlank() }
                    if (discoveredIp != null) {
                        discoveredPairingHost = discoveredIp
                        lastHost = discoveredIp
                    }
                    onStateChanged()
                }
            }
            pairingMdns = mdns
            mdns.start()
        }
    }

    fun stopPairingPortDiscovery() {
        runCatching { pairingMdns?.stop() }
        pairingMdns = null
        discoveredPairingPort = null
        discoveredPairingHost = null
        runCatching {
            multicastLock?.let { if (it.isHeld) it.release() }
        }
        multicastLock = null
        WirelessPairingNotifier.cancel(context)
    }

    suspend fun pairAndConnect(
        port: Int,
        pairingCode: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                return@withLock Result.failure(IllegalStateException("无线调试配对仅支持 Android 11 及以上系统"))
            }
            val code = pairingCode.trim()
            if (port !in 1..65535) {
                return@withLock Result.failure(IllegalArgumentException("配对端口无效（应在 1–65535 之间）"))
            }
            if (!code.matches(Regex("^\\d{6}$"))) {
                return@withLock Result.failure(IllegalArgumentException("请输入 6 位数字配对码"))
            }
            try {
                val mgr = getManager()
                val discoveredHost = if (discoveredPairingPort == port) discoveredPairingHost else null
                val host = discoveredHost?.takeIf { it.isNotBlank() }
                    ?: lastHost.takeIf { it.isNotBlank() && it != "127.0.0.1" }
                    ?: resolveHost()
                lastHost = host
                val paired = mgr.pair(host, port, code)
                if (!paired) {
                    return@withLock Result.failure(IllegalStateException("无线调试配对未通过，请确认配对码未过期"))
                }
                pairingRequired = false
                WirelessPairingNotifier.cancel(context)
                val connected = tryConnectLocked(mgr)
                if (!connected) {
                    return@withLock Result.failure(IllegalStateException("已配对，但未能自动连接无线调试端口，请点击「自动重连」"))
                }
                onStateChanged()
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                onStateChanged()
                Result.failure(IllegalStateException("配对失败：${t.message ?: t.javaClass.simpleName}", t))
            }
        }
    }

    suspend fun autoConnect(manualPort: Int? = null): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val mgr = getManager()
                if (mgr.isConnected) {
                    onStateChanged()
                    return@withLock Result.success(Unit)
                }
                val connected = if (manualPort != null && manualPort in 1..65535) {
                    mgr.connect(resolveHost(), manualPort)
                } else {
                    tryConnectLocked(mgr)
                }
                if (connected) {
                    pairingRequired = false
                    onStateChanged()
                    Result.success(Unit)
                } else {
                    onStateChanged()
                    Result.failure(IllegalStateException("未发现可用的无线调试连接，请确认已开启「无线调试」或先完成配对"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: AdbPairingRequiredException) {
                pairingRequired = true
                onStateChanged()
                Result.failure(IllegalStateException("需要重新配对：请在「无线调试」里点击「使用配对码配对设备」"))
            } catch (t: Throwable) {
                onStateChanged()
                Result.failure(IllegalStateException("连接失败：${t.message ?: t.javaClass.simpleName}", t))
            }
        }
    }

    private fun tryConnectLocked(mgr: LocalAdbConnectionManager): Boolean {
        var pairingException: AdbPairingRequiredException? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                if (mgr.autoConnect(context, 5_000L)) return true
            } catch (e: AdbPairingRequiredException) {
                pairingException = e
            } catch (_: Throwable) {
                // Fall back to localhost:5555 TCP ADB if enabled
            }
        }
        val tcpOk = runCatching { mgr.connect("127.0.0.1", 5555) }.getOrDefault(false)
        if (tcpOk) return true
        if (pairingException != null) throw pairingException
        return false
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { manager?.disconnect() }
            onStateChanged()
        }
    }

    fun release() {
        stopPairingPortDiscovery()
        runCatching { manager?.close() }
        manager = null
    }

    override suspend fun exec(command: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val mgr = manager
            if (mgr == null || !mgr.isConnected) {
                return@withLock ShellResult(-1, "", "无线调试未连接")
            }
            val activeStream = AtomicReference<Closeable?>(null)
            try {
                withTimeoutOrNull(timeoutMs) {
                    runCancelableIo(
                        activeStream = activeStream,
                        onAbort = { resetBrokenConnectionLocked() },
                    ) { isCancelled ->
                        execBlocking(mgr, command, activeStream, isCancelled)
                    }
                } ?: ShellResult(-1, "", "无线调试命令超时（超过 ${timeoutMs / 1000} 秒）")
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (isBrokenConnection(mgr, t)) {
                    resetBrokenConnectionLocked()
                }
                ShellResult(-1, "", "无线调试命令失败：${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    private suspend fun <T> runCancelableIo(
        activeStream: AtomicReference<Closeable?>,
        onAbort: () -> Unit,
        block: (isCancelled: () -> Boolean) -> T,
    ): T {
        val cancelled = AtomicBoolean(false)
        return suspendCancellableCoroutine { cont ->
            val worker = Thread({
                try {
                    val result = block { cancelled.get() || !cont.isActive }
                    if (cont.isActive) cont.resume(result)
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            }, "toast-adb-io").apply { isDaemon = true }
            cont.invokeOnCancellation {
                cancelled.set(true)
                val stream = activeStream.getAndSet(null)
                if (stream != null) {
                    runCatching { stream.close() }
                } else {
                    runCatching { onAbort() }
                }
                worker.interrupt()
            }
            worker.start()
        }
    }

    private fun execBlocking(
        mgr: LocalAdbConnectionManager,
        command: String,
        activeStream: AtomicReference<Closeable?>,
        isCancelled: () -> Boolean,
    ): ShellResult {
        if (isCancelled()) throw CancellationException("命令已取消")
        val marker = ShellEscaping.newExitMarker()
        val wrapped = ShellEscaping.wrapWithExitCode(command, marker)
        val asciiCmd = ShellEscaping.toAsciiShellCommand(wrapped)
        val acc = BoundedOutputAccumulator(MAX_DIRECT_SHELL_OUTPUT_CHARS)
        val stream = mgr.openStream("shell:$asciiCmd")
        activeStream.set(stream)
        if (isCancelled()) {
            runCatching { activeStream.getAndSet(null)?.close() }
            throw CancellationException("命令已取消")
        }
        try {
            stream.use { s ->
                InputStreamReader(s.openInputStream(), StandardCharsets.UTF_8).use { reader ->
                    val buf = CharArray(4096)
                    while (true) {
                        if (isCancelled()) throw CancellationException("命令已取消")
                        val n = try {
                            reader.read(buf)
                        } catch (e: IOException) {
                            if (isCancelled()) throw CancellationException("命令已取消", e)
                            if (e is EOFException || e.message?.contains("closed", ignoreCase = true) == true) {
                                -1
                            } else {
                                throw e
                            }
                        }
                        if (n < 0) break
                        if (n > 0) acc.append(buf, n)
                    }
                }
            }
        } finally {
            activeStream.compareAndSet(stream, null)
        }
        val (code, body) = ShellEscaping.parseExitCodeOutput(acc.build(), marker)
        return ShellResult(code, body, if (code == 0) "" else body)
    }

    private fun isBrokenConnection(mgr: LocalAdbConnectionManager, error: Throwable): Boolean {
        if (!runCatching { mgr.isConnected }.getOrDefault(false)) return true
        val ioErr = error as? IOException ?: error.cause as? IOException ?: return false
        val msg = ioErr.message.orEmpty().lowercase()
        return ioErr is EOFException ||
            msg.contains("broken pipe") ||
            msg.contains("connection reset") ||
            msg.contains("closed") ||
            msg.contains("socket")
    }

    private fun resetBrokenConnectionLocked() {
        runCatching { manager?.disconnect() }
        onStateChanged()
    }

    override suspend fun pushFile(localFile: File, remotePath: String): ShellResult = withContext(Dispatchers.IO) {
        if (!localFile.exists() || !localFile.isFile || isSymlinkPath(localFile)) {
            return@withContext ShellResult(1, "", "待写入文件不存在或为符号链接：${localFile.name}")
        }
        mutex.withLock {
            val mgr = manager
            if (mgr == null || !mgr.isConnected) {
                return@withLock ShellResult(1, "", "无线调试未连接")
            }
            val parentDir = remotePath.substringBeforeLast('/', "")
            val tmpPath = "$remotePath.__toast_${ShellEscaping.randomToken()}__.tmp"
            val quotedTmp = ShellEscaping.singleQuote(tmpPath)
            val quotedDst = ShellEscaping.singleQuote(remotePath)
            val activeStream = AtomicReference<Closeable?>(null)
            var tmpCreated = false
            try {
                withTimeoutOrNull(FILE_TRANSFER_TIMEOUT_MS) {
                    runCancelableIo(
                        activeStream = activeStream,
                        onAbort = { resetBrokenConnectionLocked() },
                    ) { isCancelled ->
                        if (parentDir.isNotEmpty()) {
                            val mk = execBlocking(mgr, "mkdir -p ${ShellEscaping.singleQuote(parentDir)}", activeStream, isCancelled)
                            if (!mk.ok) {
                                return@runCancelableIo ShellResult(mk.exitCode, "", "无法创建目录：$parentDir（${mk.bestMessage()}）")
                            }
                        }
                        val preCheck = execBlocking(
                            mgr,
                            "if [ -L $quotedDst ]; then echo __SYMLINK__; elif [ -e $quotedTmp ] || [ -L $quotedTmp ]; then echo __TMP_EXISTS__; else echo __OK__; fi",
                            activeStream,
                            isCancelled,
                        )
                        if (!preCheck.ok || preCheck.stdout.trim() != "__OK__") {
                            val msg = when (preCheck.stdout.trim()) {
                                "__SYMLINK__" -> "目标为符号链接，已拒绝写入"
                                "__TMP_EXISTS__" -> "临时文件冲突，已中止写入"
                                else -> preCheck.bestMessage("目标路径预检失败")
                            }
                            return@runCancelableIo ShellResult(1, "", msg)
                        }
                        tmpCreated = true
                        FileInputStream(localFile).use { source ->
                            val stream = mgr.openStream(LocalServices.SYNC)
                            activeStream.set(stream)
                            if (isCancelled()) {
                                runCatching { activeStream.getAndSet(null)?.close() }
                                throw CancellationException("推送已取消")
                            }
                            try {
                                stream.use { s ->
                                    val output = s.openOutputStream()
                                    val response = s.openInputStream()
                                    // Upload privately as 0600, then restore original owner/mode (default 0644) before rename.
                                    writeSyncRequest(output, "SEND", "$tmpPath,0600")
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        if (isCancelled()) throw CancellationException("推送已取消")
                                        val read = source.read(buffer)
                                        if (read < 0) break
                                        if (read == 0) continue
                                        writeSyncData(output, buffer, read)
                                    }
                                    writeSyncIdAndInt(output, "DONE", (System.currentTimeMillis() / 1000L).toInt())
                                    output.flush()
                                    readSyncStatus(response, isCancelled)
                                }
                            } finally {
                                activeStream.compareAndSet(stream, null)
                            }
                        }
                        val finalizeCmd =
                            "__mode=644; " +
                                "if [ -L $quotedDst ] || [ -L $quotedTmp ]; then rm -f $quotedTmp; exit 1; fi; " +
                                "if [ -f $quotedDst ]; then " +
                                "__ug=\$(stat -c %u:%g $quotedDst 2>/dev/null || true); " +
                                "[ -n \"\$__ug\" ] && chown \"\$__ug\" $quotedTmp 2>/dev/null || true; " +
                                "__m=\$(stat -c %a $quotedDst 2>/dev/null || true); " +
                                "case \"\$__m\" in [0-7][0-7][0-7]|[0-7][0-7][0-7][0-7]) __mode=\"\$__m\" ;; esac; " +
                                "fi && " +
                                "chmod \"\$__mode\" $quotedTmp && (restorecon $quotedTmp >/dev/null 2>&1 || true) && mv -f $quotedTmp $quotedDst"
                        val mv = execBlocking(mgr, finalizeCmd, activeStream, isCancelled)
                        if (!mv.ok) {
                            runCatching { execBlocking(mgr, "rm -f $quotedTmp", activeStream) { false } }
                            return@runCancelableIo ShellResult(mv.exitCode, "", "原子替换目标文件失败：${mv.bestMessage()}")
                        }
                        tmpCreated = false
                        ShellResult(0, "OK", "")
                    }
                } ?: run {
                    if (tmpCreated && runCatching { mgr.isConnected }.getOrDefault(false)) {
                        runCatching {
                            runCancelableIo(activeStream, onAbort = {}) {
                                execBlocking(mgr, "rm -f $quotedTmp", activeStream) { false }
                            }
                        }
                    }
                    ShellResult(1, "", "无线调试推送超时（超过 ${FILE_TRANSFER_TIMEOUT_MS / 1000} 秒）")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (isBrokenConnection(mgr, t)) {
                    resetBrokenConnectionLocked()
                } else if (tmpCreated) {
                    runCatching {
                        execBlocking(mgr, "rm -f $quotedTmp", activeStream) { false }
                    }
                }
                ShellResult(1, "", "无线调试推送失败：${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    override suspend fun pullFile(remotePath: String, localFile: File): ShellResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val mgr = manager
            if (mgr == null || !mgr.isConnected) {
                return@withLock ShellResult(1, "", "无线调试未连接")
            }
            val parent = localFile.parentFile
            val localTmp = if (parent != null) {
                File(parent, "${localFile.name}.__pull_${ShellEscaping.randomToken()}__.tmp")
            } else {
                File("${localFile.path}.__pull_${ShellEscaping.randomToken()}__.tmp")
            }
            var moved = false
            val activeStream = AtomicReference<Closeable?>(null)
            try {
                withTimeoutOrNull(FILE_TRANSFER_TIMEOUT_MS) {
                    runCancelableIo(
                        activeStream = activeStream,
                        onAbort = { resetBrokenConnectionLocked() },
                    ) { isCancelled ->
                        parent?.mkdirs()
                        var totalBytes = 0L
                        val stream = mgr.openStream(LocalServices.SYNC)
                        activeStream.set(stream)
                        if (isCancelled()) {
                            runCatching { activeStream.getAndSet(null)?.close() }
                            throw CancellationException("读取已取消")
                        }
                        try {
                            stream.use { s ->
                                FileOutputStream(localTmp, false).use { dest ->
                                    val request = s.openOutputStream()
                                    val response = s.openInputStream()
                                    writeSyncRequest(request, "RECV", remotePath)
                                    request.flush()
                                    val idBytes = ByteArray(4)
                                    while (true) {
                                        if (isCancelled()) throw CancellationException("读取已取消")
                                        readFully(response, idBytes, 0, 4, isCancelled)
                                        val id = String(idBytes, StandardCharsets.US_ASCII)
                                        when (id) {
                                            "DATA" -> {
                                                val length = readIntLE(response, isCancelled)
                                                if (length < 0 || length > 64 * 1024) {
                                                    throw IOException("SYNC 数据长度异常：$length")
                                                }
                                                totalBytes += length
                                                if (totalBytes > MAX_PULL_BYTES) {
                                                    val limitMiB = MAX_PULL_BYTES / (1024L * 1024L)
                                                    throw IOException("远端文件超过 $limitMiB MiB 上限，已中止读取")
                                                }
                                                val data = ByteArray(length)
                                                readFully(response, data, 0, length, isCancelled)
                                                dest.write(data)
                                            }
                                            "DONE" -> {
                                                readIntLE(response, isCancelled)
                                                break
                                            }
                                            "FAIL" -> throw readSyncFailure(response, isCancelled)
                                            else -> throw IOException("未知 SYNC 响应：$id")
                                        }
                                    }
                                    dest.flush()
                                    dest.fd.sync()
                                }
                            }
                        } finally {
                            activeStream.compareAndSet(stream, null)
                        }
                        if (!localTmp.renameTo(localFile)) {
                            return@runCancelableIo ShellResult(1, "", "无法原子替换本地文件：${localFile.name}")
                        }
                        moved = true
                        ShellResult(0, "OK", "")
                    }
                } ?: ShellResult(1, "", "无线调试读取超时（超过 ${FILE_TRANSFER_TIMEOUT_MS / 1000} 秒）")
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (isBrokenConnection(mgr, t)) {
                    resetBrokenConnectionLocked()
                }
                ShellResult(1, "", "无线调试读取失败：${t.message ?: t.javaClass.simpleName}")
            } finally {
                if (!moved) localTmp.delete()
            }
        }
    }

    private fun writeSyncRequest(output: OutputStream, id: String, path: String) {
        val pathBytes = path.toByteArray(StandardCharsets.UTF_8)
        val req = ByteBuffer.allocate(8 + pathBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        req.put(id.toByteArray(StandardCharsets.US_ASCII))
        req.putInt(pathBytes.size)
        req.put(pathBytes)
        output.write(req.array())
    }

    private fun writeSyncData(output: OutputStream, data: ByteArray, length: Int) {
        val chunk = ByteBuffer.allocate(8 + length).order(ByteOrder.LITTLE_ENDIAN)
        chunk.put("DATA".toByteArray(StandardCharsets.US_ASCII))
        chunk.putInt(length)
        chunk.put(data, 0, length)
        output.write(chunk.array())
    }

    private fun writeSyncIdAndInt(output: OutputStream, id: String, value: Int) {
        val req = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        req.put(id.toByteArray(StandardCharsets.US_ASCII))
        req.putInt(value)
        output.write(req.array())
    }

    private fun readSyncStatus(input: InputStream, isCancelled: () -> Boolean) {
        val idBytes = ByteArray(4)
        readFully(input, idBytes, 0, 4, isCancelled)
        when (val id = String(idBytes, StandardCharsets.US_ASCII)) {
            "OKAY" -> return
            "FAIL" -> throw readSyncFailure(input, isCancelled)
            else -> throw IOException("未知 SYNC 响应：$id")
        }
    }

    private fun readSyncFailure(input: InputStream, isCancelled: () -> Boolean): IOException {
        val length = readIntLE(input, isCancelled)
        if (length < 0 || length > 1024 * 1024) {
            return IOException("SYNC 错误消息长度异常：$length")
        }
        val msg = ByteArray(length)
        readFully(input, msg, 0, length, isCancelled)
        return IOException(String(msg, StandardCharsets.UTF_8))
    }

    private fun readIntLE(input: InputStream, isCancelled: () -> Boolean): Int {
        val buf = ByteArray(4)
        readFully(input, buf, 0, 4, isCancelled)
        return ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun readFully(
        input: InputStream,
        buffer: ByteArray,
        offset: Int,
        length: Int,
        isCancelled: () -> Boolean,
    ) {
        var pos = offset
        var remaining = length
        while (remaining > 0) {
            if (isCancelled()) throw CancellationException("SYNC 读取已取消")
            val count = input.read(buffer, pos, remaining)
            if (count < 0) throw EOFException("SYNC 数据流提前结束")
            if (count == 0) continue
            pos += count
            remaining -= count
        }
    }
}

internal data class HostInterfaceCandidate(
    val name: String,
    val isUp: Boolean,
    val isLoopback: Boolean,
    val ipv4Addresses: List<String>,
)

private val VPN_INTERFACE_REGEX = Regex(
    "^(tun|tap|ppp|wg|utun|tailscale|clash|sing|v2ray|mihomo)\\d*.*$",
    RegexOption.IGNORE_CASE,
)

private val PREFERRED_LAN_INTERFACE_REGEX = Regex(
    "^(wlan|eth)\\d*.*$",
    RegexOption.IGNORE_CASE,
)

internal fun pickPreferredHostAddress(
    interfaces: List<HostInterfaceCandidate>,
    fallback: String?,
): String {
    val nonVpn = interfaces.filter {
        it.isUp && !it.isLoopback && !VPN_INTERFACE_REGEX.matches(it.name) && it.ipv4Addresses.isNotEmpty()
    }
    val preferredLan = nonVpn.firstOrNull { PREFERRED_LAN_INTERFACE_REGEX.matches(it.name) }
        ?.ipv4Addresses
        ?.firstOrNull { it.isNotBlank() && !it.startsWith("127.") }
    if (preferredLan != null) return preferredLan

    val anyLan = nonVpn
        .asSequence()
        .flatMap { it.ipv4Addresses.asSequence() }
        .firstOrNull { it.isNotBlank() && !it.startsWith("127.") }
    if (anyLan != null) return anyLan

    return fallback?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
}
