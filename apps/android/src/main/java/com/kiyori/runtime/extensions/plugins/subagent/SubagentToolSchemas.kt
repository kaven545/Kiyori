package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt

object SubagentToolNames {
    const val SPAWN = "spawn_subagent"
    const val FORK = "fork_subagent"
    const val MESSAGE = "message_subagent"
    const val CHECK = "check_subagent"
    const val INTERRUPT = "interrupt_subagent"
    const val LIST_MODELS = "list_subagent_models"

    val ALL: Set<String> = setOf(SPAWN, FORK, MESSAGE, CHECK, INTERRUPT, LIST_MODELS)

    /** 可在同批次内受全局信号量控制并发派发的子智能体编排工具 */
    val PARALLEL_ORCHESTRATION: Set<String> = setOf(SPAWN, FORK, MESSAGE, CHECK, LIST_MODELS)

    /** 仅允许在 read_only 子智能体中暴露与执行的只读/查询工具集合（由 SubagentToolCatalog 统一推导） */
    val READ_ONLY_ALLOWED_TOOLS: Set<String>
        get() = SubagentToolCatalog.READ_ONLY_BASE_TOOLS

    /** 在 workspace_write 档位中，在只读工具之外额外放行的工作区协作写入工具集合（不含 execute_shell） */
    val WORKSPACE_WRITE_EXTRA_TOOLS: Set<String>
        get() = SubagentToolCatalog.WORKSPACE_MUTATION_TOOLS

    val WORKSPACE_WRITE_ALLOWED_TOOLS: Set<String>
        get() = SubagentToolCatalog.WORKSPACE_WRITE_BASE_TOOLS
}

internal object SubagentToolSchemas {
    fun buildToolPrompts(
        useEnglish: Boolean,
        canSpawnChildren: Boolean,
        includeModelListing: Boolean,
    ): List<ToolPrompt> {
        val list = mutableListOf<ToolPrompt>()
        if (canSpawnChildren) {
            list += if (useEnglish) spawnToolEn() else spawnToolCn()
            list += if (useEnglish) forkToolEn() else forkToolCn()
        }
        list += if (useEnglish) messageToolEn() else messageToolCn()
        list += if (useEnglish) checkToolEn() else checkToolCn()
        list += if (useEnglish) interruptToolEn() else interruptToolCn()
        if (includeModelListing && canSpawnChildren) {
            list += if (useEnglish) listModelsToolEn() else listModelsToolCn()
        }
        return list
    }

    fun toPromptHookItems(
        tools: List<ToolPrompt>,
        useEnglish: Boolean,
    ): List<Map<String, Any?>> {
        val categoryName = if (useEnglish) "Subagent Orchestration Tools" else "子智能体编排工具"
        return tools.map { tool ->
            mapOf(
                "categoryName" to categoryName,
                "categoryHeader" to "",
                "categoryFooter" to "",
                "name" to tool.name,
                "description" to tool.description,
                "parameters" to tool.parameters,
                "details" to tool.details,
                "notes" to tool.notes,
                "parametersStructured" to tool.parametersStructured.orEmpty().map { p ->
                    mapOf(
                        "name" to p.name,
                        "type" to p.type,
                        "description" to p.description,
                        "required" to p.required,
                        "default" to p.default,
                    )
                },
            )
        }
    }

