package com.kiyori.platform.storage

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Guards general FileProvider URI generation so sensitive internal directories
 * (databases, shared_prefs, DataStore, Keystore vaults, conversation audit payloads,
 * and private state stores) cannot be accidentally exposed via URI grants.
 */
object FileProviderShareGuard {

    private val BLOCKED_DATA_SUBDIRS = listOf(
        "databases",
        "shared_prefs",
        "no_backup",
        "code_cache"
    )

    private val BLOCKED_FILES_SUBDIRS = listOf(
        "datastore",
        "audit",
        "conversation_audit",
        "kiyori_secrets"
    )

    private val BLOCKED_FILES_PREFIXES = listOf(
        "external_chat_async_jobs"
    )

    fun isShareableFile(context: Context, candidate: File): Boolean {
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return false
        if (!canonical.isFile) return false
        val appContext = context.applicationContext
        val dataDir = runCatching { appContext.dataDir.canonicalFile }.getOrNull()
        val filesDir = runCatching { appContext.filesDir.canonicalFile }.getOrNull()
        return isShareablePath(canonical, dataDir, filesDir)
    }

    internal fun isShareablePath(
        canonicalFile: File,
        canonicalDataDir: File?,
        canonicalFilesDir: File?
    ): Boolean {
        val path = canonicalFile.path
        if (canonicalDataDir != null) {
            for (sub in BLOCKED_DATA_SUBDIRS) {
                val blocked = File(canonicalDataDir, sub).path
                if (path == blocked || path.startsWith(blocked + File.separator)) {
                    return false
                }
            }
        }
        if (canonicalFilesDir != null) {
            for (sub in BLOCKED_FILES_SUBDIRS) {
                val blocked = File(canonicalFilesDir, sub).path
                if (path == blocked || path.startsWith(blocked + File.separator)) {
                    return false
                }
            }
            val parent = canonicalFile.parentFile
            if (parent != null && parent.path == canonicalFilesDir.path) {
                if (BLOCKED_FILES_PREFIXES.any { canonicalFile.name.startsWith(it) }) {
                    return false
                }
            }
        }
        return true
    }

    fun getGuardedUriForFile(context: Context, file: File): Uri {
        require(isShareableFile(context, file)) {
            "Refusing to grant FileProvider URI for protected internal file"
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
