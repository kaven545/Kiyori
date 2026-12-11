package com.kiyori.platform.storage

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Single authorization gate for FileProvider URI generation across UI and tool entrypoints (R2-14).
 *
 * Protected internal paths are derived directly from [KiyoriPaths] directory ownership rules
 * (plus standard Android private storage roots) using canonical paths so symlinks and directory
 * drift cannot bypass the guard.
 */
object FileProviderShareGuard {

    private val BLOCKED_DATA_SUBDIRS = listOf(
        "databases",
        "shared_prefs",
        "no_backup",
        "code_cache",
        "datastore"
    )

    private val BLOCKED_FILES_RELATIVE_DIRS = listOf(
        "datastore",
        "audit",
        "conversation_audit",
        "kiyori_secrets",
        "kiyori_restore_recovery",
        "kiyori_corrupted_configs",
        "crash-reports",
        "objectbox",
        // Actual KiyoriPaths private internal roots:
        "${KiyoriPaths.KIYORI_DIR_NAME}/conversation-audit",
        "${KiyoriPaths.KIYORI_DIR_NAME}/question-bank",
        "${KiyoriPaths.KIYORI_DIR_NAME}/logs",
        "${KiyoriPaths.KIYORI_DIR_NAME}/errors",
        "${KiyoriPaths.KIYORI_DIR_NAME}/backup-staging",
        "${KiyoriPaths.KIYORI_DIR_NAME}/toolpkg-runtime"
    )

    private val BLOCKED_FILES_PREFIXES = listOf(
        "external_chat_async_jobs",
        "browser_download_tasks"
    )

    fun isShareableFile(context: Context, candidate: File): Boolean {
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return false
        if (!canonical.isFile) return false
        val appContext = context.applicationContext
        val dataDir = runCatching { appContext.dataDir.canonicalFile }.getOrNull()
        val filesDir = runCatching { appContext.filesDir.canonicalFile }.getOrNull()
        val extraProtectedDirs = buildList {
            runCatching { KiyoriPaths.conversationAuditRootDir(appContext).canonicalFile }.getOrNull()?.let(::add)
            runCatching { KiyoriPaths.questionBankRootDir(appContext).canonicalFile }.getOrNull()?.let(::add)
        }
        return isShareablePath(canonical, dataDir, filesDir, extraProtectedDirs)
    }

    internal fun isShareablePath(
        canonicalFile: File,
        canonicalDataDir: File?,
        canonicalFilesDir: File?,
        extraProtectedDirs: List<File> = emptyList()
    ): Boolean {
        val path = canonicalFile.path
        if (canonicalFile.name.endsWith(".preferences_pb", ignoreCase = true)) {
            return false
        }
        if (canonicalDataDir != null) {
            for (sub in BLOCKED_DATA_SUBDIRS) {
                val blocked = File(canonicalDataDir, sub).path
                if (path == blocked || path.startsWith(blocked + File.separator)) {
                    return false
                }
            }
        }
        if (canonicalFilesDir != null) {
            for (rel in BLOCKED_FILES_RELATIVE_DIRS) {
                val blocked = File(canonicalFilesDir, rel).path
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
        for (protectedDir in extraProtectedDirs) {
            val blocked = protectedDir.path
            if (path == blocked || path.startsWith(blocked + File.separator)) {
                return false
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
