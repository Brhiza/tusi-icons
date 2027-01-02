package com.alice.toast.assistant.vivo

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.Settings
import com.alice.toast.assistant.itz.CloneBadgeMode
import com.alice.toast.assistant.itz.ItzInspector
import com.alice.toast.assistant.itz.ItzMergeOptions
import com.alice.toast.assistant.itz.ItzMergeReport
import com.alice.toast.assistant.itz.ItzMerger
import com.alice.toast.assistant.itz.ItzModule
import com.alice.toast.assistant.privilege.PrivilegeManager
import com.alice.toast.assistant.privilege.ShellEscaping
import com.alice.toast.assistant.privilege.ShellExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

data class DeployResult(
    val ok: Boolean,
    val remotePath: String,
    val writtenBytes: Long,
    val backupCreated: Boolean,
    val message: String,
)

class VivoInstaller(
    private val context: Context,
    private val privilegeManager: PrivilegeManager,
    private val repository: VivoThemeRepository,
) {
    private val pathMutexes = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(remotePath: String): Mutex =
        pathMutexes.computeIfAbsent(remotePath) { Mutex() }

    private fun currentUserId(): Int = runCatching { Process.myUid() / 100_000 }.getOrDefault(0)

    suspend fun deployItz(
        themeFile: File,
        rawTargetName: String,
        targetDir: String = VivoPaths.BBKCORE_DWD_THEME_DIR,
        mergeOptions: ItzMergeOptions = ItzMergeOptions(),
        onProgress: (String) -> Unit = {},
    ): DeployResult = withContext(Dispatchers.IO) {
        val targetName = VivoPaths.sanitizeItzFileName(rawTargetName)
        val cleanDir = VivoPaths.validateAllowedDwdDir(targetDir, currentUserId())
            ?: return@withContext DeployResult(
                ok = false,
                remotePath = "",
                writtenBytes = 0L,
                backupCreated = false,
                message = "目标目录不在允许的 vivo 主题目录白名单内，已拒绝写入",
            )
        if (!isValidDwdItzFileName(targetName)) {
            return@withContext DeployResult(
                ok = false,
                remotePath = "$cleanDir/$targetName",
                writtenBytes = 0L,
                backupCreated = false,
                message = "目标文件名无效，已拒绝写入",
            )
        }
        val remotePath = "$cleanDir/$targetName"
        val validated = VivoPaths.validateAllowedDwdRemotePath(remotePath, currentUserId())
            ?: return@withContext DeployResult(
                ok = false,
                remotePath = remotePath,
                writtenBytes = 0L,
                backupCreated = false,
                message = "目标路径未通过白名单校验，已拒绝写入",
            )
        val safeRemotePath = "${validated.first}/${validated.second}"

        mutexFor(safeRemotePath).withLock {
            deployItzLocked(
                themeFile = themeFile,
                targetName = validated.second,
                cleanDir = validated.first,
                remotePath = safeRemotePath,
                mergeOptions = mergeOptions,
                onProgress = onProgress,
            )
        }
    }

    private suspend fun deployItzLocked(
        themeFile: File,
        targetName: String,
        cleanDir: String,
        remotePath: String,
        mergeOptions: ItzMergeOptions,
        onProgress: (String) -> Unit,
    ): DeployResult {
        val executor = privilegeManager.activeExecutor()
            ?: return DeployResult(
                ok = false,
                remotePath = remotePath,
                writtenBytes = 0L,
                backupCreated = false,
                message = "请先在「授权」页连接 Shizuku、Root 或无线调试",
            )

        onProgress("正在校验主题包…")
        val report = ItzInspector.inspect(themeFile)
        if (report.hasFatalError) {
            return DeployResult(
                ok = false,
                remotePath = remotePath,
                writtenBytes = 0L,
                backupCreated = false,
                message = report.issues.firstOrNull()?.message ?: "主题包校验未通过",
            )
        }

        val quotedDir = ShellEscaping.singleQuote(cleanDir)
        executor.exec("mkdir -p $quotedDir")

        val quotedRemote = ShellEscaping.singleQuote(remotePath)
        val existingProbe = executor.exec(
            "if [ -L $quotedRemote ]; then echo __SYMLINK__; " +
                "elif [ -f $quotedRemote ]; then " +
                "__sz=\$(wc -c < $quotedRemote 2>/dev/null || echo -1); " +
                "__md=\$(stat -c %a $quotedRemote 2>/dev/null || echo 644); " +
                "echo \"__META__|\$__sz|\$__md\"; " +
                "else echo __MISSING__; fi",
        )
        if (!existingProbe.ok) {
            return DeployResult(
                ok = false,
                remotePath = remotePath,
                writtenBytes = 0L,
                backupCreated = false,
                message = "检查目标文件失败：${existingProbe.bestMessage()}",
            )
        }
        val probeMeta = parseRemoteMetaProbe(existingProbe.stdout)
        if (probeMeta.isSymlink) {
            return DeployResult(
                ok = false,
                remotePath = remotePath,
                writtenBytes = 0L,
                backupCreated = false,
                message = "目标路径为符号链接，已拒绝写入",
            )
        }
        if (!probeMeta.exists) {
            return DeployResult(
                ok = false,
                remotePath = remotePath,
                writtenBytes = 0L,
                backupCreated = false,
                message = "未找到占位文件 $targetName：请先在 i主题下载免费主题（勿应用）后刷新重试",
            )
        }
        val remoteCurrentBytes = probeMeta.sizeBytes
        val originalMode = probeMeta.modeOctal

        var installedListMissing = false
        val effectiveOptions = if (mergeOptions.applyIcons && mergeOptions.installedPackages == null) {
            onProgress("正在扫描本机已装应用…")
            val installed = queryInstalledPackages(executor)
            if (installed == null) {
                installedListMissing = true
                mergeOptions
            } else {
                mergeOptions.copy(installedPackages = installed)
            }
        } else {
            mergeOptions
        }

        var mergedTemp: File? = null
        var pendingBackupFile: File? = null
        var pendingNewRecord: BackupRecord? = null
        var backupCommitted = false
        var backupCreated = false
        var pushAttempted = false
        var verifySucceeded = false
        var baseForRollback: File? = null
        try {
            // Retain the first original snapshot for each remotePath, refreshing only after merge & compliance pass.
            val existingRecord = repository.findBackupForRemotePath(remotePath)
            val existingBackupFile = existingRecord?.let { repository.resolveBackupFile(it) }
            val deployedShaLower = existingRecord?.lastDeployedSha256?.trim()?.lowercase().orEmpty()
            val remoteCurrentSha256 = if (
                existingBackupFile != null &&
                !existingRecord.backupFileName.isNullOrBlank() &&
                deployedShaLower.isNotEmpty() &&
                (remoteCurrentBytes == existingRecord.lastDeployedBytes || remoteCurrentBytes == existingRecord.originalBytes)
            ) {
                probeRemoteSha256(executor, quotedRemote)
            } else {
                null
            }
            val originalContentMismatch = existingBackupFile != null &&
                remoteCurrentSha256 != null &&
                deployedShaLower.isNotEmpty() &&
                remoteCurrentBytes == existingRecord.originalBytes &&
                remoteCurrentBytes != existingRecord.lastDeployedBytes &&
                remoteCurrentSha256 != deployedShaLower &&
                remoteCurrentSha256 != computeFileSha256(existingBackupFile)
            val needsFreshSnapshot = existingBackupFile == null ||
                originalContentMismatch ||
                shouldRefreshBackupSnapshot(existingRecord, remoteCurrentBytes, remoteCurrentSha256)
            var originalBackupFile = existingBackupFile
            if (needsFreshSnapshot) {
                onProgress(if (existingRecord != null) "检测到占位更新，正在重新备份…" else "正在备份原始占位…")
                val backupId = UUID.randomUUID().toString().replace("-", "")
                val backupName = "${backupId}_orig.itz"
                val backupFile = File(repository.backupsDir, backupName)
                val pull = executor.pullFile(remotePath, backupFile)
                if (!pull.ok) {
                    backupFile.delete()
                    return DeployResult(
                        ok = false,
                        remotePath = remotePath,
                        writtenBytes = 0L,
                        backupCreated = false,
                        message = "原始文件备份失败，已中止写入：${pull.bestMessage()}",
                    )
                }
                if (!isValidBackupZip(backupFile)) {
                    backupFile.delete()
                    return DeployResult(
                        ok = false,
                        remotePath = remotePath,
                        writtenBytes = 0L,
                        backupCreated = false,
                        message = "原始占位备份不完整或已损坏，已中止写入",
                    )
                }
                pendingBackupFile = backupFile
                pendingNewRecord = BackupRecord(
                    id = backupId,
                    remotePath = remotePath,
                    targetFileName = targetName,
                    backupFileName = backupName,
                    existedBefore = true,
                    createdAtMs = System.currentTimeMillis(),
                    originalBytes = backupFile.length(),
                )
                originalBackupFile = backupFile
            }

            val base = originalBackupFile
                ?: return DeployResult(
                    ok = false,
                    remotePath = remotePath,
                    writtenBytes = 0L,
                    backupCreated = false,
                    message = "缺少原始占位快照，无法替换，请先还原或重新下载占位",
                )
            baseForRollback = base

            onProgress("正在合成主题包…")
            val tmp = File(context.cacheDir, "merged_${UUID.randomUUID().toString().replace("-", "")}.itz")
            mergedTemp = tmp
            val mr = ItzMerger.merge(
                sourceItz = themeFile,
                baseTemplate = base,
                outputFile = tmp,
                options = effectiveOptions,
            )
            onProgress("正在复核 BBKTheme 兼容性…")
            val complianceError = ItzMerger.verifyBBKThemeCompliance(tmp, base)
            if (complianceError != null) {
                return DeployResult(
                    ok = false,
                    remotePath = remotePath,
                    writtenBytes = 0L,
                    backupCreated = false,
                    message = "合成校验未通过（已中止写入以防主题丢失）：$complianceError",
                )
            }
            val localSize = tmp.length()
            val localSha256 = computeFileSha256(tmp)

            // Commit the new backup snapshot only after merge and compliance checks succeed,
            // so a failed build never discards the user's previous official placeholder backup.
            if (pendingNewRecord != null) {
                if (existingRecord != null) {
                    repository.replaceBackupRecord(existingRecord, pendingNewRecord)
                } else {
                    repository.saveBackupRecord(pendingNewRecord)
                }
                backupCommitted = true
                backupCreated = true
            }

            onProgress("正在写入 $targetName…")
            pushAttempted = true
            val push = executor.pushFile(tmp, remotePath)
            if (!push.ok) {
                val rollbackOk = rollbackOriginal(executor, base, remotePath, quotedRemote, originalMode)
                val rollbackHint = if (rollbackOk) {
                    "（已自动还原原始占位）"
                } else {
                    "（自动还原失败，请前往「原始备份与还原」手动还原）"
                }
                return DeployResult(
                    ok = false,
                    remotePath = remotePath,
                    writtenBytes = 0L,
                    backupCreated = backupCreated,
                    message = "写入失败：${push.bestMessage()}。请确认当前授权通道可写 .dwd 目录$rollbackHint",
                )
            }
            val permRes = ensureRemotePermissions(executor, quotedRemote, originalMode)
            if (!permRes.ok) {
                val rollbackOk = rollbackOriginal(executor, base, remotePath, quotedRemote, originalMode)
                val rollbackHint = if (rollbackOk) {
                    "（已自动还原原始占位）"
                } else {
                    "（自动还原失败，请前往「原始备份与还原」手动还原）"
                }
                return DeployResult(
                    ok = false,
                    remotePath = remotePath,
                    writtenBytes = 0L,
                    backupCreated = backupCreated,
                    message = "设置文件权限失败：${permRes.bestMessage()}$rollbackHint",
                )
            }

            onProgress("正在校验写入完整性…")
            val verify = verifyRemoteFile(executor, remotePath, quotedRemote, localSize, localSha256)
            if (!verify.ok) {
                val rollbackOk = rollbackOriginal(executor, base, remotePath, quotedRemote, originalMode)
                val rollbackHint = if (rollbackOk) {
                    "（已自动还原原始占位）"
                } else {
                    "（自动还原失败，请前往「原始备份与还原」手动还原）"
                }
                return DeployResult(
                    ok = false,
                    remotePath = remotePath,
                    writtenBytes = verify.remoteBytes,
                    backupCreated = backupCreated,
                    message = if (verify.errorMessage != null) {
                        "写入后校验失败：${verify.errorMessage}$rollbackHint"
                    } else {
                        "写入校验不一致（${verify.mismatchDetail}）$rollbackHint"
                    },
                )
            }
            verifySucceeded = true

            repository.updateBackupDeployment(
                remotePath = remotePath,
                deployedBytes = localSize,
                deployedTitle = report.displayTitle,
                deployedAtMs = System.currentTimeMillis(),
                deployedSha256 = localSha256,
            )
            refreshIThemeCache(executor)

            return DeployResult(
                ok = true,
                remotePath = remotePath,
                writtenBytes = localSize,
                backupCreated = backupCreated,
                message = buildString {
                    append("已替换 $targetName（${VivoPaths.formatBytes(localSize)}）")
                    val totalIcons = mr.includedIconCount + mr.skippedIconCount
                    if (mr.skippedIconCount > 0 && totalIcons > 0) {
                        append(" · 本机图标 ${mr.includedIconCount}/$totalIcons 枚")
                    } else if (mr.includedIconCount > 0) {
                        append(" · 图标 ${mr.includedIconCount} 枚")
                    }
                    if (mr.includedDynamicCount > 0) {
                        append(" · 含动态图标 ${mr.includedDynamicCount} 项")
                    } else if (mr.skippedDynamicCount > 0) {
                        append(" · 已跳过动态图标 ${mr.skippedDynamicCount} 项")
                    }
                    val extraModules = mr.appliedModules.filter { it != ItzModule.ICONS }
                    if (extraModules.isNotEmpty()) {
                        append(" · ${extraModules.joinToString("/") { it.label }}")
                    }
                    if (mergeOptions.applyIcons && mergeOptions.cloneBadgeMode != CloneBadgeMode.FOLLOW_THEME) {
                        append(" · 分身角标：${mergeOptions.cloneBadgeMode.label}")
                    }
                    if (installedListMissing) {
                        append(" · 未读到应用列表，已保留全量图标")
                    }
                    if (backupCreated) append(" · 已留备份")
                    if (verify.usedReadBackFallback) append(" · 已回读校验")
                    append("。如当前正应用该占位主题，请先在 i主题切回经典再重新应用")
                },
            )
        } catch (e: CancellationException) {
            val rollbackBase = baseForRollback
            if (pushAttempted && !verifySucceeded && rollbackBase != null) {
                withContext(NonCancellable) {
                    rollbackOriginal(executor, rollbackBase, remotePath, quotedRemote, originalMode)
                }
            }
            throw e
        } catch (t: Throwable) {
            return DeployResult(
                ok = false,
                remotePath = remotePath,
                writtenBytes = 0L,
                backupCreated = backupCreated,
                message = "部署失败：${t.message ?: t.javaClass.simpleName}",
            )
        } finally {
            mergedTemp?.delete()
            if (!backupCommitted) {
                pendingBackupFile?.delete()
            }
        }
    }

    suspend fun restoreBackup(record: BackupRecord): Result<String> = withContext(Dispatchers.IO) {
        val validated = VivoPaths.validateAllowedDwdRemotePath(record.remotePath, currentUserId())
            ?: return@withContext Result.failure(IllegalStateException("备份记录的目标路径不在允许的 vivo 主题目录白名单内，已拒绝还原"))
        val safeRemotePath = "${validated.first}/${validated.second}"

        mutexFor(safeRemotePath).withLock {
            val executor = privilegeManager.activeExecutor()
                ?: return@withLock Result.failure(IllegalStateException("请先在「授权」页连接 Shizuku、Root 或无线调试"))
            val quotedRemote = ShellEscaping.singleQuote(safeRemotePath)
            if (!record.existedBefore) {
                val rm = executor.exec(
                    "if [ -L $quotedRemote ]; then echo '目标为符号链接，已拒绝删除' >&2; exit 1; fi; rm -f $quotedRemote",
                )
                return@withLock if (rm.ok) {
                    repository.removeBackupRecord(record)
                    Result.success("已移除助手新建的文件：${record.targetFileName}")
                } else {
                    Result.failure(IllegalStateException("移除失败：${rm.bestMessage()}"))
                }
            }
            val backupFile = repository.resolveBackupFile(record)
                ?: return@withLock Result.failure(IllegalStateException("本地备份文件已丢失：${record.backupFileName}"))
            val modeProbe = executor.exec(
                "if [ -L $quotedRemote ]; then echo __SYMLINK__; " +
                    "elif [ -f $quotedRemote ]; then echo \"__MODE__|\$(stat -c %a $quotedRemote 2>/dev/null || echo 644)\"; " +
                    "else echo __MODE__|644; fi",
            )
            if (!modeProbe.ok || modeProbe.stdout.trim() == "__SYMLINK__") {
                return@withLock Result.failure(
                    IllegalStateException(
                        if (modeProbe.stdout.trim() == "__SYMLINK__") "目标路径为符号链接，已拒绝还原"
                        else "检查目标文件失败：${modeProbe.bestMessage()}",
                    ),
                )
            }
            val restoreMode = parseValidOctalMode(modeProbe.stdout.trim().removePrefix("__MODE__|"))
            val expectedSize = backupFile.length()
            val expectedSha256 = computeFileSha256(backupFile)
            val push = executor.pushFile(backupFile, safeRemotePath)
            if (!push.ok) {
                return@withLock Result.failure(IllegalStateException("还原失败：${push.bestMessage()}"))
            }
            val permRes = ensureRemotePermissions(executor, quotedRemote, restoreMode)
            if (!permRes.ok) {
                return@withLock Result.failure(IllegalStateException("还原后设置文件权限失败：${permRes.bestMessage()}"))
            }
            val verify = verifyRemoteFile(executor, safeRemotePath, quotedRemote, expectedSize, expectedSha256)
            if (!verify.ok) {
                return@withLock Result.failure(
                    IllegalStateException(
                        if (verify.errorMessage != null) {
                            "还原后校验失败：${verify.errorMessage}"
                        } else {
                            "还原校验不一致（${verify.mismatchDetail}）"
                        },
                    ),
                )
            }
            repository.removeBackupRecord(record)
            refreshIThemeCache(executor)
            Result.success("已还原原始文件：${record.targetFileName}")
        }
    }

    private suspend fun ensureRemotePermissions(
        executor: ShellExecutor,
        quotedRemote: String,
        modeOctal: String,
    ): com.alice.toast.assistant.privilege.ShellResult {
        val safeMode = parseValidOctalMode(modeOctal)
        return executor.exec(
            "if [ -L $quotedRemote ]; then echo '目标为符号链接，已拒绝修改权限' >&2; exit 1; fi && " +
                "chmod $safeMode $quotedRemote && (restorecon $quotedRemote >/dev/null 2>&1 || true)",
        )
    }

    private suspend fun refreshIThemeCache(executor: ShellExecutor) {
        try {
            executor.exec("am force-stop ${VivoPaths.ITHEME_PACKAGE}")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Non-fatal cache refresh.
        }
    }

    private suspend fun rollbackOriginal(
        executor: ShellExecutor,
        backupFile: File,
        remotePath: String,
        quotedRemote: String,
        modeOctal: String,
    ): Boolean {
        if (!backupFile.exists() || !backupFile.isFile) return false
        val expectedSize = backupFile.length()
        val expectedSha256 = computeFileSha256(backupFile)
        val push = executor.pushFile(backupFile, remotePath)
        if (!push.ok) return false
        val permRes = ensureRemotePermissions(executor, quotedRemote, modeOctal)
        if (!permRes.ok) return false
        return verifyRemoteFile(executor, remotePath, quotedRemote, expectedSize, expectedSha256).ok
    }

    private suspend fun probeRemoteSha256(executor: ShellExecutor, quotedRemote: String): String? {
        val cmd = """
            if command -v sha256sum >/dev/null 2>&1; then
              __sha=${'$'}(sha256sum $quotedRemote 2>/dev/null)
              [ -n "${'$'}__sha" ] && echo "__SHA__|${'$'}__sha"
            fi
        """.trimIndent()
        val res = try {
            executor.exec(cmd)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        if (!res.ok) return null
        return parseRemoteDigestOutput(res.stdout).sha256
    }

    private suspend fun verifyRemoteFile(
        executor: ShellExecutor,
        remotePath: String,
        quotedRemote: String,
        expectedBytes: Long,
        expectedSha256: String,
    ): VerifyOutcome {
        val res = executor.exec(buildRemoteVerifyCommand(quotedRemote))
        if (!res.ok) {
            return VerifyOutcome(ok = false, remoteBytes = -1L, errorMessage = res.bestMessage())
        }
        val digest = parseRemoteDigestOutput(res.stdout)
        if (!digest.exists || digest.sizeBytes != expectedBytes) {
            return VerifyOutcome(
                ok = false,
                remoteBytes = digest.sizeBytes,
                mismatchDetail = "本地 $expectedBytes B，远端 ${digest.sizeBytes} B",
            )
        }
        val expectedHex = expectedSha256.trim().lowercase()
        if (digest.sha256 != null) {
            if (expectedHex.isNotEmpty() && digest.sha256 != expectedHex) {
                return VerifyOutcome(
                    ok = false,
                    remoteBytes = digest.sizeBytes,
                    mismatchDetail = "SHA-256 不一致（预期 ${expectedHex.take(12)}…，远端 ${digest.sha256.take(12)}…）",
                )
            }
            return VerifyOutcome(ok = true, remoteBytes = digest.sizeBytes, usedReadBackFallback = false)
        }
        // When device lacks sha256sum, verify strictly by pulling back and hashing locally instead of trusting size alone.
        val readBackTmp = File(context.cacheDir, "verify_${UUID.randomUUID().toString().replace("-", "")}.itz")
        return try {
            val pull = executor.pullFile(remotePath, readBackTmp)
            if (!pull.ok || !readBackTmp.isFile) {
                return VerifyOutcome(
                    ok = false,
                    remoteBytes = digest.sizeBytes,
                    errorMessage = "系统缺少 sha256sum 且回读校验失败：${pull.bestMessage()}",
                )
            }
            val actualSha = computeFileSha256(readBackTmp)
            if (expectedHex.isNotEmpty() && actualSha != expectedHex) {
                VerifyOutcome(
                    ok = false,
                    remoteBytes = readBackTmp.length(),
                    mismatchDetail = "回读 SHA-256 不一致（预期 ${expectedHex.take(12)}…，远端 ${actualSha.take(12)}…）",
                    usedReadBackFallback = true,
                )
            } else {
                VerifyOutcome(ok = true, remoteBytes = readBackTmp.length(), usedReadBackFallback = true)
            }
        } finally {
            readBackTmp.delete()
        }
    }

    private data class VerifyOutcome(
        val ok: Boolean,
        val remoteBytes: Long,
        val errorMessage: String? = null,
        val mismatchDetail: String? = null,
        val usedReadBackFallback: Boolean = false,
    )

    private fun isValidBackupZip(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() <= 0L) return false
        return runCatching {
            ZipFile(file).use { zip -> zip.entries().hasMoreElements() }
        }.getOrDefault(false)
    }

    private suspend fun queryInstalledPackages(executor: ShellExecutor): Set<String>? {
        val pmResult = try {
            executor.exec("pm list packages")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return null
        }
        if (!pmResult.ok) return null
        val pmPackages = parsePmListPackages(pmResult.stdout)
        if (pmPackages.size < MIN_VALID_PACKAGE_COUNT) return null
        val packages = LinkedHashSet<String>(pmPackages)
        runCatching {
            context.packageManager.getInstalledPackages(0).forEach { info ->
                val name = info.packageName?.trim().orEmpty()
                if (name.isNotEmpty()) packages += name.lowercase()
            }
        }
        return packages
    }

    companion object {
        private const val MIN_VALID_PACKAGE_COUNT = 10
    }

    fun openITheme(): Boolean {
        return runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(VivoPaths.ITHEME_PACKAGE)
                ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openFreeThemeDetail(preset: FreeThemePreset): Boolean {
        val uris = listOf(
            VivoFreeThemes.buildDetailUri(preset.resId, context.packageName),
            VivoFreeThemes.buildLegacyDetailUri(preset.resId, context.packageName),
        )
        for (raw in uris) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).apply {
                setPackage(VivoPaths.ITHEME_PACKAGE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return openIThemeSearch(preset.name)
    }

    fun openIThemeSearch(keyword: String = "免费"): Boolean {
        val searchIntent = Intent("com.vivo.action.theme.list").apply {
            setPackage(VivoPaths.ITHEME_PACKAGE)
            putExtra("resType", 1)
            putExtra("listType", 3)
            putExtra("searchword", keyword)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(searchIntent) }.isSuccess) return true
        return openITheme()
    }

    fun openIThemeLocalThemes(): Boolean {
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse(VivoFreeThemes.buildLocalThemesUri(context.packageName))),
            Intent(Intent.ACTION_VIEW, Uri.parse(VivoFreeThemes.buildDirectLocalThemesUri(context.packageName))),
            Intent("com.vivo.action.theme.Theme").apply {
                putExtra("fromLocal", true)
                putExtra("resType", 1)
            },
            Intent("com.vivo.action.theme.locallist").apply {
                component = ComponentName(VivoPaths.ITHEME_PACKAGE, "com.bbk.theme.ResListActivity")
                putExtra("resType", 1)
            },
            Intent("vivo.intent.action.theme.THEME_FROM_SETTINGS"),
        )
        for (intent in candidates) {
            if (intent.component == null) intent.setPackage(VivoPaths.ITHEME_PACKAGE)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return openITheme()
    }

    fun openApp(packageName: String): Boolean {
        return runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openShizukuApp(): Boolean {
        return openApp("moe.shizuku.privileged.api")
    }

    fun openShizukuAppDetails(): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", "moe.shizuku.privileged.api", null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openDeveloperSettings(): Boolean {
        val candidates = listOf(
            Intent("android.settings.WIFI_DEBUGGING_SETTINGS"),
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return true
            }
        }
        return false
    }
}

