package com.kiyori.integration.ai.engines

import android.content.Context
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.FundingRef
import com.kiyori.data.engines.WorkspaceGrantStore
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.platform.engines.CodexImageGeneration
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import com.kiyori.runtime.engines.codex.CodexToolHandler
import com.kiyori.runtime.engines.tools.EngineToolBroker
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

data class ToolConfirmation(val id: String, val chatId: String, val name: String, val preview: String, val billing: String?)

/** One visible decision at a time. A model never supplies an account, path, profile, or grant. */
class ConversationTools internal constructor(
    private val context: Context,
    private val broker: EngineToolBroker,
    private val grants: WorkspaceGrantStore,
    private val authorized: (FundingRef.ChatGptPlan) -> Boolean,
) : CodexToolHandler {
    private class Pending(val prompt: ToolConfirmation, val decision: CompletableDeferred<Boolean>)
    private val lock = Mutex()
    private val outstanding = MutableStateFlow<ToolConfirmation?>(null)
    val confirmation = outstanding.asStateFlow()
    @Volatile private var pending: Pending? = null
    val images = CodexImageGeneration(context)
    private val configs by lazy { ModelConfigManager(context) }

    fun decide(id: String, allow: Boolean) {
        pending?.takeIf { it.prompt.id == id }?.decision?.complete(allow)
    }

    override suspend fun invoke(run: AdmittedRun, callId: String, name: String, args: JSONObject): JSONObject =
        lock.withLock {
            val plan = run.plan
            val source = plan.funding as? FundingRef.ChatGptPlan ?: return denied()
            if (!authorized(source) || !CodexDynamicTools.allowed(name, args, plan.enabledTools)) return denied()
            if (name in EngineToolBroker.ALLOWED_TOOLS) {
                val grant = plan.hostGrantId?.let(grants::getValidGrant) ?: return denied()
                if (grant.chatId != run.chatId || grant.grantEpoch != source.grantEpoch) return denied()
                val result = broker.invoke(run.chatId, run.runId, grant.grantId, callId, name, args)
                return CodexDynamicTools.result(result.ok, if (result.ok) result.payload.toString()
                    else result.errorCode?.takeIf { it.matches(Regex("[A-Z_]+")) } ?: "WORKSPACE_DENIED")
            }
            val memory = name == "kiyori_memory"
            val profile = if (memory) preferencesManager.activeMemorySpaceIdFlow.first() else null
            val config = if (!memory) configs.getModelConfig(plan.imageConfigId ?: return denied())
                ?.takeIf { images.accepts(it.credentials()) } ?: return CodexDynamicTools.result(false, "IMAGE_API_CONFIGURATION_REQUIRED")
                else null
            val preview = if (memory) args.getString("query") else args.getString("prompt")
            val prompt = ToolConfirmation(UUID.randomUUID().toString(), run.chatId, name, preview, config?.name)
            val wait = Pending(prompt, CompletableDeferred())
            pending = wait
            outstanding.value = prompt
            val accepted = try {
                withTimeoutOrNull(120_000) { wait.decision.await() } == true
            } finally {
                outstanding.value = null
                pending = null
            }
            currentCoroutineContext().ensureActive()
            if (!accepted || !authorized(source)) return denied()
            if (profile != null) {
                if (preferencesManager.activeMemorySpaceIdFlow.first() != profile) return denied()
                val notes = MemoryRepository(context, profile).findMemoriesByTitle(preview)
                    .filter { MemoryCognitivePolicy.isAiEnabled(it) && it.contentType == "text/plain" }
                    .take(3).map { it.content.take(2000) }
                if (preferencesManager.activeMemorySpaceIdFlow.first() != profile) return denied()
                return CodexDynamicTools.result(true, org.json.JSONArray(notes).toString())
            }
            if (config == null || configs.getModelConfig(config.id) != config) return denied()
            images.generate(run.chatId, config.credentials(), preview)
            CodexDynamicTools.result(true, "Image saved in this Kiyori conversation. Do not invent an image URL.")
        }

    private fun com.ai.assistance.operit.data.model.ModelConfigData.credentials() =
        CodexImageGeneration.Credentials(apiProviderType.name, apiEndpoint, apiKey, useMultipleApiKeys)

    private fun denied() = CodexDynamicTools.result(false, "KIYORI_PERMISSION_DENIED")
}
