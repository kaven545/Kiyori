package com.kiyori.ui.engines

import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.integration.ai.engines.ToolConfirmation
import com.kiyori.platform.services.core.EngineActivitySnapshot
import com.kiyori.runtime.engines.codex.HostBudgetPhase

internal enum class StatusStripTone {
    NEUTRAL,
    ACTIVE,
    WARNING,
    ERROR,
}

internal data class ConversationStatusStrip(
    val primaryText: String,
    val secondaryText: String? = null,
    val tone: StatusStripTone = StatusStripTone.ACTIVE,
    val showCheckStatus: Boolean = false,
    val showStopAction: Boolean = false,
    val stopActionLabel: String = "停止",
    val showDismissAction: Boolean = false,
    val steerCount: Int = 0,
    val isLive: Boolean = false,
    val isQueued: Boolean = false,
    val isApprovalWaiting: Boolean = false,
    val isError: Boolean = false,
)

internal data class ConversationStatusProjectionResult(
    val strip: ConversationStatusStrip?,
    val ownsExternalProgress: Boolean,
    val showLegacyProgress: Boolean,
    val elapsedSeconds: Int,
    val shouldTickStallClock: Boolean,
)

/**
 * Pure single-status-row projection for in-chat runtime activity.
 *
 * Guarantees:
 * - Never selects already-completed/failed tools as active.
 * - Priority hierarchy:
 *   1) Stopping / VerifyRequired / Uncertain
 *   2) Approval (host confirmation or protocol approval)
 *   3) Host call budget exhausted / wrap-up
 *   4) Queued
 *   5) Active non-terminal tool
 *   6) Active text streaming
 *   7) Waiting for runtime next step (honestly noting last saved file)
 *   8) Terminal error or pending review summary
 * - Suppresses legacy Kiyori input progress ONLY when an external runtime owns active progress.
 * - Uses monotonic elapsed clock, pausing during queue, approval, and background.
 */
/**
 * Pure monotonic active-time accumulator that pauses cleanly during queue, approval, stopping,
 * and background intervals without counting paused duration upon resume (S11 / §7.2 / C05).
 *
 * Example: foreground 10s -> background 90s -> foreground 5s => reports exactly 15s!
 */
internal class StallClockAccumulator {
    private var lastProgressMarker: Long = Long.MIN_VALUE
    private var accumulatedActiveMillis: Long = 0L
    private var activeSegmentStartMono: Long? = null

    fun reset(progressMarker: Long, nowMonoMillis: Long, ticking: Boolean) {
        lastProgressMarker = progressMarker
        accumulatedActiveMillis = 0L
        activeSegmentStartMono = if (ticking) nowMonoMillis else null
    }

    /**
     * Advances the accumulator to [nowMonoMillis] under the current [ticking] state and
     * [progressMarker] (`lastMeaningfulProgressElapsedMs`), returning active elapsed milliseconds
     * since the last meaningful progress (excluding all paused intervals).
     */
    fun sample(progressMarker: Long, nowMonoMillis: Long, ticking: Boolean): Long {
        if (progressMarker != lastProgressMarker) {
            reset(progressMarker, nowMonoMillis, ticking)
            return 0L
        }
        val segStart = activeSegmentStartMono
        if (ticking) {
            if (segStart == null) {
                activeSegmentStartMono = nowMonoMillis
                return accumulatedActiveMillis
            }
            val delta = (nowMonoMillis - segStart).coerceAtLeast(0L)
            return accumulatedActiveMillis + delta
        } else {
            if (segStart != null) {
                accumulatedActiveMillis += (nowMonoMillis - segStart).coerceAtLeast(0L)
                activeSegmentStartMono = null
            }
            return accumulatedActiveMillis
        }
    }
}

internal object ConversationStatusProjection {

