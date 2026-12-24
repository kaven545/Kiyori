package com.kiyori.antigravityruntime

import java.io.File

// The CLI's cwd and HOME can use different names for user 0. Translate only
// this app's framework-owned prefix. Never resolve a tool-supplied alias itself.
internal fun privateImagePath(root: String, path: String): String? {
    if (path.startsWith("$root/") || path.startsWith(root + File.separator)) return path
    val alias = when {
        root.startsWith("/data/user/0/") -> "/data/data/" + root.removePrefix("/data/user/0/")
        root.startsWith("/data/data/") -> "/data/user/0/" + root.removePrefix("/data/data/")
        else -> return null
    }
    return if (path.startsWith("$alias/")) root + path.removePrefix(alias) else null
}

internal fun verifiedImageFile(noBackup: File, workspace: File, session: String, path: String): File? {
    if (!session.matches(Regex("[a-zA-Z0-9_-]{1,128}")) || path.length !in 1..2048 ||
        path.any { it.isISOControl() } || path.split('/', '\\').any { it == "." || it == ".." }
    ) return null
    val brain = File(noBackup, "official/.gemini/antigravity-cli/brain/$session")
    val requested = File(path).let { if (it.isAbsolute) it else File(workspace, path) }
    val file = File(privateImagePath(noBackup.path, requested.path) ?: return null)
    if (file.extension.lowercase() !in setOf("png", "jpg", "jpeg", "webp")) return null
    if (!file.toPath().startsWith(brain.toPath()) && !file.toPath().startsWith(workspace.toPath())) return null
    return runCatching {
        // Only the trusted base can be aliased. Reject links even inside the allowed tree.
        val expected = File(noBackup.canonicalFile, file.relativeTo(noBackup).path)
        expected.takeIf { it.canonicalFile == it && it.isFile }
    }.getOrNull()
}
