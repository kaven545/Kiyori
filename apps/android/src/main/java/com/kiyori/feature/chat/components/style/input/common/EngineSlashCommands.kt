package com.kiyori.feature.chat.components.style.input.common

import com.kiyori.capability.engines.EngineId

enum class EngineSlashActionKind {
    OPEN_MODEL_PANEL,
    OPEN_PERMISSION_DRAWER,
    OPEN_CONTEXT_STATS,
    COMPACT_THREAD,
}

data class EngineSlashCommand(
    val id: String,
    val source: EngineId,
    val command: String,
    val aliases: List<String>,
    val title: String,
    val description: String,
    val action: EngineSlashActionKind,
    val enabled: Boolean = true,
    val disabledReason: String? = null,
)

/**
 * Capability-filtered, deduplicated slash commands for external engines inside the shared
 * `MentionSuggestionPanel` (second group below "Kiyori · 工具与技能").
 *
 * Guarantees:
 * - Only exposes commands actually implemented and backed by the active engine.
 * - Normal Kiyori chats return empty (no irrelevant Codex/DSH group).
 * - Matches English command, aliases, Chinese title, and description.
 * - Boundary-safe token detection avoids triggering on URLs, dates, file paths, or code blocks.
 */
object EngineSlashCommands {
    fun resolveForEngine(
        engineId: EngineId,
        query: String,
        canCompact: Boolean,
        isGenerating: Boolean,
        isBound: Boolean,
    ): List<EngineSlashCommand> {
        val rawCommands = when (engineId) {
            EngineId.CODEX -> listOf(
                EngineSlashCommand(
                    id = "codex:model",
                    source = EngineId.CODEX,
                    command = "/model",
                    aliases = listOf("model", "模型", "思考强度", "effort", "速度", "speed", "fast"),
                    title = "模型、思考强度与速度",
                    description = "切换 Codex 模型、思考强度与响应速度",
                    action = EngineSlashActionKind.OPEN_MODEL_PANEL,
                    enabled = !isGenerating,
                    disabledReason = if (isGenerating) "生成结束后可用" else null,
                ),
                EngineSlashCommand(
                    id = "codex:permissions",
                    source = EngineId.CODEX,
                    command = "/permissions",
                    aliases = listOf("permissions", "approvals", "mode", "权限", "策略"),
                    title = "权限与执行策略",
                    description = "切换当前对话的只读 / 询问 / 自动审查 / 完全访问",
                    action = EngineSlashActionKind.OPEN_PERMISSION_DRAWER,
                    enabled = !isGenerating,
                    disabledReason = if (isGenerating) "生成结束后可用" else null,
                ),
                EngineSlashCommand(
                    id = "codex:context",
                    source = EngineId.CODEX,
                    command = "/context",
                    aliases = listOf("context", "usage", "stats", "上下文", "统计", "用量"),
                    title = "上下文与统计",
                    description = "查看最近上下文估算、请求统计与压缩记录",
                    action = EngineSlashActionKind.OPEN_CONTEXT_STATS,
                    enabled = true,
                ),
                EngineSlashCommand(
                    id = "codex:compact",
                    source = EngineId.CODEX,
                    command = "/compact",
                    aliases = listOf("compact", "压缩", "整理上下文"),
                    title = "立即压缩",
                    description = "请求 Codex 压缩当前线程上下文",
                    action = EngineSlashActionKind.COMPACT_THREAD,
                    enabled = canCompact,
                    disabledReason = when {
                        isGenerating -> "生成结束后可用"
                        !isBound -> "发送首条消息后可用"
                        !canCompact -> "当前不可压缩"
                        else -> null
                    },
                ),
            )

            EngineId.DEEPSEEK_HARNESS -> listOf(
                EngineSlashCommand(
                    id = "dsh:model",
                    source = EngineId.DEEPSEEK_HARNESS,
                    command = "/model",
                    aliases = listOf("model", "模型"),
                    title = "切换模型",
                    description = "查看或切换 DeepSeek Harness 模型",
                    action = EngineSlashActionKind.OPEN_MODEL_PANEL,
                    enabled = !isGenerating,
                    disabledReason = if (isGenerating) "生成结束后可用" else null,
                ),
                EngineSlashCommand(
                    id = "dsh:context",
                    source = EngineId.DEEPSEEK_HARNESS,
                    command = "/context",
                    aliases = listOf("context", "usage", "统计", "上下文"),
                    title = "上下文与统计",
                    description = "查看当前会话统计信息",
                    action = EngineSlashActionKind.OPEN_CONTEXT_STATS,
                    enabled = true,
                ),
            )

            else -> emptyList()
        }

        val normalized = query.trim().removePrefix("/").lowercase()
        val filtered = if (normalized.isEmpty()) {
            rawCommands
        } else {
            rawCommands.filter { cmd ->
                cmd.command.removePrefix("/").lowercase().contains(normalized) ||
                    cmd.title.lowercase().contains(normalized) ||
                    cmd.description.lowercase().contains(normalized) ||
                    cmd.aliases.any { it.lowercase().contains(normalized) }
            }
        }
        return filtered.distinctBy { it.action }
    }

    /**
     * Checks whether a `/` at [slashIndex] in [text] is a valid slash-command trigger
     * (rejecting URLs `https://...`, file paths `/storage/...`, dates `2026/12/22`, and fenced code blocks).
     */
    fun isValidSlashTrigger(text: String, slashIndex: Int): Boolean {
        if (slashIndex !in text.indices || text[slashIndex] != '/') return false
        if (slashIndex > 0) {
            val prev = text[slashIndex - 1]
            if (!prev.isWhitespace()) return false
        }
        // Reject when inside an unclosed markdown code fence before slashIndex.
        val prefix = text.substring(0, slashIndex)
        val fenceCount = Regex("(?m)^\\s*```").findAll(prefix).count()
        if (fenceCount % 2 != 0) return false
        // Reject if immediately followed by a path separator or digit (e.g., `/12` or `//`).
        val nextChar = text.getOrNull(slashIndex + 1)
        if (nextChar == '/' || (nextChar != null && nextChar.isDigit())) return false
        return true
    }

    /**
     * Consumes only the active `/query` token before [cursorOffset], preserving surrounding text.
     */
    fun consumeSlashToken(text: String, cursorOffset: Int): Pair<String, Int> {
        val safeCursor = cursorOffset.coerceIn(0, text.length)
        var start = safeCursor
        while (start > 0 && !text[start - 1].isWhitespace()) {
            start--
        }
        if (start >= safeCursor || text[start] != '/') return text to safeCursor
        val before = text.substring(0, start)
        val after = text.substring(safeCursor)
        val merged = (before + after.trimStart()).let { if (before.isEmpty()) it.trimStart() else it }
        return merged to before.length.coerceAtMost(merged.length)
    }
}