    private fun spawnToolEn() = ToolPrompt(
        name = SubagentToolNames.SPAWN,
        description = "Launch an independent subagent conversation with a fresh context to research, analyze, or execute a scoped subtask. Multiple spawn_subagent calls in the same turn execute in parallel (bounded by concurrency settings).",
        parametersStructured = listOf(
            ToolParameterSchema("task", "string", "Short, clear task title shown in the subagent lineage UI (<= 120 chars)", required = true),
            ToolParameterSchema("prompt", "string", "Complete self-contained instructions, target paths/context, and expected deliverable for the subagent", required = true),
            ToolParameterSchema("mode", "string", "Lifecycle hint: continuable (default, supports direct user chat and message_subagent follow-ups) or one_shot", required = false),
            ToolParameterSchema("wait", "boolean", "true (default) waits for completion and returns full summary; false dispatches in background and returns subagent_id immediately", required = false),
            ToolParameterSchema("name", "string", "Optional short stable alias (e.g. researcher, ui-auditor)", required = false),
            ToolParameterSchema("model_id", "string", "Optional allowed route key from list_subagent_models (only when model selection is enabled)", required = false),
            ToolParameterSchema("permission_profile", "string", "Capability ceiling (initial default read_only, monotonically bounded by parent): no_tools | read_only | workspace_write (requires bound workspace, includes create_file/edit_file) | full", required = false),
            ToolParameterSchema("approval_mode", "string", "Optional approval policy: inherit | ask_writes_only | auto_allow (bounded by parent & global ASK/FORBID rules)", required = false),
            ToolParameterSchema("allow_delegation", "boolean", "Optional (default false): allow this subagent to spawn child subagents when nested delegation is enabled", required = false),
            ToolParameterSchema("max_model_turns", "integer", "Optional max model response turns for this turn (>= 1; clamped by global limit). When >= 2, the final turn automatically closes tools for graceful summarization.", required = false),
            ToolParameterSchema("max_tool_calls", "integer", "Optional max total tool invocations for this turn (>= 1). Enforced before each tool execution; excess calls in the same batch are rejected cleanly and the turn transitions to a final answer.", required = false),
            ToolParameterSchema("max_steps", "integer", "Compatibility alias for max_model_turns (>= 1; clamped by global limit)", required = false),
            ToolParameterSchema("max_tokens", "integer", "Optional post-response cumulative input+output token threshold for this turn (>= 1; clamped by global limit)", required = false),
            ToolParameterSchema("require_requested_profile", "boolean", "Optional (default false): fail immediately before spawning if effective permission_profile is restricted below the requested profile", required = false),
            ToolParameterSchema("required_tools", "string", "Optional comma-separated or JSON array of tools strictly required for this task; fails before spawning if unavailable under effective policy", required = false),
            ToolParameterSchema("allowed_tools", "string", "Optional comma-separated or JSON array allowlist to further narrow tools within the profile", required = false),
            ToolParameterSchema("denied_tools", "string", "Optional comma-separated or JSON array denylist to block specific tools", required = false),
            ToolParameterSchema("read_only", "boolean", "Legacy shorthand: true maps to permission_profile=\"read_only\"", required = false),
        ),
    )

    private fun spawnToolCn() = ToolPrompt(
        name = SubagentToolNames.SPAWN,
        description = "派发一个拥有全新独立上下文的子智能体对话，负责专项调研、多角度分析或独立子任务。同一回合内发出的多个 spawn_subagent 调用会自动并发执行（受并发上限约束）。",
        parametersStructured = listOf(
            ToolParameterSchema("task", "string", "简短清晰的任务标题，用于谱系树与子对话顶栏展示（不超过 120 字）", required = true),
            ToolParameterSchema("prompt", "string", "完整、自包含的执行指令、相关路径/背景与期望产出格式", required = true),
            ToolParameterSchema("mode", "string", "生命周期提示：continuable（默认，支持用户与父对话持续追问）或 one_shot", required = false),
            ToolParameterSchema("wait", "boolean", "true（默认）同步等待完成并返回结果摘要；false 异步后台派发并立即返回 subagent_id", required = false),
            ToolParameterSchema("name", "string", "可选简短别名（如 researcher、code-reviewer）", required = false),
            ToolParameterSchema("model_id", "string", "可选，从 list_subagent_models 返回的白名单模型路由键（仅在开启子智能体模型选择时生效）", required = false),
            ToolParameterSchema("permission_profile", "string", "工具权限档位（初始默认 read_only，遵循最小权限原则，不超过父对话上限）：no_tools（纯推理）| read_only（只读探索）| workspace_write（需已绑定工作区，含 create_file/edit_file 等工作区读写）| full（继承完全权限）", required = false),
            ToolParameterSchema("approval_mode", "string", "可选审批策略：inherit（跟随主对话）| ask_writes_only（只读免审，写入询问，受全局设置约束）| auto_allow（仅收紧或继承父级，无法突破全局 ASK/FORBID）", required = false),
            ToolParameterSchema("allow_delegation", "boolean", "可选（默认 false）：是否允许该子智能体继续派生下级子智能体（需全局允许嵌套且未达深度上限）", required = false),
            ToolParameterSchema("max_model_turns", "integer", "可选，限制本回合最大模型响应轮次（>= 1，不超过全局上限；>= 2 时末轮自动禁用工具优雅收尾汇总）", required = false),
            ToolParameterSchema("max_tool_calls", "integer", "可选，限制本回合最大工具调用总次数（>= 1；在工具执行前强制生效，同批超额调用将被结构化拦截并转入无工具最终汇总）", required = false),
            ToolParameterSchema("max_steps", "integer", "max_model_turns 的向后兼容别名（>= 1，不超过全局上限）", required = false),
            ToolParameterSchema("max_tokens", "integer", "可选，本回合响应后累计输入+输出 Token 阈值（>= 1，不超过全局上限）", required = false),
            ToolParameterSchema("require_requested_profile", "boolean", "可选（默认 false）：若实际生效权限档位被收紧至低于请求档位，在创建前直接结构化失败", required = false),
            ToolParameterSchema("required_tools", "string", "可选必需工具列表（逗号分隔或 JSON 数组）；若任一工具在当前策略下不可用，则在创建前直接拒绝", required = false),
            ToolParameterSchema("allowed_tools", "string", "可选工具白名单（逗号分隔或 JSON 数组），在档位内进一步收窄工具", required = false),
            ToolParameterSchema("denied_tools", "string", "可选工具黑名单（逗号分隔或 JSON 数组），禁用指定工具", required = false),
            ToolParameterSchema("read_only", "boolean", "兼容简写：传 true 等价于 permission_profile=\"read_only\"", required = false),
        ),
    )

