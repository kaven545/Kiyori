package com.kiyori.runtime.engines.tools

import com.kiyori.capability.engines.EngineActionState
import com.kiyori.capability.engines.RunId
import com.kiyori.data.engines.ActionRegistrationResult
import com.kiyori.data.engines.EngineRunRepository
import com.kiyori.data.engines.PatchProposalRepository
import com.kiyori.data.engines.WorkspaceGrantStore
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

data class BrokeredToolResult(
    val ok: Boolean,
    val payload: JSONObject,
    val errorCode: String? = null,
)

/**
 * Strictly allowlisted 4-tool MCP broker executed ONLY inside the trusted main Kiyori app.
 * Binds every call to the session's active `(chatId, runId, grantId)` — the model's `grantRef`
 * is validated against the bound grant, never trusted as an arbitrary capability token.
 */
class EngineToolBroker(
    private val grantStore: WorkspaceGrantStore,
    private val patchProposals: PatchProposalRepository,
    private val runRepository: EngineRunRepository?,
) {
    suspend fun invoke(
        chatId: String,
        runId: RunId,
        boundGrantId: String,
        callId: String,
        toolName: String,
        arguments: JSONObject,
    ): BrokeredToolResult {
        if (toolName !in ALLOWED_TOOLS) {
            return BrokeredToolResult(false, JSONObject(), "TOOL_NOT_ALLOWED:$toolName")
        }
        val grant = grantStore.getValidGrant(boundGrantId)
            ?: return BrokeredToolResult(false, JSONObject(), "WORKSPACE_GRANT_INVALID")
        if (grant.chatId != chatId) {
            return BrokeredToolResult(false, JSONObject(), "WORKSPACE_GRANT_CHAT_MISMATCH")
        }

        // Record & claim action idempotently when runRepository is wired.
        val actionKey = "${runId.value}:$toolName:$callId"
        val digest = sha256Hex("$toolName|$boundGrantId|$arguments")
        if (runRepository != null) {
            when (val reg = runRepository.registerAction(actionKey, runId, toolName, digest)) {
                is ActionRegistrationResult.DigestConflict ->
                    return BrokeredToolResult(false, JSONObject(), "ACTION_DIGEST_CONFLICT")
                is ActionRegistrationResult.Existing -> {
                    if (reg.entity.state == EngineActionState.APPLIED.name) {
                        return BrokeredToolResult(
                            ok = true,
                            payload = JSONObject().put("replayed", true).put("resultCode", reg.entity.resultCode),
                        )
                    }
                    return BrokeredToolResult(false, JSONObject(), "ACTION_ALREADY_CLAIMED")
                }
                is ActionRegistrationResult.Created -> {
                    runRepository.transitionActionCas(
                        actionKey = actionKey,
                        expectedState = EngineActionState.PENDING,
                        expectedAttempt = 0,
                        nextState = EngineActionState.CLAIMED,
                    )
                }
            }
        }

        val outcome = when (toolName) {
            TOOL_LIST_SELECTION -> handleListSelection(grant.grantId, arguments)
            TOOL_READ_SELECTION -> handleReadSelection(grant.grantId, arguments)
            TOOL_PROPOSE_PATCH -> handleProposePatch(chatId, runId, grant.grantId, arguments)
            TOOL_GET_PATCH_STATUS -> handleGetPatchStatus(grant.grantId, arguments)
            else -> BrokeredToolResult(false, JSONObject(), "TOOL_NOT_ALLOWED")
        }

        if (runRepository != null) {
            val current = runRepository.getAction(actionKey)
            if (current != null && current.state == EngineActionState.CLAIMED.name) {
                runRepository.transitionActionCas(
                    actionKey = actionKey,
                    expectedState = EngineActionState.CLAIMED,
                    expectedAttempt = current.attempt,
                    nextState = if (outcome.ok) EngineActionState.APPLIED else EngineActionState.FAILED,
                    resultCode = outcome.errorCode ?: "OK",
                )
            }
        }
        return outcome
    }

    private fun handleListSelection(boundGrantId: String, arguments: JSONObject): BrokeredToolResult {
        val requestedGrant = arguments.optString("grantRef").ifBlank { boundGrantId }
        if (requestedGrant != boundGrantId) {
            return BrokeredToolResult(false, JSONObject(), "GRANT_REF_MISMATCH")
        }
        val grant = grantStore.getValidGrant(boundGrantId)
            ?: return BrokeredToolResult(false, JSONObject(), "WORKSPACE_GRANT_INVALID")
        val files = JSONArray()
        grant.files.forEach { file ->
            files.put(
                JSONObject()
                    .put("fileRef", file.fileRef)
                    .put("relativePath", file.relativePath)
                    .put("sizeBytes", file.sizeBytes)
                    .put("sha256", file.sha256),
            )
        }
        return BrokeredToolResult(
            ok = true,
            payload = JSONObject()
                .put("grantRef", grant.grantId)
                .put("rootAlias", grant.rootAlias)
                .put("files", files),
        )
    }

    private fun handleReadSelection(boundGrantId: String, arguments: JSONObject): BrokeredToolResult {
        val grant = grantStore.getValidGrant(boundGrantId)
            ?: return BrokeredToolResult(false, JSONObject(), "WORKSPACE_GRANT_INVALID")
        val fileRef = arguments.optString("fileRef").trim()
        val entry = grant.files.firstOrNull { it.fileRef == fileRef }
            ?: return BrokeredToolResult(false, JSONObject(), "SCOPE_DENIED_FILE_NOT_GRANTED")
        val startLine = arguments.optInt("startLine", 1).coerceAtLeast(1)
        val lineCount = arguments.optInt("lineCount", 200).coerceIn(1, 500)
        val expectedDigest = arguments.optString("expectedDigest").takeIf { it.isNotBlank() }

        val bytes = runCatching { WorkspaceGrantStore.readRegular(entry.canonicalFile) }.getOrElse {
            return BrokeredToolResult(false, JSONObject(), "FILE_READ_FAILED")
        }
        val actualDigest = WorkspaceGrantStore.sha256Hex(bytes)
        if (actualDigest != entry.sha256 || expectedDigest != null && expectedDigest != actualDigest) {
            return BrokeredToolResult(false, JSONObject(), "DIGEST_CHANGED")
        }
        val lines = String(bytes, Charsets.UTF_8).replace("\r\n", "\n").lines()
        val fromIndex = (startLine - 1).coerceAtMost(lines.size)
        val toIndex = (fromIndex + lineCount).coerceAtMost(lines.size)
        val slice = lines.subList(fromIndex, toIndex).joinToString("\n")
        return BrokeredToolResult(
            ok = true,
            payload = JSONObject()
                .put("fileRef", entry.fileRef)
                .put("relativePath", entry.relativePath)
                .put("digest", actualDigest)
                .put("startLine", startLine)
                .put("totalLines", lines.size)
                .put("truncated", toIndex < lines.size)
                .put("content", slice),
        )
    }

    private fun handleProposePatch(
        chatId: String,
        runId: RunId,
        boundGrantId: String,
        arguments: JSONObject,
    ): BrokeredToolResult {
        val fileRef = arguments.optString("fileRef").trim()
        val baseDigest = arguments.optString("baseDigest").trim()
        val proposedContent = arguments.optString("patch")
        val explanation = arguments.optString("explanation").ifBlank { "Proposed code update" }
        val result = patchProposals.createProposal(
            chatId = chatId,
            runId = runId,
            grantId = boundGrantId,
            fileRef = fileRef,
            expectedBaseDigest = baseDigest,
            proposedContent = proposedContent,
            explanation = explanation,
        )
        return result.fold(
            onSuccess = { proposal ->
                BrokeredToolResult(
                    ok = true,
                    payload = JSONObject()
                        .put("proposalRef", proposal.proposalId)
                        .put("state", proposal.state.name)
                        .put("addedLines", proposal.addedLines)
                        .put("removedLines", proposal.removedLines)
                        .put("note", "Candidate patch staged for explicit user review; not written to disk."),
                )
            },
            onFailure = { err ->
                BrokeredToolResult(false, JSONObject(), err.message?.takeIf { it.matches(Regex("[A-Z_]+")) } ?: "PROPOSAL_REJECTED")
            },
        )
    }

    private fun handleGetPatchStatus(grantId: String, arguments: JSONObject): BrokeredToolResult {
        val proposalRef = arguments.optString("proposalRef").trim()
        val proposal = patchProposals.getProposal(proposalRef)?.takeIf { it.grantId == grantId }
            ?: return BrokeredToolResult(false, JSONObject(), "PROPOSAL_NOT_FOUND")
        return BrokeredToolResult(
            ok = true,
            payload = JSONObject()
                .put("proposalRef", proposal.proposalId)
                .put("state", proposal.state.name)
                .put("relativePath", proposal.relativePath),
        )
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        const val TOOL_LIST_SELECTION = "kiyori_list_selection"
        const val TOOL_READ_SELECTION = "kiyori_read_selection"
        const val TOOL_PROPOSE_PATCH = "kiyori_propose_patch"
        const val TOOL_GET_PATCH_STATUS = "kiyori_get_patch_status"

        val ALLOWED_TOOLS = setOf(
            TOOL_LIST_SELECTION,
            TOOL_READ_SELECTION,
            TOOL_PROPOSE_PATCH,
            TOOL_GET_PATCH_STATUS,
        )
    }
}
