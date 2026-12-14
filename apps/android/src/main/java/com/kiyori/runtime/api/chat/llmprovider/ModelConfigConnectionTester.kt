package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.api.chat.llmprovider.ClaudeProvider
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ToolPrompt
import com.ai.assistance.operit.data.model.getModelByIndex
import com.ai.assistance.operit.data.model.getValidModelIndex
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.util.AssetCopyUtils
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.MediaPoolManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class ModelConnectionTestType {
    CHAT,
    SYSTEM_INSTRUCTION,
    TOOL_CALL,
    XML_TOOL_CALL,
    IMAGE,
    AUDIO,
    VIDEO
}

enum class ModelConnectionTestOutcome {
    PASSED,
    UNVERIFIED,
    FAILED
}

data class ModelConnectionTestItem(
    val type: ModelConnectionTestType,
    val outcome: ModelConnectionTestOutcome,
    val error: String? = null
) {
    val success: Boolean
        get() = outcome == ModelConnectionTestOutcome.PASSED
}

data class ModelConnectionTestReport(
    val configId: String,
    val configName: String,
    val providerType: String,
    val requestedModelIndex: Int,
    val actualModelIndex: Int,
    val testedModelName: String,
    val items: List<ModelConnectionTestItem>
) {
    val success: Boolean
        get() = items.none { it.outcome == ModelConnectionTestOutcome.FAILED }

    val verified: Boolean
        get() = items.isNotEmpty() && items.all { it.outcome == ModelConnectionTestOutcome.PASSED }
}