    private fun displayNameForEngine(engineId: String?): String = when (engineId) {
        "deepseek-harness" -> "DeepSeek Harness"
        "antigravity" -> "Antigravity"
        "codex", null, "" -> "Codex"
        "kiyori" -> "Kiyori"
        else -> engineId
    }

    fun project(
        run: EngineActivitySnapshot?,
        hostConfirmation: ToolConfirmation?,
        pendingPatchCount: Int,
        showInputProcessingStatus: Boolean,
        nowMonotonicMillis: Long,
        isForeground: Boolean,
        reconcileNote: String? = null,
        errorTextResolver: (String) -> String = ::defaultErrorText,
        pendingPatchTextResolver: (Int) -> String = { count -> "有 $count 项文件改动待审阅" },
        accumulatedActiveMillisOverride: Long? = null,
    ): ConversationStatusProjectionResult {
        val runtimeLabel = displayNameForEngine(run?.engineId)
        val isBudgetExhausted = run?.budgetPhase == HostBudgetPhase.EXHAUSTED_0.name ||
            run?.budgetPhase == HostBudgetPhase.RESERVED_ONLY_0.name
        val isBudgetWrapUp = run?.budgetPhase == HostBudgetPhase.WRAP_UP_8.name ||
            run?.budgetPhase == HostBudgetPhase.FINALIZING_3.name
        val isLive = run != null && !run.phase.isTerminal
        val pendingProtocol = run?.pendingApproval
        val waitingOnApproval = hostConfirmation != null ||
            run?.phase == EngineRunPhase.WAITING_APPROVAL ||
            pendingProtocol != null
        val isQueued = run?.queued == true

        val shouldTickStallClock = isLive &&
            isForeground &&
            !isQueued &&
            !waitingOnApproval &&
            run?.stopping != true

        // S11 / C05: ALWAYS compare monotonic elapsedRealtime against monotonic `lastMeaningfulProgressElapsedMs`
        // (NEVER subtract wall-clock `lastMeaningfulProgressAtMillis` from monotonic elapsedRealtime!).
        val elapsedSeconds = if (shouldTickStallClock && run != null) {
            val activeMs = accumulatedActiveMillisOverride
                ?: run {
                    val monoBaseline = run.lastMeaningfulProgressElapsedMs.takeIf { it > 0L }
                        ?: run.lastMeaningfulProgressAtMillis
                    (nowMonotonicMillis - monoBaseline).coerceAtLeast(0L)
                }
            (activeMs / 1000L).toInt()
        } else {
            0
        }

        val ownsExternalProgress = isLive ||
            waitingOnApproval ||
            run?.phase == EngineRunPhase.UNCERTAIN ||
            run?.stoppingOutcome == "VERIFY_REQUIRED"

        val activeNonMessageItems = run?.items.orEmpty().filter { item ->
            item.kind != EngineItemKind.AGENT_MESSAGE && !item.isTerminalState
        }
        val latestActiveItem = activeNonMessageItems.lastOrNull()

        // When approval card itself is rendered below, omit duplicate status strip unless there is an approval error.
        val suppressStripForApprovalCard = (hostConfirmation != null || pendingProtocol != null) &&
            run?.approvalErrorCode.isNullOrBlank()

        val primary: String? = when {
            run?.stopping == true -> "正在停止，已保存的文件会保留"
            run?.stoppingOutcome == "VERIFY_REQUIRED" -> "停止结果待核对"
            run?.phase == EngineRunPhase.UNCERTAIN && run.errorCode == "CODEX_IDLE_STALL_TIMEOUT" ->
                errorTextResolver("CODEX_IDLE_STALL_TIMEOUT")
            run?.phase == EngineRunPhase.UNCERTAIN && run.engineId == "antigravity" ->
                if (run.errorCode == "ACP_CANCEL_UNVERIFIED") "停止未获确认，请核对已执行的操作" else "连接中断，请核对本轮结果"
            run?.phase == EngineRunPhase.UNCERTAIN -> "连接中断 · 写入结果待核对"
            !run?.approvalErrorCode.isNullOrBlank() && waitingOnApproval ->
                "审批回传未确认（${run?.approvalErrorCode}），请重新确认或核对状态"
            hostConfirmation != null -> "等待你确认 · ${hostConfirmation.title}"
            waitingOnApproval -> "等待你审批 $runtimeLabel 请求"
            isLive && isBudgetExhausted ->
                "本轮宿主调用次数已用完 · 等待 $runtimeLabel 收尾"
            isQueued -> "正在等待另一场 $runtimeLabel 任务结束"
            isLive && latestActiveItem != null -> {
                val base = when (latestActiveItem.kind) {
                    EngineItemKind.IMAGE_GENERATION -> "正在生成图片"
                    EngineItemKind.IMAGE_VIEW -> "正在查看图片"
                    EngineItemKind.WEB_SEARCH -> "联网搜索 · ${latestActiveItem.summary}"
                    EngineItemKind.COMMAND_EXECUTION -> "代码执行 · ${latestActiveItem.summary}"
                    EngineItemKind.MCP_TOOL, EngineItemKind.DYNAMIC_TOOL -> when (latestActiveItem.toolName) {
                        "kiyori_fs_write", "kiyori_fs_edit", "kiyori_fs_write_commit" -> "正在保存文件"
                        "kiyori_fs_write_begin" -> "正在准备分段写入"
                        "kiyori_fs_write_chunk" -> "正在分段暂存文件"
                        "kiyori_fs_write_status" -> "正在核对暂存进度"
                        "kiyori_fs_write_abort" -> "正在取消暂存写入"
                        "kiyori_fs_delete" -> "正在删除文件"
                        "kiyori_fs_read", "kiyori_fs_list", "kiyori_fs_search" -> "正在读取工作区"
                        "kiyori_fs_view_image" -> "正在读取图片"
                        "kiyori_terminal_exec" -> "正在执行终端命令"
                        "kiyori_plan_update" -> "正在更新任务计划"
                        else -> "正在执行 · ${latestActiveItem.toolName ?: latestActiveItem.summary}"
                    }
                    EngineItemKind.AUTO_APPROVAL_REVIEW -> "智能审阅 · ${latestActiveItem.summary}"
                    EngineItemKind.REASONING_SUMMARY -> "深度思考中…"
                    else -> "$runtimeLabel · ${latestActiveItem.summary}"
                }
                if (activeNonMessageItems.size > 1) "$base · 另有 ${activeNonMessageItems.size - 1} 项" else base
            }
            isLive && run?.hasAgentTextDelta == true -> "正在回答…"
            isLive && !run?.lastSavedFileName.isNullOrBlank() ->
                "${run?.lastSavedFileName} 已保存 · 等待 $runtimeLabel 继续"
            isLive && run?.reasoningPreview?.isNotBlank() == true ->
                "思考中 · ${run.reasoningPreview.lineSequence().lastOrNull().orEmpty().take(48)}"
            isLive -> "等待 $runtimeLabel 继续"
            run?.errorCode != null -> errorTextResolver(run.errorCode)
            pendingPatchCount > 0 -> pendingPatchTextResolver(pendingPatchCount)
            else -> null
        }

        val secondary: String? = when {
            !reconcileNote.isNullOrBlank() -> reconcileNote
            isLive && isBudgetWrapUp && (run?.budgetOrdinaryRemaining ?: 0) > 0 ->
                "剩余 ${run?.budgetOrdinaryRemaining ?: 0} 次常规宿主调用，正在准备收尾"
            shouldTickStallClock && elapsedSeconds >= 15 ->
                "上次进展 $elapsedSeconds 秒前"
            isLive && run.engineId == "antigravity" && !isQueued && !run.stopping -> buildList {
                if (run.contextObservedThisTurn) run.usage?.contextUsedTokens?.let { add("上下文 $it") }
                if (run.usageObservedThisTurn) run.usage?.lastTokens?.let { add("本轮 $it token") }
                if (run.streamedCharacters > 0) add("输出 ${run.streamedCharacters} 字符")
            }.joinToString(" · ").ifBlank { null }
            else -> null
        }

        val showCheckStatus = (shouldTickStallClock && elapsedSeconds >= 45) ||
            run?.phase == EngineRunPhase.UNCERTAIN ||
            run?.stoppingOutcome == "VERIFY_REQUIRED" ||
            !run?.approvalErrorCode.isNullOrBlank()

        val showStopAction = isQueued || (shouldTickStallClock && run?.stopping != true && elapsedSeconds >= 90)
        val isError = (run?.errorCode != null && !isLive) ||
            run?.phase == EngineRunPhase.UNCERTAIN ||
            !run?.approvalErrorCode.isNullOrBlank()

        val visibleStrip = if (primary == null || suppressStripForApprovalCard) {
            null
        } else if (!showInputProcessingStatus && !isError && !waitingOnApproval && !showCheckStatus && pendingPatchCount == 0) {
            // Respect user's preference to hide passive live progress while NEVER hiding errors,
            // uncertain outcomes, check-status recovery, or pending review / approvals.
            null
        } else {
            val tone = when {
                isError -> StatusStripTone.ERROR
                waitingOnApproval || isBudgetExhausted ||
                    run?.stoppingOutcome == "VERIFY_REQUIRED" -> StatusStripTone.WARNING
                isLive -> StatusStripTone.ACTIVE
                else -> StatusStripTone.NEUTRAL
            }
            ConversationStatusStrip(
                primaryText = primary,
                secondaryText = secondary,
                tone = tone,
                showCheckStatus = showCheckStatus,
                showStopAction = showStopAction,
                stopActionLabel = if (isQueued) "取消" else "停止",
                showDismissAction = isError && run?.phase != EngineRunPhase.UNCERTAIN && !waitingOnApproval,
                steerCount = if (isLive) (run?.steerCount ?: 0) else 0,
                isLive = isLive,
                isQueued = isQueued,
                isApprovalWaiting = waitingOnApproval,
                isError = isError,
            )
        }

        val showLegacyProgress = showInputProcessingStatus && visibleStrip == null && !ownsExternalProgress

        return ConversationStatusProjectionResult(
            strip = visibleStrip,
            ownsExternalProgress = ownsExternalProgress,
            showLegacyProgress = showLegacyProgress,
            elapsedSeconds = elapsedSeconds,
            shouldTickStallClock = shouldTickStallClock,
        )
    }

