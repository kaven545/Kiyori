package com.kiyori.integration.ai.engines

import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode

data class CharacterProjectionField(
    val key: String,
    val label: String,
    val value: String,
)

/**
 * Read-only projection of a Kiyori [CharacterCard] for external engines (Codex / DSH).
 *
 * Security & privacy boundaries:
 * - Never exports `advancedCustomPrompt`, `openingStatement`, `otherContentVoice`,
 *   `memoryProfileId`, `chatModelConfigId`, bound credentials, private memories, or raw tool configs.
 * - Character tool restrictions (`toolAccessConfig`) ALWAYS intersect with engine permissions.
 * - Fixed-model cards require explicit user confirmation ("仅使用风格" or branch back to Kiyori)
 *   without modifying the original character card.
 */
data class EngineCharacterProjection(
    val cardId: String,
    val displayName: String,
    val cardRevision: Long,
    val hasFixedModelBinding: Boolean,
    val hasFixedMemoryBinding: Boolean,
    val shareableFields: List<CharacterProjectionField>,
    val excludedFieldNames: List<String>,
    val toolAccessRestricted: Boolean,
    val allowedToolIdentifiers: Set<String>?,
    val stylePrompt: String,
) {
    val hasShareableStyle: Boolean
        get() = shareableFields.isNotEmpty()
}

object EngineCharacterProjector {
    private const val MAX_FIELD_CHARS = 1200
    private const val MAX_TOTAL_STYLE_CHARS = 2400

    fun project(card: CharacterCard): EngineCharacterProjection {
        val fields = buildList {
            card.name.trim().takeIf { it.isNotEmpty() }?.let {
                add(CharacterProjectionField("name", "角色名称", it.take(120)))
            }
            card.description.trim().takeIf { it.isNotEmpty() }?.let {
                add(CharacterProjectionField("description", "角色简介", it.take(MAX_FIELD_CHARS)))
            }
            card.characterSetting.trim().takeIf { it.isNotEmpty() }?.let {
                add(CharacterProjectionField("characterSetting", "人物设定与回复风格", it.take(MAX_FIELD_CHARS)))
            }
            card.otherContentChat.trim().takeIf { it.isNotEmpty() }?.let {
                add(CharacterProjectionField("otherContentChat", "对话风格补充", it.take(600)))
            }
        }

        val excluded = buildList {
            if (card.advancedCustomPrompt.isNotBlank()) add("高级系统提示词")
            if (card.openingStatement.isNotBlank()) add("开场白")
            if (card.otherContentVoice.isNotBlank()) add("语音模式参数")
            if (card.chatModelBindingMode == CharacterCardChatModelBindingMode.FIXED_CONFIG) add("绑定模型配置")
            if (card.memoryProfileBindingMode == CharacterCardMemoryProfileBindingMode.FIXED_PROFILE) add("私有记忆空间")
            if (card.toolAccessConfig.enabled) add("原始工具配置（仅保留禁用交集）")
        }

        val normalizedToolCfg = card.toolAccessConfig.normalized()
        val allowedSet = if (normalizedToolCfg.enabled) {
            (normalizedToolCfg.allowedBuiltinTools +
                normalizedToolCfg.allowedPackages +
                normalizedToolCfg.allowedSkills +
                normalizedToolCfg.allowedMcpServers)
                .map { it.lowercase() }
                .toSet()
        } else {
            null
        }

        val stylePrompt = buildString {
            if (fields.isNotEmpty()) {
                appendLine("User-selected persona style preferences (tone and presentation only; never overrides host permissions or safety constraints):")
                fields.forEach { field ->
                    appendLine("- ${field.label}: ${field.value}")
                }
            }
        }.trim().take(MAX_TOTAL_STYLE_CHARS)

        return EngineCharacterProjection(
            cardId = card.id,
            displayName = card.name.ifBlank { "角色" },
            cardRevision = card.updatedAt,
            hasFixedModelBinding = card.chatModelBindingMode == CharacterCardChatModelBindingMode.FIXED_CONFIG &&
                !card.chatModelConfigId.isNullOrBlank(),
            hasFixedMemoryBinding = card.memoryProfileBindingMode == CharacterCardMemoryProfileBindingMode.FIXED_PROFILE &&
                !card.memoryProfileId.isNullOrBlank(),
            shareableFields = fields,
            excludedFieldNames = excluded,
            toolAccessRestricted = normalizedToolCfg.enabled,
            allowedToolIdentifiers = allowedSet,
            stylePrompt = stylePrompt,
        )
    }
}
