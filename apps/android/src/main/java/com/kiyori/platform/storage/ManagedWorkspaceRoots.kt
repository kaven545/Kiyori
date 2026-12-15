package com.kiyori.platform.storage

import android.content.Context
import java.io.File

/**
 * Workspace roots that are owned by Kiyori and therefore eligible for rename/unbound cleanup.
 *
 * Keep legacy private and Download roots for existing chats, plus the live configurable artifact
 * root used by newly created templates. Never include arbitrary directories chosen as a chat
 * workspace: those are attachments and must not be renamed or deleted by workspace maintenance.
 */
object ManagedWorkspaceRoots {
    fun resolve(context: Context): List<File> {
        val candidates = linkedSetOf(
            File(context.filesDir, "workspace"),
            File(KiyoriPaths.downloadsDir(), "Kiyori/workspace"),
        )
        runCatching { KiyoriArtifactStoragePolicy.androidAbsoluteRoot(context) }
            .getOrNull()
            ?.let(candidates::add)
        return candidates.mapNotNull { file ->
            runCatching { file.canonicalFile }.getOrNull()
        }.distinctBy { it.path }
    }

    fun contains(context: Context, path: String): Boolean =
        runCatching {
            val directory = File(path).canonicalFile
            val parent = directory.parentFile ?: return@runCatching false
            parent in resolve(context)
        }.getOrDefault(false)
}