    fun defaultErrorText(code: String): String = when (code) {
        "USAGE_LIMIT" -> "已达用量限制，请查看套餐或应用限额。"
        "CODE_HOST_FAILED" -> "配套组件启动失败，请检查组件更新。"
        "CODEX_MANAGED_SIGN_IN_REQUIRED" -> "Codex 官方登录已失效，请前往「我的账号 → ChatGPT 登录」重新连接。"
        "CODEX_MODEL_CHANGED" -> "所选模型已不可用，请重新选择。"
        "CODEX_UPDATE_REQUIRED" -> "配套组件版本不兼容，请在智能体运行时中检查更新。"
        "CODEX_AUTH_FAILED" -> "账号授权已失效，请前往「我的账号」重新授权。"
        "USAGE_STORAGE_FAILED" -> "暂时无法读取用量记录，请稍后重试。"
        "CODEX_PIPE_DISCONNECTED", "TOOL_REPLY_FLUSH_FAILED" -> "连接中断 · 写入结果待核对"
        "CODEX_IDLE_STALL_TIMEOUT" -> "运行时长时间无响应 · 请先核对执行结果"
        "CODEX_RUNTIME_BUSY" -> "另一场运行时任务正在执行，请稍候"
        "TOOL_DECLARATION_CHANGED" -> "当前对话的工具连接声明已变化，请新建对话后再使用新增工具。"
        "APPROVAL_REPLY_FAILED" -> "审批结果未能送达运行时，请检查状态。"
        "ACP_AUTO_UNAVAILABLE" -> "运行时未提供自动审查，请切换到人工审查。"
        "ACP_MODE_MISMATCH" -> "运行时未确认权限模式，未发送消息。"
        "ACP_HTTP_MCP_UNSUPPORTED" -> "当前组件不支持工具连接，请更新组件或关闭工具连接。"
        "ACP_DISCONNECTED", "ACP_STREAM_EOF", "ACP_RPC_TIMEOUT", "ACP_FRAME_TOO_LARGE" -> "Antigravity 连接中断，请检查组件。"
        "ACP_RPC_ERROR" -> "Antigravity 返回错误，请检查账号、网络和额度。"
        "ACP_MODEL_UNAVAILABLE" -> "所选模型在当前 Antigravity 目录中不可用，未发送消息。"
        "ACP_MODEL_MISMATCH" -> "运行时未能确认所选模型，已在发送前中止。"
        "ACP_EFFORT_UNAVAILABLE", "ACP_EFFORT_MISMATCH" -> "所选思考强度在当前模型上不可用，未发送消息。"
        "ACP_RESUME_UNSUPPORTED" -> "原会话不支持恢复，请保留记录并新建分支。"
        "ACP_MAX_TOKENS" -> "回答未完成（达到输出上限），如需继续请手动发送。"
        "ACP_MAX_TURN_REQUESTS" -> "回答未完成（达到本轮请求上限），如需继续请手动发送。"
        "ACP_REFUSAL" -> "Antigravity 拒绝了本次请求。"
        "ANTIGRAVITY_SESSION_UNSUPPORTED" -> "配套组件仅支持账号检查，请更新配套组件后再试。"
        "PROCESS_LAUNCH_FAILED" -> "Antigravity 进程启动失败，请更新配套组件并在「我的账号」复查。"
        "ANTIGRAVITY_INSTALLATION_INVALID", "BINARY_NOT_BUNDLED" -> "请在「我的账号 → Antigravity」检查配套组件的安装和签名。"
        "ANTIGRAVITY_BIND_FAILED", "CLIENT_DEAD" -> "未连接到 Antigravity 服务，请在「我的账号」复查组件。"
        "ANTIGRAVITY_HANDSHAKE_INVALID", "HOST_EPOCH_MISMATCH" -> "Antigravity 服务已变化，请复查组件连接。"
        "ANTIGRAVITY_RELAY_FAILED" -> "无法启动 Antigravity 本地网络中继，请检查网络设置。"
        "ANTIGRAVITY_WORKSPACE_FAILED" -> "无法创建 Antigravity 会话目录，请检查设备存储空间。"
        "ANTIGRAVITY_PIPE_FAILED" -> "无法创建 Antigravity 通信管道，请重启配套组件。"
        "ANTIGRAVITY_PREPARE_FAILED" -> "Antigravity 会话准备失败，消息尚未发送。请检查会话与存储空间。"
        "ANTIGRAVITY_OPEN_FAILED" -> "未能打开 Antigravity 对话通道，消息尚未发送。请在「我的账号」复查。"
        "ANTIGRAVITY_SESSION_FAILED" -> "Antigravity 会话异常结束，请先核对本轮结果。"
        "AUTH_REQUIRED", "IDENTITY_EPOCH_MISMATCH", "ANTIGRAVITY_AUTH_REQUIRED" -> "Google 登录已失效，请前往「我的账号 → Antigravity」重新登录。"
        "RUNTIME_BUSY" -> "另一场 Antigravity 任务正在执行，请稍候。"
        "SESSION_CONTAMINATED" -> "上一会话停止结果未确认，请检查组件状态后再试。"
        else -> "未能完成本轮任务（$code）"
    }
}
