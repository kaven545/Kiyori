package com.kiyori.feature.chat.components.style.input.common

import androidx.annotation.StringRes
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object InputMenuToggleSlots {
    const val THINKING = "thinking"
    const val MEMORY = "memory"
    const val MODEL = "model"
    const val TOOLS = "tools"
    const val GENERAL = "general"
    const val DEFAULT = "default"

    val builtInSlots = setOf(THINKING, MEMORY, MODEL, TOOLS, GENERAL, DEFAULT)

    fun normalize(slot: String?): String {
        val normalized = slot?.trim().orEmpty()
        return if (normalized in builtInSlots) normalized else DEFAULT
    }
}

data class InputMenuToggleHookParams(
    val context: android.content.Context,
    val chatId: String?,
    val featureStates: Map<String, Boolean>,
    val onToggleFeature: (String) -> Unit,
    val runtime: String? = null
)

data class InputMenuToggleDefinition(
    val id: String,
    @StringRes val titleRes: Int = 0,
    @StringRes val descriptionRes: Int = 0,
    val title: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val isChecked: Boolean,
    val isEnabled: Boolean = true,
    val slot: String? = null,
    val onToggle: () -> Unit
)

interface InputMenuTogglePlugin {
    val id: String

    fun createToggles(params: InputMenuToggleHookParams): List<InputMenuToggleDefinition>
}

object InputMenuTogglePluginRegistry {
    private val plugins = CopyOnWriteArrayList<InputMenuTogglePlugin>()
    private val changeVersionMutable = MutableStateFlow(0)
    val changeVersion: StateFlow<Int> = changeVersionMutable.asStateFlow()

    @Synchronized
    fun register(plugin: InputMenuTogglePlugin) {
        unregister(plugin.id)
        plugins.add(plugin)
        notifyChanged()
    }

    @Synchronized
    fun unregister(pluginId: String) {
        val changed = plugins.removeAll { it.id == pluginId }
        if (changed) {
            notifyChanged()
        }
    }

    fun notifyChanged() {
        changeVersionMutable.update { current -> current + 1 }
    }

    fun createToggles(params: InputMenuToggleHookParams): List<InputMenuToggleDefinition> {
        com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin.setOnStateChangedListener {
            notifyChanged()
        }
        com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin.setOnStateChangedListener {
            notifyChanged()
        }
        com.kiyori.runtime.extensions.plugins.screencontrol.NativeScreenControlPlugin.setOnStateChangedListener {
            notifyChanged()
        }
        com.kiyori.runtime.extensions.plugins.visualanswer.NativeVisualAnswerPlugin.setOnStateChangedListener {
            notifyChanged()
        }
        val nativePlanToggle = buildNativePlanModeToggle(params)
        val nativeSubagentToggle = buildNativeSubagentToggle(params)
        val nativeScreenControlToggle = buildNativeScreenControlToggle(params)
        val nativeVisualAnswerToggle = buildNativeVisualAnswerToggle(params)
        return listOf(
            nativePlanToggle,
            nativeSubagentToggle,
            nativeScreenControlToggle,
            nativeVisualAnswerToggle,
        ) + plugins.flatMap { plugin -> plugin.createToggles(params) }
    }

    private fun buildNativeVisualAnswerToggle(params: InputMenuToggleHookParams): InputMenuToggleDefinition {
        val plugin = com.kiyori.runtime.extensions.plugins.visualanswer.NativeVisualAnswerPlugin
        plugin.attachContext(params.context)
        val english = params.context.resources.configuration.locales[0].language
            .lowercase(java.util.Locale.ROOT)
            .startsWith("en")
        val checked = plugin.isEnabledSync(params.context)
        return InputMenuToggleDefinition(
            id = plugin.TOGGLE_ID,
            title = if (english) "Visual Answers" else "可视化回答",
            description = if (checked) {
                if (english) "Enabled: AI can present interactive native charts, matrices, timelines, and calculators inline."
                else "已开启：适合对比、趋势或演示时在回答中嵌入原生交互图表；操作图表不消耗额外请求。"
            } else {
                if (english) "Disabled: zero prompt overhead, pure text/Markdown answers."
                else "已关闭：零提示词开销，历史卡片仅显示纯文本摘要。"
            },
            icon = "auto_graph",
            isChecked = checked,
            isEnabled = true,
            slot = InputMenuToggleSlots.GENERAL,
            onToggle = { plugin.toggleEnabledAsync(params.context) },
        )
    }

