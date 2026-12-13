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
        val nativePlanToggle = buildNativePlanModeToggle(params)
        return listOf(nativePlanToggle) + plugins.flatMap { plugin -> plugin.createToggles(params) }
    }

    private fun buildNativePlanModeToggle(params: InputMenuToggleHookParams): InputMenuToggleDefinition {
        val plugin = com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin
        plugin.attachContext(params.context)
        val chatId = params.chatId?.takeIf { it.isNotBlank() }
        val english = params.context.resources.configuration.locales[0].language
            .lowercase(java.util.Locale.ROOT)
            .startsWith("en")
        val checked = chatId != null && plugin.isPlanModeEnabledSync(params.context, chatId)
        return InputMenuToggleDefinition(
            id = plugin.TOGGLE_ID,
            title = if (english) "Plan Mode" else "计划模式",
            description = when {
                chatId == null ->
                    if (english) "Select or create a chat to enable Plan Mode."
                    else "请先选择或创建对话以开启计划模式。"
                checked ->
                    if (english) "Read-only planning active: edits blocked until plan approval."
                    else "已开启：只读规划中，批准 <plantodo> 后自动写入目标与任务并开始实施。"
                else ->
                    if (english) "Analyze & align on a plan first before editing files or running commands."
                    else "开启后先只读调研、澄清并制定计划，批准后再自动同步到任务清单并实施。"
            },
            icon = "fact_check",
            isChecked = checked,
            isEnabled = chatId != null,
            slot = InputMenuToggleSlots.GENERAL,
            onToggle = {
                if (chatId != null) {
                    plugin.togglePlanModeAsync(params.context, chatId)
                }
            },
        )
    }
}
