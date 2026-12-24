package com.kiyori.runtime.extensions.plugins.screencontrol

import android.content.Context
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.runtime.chat.hooks.PromptHookContext
import com.kiyori.runtime.chat.hooks.PromptHookMutation
import com.kiyori.runtime.chat.hooks.PromptHookRegistry
import com.kiyori.runtime.chat.hooks.SystemPromptComposeHook
import com.kiyori.runtime.chat.hooks.ToolPromptComposeHook
import com.kiyori.runtime.extensions.plugins.NativeCapabilityPlugin
import com.kiyori.runtime.extensions.plugins.NativeCapabilityToolboxEntry
import com.kiyori.runtime.tools.AIToolHandler
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 原生 AI 控屏插件（与 NativePlanModePlugin、NativeSubagentPlugin 平级）：
 * - 彻底取代旧 `automatic_ui_base` QuickJS 脚本包，零 `use_package` / `package_proxy` 绕路；
 * - 通过字节级静态 `SystemPromptComposeHook` 明确锚定「小窗 = Kiyori 独立虚拟屏小窗接管」，
 *   杜绝模型把“小窗”误解为厂商系统小窗而乱用 shell `am start --windowingMode` 打开全屏应用；
 * - 通过 `ToolPromptComposeHook` 原生暴露 4 个高内聚工具：`screen_control_run`、`screen_control_window`、
 *   `screen_control_observe`、`screen_control_act`；关闭开关时注入 0 Token 且不暴露任何控屏工具。
 */
object NativeScreenControlPlugin : NativeCapabilityPlugin {
    override val id: String = "builtin.native.screen_control"

    const val TOGGLE_ID = "screen_control"

    private val installed = AtomicBoolean(false)
    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val enabledGeneration = AtomicLong(0L)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabledCache: Boolean? = null

    @Volatile
    private var stateChangedListener: (() -> Unit)? = null

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    fun setOnStateChangedListener(listener: (() -> Unit)?) {
        stateChangedListener = listener
    }

    private fun notifyStateChanged() {
        stateChangedListener?.invoke()
    }

    override fun register() {
        if (!installed.compareAndSet(false, true)) return
        PromptHookRegistry.registerSystemPromptComposeHook(screenControlSystemPromptHook)
        PromptHookRegistry.registerToolPromptComposeHook(screenControlToolPromptHook)
    }

    override fun toolboxEntries(context: Context): List<NativeCapabilityToolboxEntry> = emptyList()

    override fun registerTools(handler: AIToolHandler, context: Context) {
        val appCtx = context.applicationContext
        attachContext(appCtx)
        handler.registerSuspendTool(
            name = ScreenControlToolNames.RUN,
            descriptionGenerator = { tool ->
                val target = tool.parameters.find { it.name == "target_app" }?.value?.trim().orEmpty()
                val mode = tool.parameters.find { it.name == "mode" }?.value?.trim().orEmpty()
                val modeTag = if (mode == "main_screen") "主屏接管" else "小窗接管"
                if (target.isNotEmpty()) "AI 控屏（$modeTag）：$target" else "AI 控屏（$modeTag）"
            },
            executor = { tool -> ScreenControlTools.executeRun(appCtx, tool) },
        )
        handler.registerSuspendTool(
            name = ScreenControlToolNames.WINDOW,
            descriptionGenerator = { tool ->
                val act = tool.parameters.find { it.name == "action" }?.value?.trim().orEmpty()
                val target = tool.parameters.find { it.name == "target_app" }?.value?.trim().orEmpty()
                if (target.isNotEmpty()) "AI 控屏小窗管理（$act）：$target" else "AI 控屏小窗管理（$act）"
            },
            executor = { tool -> ScreenControlTools.executeWindow(appCtx, tool) },
        )
        handler.registerSuspendTool(
            name = ScreenControlToolNames.OBSERVE,
            descriptionGenerator = { tool ->
                val target = tool.parameters.find { it.name == "target" }?.value?.trim().orEmpty()
                if (target == "small_window") "观察小窗画面" else "观察当前屏幕"
            },
            executor = { tool -> ScreenControlTools.executeObserve(appCtx, tool) },
        )
        handler.registerSuspendTool(
            name = ScreenControlToolNames.ACT,
            descriptionGenerator = { tool ->
                val act = tool.parameters.find { it.name == "action" }?.value?.trim().orEmpty()
                "单步屏幕操作：$act"
            },
            executor = { tool -> ScreenControlTools.executeAct(appCtx, tool) },
        )
    }

