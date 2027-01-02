package com.alice.tusi.deploy

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

/**
 * Shared SAF document-tree persistence and file write helper keyed by string IDs.
 */
class SafTreeStorage(
    context: Context,
    prefsName: String = DEFAULT_PREFS_NAME,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    fun saveTreeUri(key: String, uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(uri, flags)
        }
        prefs.edit().putString(key, uri.toString()).apply()
    }

    fun getPersistedTreeUri(key: String): Uri? {
        val raw = prefs.getString(key, null)?.takeIf { it.isNotBlank() } ?: return null
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val hasWrite = appContext.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == uri && perm.isWritePermission
        }
        if (!hasWrite) {
            prefs.edit().remove(key).apply()
            return null
        }
        return uri
    }

    fun clearTreeUri(key: String) {
        val raw = prefs.getString(key, null)?.takeIf { it.isNotBlank() }
        if (raw != null) {
            val uri = runCatching { Uri.parse(raw) }.getOrNull()
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching {
                    appContext.contentResolver.releasePersistableUriPermission(uri, flags)
                }
            }
        }
        prefs.edit().remove(key).apply()
    }

    fun buildInitialTreeUri(relativeDir: String): Uri =
        Uri.parse(buildInitialTreeUriString(relativeDir))

    suspend fun writeFileToTree(
        treeUri: Uri,
        sourceFile: File,
        desiredFileName: String,
        mimeType: String = "application/octet-stream",
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!sourceFile.exists() || !sourceFile.isFile) {
                throw IllegalArgumentException("待写入文件不存在：${sourceFile.name}")
            }
            val resolver = appContext.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)

            var existingDocUri: Uri? = null
            runCatching {
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        if (name != null && name.equals(desiredFileName, ignoreCase = true) && idIdx >= 0) {
                            val docId = cursor.getString(idIdx)
                            if (!docId.isNullOrBlank()) {
                                existingDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                break
                            }
                        }
                    }
                }
            }

            val targetUri = existingDocUri ?: DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                mimeType,
                desiredFileName,
            ) ?: throw IllegalStateException("无法在已授权目录创建文件，请重新授权主题目录")

            var written = 0L
            val output = resolver.openOutputStream(targetUri, "wt")
                ?: throw IllegalStateException("无法打开目标目录输出流，请重新授权主题目录")
            output.use { out ->
                FileInputStream(sourceFile).use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        written += n
                    }
                }
                out.flush()
            }
            if (written != sourceFile.length()) {
                throw IllegalStateException("写入字节数不一致（期望 ${sourceFile.length()} B，实际 $written B）")
            }
            desiredFileName
        }
    }

    companion object {
        const val DEFAULT_PREFS_NAME = "toast_saf_dirs"

        fun buildInitialTreeUriString(relativeDir: String): String {
            val clean = relativeDir.trim().trim('/').replace('\\', '/')
            val encodedDocId = if (clean.isEmpty()) "primary%3A" else "primary%3A${clean.replace("/", "%2F")}"
            return "content://com.android.externalstorage.documents/document/$encodedDocId"
        }
    }
}
