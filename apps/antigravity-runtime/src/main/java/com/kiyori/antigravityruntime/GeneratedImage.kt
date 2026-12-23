package com.kiyori.antigravityruntime

import java.io.File

/** A tool-provided path is untrusted. Never export arbitrary files in the credential HOME. */
internal fun verifiedImageFile(home: File, workspace: File, session: String, path: String): File? {
    if (!session.matches(Regex("[a-zA-Z0-9_-]{1,128}"))) return null
    val brain = File(home, ".gemini/antigravity-cli/brain/$session")
    val file = File(path).let { if (it.isAbsolute) it else File(workspace, path) }
    if (file.extension.lowercase() !in setOf("png", "jpg", "jpeg", "webp")) return null
    if (!file.toPath().startsWith(brain.toPath()) && !file.toPath().startsWith(workspace.toPath())) return null
    return runCatching { file.takeIf { it.canonicalFile == it && it.isFile } }.getOrNull()
}
