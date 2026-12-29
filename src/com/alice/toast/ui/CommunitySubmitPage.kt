package com.alice.toast

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.core.motion.orangeOverScroll
import com.orange.core.shape.G2RoundedCornerShape
import com.orange.core.theme.OrangeTheme
import com.orange.ui.OrangeBottomSheet
import com.orange.ui.OrangeButton
import com.orange.ui.OrangeButtonStyle
import com.orange.ui.OrangeCard
import com.orange.ui.OrangeCheckbox
import com.orange.ui.OrangeChip
import com.orange.ui.OrangeDialog
import com.orange.ui.OrangeDivider
import com.orange.ui.OrangeEmptyState
import com.orange.ui.OrangeIconButton
import com.orange.ui.OrangeSearchBar
import com.orange.ui.OrangeText
import com.orange.ui.OrangeTextField
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CommunitySubmitPage(
    state: ToastAppState,
    initialItems: List<Pair<CustomUiApps.Entry, String>>,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRequestSaveZip: (File, String) -> Unit,
) {
    val colors = OrangeTheme.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val initialProfile = remember { CommunitySubmission.loadProfile(ctx) }
    var authorId by remember { mutableStateOf(initialProfile.authorId) }
    var authorName by remember { mutableStateOf(initialProfile.name) }
    var authorBio by remember { mutableStateOf(initialProfile.bio) }
    var avatarBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var drafts by remember { mutableStateOf<List<CommunitySubmission.DraftItem>>(emptyList()) }
    var consentAgreed by remember { mutableStateOf(CommunitySubmission.hasConsentedCurrentLicense(ctx)) }
    var consentExpanded by remember { mutableStateOf(!consentAgreed) }
    var busy by remember { mutableStateOf(false) }
    var previewText by remember { mutableStateOf<String?>(null) }

    var showTargetPicker by remember { mutableStateOf(false) }
    var showLocalChoicesSheet by remember { mutableStateOf(false) }
    var editingDraft by remember { mutableStateOf<CommunitySubmission.DraftItem?>(null) }
    var pendingTargetApp by remember { mutableStateOf<CustomUiApps.Entry?>(null) }
    var pendingManualMeta by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    LaunchedEffect(Unit) {
        state.ensureAppsLoaded()
        withContext(Dispatchers.IO) {
            CommunitySubmission.cleanupDraftFiles(ctx)
        }
        avatarBitmap = withContext(Dispatchers.IO) { CommunitySubmission.loadAvatar(ctx) }
        if (initialItems.isNotEmpty()) {
            val preloaded = withContext(Dispatchers.IO) {
                initialItems.mapNotNull { (app, uKey) ->
                    if (!uKey.startsWith("u/")) null
                    else runCatching { CommunitySubmission.createDraftFromLocalKey(ctx, app, uKey) }.getOrNull()
                }
            }
            if (preloaded.isNotEmpty()) {
                drafts = preloaded
            }
        }
    }

    BackHandler(enabled = previewText != null) { previewText = null }

    fun currentProfile(): CommunitySubmission.CreatorProfile {
        val hasAv = avatarBitmap != null || CommunitySubmission.avatarFile(ctx).isFile()
        return CommunitySubmission.CreatorProfile(
            authorId,
            CommunityPolicy.sanitizeAuthorName(authorName),
            CommunityPolicy.sanitizeBio(authorBio),
            hasAv,
        )
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        if (res.resultCode == Activity.RESULT_OK && uri != null && uri.scheme == "content") {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching { CommunitySubmission.saveAvatar(ctx, uri) }.getOrNull()
                }
                if (bmp != null) {
                    avatarBitmap = bmp
                    state.toast("已更新创作者头像")
                } else {
                    state.toast("无法读取头像图片")
                }
            }
        }
    }

    val singleImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uris = buildList {
            val clip = res.data?.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount.coerceAtMost(20)) {
                    val u = clip.getItemAt(i)?.uri
                    if (u != null && u.scheme == "content") add(u)
                }
            } else {
                res.data?.data?.takeIf { it.scheme == "content" }?.let(::add)
            }
        }
        val appTarget = pendingTargetApp
        val manualTarget = pendingManualMeta
        pendingTargetApp = null
        pendingManualMeta = null
        if (res.resultCode == Activity.RESULT_OK && uris.isNotEmpty()) {
            scope.launch {
                val created = withContext(Dispatchers.IO) {
                    uris.mapIndexedNotNull { idx, uri ->
                        runCatching {
                            when {
                                idx == 0 && appTarget != null -> CommunitySubmission.createDraftFromUri(
                                    ctx, uri, appTarget.label, "", appTarget.id, "",
                                )
                                idx == 0 && manualTarget != null -> CommunitySubmission.createDraftFromUri(
                                    ctx, uri, manualTarget.first, manualTarget.second, manualTarget.third, "",
                                )
                                else -> CommunitySubmission.createDraftFromUri(ctx, uri, "未命名应用", "", "", "")
                            }
                        }.getOrNull()
                    }
                }
                if (created.isNotEmpty()) {
                    drafts = drafts + created
                    val msg = if (created.size == 1) "已添加「${created.first().appName}」"
                    else "已添加 ${created.size} 枚图标"
                    state.toast(msg)
                } else {
                    state.toast("无法读取图标，请选择 PNG、JPEG 或 WebP 图片")
                }
            }
        }
    }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        if (res.resultCode == Activity.RESULT_OK && uri != null && uri.scheme == "content") {
            busy = true
            val installedSnap = state.apps?.entries.orEmpty()
            val libSnap = state.library
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        CommunitySubmission.importFromZip(ctx, uri, installedSnap, libSnap)
                    }
                    if (result.items.isNotEmpty()) {
                        drafts = drafts + result.items
                    }
                    if (authorName.isBlank() && result.importedAuthorName.isNotEmpty()) {
                        authorName = result.importedAuthorName
                    }
                    if (authorBio.isBlank() && result.importedAuthorBio.isNotEmpty()) {
                        authorBio = result.importedAuthorBio
                    }
                    val avFile = result.importedAvatarFile
                    if (avatarBitmap == null && avFile != null && avFile.isFile()) {
                        val avBmp = withContext(Dispatchers.IO) {
                            runCatching { CommunitySubmission.saveAvatarFromFile(ctx, avFile) }.getOrNull()
                        }
                        if (avBmp != null) avatarBitmap = avBmp
                        avFile.delete()
                    } else {
                        avFile?.delete()
                    }
                    val msg = buildString {
                        append("已导入 ${result.items.size} 枚图标")
                        if (result.skippedCount > 0) append("（跳过 ${result.skippedCount} 项无效文件）")
                    }
                    state.toast(msg)
                } catch (e: Exception) {
                    val detail = e.message?.takeIf { it.any { c -> c in '\u4e00'..'\u9fff' } }
                    state.toast(detail ?: "压缩包读取失败，请确认文件未损坏")
                } finally {
                    busy = false
                }
            }
        }
    }

    fun validateAndPack(asZip: Boolean) {
        if (busy) return
        val cleanName = CommunityPolicy.sanitizeAuthorName(authorName)
        if (cleanName.isEmpty()) {
            state.toast("请先填写创作者昵称（用于上榜展示）")
            return
        }
        if (drafts.isEmpty()) {
            state.toast("请至少添加 1 枚待投稿图标")
            return
        }
        if (!consentAgreed) {
            state.toast("请先勾选同意开源共创与公开分发声明")
            return
        }
        val savedProfile = CommunitySubmission.saveProfile(ctx, cleanName, authorBio)
        CommunitySubmission.saveConsent(ctx, true)
        authorId = savedProfile.authorId
        authorName = savedProfile.name
        authorBio = savedProfile.bio
        busy = true
        val itemsSnap = drafts.toList()
        scope.launch {
            try {
                val zipFile = withContext(Dispatchers.IO) {
                    CommunitySubmission.packSubmissionZip(ctx, savedProfile, itemsSnap)
                }
                busy = false
                if (asZip) {
                    onRequestSaveZip(zipFile, CommunitySubmission.suggestedZipFileName(savedProfile))
                } else {
                    copyFeedbackEmail(ctx, state, notify = false)
                    val intent = CommunitySubmission.buildMailIntent(ctx, zipFile, savedProfile, itemsSnap.size)
                    try {
                        state.toast("已复制收件邮箱 ${Feedback.EMAIL}，正在打开邮箱…")
                        ctx.startActivity(intent)
                    } catch (_: Exception) {
                        state.toast("未找到邮箱应用，请保存压缩包后手动发至 ${Feedback.EMAIL}")
                        onRequestSaveZip(zipFile, CommunitySubmission.suggestedZipFileName(savedProfile))
                    }
                }
            } catch (e: Exception) {
                busy = false
                val detail = e.message?.takeIf { it.any { c -> c in '\u4e00'..'\u9fff' } }
                state.toast(detail ?: "打包失败，请检查存储空间")
            }
        }
    }

    val localChoiceEntries = remember(state.apps, state.choices) {
        val byId = state.apps?.entries?.associateBy { it.id }.orEmpty()
        state.choices.entries
            .filter { (_, v) -> v.startsWith("u/") }
            .mapNotNull { (appId, uKey) ->
                val entry = byId[appId] ?: return@mapNotNull null
                entry to uKey
            }
    }

    SubPageScaffold(
        title = if (previewText != null) "投稿清单预览" else "适配上传",
        contentPadding = contentPadding,
        onBack = {
            if (previewText != null) previewText = null
            else if (!busy) onBack()
        },
        trailing = {
            OrangeChip(
                label = if (previewText != null) "返回" else "预览",
                enabled = !busy && (previewText != null || drafts.isNotEmpty()),
                minHeight = UiHeight.Chip,
                onClick = {
                    if (previewText != null) {
                        previewText = null
                    } else {
                        val profile = currentProfile()
                        val snap = drafts.toList()
                        scope.launch {
                            previewText = withContext(Dispatchers.IO) {
                                runCatching {
                                    CommunitySubmission.buildSubmissionJson(ctx, profile, snap, profile.hasAvatar)
                                }.getOrElse { "无法生成预览" }
                            }
                        }
                    }
                },
            )
        },
    ) {
        val preview = previewText
        if (preview != null) {
            OrangeText(
                text = "审核邮箱 ${Feedback.EMAIL} · 压缩包仅含你选择的图标、头像、昵称与可选原图标。",
                fontSize = 12.sp,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 16.dp)
                    .clip(G2RoundedCornerShape(UiRadius.Card))
                    .background(colors.buttonGrayFill)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                OrangeText(preview, fontSize = 11.sp, color = colors.textPrimary)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .orangeOverScroll(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Creator profile card
                OrangeCard(contentPadding = PaddingValues(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(colors.primary.copy(alpha = 0.14f))
                                .clickable {
                                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                                        .addCategory(Intent.CATEGORY_OPENABLE)
                                        .setType("image/*")
                                    try { avatarPicker.launch(intent) }
                                    catch (_: Exception) { state.toast("未找到系统文件选择器") }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = avatarBitmap
                            if (bmp != null && !bmp.isRecycled) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                ToastPersonIcon(size = 26.dp, tint = colors.primary)
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OrangeText(
                                text = "创作者档案 · ${Product.NAME}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OrangeChip(
                                    label = if (avatarBitmap != null) "更换头像" else "选择头像",
                                    minHeight = UiHeight.ChipCompact,
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                                            .addCategory(Intent.CATEGORY_OPENABLE)
                                            .setType("image/*")
                                        try { avatarPicker.launch(intent) }
                                        catch (_: Exception) { state.toast("未找到系统文件选择器") }
                                    },
                                )
                                if (avatarBitmap != null) {
                                    OrangeChip(
                                        label = "移除",
                                        minHeight = UiHeight.ChipCompact,
                                        onClick = {
                                            CommunitySubmission.clearAvatar(ctx)
                                            avatarBitmap = null
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OrangeTextField(
                        value = authorName,
                        onValueChange = { if (it.length <= CommunityPolicy.MAX_AUTHOR_NAME_LEN) authorName = it },
                        label = "创作者昵称（必填，上榜展示）",
                        placeholder = "例如：阿吐",
                    )
                    Spacer(Modifier.height(8.dp))
                    OrangeTextField(
                        value = authorBio,
                        onValueChange = { if (it.length <= CommunityPolicy.MAX_BIO_LEN) authorBio = it },
                        label = "一句话简介（选填）",
                        placeholder = "例如：酷安 @xxx",
                    )
                }

                // Import source buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ActionSourceTile(
                        label = "相册选图",
                        modifier = Modifier.weight(1f),
                        icon = { ToastImageIcon(size = 20.dp, tint = colors.primary) },
                        onClick = { showTargetPicker = true },
                    )
                    ActionSourceTile(
                        label = "导入压缩包",
                        modifier = Modifier.weight(1f),
                        icon = { ToastZipIcon(size = 20.dp, tint = colors.primary) },
                        onClick = {
                            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("*/*")
                                .putExtra(
                                    Intent.EXTRA_MIME_TYPES,
                                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"),
                                )
                            try { zipPicker.launch(intent) }
                            catch (_: Exception) { state.toast("未找到系统文件选择器") }
                        },
                    )
                    ActionSourceTile(
                        label = "已自选(${localChoiceEntries.size})",
                        modifier = Modifier.weight(1f),
                        icon = { ToastAppsIcon(size = 20.dp, tint = colors.primary) },
                        onClick = {
                            if (localChoiceEntries.isEmpty()) {
                                state.toast("当前没有可导入的本机相册自选图")
                            } else {
                                showLocalChoicesSheet = true
                            }
                        },
                    )
                }

                // Draft list header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OrangeText(
                        text = "待投稿图标（${drafts.size}）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (drafts.isNotEmpty()) {
                        OrangeChip(
                            label = "清空",
                            minHeight = UiHeight.ChipCompact,
                            onClick = {
                                drafts.forEach { it.iconFile.delete() }
                                drafts = emptyList()
                            },
                        )
                    }
                }

                if (drafts.isEmpty()) {
                    OrangeCard(contentPadding = PaddingValues(18.dp)) {
                        OrangeText(
                            text = "可从相册选图、导入 ZIP 压缩包（支持按包名自动识别），或导入已自选的本地图标。",
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                        )
                    }
                } else {
                    drafts.forEach { item ->
                        DraftItemRow(
                            item = item,
                            onEdit = { editingDraft = item },
                            onDelete = {
                                item.iconFile.delete()
                                drafts = drafts.filterNot { it.id == item.id }
                            },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                OrangeCard(
                    containerColor = colors.primary.copy(alpha = 0.08f),
                    contentPadding = UiSpace.BannerPadding,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            OrangeText("审核邮箱 ${Feedback.EMAIL}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.primary)
                            OrangeText("支持导出 ZIP 手动发送，审核收录后同步「用户上传」与榜单", fontSize = 11.sp, color = colors.textSecondary)
                        }
                        OrangeChip(label = "复制", minHeight = UiHeight.ChipCompact, onClick = { copyFeedbackEmail(ctx, state) })
                    }
                }
                OrangeCard(
                    contentPadding = UiSpace.CardPadding,
                    onClick = {
                        val next = !consentAgreed
                        consentAgreed = next
                        consentExpanded = !next
                    },
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OrangeCheckbox(
                                checked = consentAgreed,
                                onCheckedChange = {
                                    consentAgreed = it
                                    consentExpanded = !it
                                },
                            )
                            OrangeText(
                                text = if (consentAgreed) "已同意开源共创与授权声明" else "开源共创与授权声明（必选）",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (consentAgreed) {
                                OrangeChip(
                                    label = if (consentExpanded) "收起" else "查看",
                                    minHeight = UiHeight.ChipCompact,
                                    onClick = { consentExpanded = !consentExpanded },
                                )
                            }
                        }
                        if (!consentAgreed || consentExpanded) {
                            OrangeText(
                                text = "1. 本项目为开源软件（github.com/Brhiza/tusi-icons，代码 MIT 开源）。\n" +
                                    "2. 投稿图标与头像须为本人原创或已获合法授权，不含侵权内容。\n" +
                                    "3. 版权仍归你所有；审核收录后将在开源仓库、客户端「用户上传」与官网（tusi.cc）免费公开分发、署名上榜并供用户套用。\n" +
                                    "4. 昵称与头像将公开展示，如需修改署名或撤稿请随时邮件联系 ${Feedback.EMAIL}。",
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            OrangeDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OrangeButton(
                    onClick = { validateAndPack(asZip = true) },
                    enabled = drafts.isNotEmpty() && !busy,
                    style = OrangeButtonStyle.Secondary,
                    cornerRadius = UiRadius.Inner,
                    modifier = Modifier.weight(1f),
                ) {
                    OrangeText("导出 ZIP", color = colors.buttonGrayText, fontWeight = FontWeight.SemiBold)
                }
                OrangeButton(
                    onClick = { validateAndPack(asZip = false) },
                    enabled = drafts.isNotEmpty() && !busy,
                    style = OrangeButtonStyle.Primary,
                    cornerRadius = UiRadius.Inner,
                    modifier = Modifier.weight(1.25f),
                ) {
                    OrangeText(
                        when {
                            busy -> "打包中…"
                            drafts.isEmpty() -> "先添加图标"
                            else -> "发邮件投稿 (${drafts.size})"
                        },
                        color = colors.onPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (showTargetPicker) {
        TargetAppPickerSheet(
            state = state,
            onDismiss = { showTargetPicker = false },
            onPickApp = { app ->
                showTargetPicker = false
                pendingTargetApp = app
                pendingManualMeta = null
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    .setType("image/*")
                try { singleImagePicker.launch(intent) }
                catch (_: Exception) {
                    pendingTargetApp = null
                    state.toast("未找到系统文件选择器")
                }
            },
            onPickManual = { appName, pkg, comp ->
                showTargetPicker = false
                pendingTargetApp = null
                pendingManualMeta = Triple(appName, pkg, comp)
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    .setType("image/*")
                try { singleImagePicker.launch(intent) }
                catch (_: Exception) {
                    pendingManualMeta = null
                    state.toast("未找到系统文件选择器")
                }
            },
        )
    }

    if (showLocalChoicesSheet) {
        LocalChoicesImportSheet(
            entries = localChoiceEntries,
            state = state,
            onDismiss = { showLocalChoicesSheet = false },
            onConfirm = { picked ->
                showLocalChoicesSheet = false
                scope.launch {
                    val created = withContext(Dispatchers.IO) {
                        picked.mapNotNull { (app, uKey) ->
                            runCatching { CommunitySubmission.createDraftFromLocalKey(ctx, app, uKey) }.getOrNull()
                        }
                    }
                    if (created.isNotEmpty()) {
                        drafts = drafts + created
                        state.toast("已导入 ${created.size} 枚本地自选图标")
                    } else {
                        state.toast("未能导入所选图标")
                    }
                }
            },
        )
    }

    editingDraft?.let { target ->
        EditDraftDialog(
            item = target,
            onDismiss = { editingDraft = null },
            onSave = { updated ->
                drafts = drafts.map { if (it.id == updated.id) updated else it }
                editingDraft = null
            },
        )
    }
}

@Composable
private fun DraftItemRow(
    item: CommunitySubmission.DraftItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = OrangeTheme.colors
    val thumb by produceState<Bitmap?>(initialValue = null, item.iconFile.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val path = item.iconFile.absolutePath
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxDim / (sample * 2) >= 128) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
        }
    }
    OrangeCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(G2RoundedCornerShape(10.dp))
                    .background(colors.buttonGrayFill),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumb
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                OrangeText(
                    text = item.appName,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                OrangeText(
                    text = item.component.ifEmpty { item.packageName.ifEmpty { "未填写包名" } },
                    fontSize = 11.sp,
                    color = if (item.packageName.isEmpty() && item.component.isEmpty()) colors.destructive else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OrangeChip(label = "编辑", minHeight = UiHeight.ChipCompact, onClick = onEdit)
            OrangeIconButton(
                onClick = onDelete,
                size = 32.dp,
                useGlass = false,
                containerColor = colors.destructive.copy(alpha = 0.12f),
            ) {
                ToastTrashIcon(size = 15.dp, tint = colors.destructive)
            }
        }
    }
}

@Composable
private fun TargetAppPickerSheet(
    state: ToastAppState,
    onDismiss: () -> Unit,
    onPickApp: (CustomUiApps.Entry) -> Unit,
    onPickManual: (String, String, String) -> Unit,
) {
    val colors = OrangeTheme.colors
    var query by remember { mutableStateOf("") }
    var manualMode by remember { mutableStateOf(false) }
    var manualName by remember { mutableStateOf("") }
    var manualPkg by remember { mutableStateOf("") }
    var manualComp by remember { mutableStateOf("") }

    val q = query.trim().lowercase(Locale.ROOT)
    val apps = remember(state.apps, q) {
        state.apps?.entries
            ?.filter { !state.apps!!.stale.contains(it.id) && (q.isEmpty() || it.keywords.contains(q)) }
            .orEmpty()
    }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        title = if (manualMode) "手动填写目标应用" else "选择目标应用",
        headerTrailing = {
            OrangeChip(
                label = if (manualMode) "选已装" else "手动填写",
                minHeight = UiHeight.ChipCompact,
                onClick = { manualMode = !manualMode },
            )
        },
    ) {
        if (manualMode) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OrangeTextField(
                    value = manualName,
                    onValueChange = { manualName = it },
                    label = "应用名称",
                    placeholder = "例如：示例应用",
                )
                OrangeTextField(
                    value = manualPkg,
                    onValueChange = { raw ->
                        val slash = raw.indexOf('/')
                        if (slash > 0 && slash < raw.length - 1) {
                            manualPkg = raw.substring(0, slash).trim()
                            manualComp = raw.substring(slash + 1).trim()
                        } else {
                            manualPkg = raw
                        }
                    },
                    label = "包名（支持直接粘贴 包名/启动类）",
                    placeholder = "例如：com.example.app",
                )
                OrangeTextField(
                    value = manualComp,
                    onValueChange = { manualComp = it },
                    label = "启动类（选填）",
                    placeholder = "包名/启动类",
                )
                OrangeButton(
                    onClick = {
                        onPickManual(manualName.trim().ifEmpty { manualPkg.trim() }, manualPkg.trim(), manualComp.trim())
                    },
                    enabled = manualName.isNotBlank() || manualPkg.isNotBlank(),
                    style = OrangeButtonStyle.Primary,
                    cornerRadius = UiRadius.Inner,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OrangeText("下一步：选图片", color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            OrangeSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索应用名或包名",
                useGlass = false,
            )
            Spacer(Modifier.height(8.dp))
            if (apps.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    OrangeEmptyState(
                        title = if (state.appsLoading) "正在读取手机应用…" else "没有找到匹配应用",
                        description = if (state.appsLoading) null else "试试其他关键词，或切换右上角「手动填写」。",
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(apps, key = { it.id }) { app ->
                        OrangeCard(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            onClick = { onPickApp(app) },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                LauncherDrawableImage(app.id, 34.dp, loader = state.iconLoader)
                                Column(modifier = Modifier.weight(1f)) {
                                    OrangeText(app.label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                    OrangeText(app.id, fontSize = 10.5.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalChoicesImportSheet(
    entries: List<Pair<CustomUiApps.Entry, String>>,
    state: ToastAppState,
    onDismiss: () -> Unit,
    onConfirm: (List<Pair<CustomUiApps.Entry, String>>) -> Unit,
) {
    val colors = OrangeTheme.colors
    var selectedIds by remember(entries) { mutableStateOf<Set<String>>(entries.mapTo(HashSet()) { it.first.id }) }

    OrangeBottomSheet(
        visible = true,
        onDismissRequest = onDismiss,
        title = "导入本地自选图标（${entries.size}）",
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).orangeOverScroll(),
            contentPadding = PaddingValues(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(entries, key = { it.first.id }) { (app, uKey) ->
                val checked = app.id in selectedIds
                OrangeCard(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    onClick = { selectedIds = if (checked) selectedIds - app.id else selectedIds + app.id },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ToastIconImage(state.iconLoader, uKey, null, 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            OrangeText(app.label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            OrangeText(app.id, fontSize = 10.5.sp, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OrangeCheckbox(checked = checked, onCheckedChange = {
                            selectedIds = if (it) selectedIds + app.id else selectedIds - app.id
                        })
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        OrangeButton(
            onClick = { onConfirm(entries.filter { it.first.id in selectedIds }) },
            enabled = selectedIds.isNotEmpty(),
            style = OrangeButtonStyle.Primary,
            cornerRadius = UiRadius.Inner,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OrangeText("导入所选 (${selectedIds.size})", color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EditDraftDialog(
    item: CommunitySubmission.DraftItem,
    onDismiss: () -> Unit,
    onSave: (CommunitySubmission.DraftItem) -> Unit,
) {
    var name by remember(item.id) { mutableStateOf(item.appName) }
    var pkg by remember(item.id) { mutableStateOf(item.packageName) }
    var comp by remember(item.id) { mutableStateOf(item.component) }
    var note by remember(item.id) { mutableStateOf(item.note) }

    OrangeDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "编辑图标信息",
        confirmText = "保存",
        onConfirm = { onSave(item.withMeta(name, pkg, comp, note)) },
        dismissText = "取消",
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OrangeTextField(value = name, onValueChange = { name = it }, label = "应用名", placeholder = "应用名称")
            OrangeTextField(
                value = pkg,
                onValueChange = { raw ->
                    val slash = raw.indexOf('/')
                    if (slash > 0 && slash < raw.length - 1) {
                        pkg = raw.substring(0, slash).trim()
                        comp = raw.substring(slash + 1).trim()
                    } else {
                        pkg = raw
                    }
                },
                label = "包名（支持直接粘贴 包名/启动类）",
                placeholder = "com.example.app",
            )
            OrangeTextField(value = comp, onValueChange = { comp = it }, label = "启动类（选填）", placeholder = "包名/启动类")
            OrangeTextField(value = note, onValueChange = { note = it }, label = "备注（选填）", placeholder = "配色或版本说明")
        }
    }
}
