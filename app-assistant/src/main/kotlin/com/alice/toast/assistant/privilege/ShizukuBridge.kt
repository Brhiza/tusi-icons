package com.alice.toast.assistant.privilege

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.DeadObjectException
import android.os.IBinder
import android.system.Os
import com.alice.toast.assistant.BuildConfig
import com.alice.toast.assistant.IShellService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

data class ShizukuStatus(
    val installed: Boolean = false,
    val binderAlive: Boolean = false,
    val permissionGranted: Boolean = false,
    val version: Int = -1,
    val serviceBound: Boolean = false,
)

class ShizukuBridge(
    private val context: Context,
    private val onStateChanged: () -> Unit,
) : ShellExecutor {
    override val channel: ChannelKind = ChannelKind.SHIZUKU

    companion object {
        private const val REQUEST_CODE = 0x5454
        private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val FILE_TRANSFER_TIMEOUT_MS = 120_000L
        private const val BIND_TIMEOUT_MS = 5_000L
        private const val MODE_CACHE_TRAVERSE = 0x1C9 // 0711: allow UID 2000 traversal without listing
        private const val MODE_PUSH_STAGE_DIR = 0x1C9 // 0711: owner rwx, shell traverse only
        private const val MODE_PULL_STAGE_DIR = 0x3DB // 01733: sticky + write/traverse, no world listing
        private const val MODE_STAGED_READABLE = 0x1A4 // 0644: owner rw, shell read only
    }

    private val bindMutex = Mutex()
    private val callbackLock = Any()
    private var bindGeneration: Long = 0L
    @Volatile
    private var shellService: IShellService? = null
    @Volatile
    private var pendingBind: CompletableDeferred<IShellService>? = null
    @Volatile
    private var pendingBindGeneration: Long = -1L
    @Volatile
    private var activeConnection: ServiceConnection? = null

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellUserService::class.java.name))
            .daemon(false)
            .processNameSuffix("toast_shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private fun createServiceConnection(attemptGeneration: Long): ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val stub = service?.let { IShellService.Stub.asInterface(it) }
            val accepted = synchronized(callbackLock) {
                if (attemptGeneration != bindGeneration) {
                    false
                } else {
                    shellService = stub
                    if (pendingBindGeneration == attemptGeneration) {
                        if (stub != null) {
                            pendingBind?.complete(stub)
                        } else {
                            pendingBind?.completeExceptionally(IllegalStateException("Shizuku 服务接口为空"))
                        }
                        pendingBind = null
                        pendingBindGeneration = -1L
                    }
                    true
                }
            }
            if (accepted) onStateChanged()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            val accepted = synchronized(callbackLock) {
                if (attemptGeneration != bindGeneration) {
                    false
                } else {
                    shellService = null
                    true
                }
            }
            if (accepted) onStateChanged()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        onStateChanged()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        synchronized(callbackLock) {
            bindGeneration++
            shellService = null
            pendingBind?.cancel()
            pendingBind = null
            pendingBindGeneration = -1L
            activeConnection = null
        }
        onStateChanged()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { code, _ ->
        if (code == REQUEST_CODE) {
            onStateChanged()
        }
    }

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
    }

    fun release() {
        runCatching {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        }
        val connToUnbind = synchronized(callbackLock) {
            bindGeneration++
            shellService = null
            pendingBind?.cancel()
            pendingBind = null
            pendingBindGeneration = -1L
            activeConnection.also { activeConnection = null }
        }
        if (connToUnbind != null) {
            runCatching {
                if (isBinderAlive() && isPermissionGranted()) {
                    Shizuku.unbindUserService(userServiceArgs, connToUnbind, true)
                }
            }
        }
    }

    fun isInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun isBinderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun isPermissionGranted(): Boolean {
        if (!isBinderAlive()) return false
        return runCatching {
            if (Shizuku.isPreV11()) false
            else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun currentStatus(): ShizukuStatus {
        val alive = isBinderAlive()
        val granted = alive && isPermissionGranted()
        val version = if (alive) runCatching { Shizuku.getVersion() }.getOrDefault(-1) else -1
        val bound = shellService?.asBinder()?.isBinderAlive == true
        return ShizukuStatus(
            installed = isInstalled(),
            binderAlive = alive,
            permissionGranted = granted,
            version = version,
            serviceBound = bound,
        )
    }

    fun requestPermission(): Result<Unit> {
        if (!isBinderAlive()) {
            return Result.failure(IllegalStateException("Shizuku 服务未运行，请先打开 Shizuku 并通过无线调试启动"))
        }
        return runCatching {
            if (Shizuku.isPreV11()) {
                throw IllegalStateException("Shizuku 版本过旧，请升级至最新版本")
            }
            Shizuku.requestPermission(REQUEST_CODE)
        }
    }

    suspend fun ensureBound(): IShellService = bindMutex.withLock {
        val current = shellService
        if (current != null && current.asBinder().isBinderAlive) return@withLock current
        if (!isBinderAlive()) {
            throw IllegalStateException("Shizuku 未运行，请先启动 Shizuku")
        }
        if (!isPermissionGranted()) {
            throw IllegalStateException("尚未授予 Shizuku 权限，请点击「授权 Shizuku」")
        }
        val deferred = CompletableDeferred<IShellService>()
        val attemptGen: Long
        val connection: ServiceConnection
        synchronized(callbackLock) {
            attemptGen = ++bindGeneration
            connection = createServiceConnection(attemptGen)
            shellService = null
            pendingBind = deferred
            pendingBindGeneration = attemptGen
            activeConnection = connection
        }
        try {
            withContext(Dispatchers.Main) {
                Shizuku.bindUserService(userServiceArgs, connection)
            }
            withTimeoutOrNull(BIND_TIMEOUT_MS) { deferred.await() }
                ?: throw IllegalStateException(
                    "绑定 Shizuku 超时（可能被 OriginOS 后台冻结），请先打开一次 Shizuku 或允许其后台高耗电",
                )
        } catch (e: CancellationException) {
            cleanupFailedBind(attemptGen, connection)
            throw e
        } catch (t: Throwable) {
            cleanupFailedBind(attemptGen, connection)
            throw IllegalStateException(
                "绑定 Shizuku 失败（可能被 OriginOS 后台冻结），请先打开一次 Shizuku 或允许其后台高耗电",
                t,
            )
        }
    }

    private fun cleanupFailedBind(attemptGen: Long, connection: ServiceConnection) {
        val shouldUnbind = synchronized(callbackLock) {
            if (pendingBindGeneration == attemptGen) {
                pendingBind = null
                pendingBindGeneration = -1L
            }
            if (bindGeneration == attemptGen) {
                bindGeneration++
                shellService = null
                if (activeConnection === connection) {
                    activeConnection = null
                }
                true
            } else {
                false
            }
        }
        if (shouldUnbind) {
            runCatching { Shizuku.unbindUserService(userServiceArgs, connection, true) }
        }
    }

    private suspend fun <T> withServiceRetry(block: (IShellService) -> T): T {
        val service = ensureBound()
        return try {
            block(service)
        } catch (_: DeadObjectException) {
            // Only retry when the remote Binder process died; never replay non-idempotent commands on generic RemoteException.
            synchronized(callbackLock) {
                if (shellService === service) {
                    bindGeneration++
                    shellService = null
                    activeConnection = null
                }
            }
            block(ensureBound())
        }
    }

    override suspend fun exec(command: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) {
        return@withContext try {
            val raw = withServiceRetry { it.execWithTimeout(command, timeoutMs) }
            val code = raw.getOrNull(0)?.toIntOrNull() ?: -1
            ShellResult(
                exitCode = code,
                stdout = raw.getOrNull(1).orEmpty(),
                stderr = raw.getOrNull(2).orEmpty(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ShellResult(-1, "", t.message ?: t.javaClass.simpleName)
        }
    }

    override suspend fun pushFile(localFile: File, remotePath: String): ShellResult = withContext(Dispatchers.IO) {
        if (!localFile.exists() || !localFile.isFile) {
            return@withContext ShellResult(1, "", "待写入文件不存在：${localFile.name}")
        }
        val stageRoot = stageDir(forPull = false)
        val staged = File(stageRoot, "push_${UUID.randomUUID().toString().replace("-", "")}.tmp")
        return@withContext try {
            withTimeoutOrNull(FILE_TRANSFER_TIMEOUT_MS) {
                copyLocalToFile(localFile, staged)
                val chmodOk = runCatching { Os.chmod(staged.absolutePath, MODE_STAGED_READABLE) }.isSuccess
                if (!chmodOk) {
                    staged.setReadable(true, false)
                }
                val raw = withServiceRetry { it.copyFile(staged.absolutePath, remotePath) }
                val code = raw.getOrNull(0)?.toIntOrNull() ?: -1
                val msg = raw.getOrNull(1).orEmpty()
                ShellResult(code, if (code == 0) msg else "", if (code == 0) "" else msg)
            } ?: ShellResult(1, "", "Shizuku 写入超时（超过 ${FILE_TRANSFER_TIMEOUT_MS / 1000} 秒）")
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ShellResult(1, "", "Shizuku 写入失败：${t.message ?: t.javaClass.simpleName}")
        } finally {
            staged.delete()
        }
    }

    override suspend fun pullFile(remotePath: String, localFile: File): ShellResult = withContext(Dispatchers.IO) {
        val stageRoot = stageDir(forPull = true)
        val staged = File(stageRoot, "pull_${UUID.randomUUID().toString().replace("-", "")}.tmp")
        val parent = localFile.parentFile
        val localTmp = if (parent != null) {
            File(parent, "${localFile.name}.__pull_${ShellEscaping.randomToken()}__.tmp")
        } else {
            File("${localFile.path}.__pull_${ShellEscaping.randomToken()}__.tmp")
        }
        var moved = false
        return@withContext try {
            withTimeoutOrNull(FILE_TRANSFER_TIMEOUT_MS) {
                val raw = withServiceRetry { it.copyFile(remotePath, staged.absolutePath) }
                val code = raw.getOrNull(0)?.toIntOrNull() ?: -1
                val msg = raw.getOrNull(1).orEmpty()
                if (code != 0) {
                    return@withTimeoutOrNull ShellResult(code, "", msg.ifEmpty { "无法读取远端文件" })
                }
                if (isSymlinkPath(staged) || !staged.isFile) {
                    return@withTimeoutOrNull ShellResult(1, "", "暂存文件异常，已中止读取")
                }
                parent?.mkdirs()
                copyLocalToFile(staged, localTmp)
                if (!localTmp.renameTo(localFile)) {
                    return@withTimeoutOrNull ShellResult(1, "", "无法原子替换本地文件：${localFile.name}")
                }
                moved = true
                ShellResult(0, "OK", "")
            } ?: ShellResult(1, "", "Shizuku 读取超时（超过 ${FILE_TRANSFER_TIMEOUT_MS / 1000} 秒）")
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ShellResult(1, "", "Shizuku 读取失败：${t.message ?: t.javaClass.simpleName}")
        } finally {
            staged.delete()
            if (!moved) localTmp.delete()
        }
    }

    private fun copyLocalToFile(src: File, dst: File) {
        FileInputStream(src).use { input ->
            FileOutputStream(dst, false).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    output.write(buf, 0, n)
                }
                output.flush()
                output.fd.sync()
            }
        }
    }

    /**
     * Prefers externalCacheDir (accessible to shell UID 2000 via storage scope).
     * When falling back to internal cacheDir, applies execute-only traversal (0711) on cacheDir
     * instead of 0777, and uses 0711 for push or sticky 01733 for pull so UID 2000 can exchange
     * random-named temp files without granting world directory listing or 0777.
     */
    private fun stageDir(forPull: Boolean): File {
        val external = context.externalCacheDir
        val usingInternalFallback = external == null
        val base = external ?: context.cacheDir.apply {
            val ok = runCatching { Os.chmod(absolutePath, MODE_CACHE_TRAVERSE) }.isSuccess
            if (!ok) {
                setExecutable(true, false)
            }
        }
        val dirName = if (forPull) "shizuku_stage_pull" else "shizuku_stage_push"
        return File(base, dirName).apply {
            if (!exists()) mkdirs()
            if (usingInternalFallback) {
                val targetMode = if (forPull) MODE_PULL_STAGE_DIR else MODE_PUSH_STAGE_DIR
                val ok = runCatching { Os.chmod(absolutePath, targetMode) }.isSuccess
                if (!ok) {
                    setReadable(false, false)
                    setReadable(true, true)
                    setWritable(forPull, false)
                    setWritable(true, true)
                    setExecutable(true, false)
                }
            }
        }
    }
}
