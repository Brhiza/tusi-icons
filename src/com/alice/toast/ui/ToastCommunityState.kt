package com.alice.toast

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.TreeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun ToastAppState.ensureCommunityLoaded() {
    if (communityLoadedLocal || communityLoading) return
    communityLoading = true
    appScope.launch {
        val local = withContext(Dispatchers.IO) { CommunityStore.loadLocal(appContext) }
        communityCatalog = local
        communityLoadedLocal = true
        communityLoading = false
        if (CommunityStore.isAutoRefreshDue(appContext)) {
            refreshCommunityRemote(silent = true)
        }
    }
}

internal fun ToastAppState.refreshCommunityRemote(silent: Boolean = false) {
    if (communityRefreshing) return
    communityRefreshing = true
    appScope.launch {
        val result = withContext(Dispatchers.IO) { CommunityStore.refreshFromRemote(appContext) }
        if (!silent || result.updated) {
            communityCatalog = result.catalog
        }
        communityLoadedLocal = true
        communityRefreshing = false
        if (!silent) {
            toast(result.message)
        }
    }
}

internal fun ToastAppState.openCommunitySubmit(initialItems: List<Pair<CustomUiApps.Entry, String>> = emptyList()) {
    dismissActiveModalSheets()
    pushSubPage(AppSubPage.CommunitySubmit(initialItems))
}

internal fun ToastAppState.quickUploadLocalChoices(
    items: List<Pair<CustomUiApps.Entry, String>>,
    activityCtx: Context,
    onFallbackSaveZip: (File, String) -> Unit,
) {
    val valid = items.filter { it.second.startsWith("u/") }
    if (valid.isEmpty()) {
        toast("所选应用中没有本机相册自选图标")
        return
    }
    if (!CommunitySubmission.isReadyForOneTapUpload(appContext)) {
        openCommunitySubmit(valid)
        toast("请先填写昵称并确认开源声明，已带入 ${valid.size} 枚图标")
        return
    }
    if (communityQuickUploadBusy) return
    communityQuickUploadBusy = true
    val profile = CommunitySubmission.loadProfile(appContext)
    toast("正在打包 ${valid.size} 枚图标…")
    appScope.launch {
        try {
            val zipFile = withContext(Dispatchers.IO) {
                CommunitySubmission.packLocalChoicesZip(
                    appContext,
                    profile,
                    valid.map { it.first },
                    valid.map { it.second },
                )
            }
            communityQuickUploadBusy = false
            copyFeedbackEmail(activityCtx, this@quickUploadLocalChoices, notify = false)
            val intent = CommunitySubmission.buildMailIntent(appContext, zipFile, profile, valid.size)
            try {
                toast("已复制邮箱 ${Feedback.EMAIL}，正在打开邮箱…")
                activityCtx.startActivity(intent)
            } catch (_: Exception) {
                toast("未找到邮箱应用，请保存压缩包后发送至 ${Feedback.EMAIL}")
                onFallbackSaveZip(zipFile, CommunitySubmission.suggestedZipFileName(profile))
            }
        } catch (e: Exception) {
            communityQuickUploadBusy = false
            val detail = e.message?.takeIf { it.any { c -> c in '\u4e00'..'\u9fff' } }
            toast(detail ?: "打包失败，请检查存储空间")
        }
    }
}

internal fun ToastAppState.matchedAppForCommunityIcon(icon: CommunityStore.IconEntry): CustomUiApps.Entry? {
    val entries = apps?.entries ?: return null
    val stale = apps?.stale.orEmpty()
    if (icon.component.isNotEmpty()) {
        entries.firstOrNull { it.id !in stale && it.id == icon.component }?.let { return it }
    }
    if (icon.packageName.isNotEmpty()) {
        val prefix = icon.packageName + "/"
        entries.firstOrNull { it.id !in stale && it.id.startsWith(prefix) }?.let { return it }
    }
    return null
}

