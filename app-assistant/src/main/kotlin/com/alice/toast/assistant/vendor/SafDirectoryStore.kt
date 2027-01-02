package com.alice.toast.assistant.vendor

import android.content.Context
import android.net.Uri
import com.alice.tusi.deploy.DirectStorageDeployer
import com.alice.tusi.deploy.SafTreeStorage
import java.io.File
import java.util.Locale

/**
 * Thin [VendorId]-typed wrapper over `:core-deploy` [SafTreeStorage].
 */
class SafDirectoryStore(context: Context) {
    private val storage = SafTreeStorage(context, PREFS_NAME)

    fun saveTreeUri(vendorId: VendorId, uri: Uri) =
        storage.saveTreeUri(safPrefKey(vendorId), uri)

    fun getPersistedTreeUri(vendorId: VendorId): Uri? =
        storage.getPersistedTreeUri(safPrefKey(vendorId))

    fun clearTreeUri(vendorId: VendorId) =
        storage.clearTreeUri(safPrefKey(vendorId))

    fun buildInitialTreeUri(relativeDir: String): Uri =
        storage.buildInitialTreeUri(relativeDir)

    suspend fun writeFileToTree(
        treeUri: Uri,
        sourceFile: File,
        desiredFileName: String,
        mimeType: String = "application/octet-stream",
    ): Result<String> = storage.writeFileToTree(treeUri, sourceFile, desiredFileName, mimeType)

    companion object {
        private const val PREFS_NAME = SafTreeStorage.DEFAULT_PREFS_NAME
    }
}

internal fun buildInitialTreeUriString(relativeDir: String): String =
    SafTreeStorage.buildInitialTreeUriString(relativeDir)

internal fun safPrefKey(vendorId: VendorId): String =
    "saf_tree_${vendorId.name.lowercase(Locale.ROOT)}"

internal fun sanitizeExportFileName(
    rawName: String,
    extension: String,
    asciiOnly: Boolean,
): String = DirectStorageDeployer.sanitizeFileName(rawName, extension, asciiOnly = asciiOnly)