    override fun onApplicationReady(context: Context, scope: CoroutineScope) {
        val appCtx = context.applicationContext
        attachContext(appCtx)
        scope.launch(Dispatchers.IO) {
            runCatching {
                enabledCache = DisplayPreferencesManager.getInstance(appCtx).enableScreenControlPlugin.first()
            }
        }
    }

    fun isEnabledSync(context: Context?): Boolean {
        enabledCache?.let { return it }
        val resolved = context?.applicationContext ?: appContext ?: return true
        return runCatching {
            val enabled = DisplayPreferencesManager.getInstance(resolved).isScreenControlPluginEnabled()
            enabledCache = enabled
            enabled
        }.getOrDefault(true)
    }

    /** 串行写入控屏插件开关并校验代际；失败时恢复确认值并向调用方返回失败结果。 */
    suspend fun setEnabled(context: Context, enabled: Boolean): Result<Unit> {
        val ctx = context.applicationContext
        attachContext(ctx)
        val generation = enabledGeneration.incrementAndGet()
        enabledCache = enabled
        notifyStateChanged()
        return writeMutex.withLock {
            try {
                DisplayPreferencesManager.getInstance(ctx)
                    .saveDisplaySettings(enableScreenControlPlugin = enabled)
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (enabledGeneration.get() == generation) {
                    val confirmed = runCatching {
                        DisplayPreferencesManager.getInstance(ctx).enableScreenControlPlugin.first()
                    }.getOrNull()
                    enabledCache = confirmed
                    notifyStateChanged()
                }
                Result.failure(error)
            }
        }
    }

    fun setEnabledAsync(context: Context, enabled: Boolean) {
        pluginScope.launch { setEnabled(context, enabled) }
    }

    fun toggleEnabledAsync(context: Context) {
        setEnabledAsync(context, !isEnabledSync(context))
    }

    private fun isEnglishUi(context: Context?): Boolean {
        val locale = context?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()
        return locale.language.lowercase(Locale.ROOT).startsWith("en")
    }

    private fun usesChatPrompt(context: PromptHookContext): Boolean {
        val promptFn = context.promptFunctionType
        if (!promptFn.isNullOrBlank()) return promptFn == "CHAT"
        val fn = context.functionType
        return fn.isNullOrBlank() || fn == "CHAT"
    }

    private fun isLightweightSubagent(context: PromptHookContext): Boolean =
        context.metadata["subagentLightweightWorker"] == true

