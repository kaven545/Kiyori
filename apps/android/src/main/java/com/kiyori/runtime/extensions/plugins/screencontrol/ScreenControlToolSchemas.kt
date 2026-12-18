package com.kiyori.runtime.extensions.plugins.screencontrol

import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt

object ScreenControlToolNames {
    const val RUN = "screen_control_run"
    const val WINDOW = "screen_control_window"
    const val OBSERVE = "screen_control_observe"
    const val ACT = "screen_control_act"

    val ALL: Set<String> = setOf(RUN, WINDOW, OBSERVE, ACT)
}

internal object ScreenControlToolSchemas {
    fun buildToolPrompts(useEnglish: Boolean): List<ToolPrompt> =
        if (useEnglish) {
            listOf(runToolEn(), windowToolEn(), observeToolEn(), actToolEn())
        } else {
            listOf(runToolCn(), windowToolCn(), observeToolCn(), actToolCn())
        }

    fun toPromptHookItems(
        tools: List<ToolPrompt>,
        useEnglish: Boolean,
    ): List<Map<String, Any?>> {
        val categoryName = if (useEnglish) "AI Screen Control Tools" else "AI 控屏原生工具"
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

    private fun runToolCn() = ToolPrompt(
        name = ScreenControlToolNames.RUN,
        description = "AI 控屏核心执行工具：一次性完成跨页面的应用内多步骤操作并独立核验结果。支持「小窗接管」（mode=\"small_window\"，默认首选，在 Kiyori 独立虚拟屏小窗中运行，绝不打断用户当前对话）与「主屏接管」（mode=\"main_screen\"，操作真实物理屏幕）。当用户说「在小窗打开某应用并做某事」时直接一次性调用此工具即可，target_app 原生支持中文应用名（如「计算器」「笔记」「时钟」「设置」），严禁使用 shell 的 am start 猜系统小窗或先手动查包名。",
        parametersStructured = listOf(
            ToolParameterSchema(
                name = "intent",
                type = "string",
                description = "完整的应用内任务目标与完成判定条件。保留原始菜单路径、清零要求、计算模式和全部有序按键（含等号），一次转交，禁止改写算式或拆开重放。无需描述如何打开系统小窗。",
                required = true,
            ),
            ToolParameterSchema(
                name = "target_app",
                type = "string",
                description = "目标应用中文名或包名（如「计算器」「笔记」「tv.danmaku.bili」）；填 \"previous\" 自动接续用户上一个后台应用；操作当前已打开页面时可省略",
                required = false,
            ),
            ToolParameterSchema(
                name = "mode",
                type = "string",
                description = "控屏方式：\"small_window\"（默认优先，小窗接管，独立虚拟屏浮窗不抢占主屏）或 \"main_screen\"（主屏接管，直接操作真实屏幕）",
                required = false,
            ),
            ToolParameterSchema(
                name = "launch_mode",
                type = "string",
                description = "启动策略：\"resume\"（默认，保留后台或小窗内已有页面继续）、\"current\"（不切应用，直接操作当前画面）或 \"fresh\"（重新冷启回首页）",
                required = false,
            ),
            ToolParameterSchema(
                name = "agent_id",
                type = "string",
                description = "仅小窗模式有效：省略时自动复用同应用空闲小窗或默认小窗；可传 screen_control_window(action=\"list\") 返回的已有小窗 ID",
                required = false,
            ),
            ToolParameterSchema(
                name = "max_steps",
                type = "integer",
                description = "最大执行步数，正整数。默认 20，明确以等号结尾的单个算式另按键数增加，最多增加 40 步。显式指定时严格遵守。",
                required = false,
            ),
        ),
    )

    private fun runToolEn() = ToolPrompt(
        name = ScreenControlToolNames.RUN,
        description = "Primary AI Screen Control executor: delegates an entire multi-step in-app task with live controls and independent verification. Supports small_window (default, isolated virtual-display floating window without interrupting the user's main screen) and main_screen (physical display). When the user says 'open X in a small window and do Y', call this directly in ONE call; target_app accepts localized app names (e.g. Calculator, Notes, Settings) or package names. Never run shell 'am start --windowingMode' to guess OEM floating windows.",
        parametersStructured = listOf(
            ToolParameterSchema("intent", "string", "Delegate the complete goal once. Preserve exact paths, clear instructions, calculation mode, every ordered key including equals, and verification criteria. Do not rewrite or replay an expression.", required = true),
            ToolParameterSchema("target_app", "string", "Target app name or package name (or \"previous\" to resume the previous background app)", required = false),
            ToolParameterSchema("mode", "string", "Control mode: \"small_window\" (default, isolated floating virtual display) or \"main_screen\" (physical display)", required = false),
            ToolParameterSchema("launch_mode", "string", "Launch mode: \"resume\" (default, keep parked page), \"current\" (stay on current screen), or \"fresh\" (restart home)", required = false),
            ToolParameterSchema("agent_id", "string", "Small-window session ID to reuse an existing display; omit for smart reuse", required = false),
            ToolParameterSchema("max_steps", "integer", "Positive step limit. Default 20 plus up to 40 keys for one explicit expression ending in '='. Explicit limits are absolute.", required = false),
        ),
    )

    private fun windowToolCn() = ToolPrompt(
        name = ScreenControlToolNames.WINDOW,
        description = "管理 Kiyori AI 控屏独立小窗生命周期：列出当前存活小窗与授权状态、仅在小窗打开指定应用供用户自行操作、聚焦显示、收起省电、移回主屏或关闭销毁。",
        parametersStructured = listOf(
            ToolParameterSchema(
                name = "action",
                type = "string",
                description = "操作类型：\"list\"（查看全部存活小窗与通道就绪态）| \"open\"（在小窗打开指定应用）| \"focus\"（展开显示）| \"dock\"（收起省电）| \"move_to_main\"（移回主屏并关闭小窗）| \"close\"（关闭销毁指定小窗）| \"close_all\"（销毁全部小窗）",
                required = true,
            ),
            ToolParameterSchema(
                name = "target_app",
                type = "string",
                description = "action=\"open\" 时必填，支持中文应用名（如「计算器」「微信」「笔记」）或包名",
                required = false,
            ),
            ToolParameterSchema(
                name = "agent_id",
                type = "string",
                description = "目标小窗 ID（来自 list 返回；仅存在唯一小窗或唯一焦点小窗时可省略，多窗无焦点时必填）",
                required = false,
            ),
        ),
    )

    private fun windowToolEn() = ToolPrompt(
        name = ScreenControlToolNames.WINDOW,
        description = "Manage Kiyori AI Screen Control floating virtual-display windows: list active windows and readiness, open an app in a small window, focus, dock, move to main screen, close, or close_all.",
        parametersStructured = listOf(
            ToolParameterSchema("action", "string", "Action: list | open | focus | dock | move_to_main | close | close_all", required = true),
            ToolParameterSchema("target_app", "string", "App display name or package name when action=\"open\"", required = false),
            ToolParameterSchema("agent_id", "string", "Target small-window agent_id from list (defaults to focused/single window)", required = false),
        ),
    )

    private fun observeToolCn() = ToolPrompt(
        name = ScreenControlToolNames.OBSERVE,
        description = "单次只读观察当前主屏或指定小窗的界面语义树与可选截图（用于回答“现在屏幕上显示什么”或核对状态；多步骤交互任务请直接用 screen_control_run）。",
        parametersStructured = listOf(
            ToolParameterSchema("target", "string", "观察目标：\"main_screen\"（默认）或 \"small_window\"", required = false),
            ToolParameterSchema("agent_id", "string", "当 target=\"small_window\" 时可选指定小窗 ID", required = false),
            ToolParameterSchema("include_screenshot", "boolean", "是否附带注册好的多模态截图链接，默认 false", required = false),
            ToolParameterSchema("detail", "string", "主屏语义树详略程度：\"minimal\" | \"summary\"（默认）| \"full\"", required = false),
        ),
    )

    private fun observeToolEn() = ToolPrompt(
        name = ScreenControlToolNames.OBSERVE,
        description = "Read-only single-shot inspection of either the main screen or a specific small window (semantic UI tree plus optional screenshot image link). For multi-step interactions, use screen_control_run.",
        parametersStructured = listOf(
            ToolParameterSchema("target", "string", "Target surface: \"main_screen\" (default) or \"small_window\"", required = false),
            ToolParameterSchema("agent_id", "string", "Small-window agent_id when target=\"small_window\"", required = false),
            ToolParameterSchema("include_screenshot", "boolean", "Whether to include a registered screenshot image link (default false)", required = false),
            ToolParameterSchema("detail", "string", "Tree verbosity for main screen: minimal | summary (default) | full", required = false),
        ),
    )

    private fun actToolCn() = ToolPrompt(
        name = ScreenControlToolNames.ACT,
        description = "单步原子屏幕交互工具（仅在用户明确要求单次点击/滑动/按键/输入或小步微调时使用；跨页面完整任务请始终优先使用 screen_control_run）。支持显式指定主屏或绑定小窗目标，绝不隐式串屏。",
        parametersStructured = listOf(
            ToolParameterSchema("action", "string", "动作类型：click_element | tap | double_tap | long_press | swipe | set_text | press_key | wait", required = true),
            ToolParameterSchema("target", "string", "目标屏幕：\"main_screen\"（默认）或 \"small_window\"（操作已开小窗，绝不回退主屏）", required = false),
            ToolParameterSchema("agent_id", "string", "当 target=\"small_window\" 时的目标小窗 ID（来自 list / observe）", required = false),
            ToolParameterSchema("snapshot_id", "string", "可选，来自 screen_control_observe 的快照 ID，用于核验页面与节点引用一致性", required = false),
            ToolParameterSchema("node_id", "string", "可选，来自小窗 observe 语义树的节点 ID（用于小窗 click_element / set_text）", required = false),
            ToolParameterSchema("text", "string", "click_element 的可见文本，或 set_text 要写入的文本", required = false),
            ToolParameterSchema("content_desc", "string", "click_element 的无障碍描述 content-desc", required = false),
            ToolParameterSchema("resource_id", "string", "click_element 的资源 ID", required = false),
            ToolParameterSchema("bounds", "string", "click_element 的物理边界 '[l,t][r,b]'", required = false),
            ToolParameterSchema("partial_match", "boolean", "click_element 是否模糊匹配，默认 false", required = false),
            ToolParameterSchema("x", "number", "物理像素 X 坐标（tap/double_tap/long_press/swipe 起点）", required = false),
            ToolParameterSchema("y", "number", "物理像素 Y 坐标（tap/double_tap/long_press/swipe 起点）", required = false),
            ToolParameterSchema("end_x", "number", "swipe 终点 X 坐标", required = false),
            ToolParameterSchema("end_y", "number", "swipe 终点 Y 坐标", required = false),
            ToolParameterSchema("duration_ms", "integer", "swipe 时长毫秒，默认 300", required = false),
            ToolParameterSchema("key_code", "string", "press_key 的 Android 键码（如 KEYCODE_BACK、KEYCODE_ENTER）", required = false),
            ToolParameterSchema("seconds", "number", "wait 的等待秒数（0..10）", required = false),
        ),
    )

    private fun actToolEn() = ToolPrompt(
        name = ScreenControlToolNames.ACT,
        description = "Single atomic screen interaction primitive (for explicit single-step tap/click/swipe/text/key/wait; prefer screen_control_run for multi-step app tasks). Supports explicit main_screen or small_window targeting with zero cross-screen fallback.",
        parametersStructured = listOf(
            ToolParameterSchema("action", "string", "Action: click_element | tap | double_tap | long_press | swipe | set_text | press_key | wait", required = true),
            ToolParameterSchema("target", "string", "Target surface: \"main_screen\" (default) or \"small_window\" (strictly bound, never falls back to main screen)", required = false),
            ToolParameterSchema("agent_id", "string", "Target small-window agent_id from list / observe when target=\"small_window\"", required = false),
            ToolParameterSchema("snapshot_id", "string", "Optional snapshot_id from screen_control_observe for snapshot consistency checks", required = false),
            ToolParameterSchema("node_id", "string", "Optional semantic node_id from small-window observe for click_element / set_text", required = false),
            ToolParameterSchema("text", "string", "Visible text for click_element or input text for set_text", required = false),
            ToolParameterSchema("content_desc", "string", "Accessibility content-desc for click_element", required = false),
            ToolParameterSchema("resource_id", "string", "Resource ID for click_element", required = false),
            ToolParameterSchema("bounds", "string", "Physical bounds '[l,t][r,b]' for click_element", required = false),
            ToolParameterSchema("partial_match", "boolean", "Substring matching for click_element (default false)", required = false),
            ToolParameterSchema("x", "number", "Physical pixel X coordinate", required = false),
            ToolParameterSchema("y", "number", "Physical pixel Y coordinate", required = false),
            ToolParameterSchema("end_x", "number", "Swipe end X coordinate", required = false),
            ToolParameterSchema("end_y", "number", "Swipe end Y coordinate", required = false),
            ToolParameterSchema("duration_ms", "integer", "Swipe duration in ms (default 300)", required = false),
            ToolParameterSchema("key_code", "string", "Android key code name for press_key", required = false),
            ToolParameterSchema("seconds", "number", "Wait duration in seconds (0..10)", required = false),
        ),
    )
}
