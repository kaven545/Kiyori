package com.kiyori.capability.engines

/**
 * Typed payloads for Codex App Server interactive requests (S05 / §5 / P01–P06).
 * Keeps wire decoding and UI rendering strictly method-specific instead of flattening
 * questions, permission scopes, and MCP forms into a generic accept/decline prompt.
 */
sealed interface InteractionPayload {
    val isBlocking: Boolean
        get() = true

    data class CommandApproval(
        val command: String,
        val cwd: String? = null,
        val reason: String? = null,
        val allowOnceAvailable: Boolean = true,
    ) : InteractionPayload

    data class FileChangeApproval(
        val paths: List<String>,
        val summary: String,
        val scopeLabel: String = "配套组件工作区",
        val allowOnceAvailable: Boolean = true,
    ) : InteractionPayload

    data class PermissionGrantOption(
        val key: String,
        val label: String,
        val description: String? = null,
    )

    data class PermissionsApproval(
        val requestedPermissions: List<PermissionGrantOption>,
        val requestedScope: String = "turn",
        val directories: List<String> = emptyList(),
        val reason: String? = null,
    ) : InteractionPayload

    data class UserInputOption(
        val label: String,
        val description: String? = null,
    )

    data class UserInputQuestion(
        val id: String,
        val header: String? = null,
        val prompt: String,
        val options: List<UserInputOption> = emptyList(),
        val allowFreeText: Boolean = true,
        val isSecret: Boolean = false,
    )

    data class UserInputRequest(
        val questions: List<UserInputQuestion>,
        override val isBlocking: Boolean = true,
    ) : InteractionPayload

    data class McpFormField(
        val name: String,
        val label: String,
        val fieldType: String, // "string" | "boolean" | "number" | "integer" | "enum"
        val required: Boolean = false,
        val enumValues: List<String> = emptyList(),
        val description: String? = null,
        val isSecret: Boolean = false,
    )

    data class McpElicitationRequest(
        val serverName: String,
        val mode: String, // "form" | "url" | "unknown"
        val message: String,
        val fields: List<McpFormField> = emptyList(),
        val url: String? = null,
        val targetHost: String? = null,
        val hasUnsupportedSchema: Boolean = false,
    ) : InteractionPayload
}

/**
 * Typed user responses serialized strictly according to the locked Codex v2 schema per method.
 */
sealed interface InteractionAnswer {
    data class Decision(val decision: UserDecision) : InteractionAnswer

    data class PermissionsGrant(
        val grantedPermissionKeys: Set<String>,
        val scope: String = "turn",
    ) : InteractionAnswer

    data class UserInputAnswers(
        val answersByQuestionId: Map<String, List<String>>,
        val cancelled: Boolean = false,
    ) : InteractionAnswer

    data class McpElicitationDecision(
        val action: String, // "accept" | "decline" | "cancel"
        val formValues: Map<String, String> = emptyMap(),
    ) : InteractionAnswer
}

enum class InteractionWriteState {
    PENDING,
    WRITING,
    WRITTEN,
    UNCERTAIN,
    RESOLVED,
}
