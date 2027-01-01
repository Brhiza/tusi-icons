package com.alice.toast

import android.content.Context
import android.net.Uri
import android.os.Bundle
import java.io.File
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal fun ToastAppState.savePendingState(outState: Bundle) {
    pendingExportFormat?.let { outState.putString("pending_export_fmt", it.name) }
    outState.putBoolean("pending_export_dev_only", pendingExportDeviceOnly)
    pendingImportTargetId?.let { outState.putString("pending_import_id", it) }
    pendingImportTargetLabel?.let { outState.putString("pending_import_label", it) }
    pendingFeedbackFile?.takeIf { it.isFile }?.let { outState.putString("pending_feedback_path", it.absolutePath) }
    if (pendingFeedbackRedrawKeys.isNotEmpty()) {
        outState.putStringArrayList("pending_feedback_redraws", ArrayList(pendingFeedbackRedrawKeys))
    }
    pendingInstallApk?.takeIf { it.isFile }?.let { outState.putString("pending_install_apk", it.absolutePath) }
    outState.putBoolean("pending_conflict_uninstall", pendingConflictUninstall)
    outState.putString("workbench_view", workbenchView.name)
    outState.putString("apps_filter", appsFilter.name)
}

internal fun ToastAppState.restorePendingState(inState: Bundle) {
    pendingExportFormat = inState.getString("pending_export_fmt")?.let { name ->
        runCatching { ExportDialog.valueOf(name) }.getOrNull()
    }
    pendingExportDeviceOnly = inState.getBoolean("pending_export_dev_only", false)
    pendingImportTargetId = inState.getString("pending_import_id")
    pendingImportTargetLabel = inState.getString("pending_import_label")
    pendingFeedbackFile = inState.getString("pending_feedback_path")
        ?.let(::File)
        ?.takeIf { it.isFile }
    pendingFeedbackRedrawKeys = inState.getStringArrayList("pending_feedback_redraws")?.toList().orEmpty()
    pendingInstallApk = inState.getString("pending_install_apk")
        ?.let(::File)
        ?.takeIf { it.isFile }
    pendingConflictUninstall = inState.getBoolean("pending_conflict_uninstall", false)
    inState.getString("workbench_view")?.let { name ->
        runCatching { WorkbenchView.valueOf(name) }.getOrNull()?.let { workbenchView = it }
    }
    inState.getString("apps_filter")?.let { name ->
        runCatching { AppsFilter.valueOf(name) }.getOrNull()?.let { appsFilter = it }
    }
}

internal fun ToastAppState.refreshInstalledCustomPack(onChecked: ((CustomPack.InstalledInfo?) -> Unit)? = null) {
    appScope.launch {
        val info = withContext(Dispatchers.IO) { CustomPack.inspectInstalled(appContext) }
        installedCustomPack = info
        onChecked?.invoke(info)
    }
}

internal fun ToastAppState.startCustomApkInstall(
    deviceOnly: Boolean,
    onReadyToInstall: (File, Int, CustomPack.InstalledInfo?) -> Unit,
) {
    if (exportBusy) return
    exportBusy = true
    val token = AtomicBoolean(false)
    exportCancelToken = token
    exportStatus = if (deviceOnly) "正在准备本机应用图标…" else "正在准备完整图库…"
    val choiceSnap = TreeMap(choices)
    val smartisanSnap = Product.SMARTISAN && preferOriginals
    val seriesSnap = effectiveSeriesOverrides()
    val toneSnap = toneProfile
    val maskSnap = effectiveUnadaptedMaskMode(ExportDialog.APK)
    appScope.launch {
        try {
            val onProgress = java.util.function.Consumer<String> { msg ->
                runOnMain { if (exportBusy) exportStatus = msg }
            }
            val target = UpdateProvider.customApkFile(appContext)
            val (iconCount, installed) = withContext(Dispatchers.IO) {
                val count = CustomPack.exportToFile(
                    appContext, target, deviceOnly, smartisanSnap, seriesSnap, choiceSnap,
                    toneSnap, maskSnap, onProgress, token,
                )
                count to CustomPack.inspectInstalled(appContext)
            }
            installedCustomPack = installed
            exportBusy = false
            clearPendingChanges()
            onReadyToInstall(target, iconCount, installed)
        } catch (e: Exception) {
            val detail = e.message
            val msg = when {
                token.get() -> "已取消导出，未完成的临时文件已清理。"
                detail != null && detail.any { it in '\u4e00'..'\u9fff' } -> detail
                else -> "导出失败，请确认本机存储空间充足后重试。"
            }
            exportBusy = false
            exportResult = ExportResultState(true, msg)
        }
    }
}