object ModelConfigConnectionTester {
    suspend fun run(
        context: Context,
        modelConfigManager: ModelConfigManager,
        config: ModelConfigData,
        requestedModelIndex: Int = 0,
        onActiveServiceChanged: (AIService?) -> Unit = {}
    ): ModelConnectionTestReport = withContext(Dispatchers.IO) {
        val actualModelIndex = getValidModelIndex(config.modelName, requestedModelIndex)
        val testedModelName = getModelByIndex(config.modelName, actualModelIndex)
        val configForTest = config.copy(modelName = testedModelName)
        val items = mutableListOf<ModelConnectionTestItem>()
        // 固定本次检测的实际输出与思考设置，非流式成功不能证明流式工具适配。
        val preferences = ApiPreferences.getInstance(context)
        val streamForTest = !preferences.disableStreamOutputFlow.first()
        val thinkingForTest = preferences.enableThinkingModeFlow.first()

        val service =
            AIServiceFactory.createService(
                config = configForTest,
                modelConfigManager = modelConfigManager,
                context = context
            )
        try {
            onActiveServiceChanged(service)
            val parameters = modelConfigManager.getModelParametersForSnapshot(configForTest)

            suspend fun collectResponse(history: List<PromptTurn>, tools: List<ToolPrompt>? = null): String {
                val buffer = StringBuilder()
                service.sendMessage(
                    context,
                    history,
                    parameters,
                    stream = streamForTest,
                    // Always-Thinking 模型（Claude 5.x/Always 系列、Gemini 2.5 Pro/3.x）
                    // 即使全局关闭思考也必须按服务能力开启，否则会在本地被 require 拒绝。
                    enableThinking = thinkingForTest || service.requiresThinking,
                    enableRetry = false,
                    availableTools = tools,
                ).collect { chunk ->
                    check(buffer.length + chunk.length <= 64_000) { "Model probe response exceeded the 64000 character limit" }
                    buffer.append(chunk)
                }
                return buffer.toString()
            }

            suspend fun runCase(
                type: ModelConnectionTestType,
                block: suspend () -> ModelConnectionTestOutcome
            ) {
                val item =
                    try {
                        withModelProbeDeadline(90_000L, service::cancelStreaming) {
                            ModelConnectionTestItem(type = type, outcome = block())
                        } ?: run {
                            ModelConnectionTestItem(type, ModelConnectionTestOutcome.FAILED, "Model capability probe timed out after 90 seconds")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ModelConnectionTestItem(
                            type = type,
                            outcome = ModelConnectionTestOutcome.FAILED,
                            error = e.message
                        )
                    }
                items.add(item)
            }

            runCase(ModelConnectionTestType.CHAT) {
                val response = collectResponse(listOf(PromptTurn(kind = PromptTurnKind.USER, content = "Hi")))
                if (MediaCapabilityProbe.answerText(response).isNotBlank()) ModelConnectionTestOutcome.PASSED else ModelConnectionTestOutcome.UNVERIFIED
            }

            val toolTestType = if (configForTest.enableToolCall) ModelConnectionTestType.TOOL_CALL
                else ModelConnectionTestType.XML_TOOL_CALL
            runCase(toolTestType) {
                ToolCallCapabilityProbe.run(
                    nativeTools = configForTest.enableToolCall,
                    requireNativeCallIdentity = service is OpenAIProvider || service is ClaudeProvider,
                ) { history, tools ->
                    collectResponse(history, tools)
                }
            }

            runCase(ModelConnectionTestType.SYSTEM_INSTRUCTION) {
                SystemInstructionCapabilityProbe.run { history -> collectResponse(history) }
            }

            if (configForTest.enableDirectImageProcessing) {
                runCase(ModelConnectionTestType.IMAGE) {
                    ModelMediaInputCapabilities.resolve(configForTest).requireDirectInput("image")
                    val imageFile =
                        AssetCopyUtils.copyAssetToCache(context, MediaCapabilityProbe.IMAGE_ASSET_PATH)
                    val imageId = ImagePoolManager.addImage(imageFile.absolutePath)
                    if (imageId == "error") {
                        throw IllegalStateException("Failed to create test image")
                    }
                    try {
                        val prompt =
                            buildString {
                                append(MediaLinkBuilder.image(context, imageId))
                                append("\n")
                                append(MediaCapabilityProbe.IMAGE_PROMPT)
                            }
                        val response =
                            collectResponse(
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt))
                            )
                        if (MediaCapabilityProbe.matchesImage(response)) {
                            ModelConnectionTestOutcome.PASSED
                        } else {
                            ModelConnectionTestOutcome.UNVERIFIED
                        }
                    } finally {
                        ImagePoolManager.removeImage(imageId)
                        runCatching { imageFile.delete() }
                    }
                }
            }

            if (configForTest.enableDirectAudioProcessing) {
                runCase(ModelConnectionTestType.AUDIO) {
                    ModelMediaInputCapabilities.resolve(configForTest).requireDirectInput("audio")
                    val audioFile =
                        AssetCopyUtils.copyAssetToCache(context, MediaCapabilityProbe.AUDIO_ASSET_PATH)
                    val audioId = MediaPoolManager.addMedia(audioFile.absolutePath, "audio/mpeg")
                    if (audioId == "error") {
                        throw IllegalStateException("Failed to create test audio")
                    }
                    try {
                        val prompt =
                            buildString {
                                append(MediaLinkBuilder.audio(context, audioId))
                                append("\n")
                                append(MediaCapabilityProbe.AUDIO_PROMPT)
                            }
                        val response =
                            collectResponse(
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt))
                            )
                        if (MediaCapabilityProbe.matchesAudio(response)) {
                            ModelConnectionTestOutcome.PASSED
                        } else {
                            ModelConnectionTestOutcome.UNVERIFIED
                        }
                    } finally {
                        MediaPoolManager.removeMedia(audioId)
                        runCatching { audioFile.delete() }
                    }
                }
            }

            if (configForTest.enableDirectVideoProcessing) {
                runCase(ModelConnectionTestType.VIDEO) {
                    ModelMediaInputCapabilities.resolve(configForTest).requireDirectInput("video")
                    val videoFile =
                        AssetCopyUtils.copyAssetToCache(context, MediaCapabilityProbe.VIDEO_ASSET_PATH)
                    val videoId = MediaPoolManager.addMedia(videoFile.absolutePath, "video/mp4")
                    if (videoId == "error") {
                        throw IllegalStateException("Failed to create test video")
                    }
                    try {
                        val prompt =
                            buildString {
                                append(MediaLinkBuilder.video(context, videoId))
                                append("\n")
                                append(MediaCapabilityProbe.VIDEO_PROMPT)
                            }
                        val response =
                            collectResponse(
                                listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt))
                            )
                        if (MediaCapabilityProbe.matchesVideo(response)) {
                            ModelConnectionTestOutcome.PASSED
                        } else {
                            ModelConnectionTestOutcome.UNVERIFIED
                        }
                    } finally {
                        MediaPoolManager.removeMedia(videoId)
                        runCatching { videoFile.delete() }
                    }
                }
            }
        } catch (e: CancellationException) {
            runCatching { service.cancelStreaming() }
            throw e
        } catch (e: Exception) {
            if (items.none { it.type == ModelConnectionTestType.CHAT }) {
                items.add(
                    ModelConnectionTestItem(
                        type = ModelConnectionTestType.CHAT,
                        outcome = ModelConnectionTestOutcome.FAILED,
                        error = e.message ?: "Unknown error"
                    )
                )
            }
        } finally {
            try {
                onActiveServiceChanged(null)
            } finally {
                service.release()
            }
        }

        ModelConnectionTestReport(
            configId = configForTest.id,
            configName = configForTest.name,
            providerType = configForTest.apiProviderTypeId,
            requestedModelIndex = requestedModelIndex,
            actualModelIndex = actualModelIndex,
            testedModelName = testedModelName,
            items = items
        )
    }
}