private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
private val OCTAL_MODE_REGEX = Regex("^[0-7]{3,4}$")

internal data class RemoteMetaProbe(
    val exists: Boolean,
    val isSymlink: Boolean,
    val sizeBytes: Long,
    val modeOctal: String,
)

internal fun parseValidOctalMode(raw: String, fallback: String = "644"): String {
    val trimmed = raw.trim()
    return if (OCTAL_MODE_REGEX.matches(trimmed)) trimmed else fallback
}

internal fun parseRemoteMetaProbe(stdout: String): RemoteMetaProbe {
    val trimmed = stdout.trim()
    if (trimmed == "__SYMLINK__") {
        return RemoteMetaProbe(exists = false, isSymlink = true, sizeBytes = -1L, modeOctal = "644")
    }
    if (trimmed.isEmpty() || trimmed == "__MISSING__") {
        return RemoteMetaProbe(exists = false, isSymlink = false, sizeBytes = -1L, modeOctal = "644")
    }
    if (trimmed.startsWith("__META__|")) {
        val parts = trimmed.split('|', limit = 3)
        val size = parts.getOrNull(1)?.trim()?.toLongOrNull() ?: -1L
        val mode = parseValidOctalMode(parts.getOrNull(2).orEmpty())
        return RemoteMetaProbe(exists = size >= 0L, isSymlink = false, sizeBytes = size, modeOctal = mode)
    }
    val plainSize = trimmed.toLongOrNull() ?: -1L
    return RemoteMetaProbe(exists = plainSize >= 0L, isSymlink = false, sizeBytes = plainSize, modeOctal = "644")
}