internal fun ToastAppState.applyCommunityIconToApp(icon: CommunityStore.IconEntry, targetApp: CustomUiApps.Entry) {
    if (exportBusy || communityApplyBusy) return
    val localCount = choices.values.count { it.startsWith("u/") }
    val cur = choices[targetApp.id]
    if (localCount >= PackWriter.LOCAL_ICON_LIMIT && (cur == null || !cur.startsWith("u/"))) {
        toast("个性版最多使用 ${PackWriter.LOCAL_ICON_LIMIT} 枚自选导入图，请先移除一枚")
        return
    }
    communityApplyBusy = true
    appScope.launch {
        try {
            val storedKey = withContext(Dispatchers.IO) {
                val bmp = CommunityStore.loadFullBitmap(appContext, icon.iconPath) ?: return@withContext null
                try {
                    LocalIcons.store(appContext, bmp)
                } catch (_: IOException) {
                    null
                } finally {
                    bmp.recycle()
                }
            }
            if (storedKey == null) {
                toast("社区图标读取失败，请检查网络或重试")
                return@launch
            }
            saveChoice(
                key = storedKey,
                targetOverride = targetApp.id,
                successMessage = "已将「${icon.appName}」应用到「${targetApp.label}」",
            )
        } finally {
            communityApplyBusy = false
        }
    }
}

internal fun ToastAppState.applyAuthorIconsToInstalled(authorId: String) {
    if (exportBusy || communityApplyBusy) return
    ensureAppsLoaded()
    val styleFilter = communityStyleFilter
    val candidates = communityCatalog.icons.filter {
        it.authorId == authorId && (styleFilter == null || it.style == styleFilter)
    }
    if (candidates.isEmpty()) {
        toast("当前范围没有可套用的图标")
        return
    }
    val matchedPairs = candidates.mapNotNull { icon ->
        val app = matchedAppForCommunityIcon(icon) ?: return@mapNotNull null
        app to icon
    }
    if (matchedPairs.isEmpty()) {
        toast("本机未安装该作者作品对应的应用")
        return
    }
    val choicesSnap = TreeMap(choices)
    val existingLocalCount = choicesSnap.values.count { it.startsWith("u/") }
    communityApplyBusy = true
    appScope.launch {
        try {
            var applied = 0
            val updates = LinkedHashMap<String, String>()
            var addedNewLocal = 0
            withContext(Dispatchers.IO) {
                for ((app, icon) in matchedPairs) {
                    if (updates.containsKey(app.id)) continue
                    val cur = choicesSnap[app.id]
                    val alreadyLocal = cur != null && cur.startsWith("u/")
                    if (!alreadyLocal && existingLocalCount + addedNewLocal >= PackWriter.LOCAL_ICON_LIMIT) {
                        break
                    }
                    val bmp = CommunityStore.loadFullBitmap(appContext, icon.iconPath) ?: continue
                    try {
                        val uKey = LocalIcons.store(appContext, bmp)
                        updates[app.id] = uKey
                        if (!alreadyLocal) addedNewLocal++
                        applied++
                    } catch (_: IOException) {
                    } finally {
                        bmp.recycle()
                    }
                }
            }
            if (updates.isEmpty()) {
                toast("未能套用任何图标，请检查网络或存储空间")
                return@launch
            }
            val ok = prefsMutex.withLock {
                val previous = updates.keys.mapNotNull { choices[it] }
                val saved = withContext(Dispatchers.IO) {
                    val ed = packPrefs.edit()
                    updates.forEach { (k, v) -> ed.putString(k, v) }
                    val committed = ed.commit()
                    if (committed) {
                        previous.forEach { LocalIcons.remove(appContext, it) }
                    } else {
                        updates.values.forEach { LocalIcons.remove(appContext, it) }
                    }
                    committed
                }
                if (saved) {
                    choices = TreeMap(choices).apply { putAll(updates) }
                }
                saved
            }
            if (ok) {
                markPendingChanges()
                toast("已套用 $applied 枚图标，点底部导出即可生效")
            } else {
                toast("保存失败，请检查存储空间")
            }
        } finally {
            communityApplyBusy = false
        }
    }
}

internal fun ToastAppState.saveCommunityZipToUri(uri: Uri) {
    val file = pendingCommunityZipFile ?: return
    pendingCommunityZipFile = null
    appScope.launch {
        try {
            withContext(Dispatchers.IO) { CommunitySubmission.copyZipToUri(appContext, file, uri) }
            exportResult = ExportResultState(
                failed = false,
                message = "投稿压缩包已保存。\n\n请用任意邮箱将此文件作为附件发送至：\n${Feedback.EMAIL}\n\n审核通过后将展示在「用户上传」与榜单中。",
                isFeedbackZip = true,
                savedUri = uri,
                savedMime = "application/zip",
            )
        } catch (_: IOException) {
            toast("压缩包保存失败，请检查空间或改存到本机")
        }
    }
}