    private fun forkToolEn() = ToolPrompt(
        name = SubagentToolNames.FORK,
        description = "Fork a subagent from a replay-safe snapshot of the current conversation's completed history so it inherits existing discussion context before pursuing a dedicated branch of work.",
        parametersStructured = listOf(
            ToolParameterSchema("task", "string", "Short task title for the forked subagent", required = true),
            ToolParameterSchema("prompt", "string", "Focused task instructions appended onto the forked context", required = true),
            ToolParameterSchema("mode", "string", "continuable (default) or one_shot", required = false),
            ToolParameterSchema("wait", "boolean", "true (default) waits for completion; false runs in background", required = false),
            ToolParameterSchema("name", "string", "Optional short alias", required = false),
            ToolParameterSchema("model_id", "string", "Optional allowed model route key from list_subagent_models", required = false),
            ToolParameterSchema("permission_profile", "string", "Optional capability profile (initial default read_only): no_tools | read_only | workspace_write | full", required = false),
            ToolParameterSchema("approval_mode", "string", "Optional approval policy: inherit | ask_writes_only | auto_allow (cannot bypass global ASK/FORBID)", required = false),
            ToolParameterSchema("allow_delegation", "boolean", "Optional (default false): allow spawning child subagents when nested delegation is enabled", required = false),
            ToolParameterSchema("max_model_turns", "integer", "Optional max model response turns per turn (>= 1; clamped by global limit; graceful finalization on last turn when >= 2)", required = false),
            ToolParameterSchema("max_tool_calls", "integer", "Optional max total tool invocations for this turn (>= 1)", required = false),
            ToolParameterSchema("max_steps", "integer", "Compatibility alias for max_model_turns (>= 1; clamped by global limit)", required = false),
            ToolParameterSchema("max_tokens", "integer", "Optional post-response cumulative token threshold per turn (>= 1; clamped by global limit)", required = false),
            ToolParameterSchema("require_requested_profile", "boolean", "Optional (default false): fail before forking if effective profile is restricted below requested profile", required = false),
            ToolParameterSchema("required_tools", "string", "Optional comma-separated or JSON array of tools strictly required for this task", required = false),
            ToolParameterSchema("allowed_tools", "string", "Optional comma-separated or JSON array tool allowlist", required = false),
            ToolParameterSchema("denied_tools", "string", "Optional comma-separated or JSON array tool denylist", required = false),
            ToolParameterSchema("read_only", "boolean", "Legacy shorthand: true maps to permission_profile=\"read_only\"", required = false),
            ToolParameterSchema("context_brief", "string", "Optional concise handoff summary of findings from the current unclosed turn that are not yet in persisted history", required = false),
            ToolParameterSchema("history_mode", "string", "Optional parent history inheritance mode: full (default, replay-safe snapshot) | summary (latest saved summary if present + context_brief) | none (only context_brief)", required = false),
        ),
    )