    private val screenControlSystemPromptHook = object : SystemPromptComposeHook {
        override val id: String = "native.screen_control.system_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            if (context.stage != "after_compose_system_prompt") return null
            if (!usesChatPrompt(context) || isLightweightSubagent(context)) return null
            if (context.metadata["enableTools"] == false) return null
            if (!isEnabledSync(appContext)) return null

            val useEnglish = context.useEnglish ?: isEnglishUi(appContext)
            val base = context.systemPrompt.orEmpty().trim()
            val extra = buildSystemPromptSection(useEnglish)
            val merged = if (base.isEmpty()) extra else "$base\n\n$extra"
            return PromptHookMutation(systemPrompt = merged)
        }
    }

    private val screenControlToolPromptHook = object : ToolPromptComposeHook {
        override val id: String = "native.screen_control.tool_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            val isNativeStage = context.stage == "filter_tool_call_tools"
            val isXmlStage = context.stage == "before_compose_tool_prompt"
            if (!isNativeStage && !isXmlStage) return null
            if (!usesChatPrompt(context) || isLightweightSubagent(context)) return null
            if (!isEnabledSync(appContext)) return null

            val ctx = appContext
            val toolsEnabled = if (ctx != null) {
                runCatching {
                    runBlocking(Dispatchers.IO) { ApiPreferences.getInstance(ctx).enableToolsFlow.first() }
                }.getOrDefault(true)
            } else true
            if (!toolsEnabled) return null

            val useEnglish = context.useEnglish ?: isEnglishUi(ctx)
            val existingNames = context.availableTools.mapNotNull { it["name"]?.toString()?.trim() }.toSet()
            val prompts = ScreenControlToolSchemas.buildToolPrompts(useEnglish)
                .filter { it.name !in existingNames }
            if (prompts.isEmpty()) return null

            val toAppend = ScreenControlToolSchemas.toPromptHookItems(prompts, useEnglish)
            return PromptHookMutation(availableTools = context.availableTools + toAppend)
        }
    }

    /**
     * 严格字节级静态的 AI 控屏规则段落（保护 Prompt Cache 命中率，同时彻底消除“小窗”语义歧义）。
     */
    internal fun buildSystemPromptSection(useEnglish: Boolean): String =
        if (useEnglish) {
            """
            [AI Screen Control Enabled]
            You have native first-class AI Screen Control tools with two modes: Small Window Takeover (`mode="small_window"`, isolated floating virtual display that never interrupts the user's main screen, preferred default) and Main Screen Takeover (`mode="main_screen"`, physical display).
            - Whenever the user asks to open or operate an app in a "small window / floating window / background", they mean Kiyori's Small Window Takeover (`screen_control_run` with `mode="small_window"`). NEVER use shell `am start --windowingMode` to guess OEM freeform windows, and do NOT manually query packages with `pm list` first.
            - Delegate an entire multi-step in-app task in ONE `screen_control_run` call: pass localized app names directly to `target_app` (e.g., Calculator, Notes, Settings) and put the complete in-app goal and exact menu path labels into `intent`.
            - If the user ONLY asks to open, view, dock, move-to-main, or close a small window without multi-step automation, call `screen_control_window`.
            - Preserve exact key sequences, including operators and equals. When a run stops for input, safety, unknown outcome or step limit, do not bypass the stop with individual actions. Report the last verified state and ask for a takeover where required.
            - Never repeat or retry blindly after user cancellation; report verified facts returned by `screen_control_run` directly.
            """.trimIndent()
        } else {
            """
            [AI 控屏已就绪]
            你已内置原生「AI 控屏」能力，包含两种独立模式：「小窗接管」（`mode="small_window"`，在 Kiyori 独立虚拟屏悬浮小窗内执行，不打断用户当前对话，默认首选）与「主屏接管」（`mode="main_screen"`，直接操作手机真实屏幕）。
            - 凡是用户说「在小窗 / 独立小窗 / 浮窗 / 后台打开某某应用并操作」，一律指 Kiyori 的「小窗接管」，直接一次性调用 `screen_control_run(mode="small_window", target_app="应用名", intent="完整应用内目标")`。**严禁调用 `super_admin:shell` 执行 `am start --windowingMode` 猜厂商系统小窗，也不要先手动查包名或先截主屏**——`target_app` 原生支持中文应用名（如 `计算器`、`笔记`、`时钟`、`设置`）。
            - 跨页面多步骤应用操作必须**一次性**交给 `screen_control_run`，`intent` 只写应用内完整目标并原样保留用户提到的菜单与选项名称，由后台视觉/语义执行引擎自动完成并独立核验，切勿拆成零碎单步调用。
            - 若用户明确只需“在小窗打开某应用让我自己用”或管理已开小窗（列出/显示/收起/移回主屏/关闭），直接调用 `screen_control_window`。
            - 逐键输入时原样保留按键顺序、运算符和等号。若执行器因输入受阻、安全限制、结果未知或步数耗尽停止，不要再拆成单步操作绕过停止。说明已核验的进度，必要时请用户接管。
            - 仅在需要看一眼屏幕状态时调用 `screen_control_observe`；用户取消任务后严禁擅自重试。
            """.trimIndent()
        }
}