internal fun ToastAppState.startExport(uri: Uri, format: ExportDialog, deviceOnly: Boolean) {
    if (exportBusy) return
    exportBusy = true
    val token = AtomicBoolean(false)
    exportCancelToken = token
    exportStatus = "正在准备图标…"
    val choiceSnap = TreeMap(choices)
    val smartisanSnap = Product.SMARTISAN && preferOriginals
    val seriesSnap = effectiveSeriesOverrides()
    val toneSnap = toneProfile
    val dynamicSnap = exportDynamicIcons
    val fullThemeSnap = exportFullTheme && fullThemeSupport.available
    val maskSnap = effectiveUnadaptedMaskMode(format)
    appScope.launch {
        try {
            val onProgress = java.util.function.Consumer<String> { msg ->
                runOnMain { if (exportBusy) exportStatus = msg }
            }
            if (format != ExportDialog.APK) {
                val msg = withContext(Dispatchers.IO) {
                    ThemeExport.save(
                        appContext, uri, format.format, deviceOnly,
                        smartisanSnap, seriesSnap, choiceSnap, toneSnap, dynamicSnap, fullThemeSnap,
                        maskSnap, onProgress, token,
                    )
                }
                exportBusy = false
                clearPendingChanges()
                lastExportNotice = "$msg\n${deviceApplyGuideHint()}"
                exportResult = ExportResultState(
                    false,
                    msg,
                    savedUri = uri,
                    savedMime = format.mimeType(),
                    isVivoItz = format.format?.vivo() == true,
                )
            } else {
                val (iconCount, conflict) = withContext(Dispatchers.IO) {
                    val count = CustomPack.export(
                        appContext, uri, deviceOnly, smartisanSnap, seriesSnap, choiceSnap,
                        toneSnap, maskSnap, onProgress, token,
                    )
                    count to CustomPack.inspectInstalled(appContext)
                }
                installedCustomPack = conflict
                exportBusy = false
                clearPendingChanges()
                lastExportNotice = "已保存个性版 APK（$iconCount 枚图标）\n${deviceApplyGuideHint()}"
                val scopeText = if (deviceOnly) "仅本机应用" else "完整图库"
                val conflictHint = if (conflict != null && conflict.conflict != CustomPack.Conflict.NONE) {
                    "\n\n提示：检测到本机旧个性版签名或版本冲突，安装前请先在导出页卸载旧个性版。"
                } else {
                    "\n\n提示：个性版使用本机离线密钥重新签名，部分系统（如 OPPO/ColorOS）弹出「未知来源/安全风险」属误报，可放心继续安装；若提示「签名/软件包冲突」，先在导出页卸载旧个性版即可。"
                }
                exportResult = ExportResultState(
                    failed = false,
                    message = "已按「$scopeText」打包 $iconCount 枚图标并保存。可直接点「立即安装」，或在文件管理中打开覆盖安装，桌面图标包设置中选择「${Product.CUSTOM}」。$conflictHint",
                    savedUri = uri,
                    savedMime = format.mimeType(),
                )
            }
        } catch (e: Exception) {
            val detail = e.message
            val msg = when {
                token.get() -> "已取消导出，未完成的临时文件已清理。"
                detail != null && detail.any { it in '\u4e00'..'\u9fff' } -> detail
                else -> "导出失败，请确认本机存储空间充足，重新选择可写入的文件夹。"
            }
            exportBusy = false
            exportResult = ExportResultState(true, msg)
        }
    }
}

internal fun ToastAppState.cancelExport() {
    exportCancelToken.set(true)
    exportStatus = "正在取消…"
}

internal fun ToastAppState.exportSummary(): String = buildString {
    val bd = effectiveBackdrop()
    val tn = effectiveGlobalTone()
    val styleCustomized = (if (hasBackdropStudio) bd.isEnabled else bd.hasOverlay()) || tn.hasColorOrFx()
    val head = when {
        Product.SMARTISAN && preferOriginals -> "${Product.ORIGINALS_LABEL}优先"
        styleCustomized -> shortAppearanceSummary(bd, tn, hasBackdropStudio)
        else -> "默认外观"
    }
    append(head)
    if (Product.SMARTISAN && preferOriginals && styleCustomized) {
        append(" · ")
        append(shortAppearanceSummary(bd, tn, hasBackdropStudio))
    }
    if (enabledSeries.isNotEmpty()) append(" · 系列 ${enabledSeries.size} 类")
    if (choices.isNotEmpty()) append(" · 自选 ${choices.size}")
    if (tn.scale != IconTone.DEFAULT_SCALE) append(" · ${tn.scale}%")
    if (toneProfile.overrideCount() > 0) append(" · 微调 ${toneProfile.overrideCount()} 枚")
    if (exportUnadaptedMask) append(" · 遮罩已开")
}

internal fun ToastAppState.checkUpdates(manual: Boolean) {
    if (checkingUpdate) return
    if (manual) toast("正在检查更新…")
    checkingUpdate = true
    Updates.checkAsync(appContext, Product.UPDATES, manual) { res ->
        if (isShutdown.get()) return@checkAsync
        checkingUpdate = false
        hasPendingUpdateReminder = Updates.hasPending(appContext)
        if (res.updateData != null) updateDialogData = res.updateData
        else if (res.message != null) toast(res.message)
    }
}

internal fun ToastAppState.openFeedbackZipToUri(uri: Uri) {
    val file = pendingFeedbackFile ?: return
    val sentKeys = pendingFeedbackRedrawKeys
    pendingFeedbackFile = null
    pendingFeedbackRedrawKeys = emptyList()
    appScope.launch {
        try {
            withContext(Dispatchers.IO) { Feedback.copyZipToUri(appContext, file, uri) }
            hasPendingUpdateReminder = Updates.hasPending(appContext)
            exportResult = ExportResultState(
                failed = false,
                message = "反馈 ZIP 已保存。\n\n请用任意邮箱（QQ 邮箱、网易邮箱或网页邮箱）将此文件作为附件发送到：\n${Feedback.EMAIL}\n\n可点击下方「复制邮箱」，或直接「分享附件」发送。",
                isFeedbackZip = true,
                savedUri = uri,
                savedMime = "application/zip",
                sentRedrawKeys = sentKeys,
            )
        } catch (_: IOException) {
            toast("反馈保存失败，请检查空间或改存到本机")
        }
    }
}

internal fun ToastAppState.launchUpdateDownload(data: JSONObject, ctx: Context) {
    val url = UpdatePolicy.downloadPageUrl(Product.UPDATES)
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
    if (ctx !is android.app.Activity) {
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        ctx.startActivity(intent)
    } catch (_: android.content.ActivityNotFoundException) {
        toast("未找到浏览器，请手动访问 $url 下载")
    } catch (_: SecurityException) {
        toast("无法打开浏览器，请手动访问 $url 下载")
    }
}