    private fun buildNativeScreenControlToggle(params: InputMenuToggleHookParams): InputMenuToggleDefinition {
        val plugin = com.kiyori.runtime.extensions.plugins.screencontrol.NativeScreenControlPlugin
        plugin.attachContext(params.context)
        val english = params.context.resources.configuration.locales[0].language
            .lowercase(java.util.Locale.ROOT)
            .startsWith("en")
        val checked = plugin.isEnabledSync(params.context)
        return InputMenuToggleDefinition(
            id = plugin.TOGGLE_ID,
            title = if (english) "AI Screen Control" else "AI 控屏",
            description = if (checked) {
                if (english) "Enabled: AI natively operates apps via Small Window or Main Screen takeover."
                else "已开启：AI 原生支持「小窗接管」与「主屏接管」自动操作手机应用。"
            } else {
                if (english) "Enable native AI Screen Control (Small Window & Main Screen takeover)."
                else "开启后允许 AI 直接通过独立小窗或主屏接管操作手机应用。"
            },
            icon = "smartphone",
            isChecked = checked,
            isEnabled = true,
            slot = InputMenuToggleSlots.GENERAL,
            onToggle = { plugin.toggleEnabledAsync(params.context) },
        )
    }

    private fun buildNativeSubagentToggle(params: InputMenuToggleHookParams): InputMenuToggleDefinition {
        val plugin = com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin
        plugin.attachContext(params.context)
        val chatId = params.chatId?.takeIf { it.isNotBlank() }
        val english = params.context.resources.configuration.locales[0].language
            .lowercase(java.util.Locale.ROOT)
            .startsWith("en")
        // PLAN-09：禁止在 Compose 主线程同步阻塞 Room；缓存未就绪时触发后台预加载并保持开关禁用态。
        val cachedState = if (chatId != null) plugin.getCachedSubagentModeEnabled(chatId) else null
        if (chatId != null && cachedState == null) {
            plugin.prefetchSubagentModeEnabledAsync(params.context, chatId)
        }
        val loading = chatId != null && cachedState == null
        val checked = cachedState == true
        return InputMenuToggleDefinition(
            id = plugin.TOGGLE_ID,
            title = if (english) "Subagent Mode" else "子智能体模式",
            description = when {
                chatId == null ->
                    if (english) "Select or create a chat to enable Subagent Mode."
                    else "请先选择或创建对话以开启子智能体模式。"
                loading ->
                    if (english) "Loading conversation state…"
                    else "正在读取当前对话状态…"
                checked ->
                    if (english) "Active: AI can spawn parallel subagents, fork context, and coordinate subtasks."
                    else "已开启：AI 可并行派发子智能体、分叉上下文并协同拆解复杂任务。"
                else ->
                    if (english) "Allow AI to delegate complex subtasks to isolated parallel subagents."
                    else "开启后允许 AI 将复杂任务拆分为多个独立子智能体并行研究与执行。"
            },
            icon = "account_tree",
            isChecked = checked,
            isEnabled = chatId != null && !loading,
            slot = InputMenuToggleSlots.GENERAL,
            onToggle = {
                if (chatId != null && !loading) {
                    plugin.toggleSubagentModeAsync(params.context, chatId)
                }
            },
        )
    }

    private fun buildNativePlanModeToggle(params: InputMenuToggleHookParams): InputMenuToggleDefinition {
        val plugin = com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin
        plugin.attachContext(params.context)
        val chatId = params.chatId?.takeIf { it.isNotBlank() }
        val english = params.context.resources.configuration.locales[0].language
            .lowercase(java.util.Locale.ROOT)
            .startsWith("en")
        // PLAN-09：无阻塞读取 Room 投影缓存，缺失时异步预加载并展示加载态。
        val cachedState = if (chatId != null) plugin.getCachedPlanModeEnabled(chatId) else null
        if (chatId != null && cachedState == null) {
            plugin.prefetchPlanModeEnabledAsync(params.context, chatId)
        }
        val loading = chatId != null && cachedState == null
        val checked = cachedState == true
        return InputMenuToggleDefinition(
            id = plugin.TOGGLE_ID,
            title = if (english) "Plan First" else "先规划再执行",
            description = when {
                chatId == null ->
                    if (english) "Select or create a chat to enable Plan First."
                    else "请先选择或创建对话以开启先规划再执行。"
                loading ->
                    if (english) "Loading conversation state…"
                    else "正在读取当前对话状态…"
                checked ->
                    if (english) "Active: AI lists Goal & steps and executes under tool permissions. Say so in chat if you want to review first."
                    else "已开启：AI 会列出步骤并按权限执行。需要先看方案，请在消息中说明。"
                else ->
                    if (english) "AI lists Goal & steps and executes under tool permissions. Say so if you want to review before changes."
                    else "AI 会列出步骤并按权限执行。需要先看方案，请在消息中说明。"
            },
            icon = "fact_check",
            isChecked = checked,
            isEnabled = chatId != null && !loading,
            slot = InputMenuToggleSlots.GENERAL,
            onToggle = {
                if (chatId != null && !loading) {
                    plugin.togglePlanModeAsync(params.context, chatId)
                }
            },
        )
    }
}
