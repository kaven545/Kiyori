package com.kiyori.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ApiKeyInfo
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.CustomParameterData
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ModelConfigDefaults
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ParameterCategory
import com.ai.assistance.operit.data.model.ParameterValueType
import com.ai.assistance.operit.data.model.StandardModelParameters
import com.ai.assistance.operit.data.model.decodeModelConfigDataWithLegacyProtocol
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.platform.util.AppLogger
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Thrown when a persisted model config record cannot be parsed.
 * The raw persisted JSON is preserved intact so a subsequent partial update cannot silently
 * overwrite the user's original configuration with defaults.
 */
class CorruptedModelConfigException(
    val configId: String,
    cause: Throwable
) : IllegalStateException(
    "模型配置 [$configId] 解析失败，原始记录已保留，请先修复或显式重置后再修改",
    cause
)

// 为ModelConfig创建专用的DataStore
private val Context.modelConfigDataStore: DataStore<Preferences> by
        preferencesDataStore(name = "model_configs")

// 获取ApiPreferences的DataStore
private val Context.apiDataStore: DataStore<Preferences> by
        preferencesDataStore(name = "api_settings")

class ModelConfigManager(
    private val context: Context,
    private val configDataStore: DataStore<Preferences> = context.modelConfigDataStore
) {

    // 提供context访问器
    val appContext: Context
        get() = context

    // 定义key
    companion object {
        // 配置相关key
        val CONFIG_LIST_KEY = stringPreferencesKey("config_list")

        // 默认值
        const val DEFAULT_CONFIG_ID = "default"
        const val DEFAULT_CONFIG_NAME = "model_config_default_name"

        // Default API provider type
        private val DEFAULT_API_PROVIDER_TYPE = ApiProviderType.DEEPSEEK
        private const val MAX_CORRUPTED_CONFIG_BACKUPS_PER_ID = 10
    }

    // Json解析器，支持宽松模式
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun readConfigIds(preferences: Preferences): List<String> {
        val value = preferences[CONFIG_LIST_KEY].orEmpty()
        return if (value.isEmpty()) emptyList() else json.decodeFromString(value)
    }

    val configListFlow: Flow<List<String>> =
        configDataStore.data.map(::readConfigIds).distinctUntilChanged()

    // 同一次 DataStore 快照同时给出顺序和配置，避免跨次读取拼出不一致的模型列表。
    // 摘要去重还避免 API Key 轮换等无关写入触发选择器重组。
    val configSummariesFlow: Flow<List<ModelConfigSummary>> =
        configDataStore.data.map { preferences ->
            readConfigIds(preferences).map { id ->
                val config = readConfig(preferences, id)
                ModelConfigSummary(
                    id = config.id,
                    name = config.name,
                    modelName = config.modelName,
                    apiEndpoint = config.apiEndpoint,
                    apiProviderType = config.apiProviderType,
                    apiProtocol = config.apiProtocol,
                )
            }
        }.distinctUntilChanged()

    // 删除获取当前活跃配置ID的流

    // 初始化，确保至少有一个默认配置
    suspend fun initializeIfNeeded() {
        // 检查配置列表，如果为空则创建默认配置
        // This is important for first-time users
        val configList = configListFlow.first()
        if (configList.isEmpty()) {
            val defaultConfig = createFreshDefaultConfig()
            saveConfigToDataStore(defaultConfig)

            // 保存配置列表，移除活跃ID
            configDataStore.edit { preferences ->
                preferences[CONFIG_LIST_KEY] = json.encodeToString(listOf(DEFAULT_CONFIG_ID))
            }
        } else {
            AppLogger.d("CONFIG_TIMING", "配置列表不为空，跳过初始化")
        }
    }

    // 从原有ApiPreferences创建默认配置
    private fun createFreshDefaultConfig(): ModelConfigData {
        return ModelConfigData(
                id = DEFAULT_CONFIG_ID,
                name = context.getString(R.string.model_config_default_name),
                apiKey = "",
                apiEndpoint = ApiPreferences.DEFAULT_API_ENDPOINT,
                modelName = ApiPreferences.DEFAULT_MODEL_NAME,
                apiProviderType = DEFAULT_API_PROVIDER_TYPE,
                apiProviderTypeId = DEFAULT_API_PROVIDER_TYPE.name,
                enableToolCall = ModelConfigDefaults.DEFAULT_ENABLE_TOOL_CALL,
                hasCustomParameters = false,
                maxTokensEnabled = false,
                temperatureEnabled = false,
                topPEnabled = false,
                topKEnabled = false,
                presencePenaltyEnabled = false,
                frequencyPenaltyEnabled = false,
                repetitionPenaltyEnabled = false,
                maxTokens = StandardModelParameters.DEFAULT_MAX_TOKENS,
                temperature = StandardModelParameters.DEFAULT_TEMPERATURE,
                topP = StandardModelParameters.DEFAULT_TOP_P,
                topK = StandardModelParameters.DEFAULT_TOP_K,
                presencePenalty = StandardModelParameters.DEFAULT_PRESENCE_PENALTY,
                frequencyPenalty = StandardModelParameters.DEFAULT_FREQUENCY_PENALTY,
                repetitionPenalty = StandardModelParameters.DEFAULT_REPETITION_PENALTY,
                customParameters = "[]"
        )
    }

    // 保存配置
    suspend fun saveModelConfig(config: ModelConfigData) {
        com.kiyori.data.backup.DataMaintenanceCoordinator.withSuspendWriteAccess("model_config_save") {
            val configKey = stringPreferencesKey("config_${config.id}")
            configDataStore.edit { preferences ->
                preferences[configKey] = json.encodeToString(config)
            }
        }
    }

    sealed class ModelConfigLoadState {
        data class Ready(val config: ModelConfigData) : ModelConfigLoadState()
        data class Missing(val configId: String, val fallback: ModelConfigData) : ModelConfigLoadState()
        data class Corrupted(
            val configId: String,
            val rawJson: String,
            val reason: String,
            val fallback: ModelConfigData
        ) : ModelConfigLoadState()

        val displayConfig: ModelConfigData
            get() = when (this) {
                is Ready -> config
                is Missing -> fallback
                is Corrupted -> fallback
            }
    }

    private val corruptedConfigIdsMutable = MutableStateFlow<Set<String>>(emptySet())
    val corruptedConfigIdsFlow: StateFlow<Set<String>> = corruptedConfigIdsMutable.asStateFlow()

    /**
     * Exposes explicit Ready / Missing / Corrupted config read state (R2-18) so UI and tooling
     * can distinguish an unconfigured profile from a persisted corrupted JSON record without
     * silently overwriting the raw record.
     */
    fun getModelConfigLoadStateFlow(configId: String): Flow<ModelConfigLoadState> =
        configDataStore.data.map { preferences -> readConfigState(preferences, configId) }

    // 从DataStore加载配置
    private suspend fun loadConfigFromDataStore(configId: String): ModelConfigData =
        readConfig(configDataStore.data.first(), configId)

    private fun readConfigState(preferences: Preferences, configId: String): ModelConfigLoadState {
        val configJson = preferences[stringPreferencesKey("config_${configId}")]
        // 正常记录直接解码；只有缺失或损坏时才创建展示数据并读取本地化资源。
        val fallback by lazy(LazyThreadSafetyMode.NONE) {
            if (configId == DEFAULT_CONFIG_ID) {
                createFreshDefaultConfig()
            } else {
                ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
            }
        }
        if (configJson == null) {
            corruptedConfigIdsMutable.update { it - configId }
            return ModelConfigLoadState.Missing(configId = configId, fallback = fallback)
        }
        return try {
            val decoded = json.decodeModelConfigDataWithLegacyProtocol(configJson)
            corruptedConfigIdsMutable.update { it - configId }
            ModelConfigLoadState.Ready(decoded)
        } catch (e: Exception) {
            AppLogger.e("ModelConfigManager", "Failed to parse model config '$configId'; preserving raw record", e)
            corruptedConfigIdsMutable.update { it + configId }
            ModelConfigLoadState.Corrupted(
                configId = configId,
                rawJson = configJson,
                reason = e.message ?: e.javaClass.simpleName,
                fallback = fallback
            )
        }
    }

    private fun readConfig(preferences: Preferences, configId: String): ModelConfigData =
        readConfigState(preferences, configId).displayConfig

    /**
     * Backs up the raw corrupted JSON record into device-bound noBackup storage with `fsync` and
     * read-back verification BEFORE performing a record-level CAS reset (R2-18 / R3-10 / R3-11).
     *
     * Invariants:
     * - If backing up or verifying the raw record fails, this method throws [java.io.IOException]
     *   and NEVER overwrites the corrupted DataStore record.
     * - If the record changed concurrently between read/confirmation and reset, CAS fails with
     *   [IllegalStateException] without clobbering the newer value.
     */
    suspend fun backupAndResetCorruptedConfig(
        configId: String,
        expectedRawJson: String? = null
    ): Pair<java.io.File?, ModelConfigData> {
        val configKey = stringPreferencesKey("config_${configId}")
        val rawJson = configDataStore.data.first()[configKey]
        if (expectedRawJson != null && rawJson != expectedRawJson) {
            throw IllegalStateException(
                "Model config '$configId' changed since confirmation; refusing to overwrite newer record"
            )
        }
        val backupFile = if (!rawJson.isNullOrEmpty()) {
            writeVerifiedCorruptedConfigBackup(configId, rawJson)
        } else {
            null
        }
        val fresh = if (configId == DEFAULT_CONFIG_ID) {
            createFreshDefaultConfig()
        } else {
            ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
        }
        com.kiyori.data.backup.DataMaintenanceCoordinator.withSuspendWriteAccess("model_config_reset") {
            configDataStore.edit { preferences ->
                val currentRaw = preferences[configKey]
                if (currentRaw != rawJson) {
                    throw IllegalStateException(
                        "Concurrent modification detected for model config '$configId'; preserving newer record"
                    )
                }
                preferences[configKey] = json.encodeToString(fresh)
            }
        }
        corruptedConfigIdsMutable.update { it - configId }
        return backupFile to fresh
    }

    private fun writeVerifiedCorruptedConfigBackup(configId: String, rawJson: String): java.io.File {
        val safeId = configId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        // R3-11: 优先存放在系统自动备份/迁移默认排除的 noBackupFilesDir 中，避免敏感 API Key 原文进入云备份。
        val baseRoot = runCatching { context.noBackupFilesDir }.getOrNull() ?: context.filesDir
        val dir = java.io.File(baseRoot, "kiyori_corrupted_configs")
        if (dir.exists() && !dir.isDirectory) {
            throw java.io.IOException("Corrupted config backup path is not a directory: ${dir.absolutePath}")
        }
        if (!dir.exists() && !dir.mkdirs()) {
            throw java.io.IOException("Unable to create corrupted config backup directory: ${dir.absolutePath}")
        }
        val out = java.io.File(dir, "corrupted_model_config_${safeId}_${System.currentTimeMillis()}.json")
        val payload = rawJson.toByteArray(Charsets.UTF_8)
        try {
            java.io.FileOutputStream(out).use { fos ->
                fos.write(payload)
                fos.flush()
                fos.fd.sync()
            }
            val verified = out.readText(Charsets.UTF_8)
            if (verified != rawJson) {
                runCatching { out.delete() }
                throw java.io.IOException("Backup verification mismatch for corrupted model config '$configId'")
            }
            pruneOldCorruptedConfigBackups(dir, safeId)
            return out
        } catch (err: Exception) {
            if (err is java.io.IOException) throw err
            throw java.io.IOException("Failed to back up corrupted model config '$configId': ${err.message}", err)
        }
    }

    private fun pruneOldCorruptedConfigBackups(dir: java.io.File, safeId: String) {
        val prefix = "corrupted_model_config_${safeId}_"
        val matching = dir.listFiles { file ->
            file.isFile && file.name.startsWith(prefix) && file.name.endsWith(".json")
        }?.sortedByDescending { it.lastModified() }.orEmpty()
        if (matching.size > MAX_CORRUPTED_CONFIG_BACKUPS_PER_ID) {
            matching.drop(MAX_CORRUPTED_CONFIG_BACKUPS_PER_ID).forEach { stale ->
                runCatching { stale.delete() }
            }
        }
    }

    /** 显式重置经用户确认已损坏的模型配置（同时解除损坏标记）。 */
    suspend fun resetCorruptedConfig(configId: String): ModelConfigData {
        val fresh = if (configId == DEFAULT_CONFIG_ID) {
            createFreshDefaultConfig()
        } else {
            ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
        }
        saveConfigToDataStore(fresh)
        corruptedConfigIdsMutable.update { it - configId }
        return fresh
    }

    // 将配置保存到DataStore
    private suspend fun saveConfigToDataStore(config: ModelConfigData) {
        com.kiyori.data.backup.DataMaintenanceCoordinator.withSuspendWriteAccess("model_config_save") {
            val configKey = stringPreferencesKey("config_${config.id}")
            configDataStore.edit { preferences ->
                preferences[configKey] = json.encodeToString(config)
            }
        }
        corruptedConfigIdsMutable.update { it - config.id }
    }

    private suspend fun updateConfigInternal(
            configId: String,
            transform: (ModelConfigData) -> ModelConfigData
    ): ModelConfigData {
        val configKey = stringPreferencesKey("config_${configId}")
        var updated: ModelConfigData? = null
        com.kiyori.data.backup.DataMaintenanceCoordinator.withSuspendWriteAccess("model_config_update") {
            configDataStore.edit { preferences ->
            val current =
                    run {
                        val configJson = preferences[configKey]
                        if (configJson != null) {
                            try {
                                json.decodeModelConfigDataWithLegacyProtocol(configJson)
                            } catch (e: Exception) {
                                // 严禁在解析失败时用默认对象继续 transform 并写回覆盖原始配置。
                                AppLogger.e(
                                    "ModelConfigManager",
                                    "Refusing to overwrite corrupted model config '$configId' with defaults",
                                    e
                                )
                                corruptedConfigIdsMutable.update { it + configId }
                                throw CorruptedModelConfigException(configId, e)
                            }
                        } else {
                            if (configId == DEFAULT_CONFIG_ID) {
                                createFreshDefaultConfig()
                            } else {
                                ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
                            }
                        }
                    }

            val newConfig = transform(current)
            preferences[configKey] = json.encodeToString(newConfig)
            updated = newConfig
            }
        }
        corruptedConfigIdsMutable.update { it - configId }
        return updated ?: ModelConfigData(id = configId, name = context.getString(R.string.model_config_config_id, configId))
    }

    // 获取指定ID的配置
    fun getModelConfigFlow(configId: String): Flow<ModelConfigData> {
        return configDataStore.data.map { preferences ->
            readConfig(preferences, configId)
        }
    }

    // 获取指定ID的配置的非Flow版本
    suspend fun getModelConfig(configId: String): ModelConfigData? {
        return loadConfigFromDataStore(configId)
    }

    // 更新API Key池的当前索引
    suspend fun updateConfigKeyIndex(configId: String, newIndex: Int) {
        updateConfigInternal(configId) { it.copy(currentKeyIndex = newIndex) }
    }

    suspend fun updateSingleApiKey(configId: String, apiKey: String): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(apiKey = apiKey, useMultipleApiKeys = false)
        }
    }

    // 获取所有配置的摘要信息
    suspend fun getAllConfigSummaries(): List<ModelConfigSummary> = configSummariesFlow.first()

    // 创建新配置
    suspend fun createConfig(name: String): String {
        val configId = UUID.randomUUID().toString()
        val configList = configListFlow.first().toMutableList()

        val newConfig =
                ModelConfigData(
                        id = configId,
                        name = name,
                        apiProviderType = ApiProviderType.OPENAI_GENERIC,
                        apiProviderTypeId = ApiProviderType.OPENAI_GENERIC.name,
                        enableToolCall = ModelConfigDefaults.DEFAULT_ENABLE_TOOL_CALL
                )

        // 保存新配置
        saveConfigToDataStore(newConfig)

        // 更新配置列表
        configList.add(configId)
        configDataStore.edit { preferences ->
            preferences[CONFIG_LIST_KEY] = json.encodeToString(configList)
        }

        return configId
    }

    // 删除配置
    suspend fun deleteConfig(configId: String) {
        if (configId == DEFAULT_CONFIG_ID) {
            // 不允许删除默认配置
            return
        }

        val configList = configListFlow.first().toMutableList()

        // 从列表中移除
        configList.remove(configId)
        configDataStore.edit { preferences ->
            // 删除配置记录 - 修复null赋值问题
            preferences.remove(stringPreferencesKey("config_${configId}"))
            // 更新配置列表
            preferences[CONFIG_LIST_KEY] = json.encodeToString(configList)
                                }
    }

    // 更新配置基本信息（名称等）
    suspend fun updateConfigBase(configId: String, name: String): ModelConfigData {
        return updateConfigInternal(configId) { it.copy(name = name) }
    }

    // 更新模型配置
    suspend fun updateModelConfig(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(apiKey = apiKey, apiEndpoint = apiEndpoint, modelName = modelName)
        }
    }

    // 更新模型配置 - 包含API提供商类型
    suspend fun updateModelConfig(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String,
            apiProviderType: com.ai.assistance.operit.data.model.ApiProviderType,
            apiProviderTypeId: String = apiProviderType.name
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    apiKey = apiKey,
                    apiEndpoint = apiEndpoint,
                    modelName = modelName,
                    apiProviderType = apiProviderType,
                    apiProviderTypeId = apiProviderTypeId
            )
        }
    }

    // 更新模型配置 - 包含API提供商类型和MNN配置
    suspend fun updateModelConfig(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String,
            apiProviderType: com.ai.assistance.operit.data.model.ApiProviderType,
            apiProviderTypeId: String = apiProviderType.name,
            mnnForwardType: Int,
            mnnThreadCount: Int
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    apiKey = apiKey,
                    apiEndpoint = apiEndpoint,
                    modelName = modelName,
                    apiProviderType = apiProviderType,
                    apiProviderTypeId = apiProviderTypeId,
                    mnnForwardType = mnnForwardType,
                    mnnThreadCount = mnnThreadCount
            )
        }
    }

    suspend fun updateApiSettingsFull(
            configId: String,
            apiKey: String,
            apiEndpoint: String,
            modelName: String,
            apiProviderType: ApiProviderType,
            apiProviderTypeId: String = apiProviderType.name,
            apiProtocol: ApiProtocol = ApiProtocol.fromProviderType(apiProviderType),
            mnnForwardType: Int,
            mnnThreadCount: Int,
            llamaThreadCount: Int,
            llamaContextSize: Int,
            llamaGpuLayers: Int,
            enableDirectImageProcessing: Boolean,
            enableDirectAudioProcessing: Boolean,
            enableDirectVideoProcessing: Boolean,
            enableGoogleSearch: Boolean,
            enableClaude1hPromptCache: Boolean,
            enableToolCall: Boolean,
            disableEncryptedReasoningReplay: Boolean = false,
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    apiKey = apiKey,
                    apiEndpoint = apiEndpoint,
                    modelName = modelName,
                    apiProviderType = apiProviderType,
                    apiProviderTypeId = apiProviderTypeId,
                    apiProtocol = apiProtocol,
                    mnnForwardType = mnnForwardType,
                    mnnThreadCount = mnnThreadCount,
                    llamaThreadCount = llamaThreadCount.coerceAtLeast(1),
                    llamaContextSize = llamaContextSize.coerceAtLeast(1),
                    llamaGpuLayers = llamaGpuLayers.coerceAtLeast(0),
                    enableDirectImageProcessing = enableDirectImageProcessing,
                    enableDirectAudioProcessing = enableDirectAudioProcessing,
                    enableDirectVideoProcessing = enableDirectVideoProcessing,
                    enableGoogleSearch = enableGoogleSearch,
                    enableClaude1hPromptCache = enableClaude1hPromptCache,
                    enableToolCall = enableToolCall,
                    disableEncryptedReasoningReplay = disableEncryptedReasoningReplay,
            )
        }
    }

    suspend fun updateCustomHeaders(configId: String, customHeaders: String): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(customHeaders = customHeaders)
        }
    }

    suspend fun updateRequestQueueSettings(
            configId: String,
            requestLimitPerMinute: Int,
            maxConcurrentRequests: Int
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    requestLimitPerMinute = requestLimitPerMinute.coerceAtLeast(0),
                    maxConcurrentRequests = maxConcurrentRequests.coerceAtLeast(0)
            )
        }
    }

    suspend fun updateApiKeyPoolSettings(
            configId: String,
            useMultipleApiKeys: Boolean,
            apiKeyPool: List<ApiKeyInfo>
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    useMultipleApiKeys = useMultipleApiKeys,
                    apiKeyPool = apiKeyPool
            )
        }
    }

    // 更新自定义参数
    suspend fun updateCustomParameters(configId: String, parametersJson: String): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(
                    customParameters = parametersJson,
                    hasCustomParameters = parametersJson.isNotBlank() && parametersJson != "[]"
            )
        }
    }

    // 更新参数 - 新增方法
    suspend fun updateParameters(configId: String, parameters: List<ModelParameter<*>>) {
        // 提取自定义参数并序列化
        val customParams = parameters.filter { it.isCustom }
        val customParamsJson = if (customParams.isNotEmpty()) {
            val customParamsData = customParams.map { it.toCustomParameterData() }
            json.encodeToString(customParamsData)
        } else {
            "[]"
        }

        updateConfigInternal(configId) { current ->
            current.copy(
                    maxTokens =
                            parameters.find { it.id == "max_tokens" }?.currentValue as Int?
                                    ?: current.maxTokens,
                    maxTokensEnabled =
                            parameters.find { it.id == "max_tokens" }?.isEnabled
                                    ?: current.maxTokensEnabled,
                    temperature =
                            parameters.find { it.id == "temperature" }?.currentValue as Float?
                                    ?: current.temperature,
                    temperatureEnabled =
                            parameters.find { it.id == "temperature" }?.isEnabled
                                    ?: current.temperatureEnabled,
                    topP =
                            parameters.find { it.id == "top_p" }?.currentValue as Float?
                                    ?: current.topP,
                    topPEnabled =
                            parameters.find { it.id == "top_p" }?.isEnabled
                                    ?: current.topPEnabled,
                    topK =
                            parameters.find { it.id == "top_k" }?.currentValue as Int?
                                    ?: current.topK,
                    topKEnabled =
                            parameters.find { it.id == "top_k" }?.isEnabled
                                    ?: current.topKEnabled,
                    presencePenalty =
                            parameters.find { it.id == "presence_penalty" }?.currentValue as Float?
                                    ?: current.presencePenalty,
                    presencePenaltyEnabled =
                            parameters.find { it.id == "presence_penalty" }?.isEnabled
                                    ?: current.presencePenaltyEnabled,
                    frequencyPenalty =
                            parameters.find { it.id == "frequency_penalty" }?.currentValue as Float?
                                    ?: current.frequencyPenalty,
                    frequencyPenaltyEnabled =
                            parameters.find { it.id == "frequency_penalty" }?.isEnabled
                                    ?: current.frequencyPenaltyEnabled,
                    repetitionPenalty =
                            parameters.find { it.id == "repetition_penalty" }?.currentValue as Float?
                                    ?: current.repetitionPenalty,
                    repetitionPenaltyEnabled =
                            parameters.find { it.id == "repetition_penalty" }?.isEnabled
                                    ?: current.repetitionPenaltyEnabled,
                    customParameters = customParamsJson,
                    hasCustomParameters = customParams.isNotEmpty()
            )
        }
    }

    // 更新图片直接处理配置
    suspend fun updateDirectImageProcessing(configId: String, enableDirectImageProcessing: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableDirectImageProcessing = enableDirectImageProcessing)
        }
    }

    suspend fun updateDirectAudioProcessing(configId: String, enableDirectAudioProcessing: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableDirectAudioProcessing = enableDirectAudioProcessing)
        }
    }

    suspend fun updateDirectVideoProcessing(configId: String, enableDirectVideoProcessing: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableDirectVideoProcessing = enableDirectVideoProcessing)
        }
    }

    // 更新 Google Search Grounding 配置 (仅Gemini支持)
    suspend fun updateGoogleSearch(configId: String, enableGoogleSearch: Boolean): ModelConfigData {
        return updateConfigInternal(configId) { it.copy(enableGoogleSearch = enableGoogleSearch) }
    }

    suspend fun updateClaude1hPromptCache(configId: String, enableClaude1hPromptCache: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableClaude1hPromptCache = enableClaude1hPromptCache)
        }
    }

    // 更新 Tool Call 配置
    suspend fun updateToolCall(configId: String, enableToolCall: Boolean): ModelConfigData {
        return updateConfigInternal(configId) {
            it.copy(enableToolCall = enableToolCall)
        }
    }

    suspend fun updateContextSettings(
            configId: String,
            contextLength: Float,
            maxContextLength: Float,
            enableMaxContextMode: Boolean
    ): ModelConfigData {
        require(contextLength.isFinite() && contextLength > 0f && maxContextLength.isFinite() && maxContextLength >= contextLength) {
            "上下文长度必须为正数，且不能超过最大上下文长度。"
        }
        require(!enableMaxContextMode) { "Max 模式已移除，请调整上下文长度。" }
        return updateConfigInternal(configId) {
            require(it.summaryTriggerMode != com.ai.assistance.operit.data.model.SummaryTriggerMode.TOKENS || it.summaryTokenLimit < contextLength) {
                "自动压缩阈值必须小于上下文长度。"
            }
            it.copy(
                    contextLength = contextLength,
                    maxContextLength = maxContextLength,
                    enableMaxContextMode = enableMaxContextMode
            )
        }
    }

    suspend fun updateSummarySettings(
            configId: String,
            enableSummary: Boolean,
            summaryTokenThreshold: Float,
            enableSummaryByMessageCount: Boolean,
            summaryMessageCountThreshold: Int,
            summaryCustomRules: String? = null,
            summaryTriggerMode: com.ai.assistance.operit.data.model.SummaryTriggerMode? = null,
            summaryTokenLimit: Float? = null,
    ): ModelConfigData {
        return updateConfigInternal(configId) {
            val nextMode = summaryTriggerMode ?: it.summaryTriggerMode
            val nextLimit = summaryTokenLimit ?: it.summaryTokenLimit
            require(summaryTokenThreshold.isFinite() && summaryTokenThreshold > 0f && summaryTokenThreshold < 1f) {
                "压缩比例必须大于 0 且小于 1。"
            }
            require(nextMode != com.ai.assistance.operit.data.model.SummaryTriggerMode.TOKENS ||
                (nextLimit.isFinite() && nextLimit > 0f && nextLimit < minOf(it.contextLength, it.maxContextLength))) {
                "自动压缩阈值必须为正数且小于上下文长度。"
            }
            it.copy(
                    enableSummary = enableSummary,
                    summaryTokenThreshold = summaryTokenThreshold,
                    enableSummaryByMessageCount = enableSummaryByMessageCount,
                    summaryMessageCountThreshold = summaryMessageCountThreshold,
                    summaryCustomRules = summaryCustomRules ?: it.summaryCustomRules,
                    summaryTriggerMode = summaryTriggerMode ?: it.summaryTriggerMode,
                    summaryTokenLimit = summaryTokenLimit ?: it.summaryTokenLimit,
            )
        }
    }

    /**
     * 根据配置ID获取完整的模型参数列表（包括标准和自定义参数）
     * @param configId 配置ID
     * @return 模型参数列表
     */
    suspend fun getModelParametersForConfig(configId: String): List<ModelParameter<*>> {
        val config = getModelConfigFlow(configId).first()
        return getModelParametersForSnapshot(config)
    }

    /** 测试与执行已固定配置时，不再次读盘混入另一版本的请求参数。 */
    fun getModelParametersForSnapshot(config: ModelConfigData): List<ModelParameter<*>> {
        val parameters = mutableListOf<ModelParameter<*>>()

        // 映射标准参数
        StandardModelParameters.DEFINITIONS.forEach { def ->
            val (currentValue, isEnabled) =
                    when (def.id) {
                        "max_tokens" -> config.maxTokens to config.maxTokensEnabled
                        "temperature" -> config.temperature to config.temperatureEnabled
                        "top_p" -> config.topP to config.topPEnabled
                        "top_k" -> config.topK to config.topKEnabled
                        "presence_penalty" -> config.presencePenalty to config.presencePenaltyEnabled
                        "frequency_penalty" ->
                                config.frequencyPenalty to config.frequencyPenaltyEnabled
                        "repetition_penalty" ->
                                config.repetitionPenalty to config.repetitionPenaltyEnabled
                        else -> null to null
                    }

            if (currentValue != null && isEnabled != null) {
                parameters.add(
                        ModelParameter(
                                id = def.id,
                                name = def.name,
                                apiName = def.apiName,
                                description = def.description,
                                defaultValue = def.defaultValue,
                                currentValue = currentValue,
                                isEnabled = isEnabled,
                                valueType = def.valueType,
                                minValue = def.minValue,
                                maxValue = def.maxValue,
                                category = def.category
                        )
                )
            }
        }

        // 添加自定义参数
        if (config.hasCustomParameters &&
                        config.customParameters.isNotBlank() &&
                        config.customParameters != "[]"
        ) {
            try {
                val customParamsData =
                        json.decodeFromString<List<com.ai.assistance.operit.data.model.CustomParameterData>>(
                                config.customParameters
                        )
                customParamsData.forEach { data ->
                    val valueType = ParameterValueType.valueOf(data.valueType)
                    val category = ParameterCategory.valueOf(data.category)

                    val convertedParam =
                            when (valueType) {
                                ParameterValueType.INT ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue.toInt(),
                                                currentValue = data.currentValue.toInt(),
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                minValue = data.minValue?.toInt(),
                                                maxValue = data.maxValue?.toInt(),
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.FLOAT ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue.toFloat(),
                                                currentValue = data.currentValue.toFloat(),
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                minValue = data.minValue?.toFloat(),
                                                maxValue = data.maxValue?.toFloat(),
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.BOOLEAN ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue.toBoolean(),
                                                currentValue = data.currentValue.toBoolean(),
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.STRING ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue,
                                                currentValue = data.currentValue,
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                category = category,
                                                isCustom = true
                                        )
                                ParameterValueType.OBJECT ->
                                        ModelParameter(
                                                id = data.id,
                                                name = data.name,
                                                apiName = data.apiName,
                                                description = data.description,
                                                defaultValue = data.defaultValue,
                                                currentValue = data.currentValue,
                                                isEnabled = data.isEnabled,
                                                valueType = valueType,
                                                category = category,
                                                isCustom = true
                                        )
                            }
                    parameters.add(convertedParam)
                }
            } catch (e: Exception) {
                AppLogger.e("ModelConfigManager", "Failed to parse or convert custom parameters", e)
            }
        }

        return parameters
    }
    
    /**
     * 导出所有模型配置为JSON字符串
     * @return JSON格式的所有配置数据
     */
    suspend fun exportAllConfigs(): String {
        val configList = configListFlow.first()
        val allConfigs = mutableListOf<ModelConfigData>()
        
        for (configId in configList) {
            val config = getModelConfigFlow(configId).first()
            allConfigs.add(config)
        }
        
        val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }
        
        return json.encodeToString(allConfigs)
    }
    
    /**
     * 从JSON字符串导入模型配置
     * @param jsonContent JSON格式的配置数据
     * @return 导入结果统计 (新增数量, 更新数量, 跳过数量)
     */
    suspend fun importConfigs(jsonContent: String): Triple<Int, Int, Int> {
        try {
            val importedConfigs = json.decodeFromString<List<ModelConfigData>>(jsonContent)
            val existingConfigList = configListFlow.first().toMutableList()
            val existingConfigIds = existingConfigList.toSet()
            
            var newCount = 0
            var updatedCount = 0
            var skippedCount = 0
            
            for (config in importedConfigs) {
                if (config.id.isEmpty() || config.name.isEmpty()) {
                    skippedCount++
                    continue
                }
                
                // 保存配置
                saveConfigToDataStore(config)
                
                if (existingConfigIds.contains(config.id)) {
                    updatedCount++
                } else {
                    newCount++
                    existingConfigList.add(config.id)
                }
            }
            
            // 更新配置列表
            if (newCount > 0) {
                configDataStore.edit { preferences ->
                    preferences[CONFIG_LIST_KEY] = json.encodeToString(existingConfigList)
                }
            }
            
            return Triple(newCount, updatedCount, skippedCount)
        } catch (e: Exception) {
            AppLogger.e("ModelConfigManager", "导入配置失败", e)
            throw Exception(context.getString(R.string.model_config_import_failed, e.localizedMessage ?: e.message))
        }
    }
}

// 扩展函数，用于将ModelParameter转换为CustomParameterData
private fun ModelParameter<*>.toCustomParameterData(): com.ai.assistance.operit.data.model.CustomParameterData {
    return com.ai.assistance.operit.data.model.CustomParameterData(
        id = this.id,
        name = this.name,
        apiName = this.apiName,
        description = this.description,
        defaultValue = this.defaultValue.toString(),
        currentValue = this.currentValue.toString(),
        isEnabled = this.isEnabled,
        valueType = this.valueType.name,
        minValue = this.minValue?.toString(),
        maxValue = this.maxValue?.toString(),
        category = this.category.name
    )
}