internal data class RemoteFileDigest(
    val exists: Boolean,
    val sizeBytes: Long,
    val sha256: String? = null,
)

internal fun buildRemoteVerifyCommand(quotedRemote: String): String = """
    if [ ! -f $quotedRemote ]; then
      echo "__MISSING__"
    else
      __sz=${'$'}(wc -c < $quotedRemote 2>/dev/null || echo -1)
      echo "__SIZE__|${'$'}__sz"
      if command -v sha256sum >/dev/null 2>&1; then
        __sha=${'$'}(sha256sum $quotedRemote 2>/dev/null)
        [ -n "${'$'}__sha" ] && echo "__SHA__|${'$'}__sha"
      fi
    fi
""".trimIndent()

internal fun parseRemoteDigestOutput(stdout: String): RemoteFileDigest {
    var missing = false
    var sizeBytes = -1L
    var sha256: String? = null
    for (rawLine in stdout.lines()) {
        val line = rawLine.trim()
        when {
            line == "__MISSING__" -> missing = true
            line.startsWith("__SIZE__|") -> {
                sizeBytes = line.removePrefix("__SIZE__|").trim().toLongOrNull() ?: -1L
            }
            line.startsWith("__SHA__|") -> {
                val token = line.removePrefix("__SHA__|").trim()
                    .split(Regex("\\s+"))
                    .firstOrNull()
                    ?.lowercase()
                    ?.removePrefix("*")
                    .orEmpty()
                if (SHA256_HEX_REGEX.matches(token)) {
                    sha256 = token
                }
            }
        }
    }
    if (missing) return RemoteFileDigest(exists = false, sizeBytes = -1L, sha256 = null)
    if (sizeBytes < 0L) {
        val plain = stdout.trim().toLongOrNull()
        if (plain != null) sizeBytes = plain
    }
    return RemoteFileDigest(exists = sizeBytes >= 0L, sizeBytes = sizeBytes, sha256 = sha256)
}

