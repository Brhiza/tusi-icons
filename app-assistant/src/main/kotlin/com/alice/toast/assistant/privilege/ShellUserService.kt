package com.alice.toast.assistant.privilege

import android.system.Os
import android.system.OsConstants
import com.alice.toast.assistant.IShellService
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.Reader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

internal const val MAX_SHELL_OUTPUT_CHARS = 64 * 1024
internal const val MAX_DIRECT_SHELL_OUTPUT_CHARS = 256 * 1024
internal const val TRUNCATED_OUTPUT_SUFFIX = "\n...[输出已截断]"

internal fun truncateShellOutput(
    text: String,
    maxChars: Int = MAX_SHELL_OUTPUT_CHARS,
): String {
    if (text.length <= maxChars) return text
    return text.substring(0, maxChars) + TRUNCATED_OUTPUT_SUFFIX
}

internal class BoundedOutputAccumulator(
    private val maxChars: Int = MAX_SHELL_OUTPUT_CHARS,
    private val sharedRemainingChars: AtomicInteger? = null,
) {
    private val sb = StringBuilder(minOf(maxChars, 4096))
    private var truncated = false

    @Synchronized
    fun append(chars: CharArray, length: Int) {
        if (truncated || length <= 0) return
        val localRemaining = maxChars - sb.length
        if (localRemaining <= 0) {
            truncated = true
            return
        }
        val wanted = minOf(localRemaining, length)
        val allowed = if (sharedRemainingChars != null) {
            reserveShared(sharedRemainingChars, wanted)
        } else {
            wanted
        }
        if (allowed > 0) {
            sb.append(chars, 0, allowed)
        }
        if (allowed < length) {
            truncated = true
        }
    }

    private fun reserveShared(remaining: AtomicInteger, wanted: Int): Int {
        while (true) {
            val cur = remaining.get()
            if (cur <= 0) return 0
            val take = minOf(cur, wanted)
            if (remaining.compareAndSet(cur, cur - take)) return take
        }
    }

    @Synchronized
    fun build(): String {
        return if (truncated) sb.toString() + TRUNCATED_OUTPUT_SUFFIX else sb.toString()
    }
}

internal fun readIntoBoundedAccumulator(reader: Reader, target: BoundedOutputAccumulator) {
    val buf = CharArray(4096)
    while (true) {
        val n = reader.read(buf)
        if (n < 0) break
        // Keep draining after truncation so noisy child processes cannot block on a full pipe.
        if (n > 0) target.append(buf, n)
    }
}

internal fun tryKillProcessTree(process: Process) {
    runCatching {
        val pidField = process.javaClass.getDeclaredField("pid").apply { isAccessible = true }
        val rootPid = pidField.getInt(process)
        if (rootPid > 0) {
            val descendants = collectDescendantPids(rootPid)
            for (childPid in descendants.asReversed()) {
                runCatching { Os.kill(childPid, OsConstants.SIGKILL) }
            }
        }
    }
    runCatching { process.destroyForcibly() }
}

private fun collectDescendantPids(rootPid: Int): List<Int> {
    val procDir = File("/proc")
    val entries = procDir.listFiles() ?: return emptyList()
    val childrenByParent = HashMap<Int, MutableList<Int>>()
    for (entry in entries) {
        val pid = entry.name.toIntOrNull() ?: continue
        val statText = runCatching { File(entry, "stat").readText(Charsets.US_ASCII) }.getOrNull() ?: continue
        val closeParen = statText.lastIndexOf(')')
        if (closeParen < 0 || closeParen + 2 >= statText.length) continue
        val fields = statText.substring(closeParen + 2).trimStart().split(' ')
        val ppid = fields.getOrNull(1)?.toIntOrNull() ?: continue
        childrenByParent.getOrPut(ppid) { ArrayList() }.add(pid)
    }
    val ordered = ArrayList<Int>()
    val queue = ArrayDeque<Int>()
    queue.add(rootPid)
    val visited = HashSet<Int>().apply { add(rootPid) }
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        val kids = childrenByParent[cur] ?: continue
        for (kid in kids) {
            if (visited.add(kid)) {
                ordered.add(kid)
                queue.add(kid)
            }
        }
    }
    return ordered
}