    private fun forkToolCn() = ToolPrompt(
        name = SubagentToolNames.FORK,
        description = "基于当前对话已完成的安全闭合历史快照分叉出一个子智能体，使其继承已有讨论背景后再专注执行独立支线任务。",
        parametersStructured = listOf(
            ToolParameterSchema("task", "string", "简短的任务标题", required = true),
            ToolParameterSchema("prompt", "string", "在继承历史背景后追加给该子智能体的明确任务指令", required = true),
            ToolParameterSchema("mode", "string", "continuable（默认，可续聊）或 one_shot", required = false),
            ToolParameterSchema("wait", "boolean", "true（默认）同步等待完成；false 异步后台运行", required = false),
            ToolParameterSchema("name", "string", "可选简短别名", required = false),
            ToolParameterSchema("model_id", "string", "可选，白名单模型路由键", required = false),
            ToolParameterSchema("permission_profile", "string", "可选工具权限档位（初始默认 read_only）：no_tools | read_only | workspace_write | full", required = false),
            ToolParameterSchema("approval_mode", "string", "可选审批策略：inherit | ask_writes_only | auto_allow（受父级与全局 ASK/FORBID 约束）", required = false),
            ToolParameterSchema("allow_delegation", "boolean", "可选（默认 false）：是否允许继续派生下级子智能体", required = false),
            ToolParameterSchema("max_model_turns", "integer", "可选，本回合最大模型响应轮次上限（>= 1；>= 2 时末轮自动无工具优雅收尾）", required = false),
            ToolParameterSchema("max_tool_calls", "integer", "可选，本回合最大工具调用总次数上限（>= 1）", required = false),
            ToolParameterSchema("max_steps", "integer", "max_model_turns 的向后兼容别名（>= 1）", required = false),
            ToolParameterSchema("max_tokens", "integer", "可选，本回合响应后累计 Token 阈值上限（>= 1）", required = false),
            ToolParameterSchema("require_requested_profile", "boolean", "可选（默认 false）：若实际权限被收紧至低于请求档位，创建前直接结构化失败", required = false),
            ToolParameterSchema("required_tools", "string", "可选必需工具列表（逗号分隔或 JSON 数组），策略不满足时创建前直接拒绝", required = false),
            ToolParameterSchema("allowed_tools", "string", "可选工具白名单（逗号分隔或 JSON 数组）", required = false),
            ToolParameterSchema("denied_tools", "string", "可选工具黑名单（逗号分隔或 JSON 数组）", required = false),
            ToolParameterSchema("read_only", "boolean", "兼容简写：传 true 限制为只读工具", required = false),
            ToolParameterSchema("context_brief", "string", "可选，补充传递本轮尚未闭合工具回合中刚获取的关键事实交接摘要", required = false),
            ToolParameterSchema("history_mode", "string", "可选父历史继承模式：full（默认，安全闭合历史快照）| summary（仅已有的最新摘要 + context_brief）| none（仅传 context_brief）", required = false),
        ),
    )

    private fun messageToolEn() = ToolPrompt(
        name = SubagentToolNames.MESSAGE,
        description = "Send a NEW follow-up turn to a direct child, including a completed one_shot subagent. NEVER use message_subagent merely to check progress or collect an in-flight report — use check_subagent(wait_timeout_sec=...) instead.",
        parametersStructured = listOf(
            ToolParameterSchema("subagent_id", "string", "Target subagent_id returned by spawn_subagent or fork_subagent", required = true),
            ToolParameterSchema("prompt", "string", "Follow-up message or refinement instructions", required = true),
            ToolParameterSchema("wait", "boolean", "true (default) waits for the subagent turn to finish; false runs in background", required = false),
            ToolParameterSchema("on_busy", "string", "If busy, reject (default), wait up to 120s before starting a NEW turn, or interrupt_and_send (interrupt current turn, send if idle within 1.5s). Do NOT use on_busy=\"wait\" just to poll status — use check_subagent instead.", required = false),
            ToolParameterSchema("max_model_turns", "integer", "Override max model turns for this turn (>= 1). Defaults to global budget unless inherit_budget=true.", required = false),
            ToolParameterSchema("max_tool_calls", "integer", "Override max total tool calls for this turn (>= 1).", required = false),
            ToolParameterSchema("max_steps", "integer", "Compatibility alias for max_model_turns (>= 1).", required = false),
            ToolParameterSchema("max_tokens", "integer", "Override cumulative token budget for this turn (>= 1). Defaults to global budget unless inherit_budget=true.", required = false),
            ToolParameterSchema("inherit_budget", "boolean", "Optional (default false): set true to explicitly inherit the original spawn max_model_turns / max_tool_calls / max_tokens instead of using global defaults.", required = false),
        ),
    )