internal fun shouldRefreshBackupSnapshot(
    record: BackupRecord?,
    remoteCurrentBytes: Long,
    remoteCurrentSha256: String? = null,
): Boolean {
    if (record == null || record.backupFileName.isNullOrBlank()) return true
    val remoteSha = remoteCurrentSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    val deployedSha = record.lastDeployedSha256.trim().lowercase().takeIf { it.isNotEmpty() }
    if (remoteSha != null && deployedSha != null) {
        if (remoteSha == deployedSha) return false
        return !(
            remoteCurrentBytes > 0L &&
                remoteCurrentBytes == record.originalBytes &&
                record.originalBytes != record.lastDeployedBytes
            )
    }
    return remoteCurrentBytes > 0L &&
        record.lastDeployedBytes > 0L &&
        remoteCurrentBytes != record.lastDeployedBytes &&
        remoteCurrentBytes != record.originalBytes
}

internal fun parsePmListPackages(stdout: String): Set<String> {
    val result = LinkedHashSet<String>()
    stdout.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("package:") || (it.isNotEmpty() && it.contains('.') && !it.contains(' ')) }
        .map { it.removePrefix("package:").trim() }
        .filter { it.isNotEmpty() && !it.contains(' ') && !it.contains(':') }
        .forEach { result += it.lowercase() }
    return result
}