internal fun isSymlinkPath(file: File): Boolean {
    return try {
        val st = Os.lstat(file.path)
        OsConstants.S_ISLNK(st.st_mode)
    } catch (_: Throwable) {
        try {
            java.nio.file.Files.isSymbolicLink(file.toPath())
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * Runs inside Shizuku's shell (UID 2000) process via Binder UserService.
 * Uses only standard Java ProcessBuilder and file streams; never calls private Shizuku APIs.
 */
class ShellUserService : IShellService.Stub() {
    override fun destroy() {
        exitProcess(0)
    }

    override fun exec(command: String): Array<String> = execWithTimeout(command, DEFAULT_TIMEOUT_MS)

    override fun execWithTimeout(command: String, timeoutMs: Long): Array<String> {
        val effectiveTimeoutMs = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)
        return try {
            val process = ProcessBuilder("sh", "-c", command).start()
            // Close stdin immediately so commands expecting input get EOF instead of hanging until timeout.
            runCatching { process.outputStream.close() }
            // Share a single 64K-char budget across stdout and stderr to stay well under Binder's 1 MB limit.
            val sharedBudget = AtomicInteger(MAX_SHELL_OUTPUT_CHARS)
            val stdoutBuf = BoundedOutputAccumulator(MAX_SHELL_OUTPUT_CHARS, sharedBudget)
            val stderrBuf = BoundedOutputAccumulator(MAX_SHELL_OUTPUT_CHARS, sharedBudget)
            val outThread = Thread {
                runCatching {
                    process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        readIntoBoundedAccumulator(reader, stdoutBuf)
                    }
                }
            }.apply { isDaemon = true; start() }
            val errThread = Thread {
                runCatching {
                    process.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        readIntoBoundedAccumulator(reader, stderrBuf)
                    }
                }
            }.apply { isDaemon = true; start() }

            val finished = process.waitFor(effectiveTimeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                runCatching { process.inputStream.close() }
                runCatching { process.errorStream.close() }
                tryKillProcessTree(process)
                outThread.join(1_000)
                errThread.join(1_000)
                return arrayOf("-1", stdoutBuf.build(), "命令执行超时（超过 ${effectiveTimeoutMs / 1000} 秒）")
            }
            outThread.join(2_000)
            errThread.join(2_000)
            arrayOf(process.exitValue().toString(), stdoutBuf.build(), stderrBuf.build())
        } catch (t: Throwable) {
            arrayOf("-1", "", truncateShellOutput(t.message ?: t.javaClass.simpleName))
        }
    }

    override fun copyFile(srcPath: String, dstPath: String): Array<String> {
        if (srcPath.isBlank() || dstPath.isBlank() || srcPath.contains('\u0000') || dstPath.contains('\u0000')) {
            return arrayOf("1", "文件路径无效")
        }
        val src = File(srcPath)
        if (!src.exists() || !src.isFile || isSymlinkPath(src)) {
            return arrayOf("1", "源文件不存在或为符号链接：$srcPath")
        }
        val dst = File(dstPath)
        if (isSymlinkPath(dst)) {
            return arrayOf("1", "目标路径为符号链接，已拒绝写入：$dstPath")
        }
        val parent = dst.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            return arrayOf("1", "无法创建目标目录：${parent.absolutePath}")
        }
        val origStat = runCatching {
            val st = Os.lstat(dst.absolutePath)
            if (OsConstants.S_ISREG(st.st_mode)) st else null
        }.getOrNull()
        val targetMode = origStat?.let { st ->
            val mode = st.st_mode and 0x1FF
            if (mode == 0) DEFAULT_FILE_MODE else mode
        } ?: DEFAULT_FILE_MODE

        val target = if (parent != null) {
            File(parent, "${dst.name}.__toast_${ShellEscaping.randomToken()}__.tmp")
        } else {
            return arrayOf("1", "目标目录无效：$dstPath")
        }
        var moved = false
        return try {
            if (!target.createNewFile()) {
                return arrayOf("1", "无法创建唯一临时文件：${target.name}")
            }
            if (isSymlinkPath(target)) {
                return arrayOf("1", "临时文件为符号链接，已中止写入")
            }
            runCatching { Os.chmod(target.absolutePath, TEMP_FILE_MODE) }
            FileInputStream(src).use { input ->
                FileOutputStream(target, false).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            if (target.length() != src.length()) {
                return arrayOf("1", "文件复制后大小不一致（源 ${src.length()}，目标 ${target.length()}）")
            }
            if (origStat != null) {
                runCatching { Os.chown(target.absolutePath, origStat.st_uid, origStat.st_gid) }
            }
            // Preserve original file mode (default 0644 for BBKTheme readability without world-write).
            val chmodOk = runCatching { Os.chmod(target.absolutePath, targetMode) }.isSuccess
            if (!chmodOk && !target.setReadable(true, false)) {
                return arrayOf("1", "设置临时文件权限失败：${target.name}")
            }
            if (!target.renameTo(dst)) {
                return arrayOf("1", "无法原子替换目标文件：${dst.absolutePath}（已保留原文件）")
            }
            moved = true
            arrayOf("0", "OK")
        } catch (t: Throwable) {
            arrayOf("1", t.message ?: t.javaClass.simpleName)
        } finally {
            if (!moved) {
                target.delete()
            }
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 60_000L
        private const val MIN_TIMEOUT_MS = 1_000L
        private const val MAX_TIMEOUT_MS = 300_000L
        private const val TEMP_FILE_MODE = 0x180 // 0600
        private const val DEFAULT_FILE_MODE = 0x1A4 // 0644
    }
}
