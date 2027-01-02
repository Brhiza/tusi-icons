package com.alice.toast.assistant.privilege

import android.content.Context
import android.content.SharedPreferences
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class RootStatus(
    val suAvailable: Boolean = false,
    val granted: Boolean = false,
    val versionInfo: String = "",
)

class RootBridge(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val onStateChanged: () -> Unit,
) : ShellExecutor {
    override val channel: ChannelKind = ChannelKind.ROOT

    companion object {
        private const val PREF_ROOT_GRANTED = "root_previously_granted"
        private val CANDIDATE_SU_PATHS = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/debug_ramdisk/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su",
            "/vendor/bin/su",
        )
    }

    @Volatile
    private var granted: Boolean = false

    @Volatile
    private var versionInfo: String = ""

    fun findSuBinary(): String? {
        for (path in CANDIDATE_SU_PATHS) {
            if (runCatching { File(path).let { it.exists() && it.isFile && it.canExecute() } }.getOrDefault(false)) {
                return path
            }
        }
        val pathEnv = System.getenv("PATH").orEmpty()
        for (dir in pathEnv.split(':')) {
            if (dir.isBlank()) continue
            val candidate = File(dir, "su")
            if (runCatching { candidate.exists() && candidate.isFile && candidate.canExecute() }.getOrDefault(false)) {
                return candidate.absolutePath
            }
        }
        return null
    }

    fun currentStatus(): RootStatus = RootStatus(
        suAvailable = findSuBinary() != null,
        granted = granted,
        versionInfo = versionInfo,
    )

    suspend fun requestAccess(timeoutMs: Long = 15_000L): Result<String> = withContext(Dispatchers.IO) {
        val suBin = findSuBinary() ?: "su"
        val res = runProcess(listOf(suBin, "-c", "id; su -v 2>/dev/null || true"), stdinText = null, timeoutMs = timeoutMs)
        val combined = (res.stdout + "\n" + res.stderr).trim()
        if (res.ok && res.stdout.contains("uid=0")) {
            val ver = res.stdout.lines()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("uid=") }
                .orEmpty()
            granted = true
            versionInfo = ver
            prefs.edit().putBoolean(PREF_ROOT_GRANTED, true).apply()
            onStateChanged()
            Result.success(ver.ifBlank { "Root 已授权" })
        } else {
            granted = false
            versionInfo = ""
            prefs.edit().putBoolean(PREF_ROOT_GRANTED, false).apply()
            onStateChanged()
            val detail = if (combined.isNotBlank()) "（$combined）" else ""
            Result.failure(
                IllegalStateException(
                    "Root 授权未通过：请在 Magisk 弹窗允许，或在 KernelSU / APatch 管理器中为「吐司主题助手」授予超级用户权限$detail",
                ),
            )
        }
    }

    suspend fun trySilentRestore() {
        if (!prefs.getBoolean(PREF_ROOT_GRANTED, false)) return
        requestAccess(timeoutMs = 3_000L)
    }

    fun disconnect() {
        granted = false
        versionInfo = ""
        prefs.edit().putBoolean(PREF_ROOT_GRANTED, false).apply()
        onStateChanged()
    }

    override suspend fun exec(command: String, timeoutMs: Long): ShellResult = withContext(Dispatchers.IO) {
        if (!granted) {
            return@withContext ShellResult(-1, "", "Root 尚未授权")
        }
        val suBin = findSuBinary() ?: "su"
        runProcess(listOf(suBin, "-c", "sh"), stdinText = "$command\nexit\n", timeoutMs = timeoutMs)
    }

    override suspend fun pushFile(localFile: File, remotePath: String): ShellResult = withContext(Dispatchers.IO) {
        if (!localFile.exists() || !localFile.isFile || isSymlinkPath(localFile)) {
            return@withContext ShellResult(1, "", "待写入文件不存在或为符号链接：${localFile.name}")
        }
        val parentDir = remotePath.substringBeforeLast('/', "")
        val tmpPath = "$remotePath.__toast_${ShellEscaping.randomToken()}__.tmp"
        val src = ShellEscaping.singleQuote(localFile.absolutePath)
        val tmp = ShellEscaping.singleQuote(tmpPath)
        val dst = ShellEscaping.singleQuote(remotePath)
        // Preserve original file owner & mode (default 0644 so BBKTheme can read without world-write).
        val guardAndCopy =
            "if [ -L $dst ]; then echo '目标为符号链接，已拒绝写入' >&2; exit 1; fi && " +
                "if [ -e $tmp ] || [ -L $tmp ]; then echo '临时文件冲突，已中止写入' >&2; exit 1; fi && " +
                "cp -f $src $tmp"
        val preserveMeta =
            "__mode=644; " +
                "if [ -f $dst ]; then " +
                "__ug=\$(stat -c %u:%g $dst 2>/dev/null || true); " +
                "[ -n \"\$__ug\" ] && chown \"\$__ug\" $tmp 2>/dev/null || true; " +
                "__m=\$(stat -c %a $dst 2>/dev/null || true); " +
                "case \"\$__m\" in [0-7][0-7][0-7]|[0-7][0-7][0-7][0-7]) __mode=\"\$__m\" ;; esac; " +
                "fi && " +
                "chmod \"\$__mode\" $tmp && (restorecon $tmp >/dev/null 2>&1 || true) && mv -f $tmp $dst"
        val writeSeq = if (parentDir.isNotEmpty()) {
            "mkdir -p ${ShellEscaping.singleQuote(parentDir)} && $guardAndCopy && $preserveMeta"
        } else {
            "$guardAndCopy && $preserveMeta"
        }
        val cmd = "($writeSeq) || { __rc=${'$'}?; rm -f $tmp; exit ${'$'}__rc; }"
        val res = exec(cmd, timeoutMs = 120_000L)
        if (res.ok) ShellResult(0, "OK", "") else ShellResult(res.exitCode, res.stdout, res.bestMessage("Root 写入失败"))
    }

    override suspend fun pullFile(remotePath: String, localFile: File): ShellResult = withContext(Dispatchers.IO) {
        val parent = localFile.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            return@withContext ShellResult(1, "", "无法创建本地目录：${parent.absolutePath}")
        }
        val tmpFile = File(parent ?: File("."), "${localFile.name}.__pull_${ShellEscaping.randomToken()}__.tmp")
        tmpFile.delete()
        val uid = Process.myUid()
        val src = ShellEscaping.singleQuote(remotePath)
        val tmp = ShellEscaping.singleQuote(tmpFile.absolutePath)
        var moved = false
        try {
            val cmd = "if [ -L $src ]; then echo '远端文件为符号链接，已拒绝读取' >&2; exit 1; fi && " +
                "if [ -e $tmp ] || [ -L $tmp ]; then exit 1; fi && " +
                "cp -f $src $tmp && chown $uid:$uid $tmp && chmod 600 $tmp"
            val res = exec(cmd, timeoutMs = 120_000L)
            if (!res.ok || !tmpFile.exists() || isSymlinkPath(tmpFile)) {
                return@withContext ShellResult(
                    if (res.ok) 1 else res.exitCode,
                    res.stdout,
                    res.bestMessage("Root 读取失败"),
                )
            }
            if (!tmpFile.renameTo(localFile)) {
                return@withContext ShellResult(1, "", "无法原子替换本地文件：${localFile.name}")
            }
            moved = true
            ShellResult(0, "OK", "")
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ShellResult(1, "", "Root 读取失败：${t.message ?: t.javaClass.simpleName}")
        } finally {
            if (!moved) {
                tmpFile.delete()
                runCatching {
                    if (tmpFile.exists()) {
                        exec("rm -f $tmp", timeoutMs = 5_000L)
                    }
                }
            }
        }
    }

    private fun runProcess(
        args: List<String>,
        stdinText: String?,
        timeoutMs: Long,
    ): ShellResult {
        var process: java.lang.Process? = null
        return try {
            val proc = ProcessBuilder(args).start()
            process = proc
            val stdoutBuf = BoundedOutputAccumulator(MAX_DIRECT_SHELL_OUTPUT_CHARS)
            val stderrBuf = BoundedOutputAccumulator(MAX_DIRECT_SHELL_OUTPUT_CHARS)
            val outThread = Thread({
                runCatching {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        readIntoBoundedAccumulator(reader, stdoutBuf)
                    }
                }
            }, "toast-root-stdout").apply { isDaemon = true; start() }
            val errThread = Thread({
                runCatching {
                    proc.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        readIntoBoundedAccumulator(reader, stderrBuf)
                    }
                }
            }, "toast-root-stderr").apply { isDaemon = true; start() }

            val stdinThread = if (stdinText != null) {
                Thread({
                    runCatching {
                        proc.outputStream.use { out ->
                            out.write(stdinText.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }
                }, "toast-root-stdin").apply { isDaemon = true; start() }
            } else {
                runCatching { proc.outputStream.close() }
                null
            }

            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                runCatching { proc.outputStream.close() }
                runCatching { proc.inputStream.close() }
                runCatching { proc.errorStream.close() }
                tryKillProcessTree(proc)
                stdinThread?.interrupt()
                stdinThread?.join(500)
                outThread.join(1_000)
                errThread.join(1_000)
                return ShellResult(-1, stdoutBuf.build(), "Root 命令执行超时（超过 ${timeoutMs / 1000} 秒）")
            }
            stdinThread?.join(1_000)
            outThread.join(2_000)
            errThread.join(2_000)
            ShellResult(proc.exitValue(), stdoutBuf.build(), stderrBuf.build())
        } catch (t: Throwable) {
            process?.let { tryKillProcessTree(it) }
            ShellResult(-1, "", truncateShellOutput(t.message ?: t.javaClass.simpleName))
        }
    }
}