    private fun messageToolCn() = ToolPrompt(
        name = SubagentToolNames.MESSAGE,
        description = "向当前对话直属子智能体发起一轮新的续聊指令（已结束的 one_shot 也可续聊）。严禁用于探测进度或等待现有结果，纯等待/查收必须使用 check_subagent(wait_timeout_sec=...)。",
        parametersStructured = listOf(
            ToolParameterSchema("subagent_id", "string", "目标子智能体 ID（由 spawn_subagent 或 fork_subagent 返回）", required = true),
            ToolParameterSchema("prompt", "string", "要发送给该子智能体的后续消息或补充指令", required = true),
            ToolParameterSchema("wait", "boolean", "true（默认）等待该轮完成并返回结果；false 后台异步执行", required = false),
            ToolParameterSchema("on_busy", "string", "可选，繁忙时 reject（默认拒绝）、wait（最多等待 120 秒后发起新回合）或 interrupt_and_send（中断并在 1.5 秒内空闲后续发）。注意：wait 会发起新回合，请勿用于纯探进度。", required = false),
            ToolParameterSchema("max_model_turns", "integer", "覆盖本轮最大模型响应轮次上限（>= 1）；默认使用全局预算而非隐式继承创建时的严苛限制", required = false),
            ToolParameterSchema("max_tool_calls", "integer", "覆盖本轮最大工具调用总次数上限（>= 1）", required = false),
            ToolParameterSchema("max_steps", "integer", "max_model_turns 的向后兼容别名（>= 1）", required = false),
            ToolParameterSchema("max_tokens", "integer", "覆盖本轮累计 Token 上限（>= 1）；默认使用全局预算", required = false),
            ToolParameterSchema("inherit_budget", "boolean", "可选（默认 false）：仅当需要显式沿用首次派发时的受限预算时传 true", required = false),
        ),
    )

    private fun checkToolEn() = ToolPrompt(
        name = SubagentToolNames.CHECK,
        description = "Inspect live status, queue/run phase, elapsed time, token usage, and latest output summary of one or all subagents spawned from this conversation. Optionally wait up to wait_timeout_sec seconds for active subagents to finish.",
        parametersStructured = listOf(
            ToolParameterSchema("subagent_id", "string", "Optional specific subagent_id; omit to inspect all direct subagents", required = false),
            ToolParameterSchema("wait_timeout_sec", "integer", "Optional seconds (0..120) to wait for running target subagents to finish before returning", required = false),
            ToolParameterSchema("status", "string", "Optional status filter when listing multiple subagents: all (default) | active (includes queue and approval) | running (executing only) | completed | failed | cancelled", required = false),
            ToolParameterSchema("verbose", "boolean", "Optional (default true for single subagent_id, false for list): include full summaries and detailed metrics", required = false),
        ),
    )

    private fun checkToolCn() = ToolPrompt(
        name = SubagentToolNames.CHECK,
        description = "查看单个或全部直属子智能体的实时状态、排队/执行阶段、已耗时、Token 消耗与最新输出摘要；可传 wait_timeout_sec（0..120 秒）协作等待后台子智能体完成。",
        parametersStructured = listOf(
            ToolParameterSchema("subagent_id", "string", "可选，指定某个 subagent_id；留空则返回当前对话全部直属子智能体", required = false),
            ToolParameterSchema("wait_timeout_sec", "integer", "可选，最多等待多少秒（0..120）以收割正在运行的后台子智能体结果", required = false),
            ToolParameterSchema("status", "string", "可选状态过滤（查询多个子智能体时）：all（默认）| active | running | completed | failed | cancelled", required = false),
            ToolParameterSchema("verbose", "boolean", "可选（单查默认 true，列表默认 false）：是否返回完整输出摘要与详细指标", required = false),
        ),
    )

    private fun interruptToolEn() = ToolPrompt(
        name = SubagentToolNames.INTERRUPT,
        description = "Interrupt and stop a currently running subagent in this conversation tree.",
        parametersStructured = listOf(
            ToolParameterSchema("subagent_id", "string", "Target subagent_id to stop", required = true),
        ),
    )

    private fun interruptToolCn() = ToolPrompt(
        name = SubagentToolNames.INTERRUPT,
        description = "安全中断并停止当前对话树下正在运行的指定子智能体。",
        parametersStructured = listOf(
            ToolParameterSchema("subagent_id", "string", "要中断的目标 subagent_id", required = true),
        ),
    )

    private fun listModelsToolEn() = ToolPrompt(
        name = SubagentToolNames.LIST_MODELS,
        description = "List the user-approved model routes available for subagent routing via model_id.",
        parametersStructured = emptyList(),
    )

    private fun listModelsToolCn() = ToolPrompt(
        name = SubagentToolNames.LIST_MODELS,
        description = "查询用户在设置中允许子智能体选用的模型白名单及对应 model_id。",
        parametersStructured = emptyList(),
    )
}
