package com.kiyori.capability.engines

/**
 * Single authoritative workspace path & delivery prompt contract shared across Kiyori external
 * runtimes (Codex, Antigravity, DeepSeek Harness, and future cross-runtime subagents).
 *
 * Keeps all runtimes aligned on the same two-domain physical workspace architecture:
 * - Android workspace: user-visible shared delivery root (reports, docs, exported images, deliverables).
 * - Linux workspace: high-speed POSIX workspace inside Ubuntu rootfs (source builds, venv, git repos).
 * - Companion private directories (`no_backup`, `empty-workspace`, `brain`): isolated scratchpads ONLY,
 *   never valid user-facing delivery locations.
 */
object RuntimeWorkspacePromptContract {
    fun buildCodexWorkspaceGuidance(
        bindings: List<CodexWorkspaceRoot>,
        fallbackRoots: List<String> = emptyList(),
    ): String = buildString {
        if (bindings.isNotEmpty()) {
            val usingDefaultPolicy = bindings.all { it.isDefaultPolicy }
            if (usingDefaultPolicy) {
                appendLine("Active Kiyori unified default workspaces (following KiyoriArtifactStoragePolicy; kiyori_fs_* relative paths and kiyori_terminal_exec cwd share the primary workspace):")
            } else {
                appendLine("Active bound Kiyori project/chat workspaces (kiyori_fs_* relative paths and kiyori_terminal_exec cwd share the primary workspace):")
            }
            bindings.forEachIndexed { idx, b ->
                val roleTag = if (idx == 0) "primary" else "extra"
                val purpose = workspaceRoleHint(b.environment)
                appendLine("  - [$roleTag | ${b.environment} | $purpose] path=${b.displayPath} (Ubuntu terminal cwd=${b.terminalPath})")
            }
            appendLine("Always place user-facing deliverables (documents, reports, HTML, exported images) in the authorized Android/shared workspace and POSIX build projects in the authorized Linux/project workspace—never in /root, /, or companion-private directories—and report the final absolute path after writing.")
        } else if (fallbackRoots.isNotEmpty()) {
            appendLine("Active Kiyori workspace roots accessible via kiyori_fs_* tools (and kiyori_terminal_exec): " + fallbackRoots.joinToString("; "))
        }
    }

    fun buildAcpWorkspaceGuidance(
        bindings: List<CodexWorkspaceRoot>,
        fallbackRoots: List<String> = emptyList(),
        hasFsWrite: Boolean,
        hasTerminal: Boolean,
    ): String = buildString {
        if (bindings.isNotEmpty()) {
            val scopeLabel = if (bindings.all { it.isDefaultPolicy }) {
                "Kiyori unified default workspaces"
            } else {
                "Bound Kiyori project/chat workspaces"
            }
            append("$scopeLabel: ")
            append(
                bindings.mapIndexed { idx, b ->
                    val roleTag = if (idx == 0) "primary" else "extra"
                    "[$roleTag|${b.environment}] ${b.displayPath} (linux_cwd=${b.terminalPath})"
                }.joinToString("; "),
            )
            append(". ")
        } else if (fallbackRoots.isNotEmpty()) {
            append("Authorized Kiyori workspace roots: ${fallbackRoots.joinToString("; ")}. ")
        }
        if (hasFsWrite) {
            append("Save all user-requested deliverables (reports, docs, code, HTML) into the authorized Kiyori workspace via kiyori_fs_write (prefer the Android workspace for user-visible files) and report the saved path. ")
            append("Never leave requested deliverables only in the private companion empty-workspace or brain directory because the user cannot open private sandbox paths directly. ")
        }
        if (hasTerminal) {
            append("When running Linux commands via kiyori_terminal_exec, use the Linux workspace for builds/venvs and write final user-facing files into the mounted Android workspace path so they appear immediately in Kiyori's File Manager. ")
        }
    }

    private fun workspaceRoleHint(environment: String): String = when (environment.lowercase()) {
        "linux" -> "POSIX build/dev"
        else -> "user-visible delivery"
    }
}
