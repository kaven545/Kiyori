@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.kiyori.feature.settings.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.SummaryTriggerMode
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.ModelConfigSaveCoordinator
import com.kiyori.feature.settings.RegisterModelConfigSaveAction
import com.kiyori.feature.settings.components.AssistantScopeBanner
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.feature.settings.rememberModelConfigSaveCoordinator
import com.kiyori.feature.settings.sections.ModelConfigInputPolicy
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsSwitchColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val CONTEXT_SUMMARY_LOG_TAG = "ContextSummarySettings"

@Composable
fun ContextSummarySettingsScreen(
    onBackPressed: () -> Unit,
    initialSection: Int = 0,
) {
    val context = LocalContext.current
    val settingsColors = LocalKiyoriSettingsColors.current
    val apiPreferences = remember { ApiPreferences.getInstance(context) }
    val functionalConfigManager = remember { FunctionalConfigManager(context) }
    val modelConfigManager = remember { ModelConfigManager(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var rawSection by rememberSaveable { mutableIntStateOf(initialSection.coerceIn(0, 2)) }
    val section = rawSection.coerceIn(0, 2)
    val scrollState = rememberScrollState()
    val resetHistoryDoneMessage = stringResource(R.string.context_reset_history_done)
    val saveCoordinator = rememberModelConfigSaveCoordinator()

    var maxImageHistoryUserTurnsInput by remember { mutableStateOf("") }
    var maxMediaHistoryUserTurnsInput by remember { mutableStateOf("") }
    val savedMaxImageHistoryUserTurns by
        apiPreferences.maxImageHistoryUserTurnsFlow.collectAsState(
            initial = ApiPreferences.DEFAULT_MAX_IMAGE_HISTORY_USER_TURNS
        )
    val savedMaxMediaHistoryUserTurns by
        apiPreferences.maxMediaHistoryUserTurnsFlow.collectAsState(
            initial = ApiPreferences.DEFAULT_MAX_MEDIA_HISTORY_USER_TURNS
        )

    val componentBackgroundColor = settingsColors.cardBackground

    LaunchedEffect(Unit) {
        modelConfigManager.initializeIfNeeded()
        functionalConfigManager.initializeIfNeeded()
        maxImageHistoryUserTurnsInput = apiPreferences.maxImageHistoryUserTurnsFlow.first().toString()
        maxMediaHistoryUserTurnsInput = apiPreferences.maxMediaHistoryUserTurnsFlow.first().toString()
    }

    val functionMappings by
        functionalConfigManager.functionConfigMappingWithIndexFlow.collectAsState(initial = emptyMap())
    val currentChatConfigMapping = functionMappings[FunctionType.CHAT] ?: FunctionConfigMapping()
    val currentChatConfigId = currentChatConfigMapping.configId

    val currentConfig by produceState<ModelConfigData?>(initialValue = null, key1 = currentChatConfigId) {
        if (currentChatConfigId.isBlank()) {
            value = null
            return@produceState
        }
        modelConfigManager.getModelConfigFlow(currentChatConfigId).collect { config ->
            value = config
        }
    }
    var contextLengthInput by remember(currentConfig?.id) {
        mutableStateOf(formatFloatValue(currentConfig?.contextLength))
    }
    var maxContextLengthInput by remember(currentConfig?.id) {
        mutableStateOf(formatFloatValue(currentConfig?.maxContextLength))
    }
    var contextError by remember(currentConfig?.id) { mutableStateOf<String?>(null) }

    var enableSummary by remember(currentConfig?.id) {
        mutableStateOf(currentConfig?.enableSummary ?: false)
    }
    var summaryTokenThresholdInput by remember(currentConfig?.id) {
        mutableStateOf(formatFloatValue(currentConfig?.summaryTokenThreshold))
    }
    var enableSummaryByMessageCount by remember(currentConfig?.id) {
        mutableStateOf(currentConfig?.enableSummaryByMessageCount ?: false)
    }
    var summaryMessageCountThresholdInput by remember(currentConfig?.id) {
        mutableStateOf(currentConfig?.summaryMessageCountThreshold?.toString().orEmpty())
    }
    var summaryCustomRulesInput by remember(currentConfig?.id) {
        mutableStateOf(currentConfig?.summaryCustomRules.orEmpty())
    }
    var useAbsoluteSummaryThreshold by remember(currentConfig?.id) { mutableStateOf(currentConfig?.summaryTriggerMode == SummaryTriggerMode.TOKENS) }
    var summaryTokenLimitInput by remember(currentConfig?.id) { mutableStateOf(formatFloatValue(currentConfig?.summaryTokenLimit)) }
    LaunchedEffect(currentConfig?.id, currentConfig?.summaryTriggerMode, currentConfig?.summaryTokenLimit) {
        useAbsoluteSummaryThreshold = currentConfig?.summaryTriggerMode == SummaryTriggerMode.TOKENS
        if (
            ModelConfigInputPolicy.parseDecimal(summaryTokenLimitInput) !=
                currentConfig?.summaryTokenLimit
        ) {
            summaryTokenLimitInput = formatFloatValue(currentConfig?.summaryTokenLimit)
        }
    }
    var summaryError by remember(currentConfig?.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(currentConfig?.id, currentConfig?.contextLength) {
        if (
            ModelConfigInputPolicy.parseDecimal(contextLengthInput) !=
                currentConfig?.contextLength
        ) {
            contextLengthInput = formatFloatValue(currentConfig?.contextLength)
        }
    }
    LaunchedEffect(currentConfig?.id, currentConfig?.maxContextLength) {
        if (
            ModelConfigInputPolicy.parseDecimal(maxContextLengthInput) !=
                currentConfig?.maxContextLength
        ) {
            maxContextLengthInput = formatFloatValue(currentConfig?.maxContextLength)
        }
    }
    LaunchedEffect(currentConfig?.id, currentConfig?.enableSummary) {
        enableSummary = currentConfig?.enableSummary ?: false
    }
    LaunchedEffect(currentConfig?.id, currentConfig?.summaryTokenThreshold) {
        if (
            ModelConfigInputPolicy.parseDecimal(summaryTokenThresholdInput) !=
                currentConfig?.summaryTokenThreshold
        ) {
            summaryTokenThresholdInput = formatFloatValue(currentConfig?.summaryTokenThreshold)
        }
    }
    LaunchedEffect(currentConfig?.id, currentConfig?.enableSummaryByMessageCount) {
        enableSummaryByMessageCount = currentConfig?.enableSummaryByMessageCount ?: false
    }
    LaunchedEffect(currentConfig?.id, currentConfig?.summaryMessageCountThreshold) {
        if (
            summaryMessageCountThresholdInput.toIntOrNull() !=
                currentConfig?.summaryMessageCountThreshold
        ) {
            summaryMessageCountThresholdInput =
                currentConfig?.summaryMessageCountThreshold?.toString().orEmpty()
        }
    }
    LaunchedEffect(currentConfig?.id, currentConfig?.summaryCustomRules) {
        summaryCustomRulesInput = currentConfig?.summaryCustomRules.orEmpty()
    }

    val errorValidContextLength = stringResource(id = R.string.model_config_error_valid_context_length)
    val errorValidMaxContextLength =
        stringResource(id = R.string.model_config_error_valid_max_context_length)
    val errorSaveFailed = stringResource(id = R.string.model_config_error_save_failed)
    val errorSummaryThresholdRange =
        stringResource(id = R.string.model_config_error_summary_threshold_range)
    val errorAbsoluteThresholdRange = stringResource(R.string.settings_summary_token_limit_error)
    val errorValidMessageCount = stringResource(id = R.string.model_config_error_valid_message_count)

    var showResetHistoryDialog by remember { mutableStateOf(false) }
    var historyError by remember { mutableStateOf<String?>(null) }
    val configSaveMutex = remember { Mutex() }
    val historySaveMutex = remember { Mutex() }

    val currentConfigDisplayName = remember(currentConfig, currentChatConfigId) {
        buildBoundConfigDisplayName(currentConfig, currentChatConfigId)
    }

    ContextSummaryAutoSaveEffects(
        currentConfig = currentConfig,
        contextInputsProvider = { contextLengthInput to maxContextLengthInput },
        summaryInputsProvider = {
            listOf(
                enableSummary,
                summaryTokenThresholdInput,
                enableSummaryByMessageCount,
                summaryMessageCountThresholdInput,
                useAbsoluteSummaryThreshold,
                summaryTokenLimitInput
            )
        },
        modelConfigManager = modelConfigManager,
        saveCoordinator = saveCoordinator,
        saveMutex = configSaveMutex,
        errorValidContextLength = errorValidContextLength,
        errorValidMaxContextLength = errorValidMaxContextLength,
        errorSaveFailed = errorSaveFailed,
        errorSummaryThresholdRange = errorSummaryThresholdRange,
        errorAbsoluteThresholdRange = errorAbsoluteThresholdRange,
        errorValidMessageCount = errorValidMessageCount,
        onContextErrorChange = { contextError = it },
        onSummaryErrorChange = { summaryError = it }
    )
    HistoryRetentionAutoSaveEffects(
        historyInputsProvider = {
            maxImageHistoryUserTurnsInput to maxMediaHistoryUserTurnsInput
        },
        savedHistoryValuesProvider = {
            savedMaxImageHistoryUserTurns to savedMaxMediaHistoryUserTurns
        },
        apiPreferences = apiPreferences,
        saveCoordinator = saveCoordinator,
        saveMutex = historySaveMutex,
        errorSaveFailed = errorSaveFailed,
        onHistoryErrorChange = { historyError = it }
    )

    LaunchedEffect(section) {
        scrollState.scrollTo(0)
    }

    val targetAnchor = if (initialSection == 2) KiyoriSettingsAnchor.CONTEXT_HISTORY_MEDIA else null

    KiyoriSpotFocusScope(targetAnchor = targetAnchor) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_context_summary),
        onBack = onBackPressed,
        snackbarHostState = snackbarHostState,
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            Column(
                modifier =
                    Modifier.fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .verticalScroll(scrollState)
            ) {
                // Preserve the draft and all save registrations across section changes.
                AssistantSections(
                    titles = listOf(
                        stringResource(R.string.assistant_ws_window) + if (contextError != null) " •" else "",
                        stringResource(R.string.assistant_ws_summary) + if (summaryError != null) " •" else "",
                        stringResource(R.string.assistant_ws_history) + if (historyError != null) " •" else "",
                    ),
                    selected = section,
                ) { rawSection = it.coerceIn(0, 2) }
                Spacer(Modifier.size(12.dp))
                if (section < 2) {
                    BoundModelConfigCard(
                        configDisplayName = currentConfigDisplayName,
                        backgroundColor = componentBackgroundColor,
                    )
                } else {
                    AssistantScopeBanner(
                        title = stringResource(R.string.assistant_ws_global_scope),
                        subtitle = stringResource(R.string.assistant_ws_global),
                        icon = Icons.Default.Public,
                        iconTone = KiyoriSemanticTone.CYAN,
                    )
                }
                Spacer(Modifier.size(12.dp))

                // 自定义总结规则自动保存
                ContextSummaryCustomRulesAutoSaveEffect(
                    currentConfig = currentConfig,
                    summaryCustomRulesInputProvider = { summaryCustomRulesInput },
                    modelConfigManager = modelConfigManager,
                    saveCoordinator = saveCoordinator,
                    saveMutex = configSaveMutex,
                    errorSaveFailed = errorSaveFailed,
                    onSummaryErrorChange = { summaryError = it }
                )

                when (section) {
                    0, 1 -> RenderContextSummaryConfigSections(
                        showWindow = section == 0,
                        componentBackgroundColor = componentBackgroundColor,
                        contextLengthInput = contextLengthInput,
                        onContextLengthInputChange = {
                            contextLengthInput = it
                            contextError = null
                        },
                        maxContextLengthInput = maxContextLengthInput,
                        onMaxContextLengthInputChange = {
                            maxContextLengthInput = it
                            contextError = null
                        },
                        contextError = contextError,
                        enableSummary = enableSummary,
                        onEnableSummaryChange = { enableSummary = it },
                        useAbsoluteSummaryThreshold = useAbsoluteSummaryThreshold,
                        onUseAbsoluteSummaryThresholdChange = { useAbsoluteSummaryThreshold = it },
                        summaryTokenLimitInput = summaryTokenLimitInput,
                        onSummaryTokenLimitInputChange = { summaryTokenLimitInput = it },
                        summaryTokenThresholdInput = summaryTokenThresholdInput,
                        onSummaryTokenThresholdInputChange = {
                            summaryTokenThresholdInput = it
                            summaryError = null
                        },
                        enableSummaryByMessageCount = enableSummaryByMessageCount,
                        onEnableSummaryByMessageCountChange = { enableSummaryByMessageCount = it },
                        summaryMessageCountThresholdInput = summaryMessageCountThresholdInput,
                        onSummaryMessageCountThresholdInputChange = {
                            summaryMessageCountThresholdInput = it
                            summaryError = null
                        },
                        summaryCustomRulesInput = summaryCustomRulesInput,
                        onSummaryCustomRulesInputChange = {
                            summaryCustomRulesInput = it
                        },
                        summaryError = summaryError
                    )
                    2 -> Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriSpotAnchor(KiyoriSettingsAnchor.CONTEXT_HISTORY_MEDIA),
                    ) {
                        RenderHistoryRetentionSection(
                            componentBackgroundColor = componentBackgroundColor,
                            maxImageHistoryUserTurnsInput = maxImageHistoryUserTurnsInput,
                            onMaxImageHistoryUserTurnsInputChange = { maxImageHistoryUserTurnsInput = it },
                            maxMediaHistoryUserTurnsInput = maxMediaHistoryUserTurnsInput,
                            onMaxMediaHistoryUserTurnsInputChange = { maxMediaHistoryUserTurnsInput = it },
                            onReset = { showResetHistoryDialog = true },
                            historyError = historyError
                        )
                    }
                }
                Spacer(modifier = Modifier.size(16.dp))
            }

        }
    }
    }

    if (showResetHistoryDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showResetHistoryDialog = false },
            title = { Text(stringResource(R.string.context_reset_history_title)) },
            text = { Text(stringResource(R.string.context_reset_history_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetHistoryDialog = false
                        scope.launch {
                            try {
                                historySaveMutex.withLock {
                                    historyError = null
                                    apiPreferences.resetHistoryRetentionSettings()
                                    maxImageHistoryUserTurnsInput =
                                        apiPreferences.maxImageHistoryUserTurnsFlow.first().toString()
                                    maxMediaHistoryUserTurnsInput =
                                        apiPreferences.maxMediaHistoryUserTurnsFlow.first().toString()
                                }
                                snackbarHostState.showSnackbar(
                                    resetHistoryDoneMessage
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                AppLogger.e(
                                    CONTEXT_SUMMARY_LOG_TAG,
                                    "Failed to reset history retention settings",
                                    error,
                                )
                                historyError = errorSaveFailed
                            }
                        }
                    },
                    colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                ) {
                    Text(stringResource(R.string.reset_to_default))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetHistoryDialog = false }) {
                    Text(stringResource(R.string.cancel_action))
                }
            },
        )
    }
}

@Composable
private fun ContextSummaryAutoSaveEffects(
    currentConfig: ModelConfigData?,
    contextInputsProvider: () -> Pair<String, String>,
    summaryInputsProvider: () -> List<Any>,
    modelConfigManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    saveMutex: Mutex,
    errorValidContextLength: String,
    errorValidMaxContextLength: String,
    errorSaveFailed: String,
    errorSummaryThresholdRange: String,
    errorAbsoluteThresholdRange: String,
    errorValidMessageCount: String,
    onContextErrorChange: (String?) -> Unit,
    onSummaryErrorChange: (String?) -> Unit
) {
    val latestConfig by rememberUpdatedState(currentConfig)

    fun contextErrorText(error: ModelConfigInputPolicy.ContextSettingsInputError): String =
        when (error) {
            ModelConfigInputPolicy.ContextSettingsInputError.INVALID_CONTEXT_LENGTH ->
                errorValidContextLength
            ModelConfigInputPolicy.ContextSettingsInputError.INVALID_MAX_CONTEXT_LENGTH ->
                errorValidMaxContextLength
        }

    fun summaryErrorText(error: ModelConfigInputPolicy.SummarySettingsInputError): String =
        when (error) {
            ModelConfigInputPolicy.SummarySettingsInputError.INVALID_RATIO_THRESHOLD ->
                errorSummaryThresholdRange
            ModelConfigInputPolicy.SummarySettingsInputError.INVALID_ABSOLUTE_THRESHOLD ->
                errorAbsoluteThresholdRange
            ModelConfigInputPolicy.SummarySettingsInputError.INVALID_MESSAGE_COUNT ->
                errorValidMessageCount
        }

    suspend fun persistContext(configSnapshot: ModelConfigData?) {
        val configId = configSnapshot?.id ?: return
        saveMutex.withLock {
            val (contextText, maxText) = contextInputsProvider()
            val current = modelConfigManager.getModelConfig(configId) ?: return@withLock
            when (
                val resolution =
                    ModelConfigInputPolicy.resolveContextSettings(
                        contextText = contextText,
                        maxText = maxText,
                        current = current,
                    )
            ) {
                ModelConfigInputPolicy.ContextSettingsResolution.NoOp -> {
                    onContextErrorChange(null)
                }
                is ModelConfigInputPolicy.ContextSettingsResolution.Invalid -> {
                    onContextErrorChange(contextErrorText(resolution.error))
                }
                is ModelConfigInputPolicy.ContextSettingsResolution.Persist -> {
                    try {
                        modelConfigManager.updateContextSettings(
                            configId = current.id,
                            contextLength = resolution.contextLength,
                            maxContextLength = resolution.maxContextLength,
                            enableMaxContextMode = false
                        )
                        onContextErrorChange(null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLogger.e(
                            CONTEXT_SUMMARY_LOG_TAG,
                            "Failed to save context window settings",
                            e,
                        )
                        onContextErrorChange(errorSaveFailed)
                    }
                }
            }
        }
    }

    suspend fun persistSummary(configSnapshot: ModelConfigData?) {
        val configId = configSnapshot?.id ?: return
        saveMutex.withLock {
            val inputs = summaryInputsProvider()
            val enableSummary = inputs[0] as Boolean
            val summaryTokenThresholdInput = inputs[1] as String
            val enableSummaryByMessageCount = inputs[2] as Boolean
            val summaryMessageCountThresholdInput = inputs[3] as String
            val useAbsoluteSummaryThreshold = inputs[4] as Boolean
            val summaryTokenLimitInput = inputs[5] as String
            val current = modelConfigManager.getModelConfig(configId) ?: return@withLock
            when (
                val resolution =
                    ModelConfigInputPolicy.resolveSummarySettings(
                        enableSummary = enableSummary,
                        summaryTokenThresholdText = summaryTokenThresholdInput,
                        enableSummaryByMessageCount = enableSummaryByMessageCount,
                        summaryMessageCountThresholdText = summaryMessageCountThresholdInput,
                        useAbsoluteSummaryThreshold = useAbsoluteSummaryThreshold,
                        summaryTokenLimitText = summaryTokenLimitInput,
                        current = current,
                    )
            ) {
                ModelConfigInputPolicy.SummarySettingsResolution.NoOp -> {
                    onSummaryErrorChange(null)
                }
                is ModelConfigInputPolicy.SummarySettingsResolution.Invalid -> {
                    onSummaryErrorChange(summaryErrorText(resolution.error))
                }
                is ModelConfigInputPolicy.SummarySettingsResolution.Persist -> {
                    try {
                        modelConfigManager.updateSummarySettings(
                            configId = current.id,
                            enableSummary = resolution.enableSummary,
                            summaryTokenThreshold = resolution.summaryTokenThreshold,
                            summaryTriggerMode = resolution.summaryTriggerMode,
                            summaryTokenLimit = resolution.summaryTokenLimit,
                            enableSummaryByMessageCount = resolution.enableSummaryByMessageCount,
                            summaryMessageCountThreshold = resolution.summaryMessageCountThreshold
                        )
                        onSummaryErrorChange(null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLogger.e(
                            CONTEXT_SUMMARY_LOG_TAG,
                            "Failed to save automatic summary settings",
                            e,
                        )
                        onSummaryErrorChange(errorSaveFailed)
                    }
                }
            }
        }
    }

    val configId = currentConfig?.id
    if (configId != null) {
        RegisterModelConfigSaveAction(
            coordinator = saveCoordinator,
            key = "context-summary:context:$configId"
        ) { persistContext(currentConfig) }
        RegisterModelConfigSaveAction(
            coordinator = saveCoordinator,
            key = "context-summary:summary:$configId"
        ) { persistSummary(currentConfig) }
    }

    LaunchedEffect(currentConfig?.id) {
        if (currentConfig?.id == null) return@LaunchedEffect
        snapshotFlow { contextInputsProvider() }
            .drop(1)
            .debounce(700)
            .distinctUntilChanged()
            .collect { persistContext(latestConfig) }
    }

    LaunchedEffect(currentConfig?.id) {
        if (currentConfig?.id == null) return@LaunchedEffect
        snapshotFlow { summaryInputsProvider() }
            .drop(1)
            .debounce(700)
            .distinctUntilChanged()
            .collect { persistSummary(latestConfig) }
    }
}

@Composable
private fun HistoryRetentionAutoSaveEffects(
    historyInputsProvider: () -> Pair<String, String>,
    savedHistoryValuesProvider: () -> Pair<Int, Int>,
    apiPreferences: ApiPreferences,
    saveCoordinator: ModelConfigSaveCoordinator,
    saveMutex: Mutex,
    errorSaveFailed: String,
    onHistoryErrorChange: (String?) -> Unit
) {
    val latestSavedHistoryValues by rememberUpdatedState(savedHistoryValuesProvider())

    suspend fun persistHistory() {
        saveMutex.withLock {
            val (imageTurnsText, mediaTurnsText) = historyInputsProvider()
            val imageTurns = imageTurnsText.toIntOrNull()
            val mediaTurns = mediaTurnsText.toIntOrNull()
            if (imageTurns == null || imageTurns < 0 || mediaTurns == null || mediaTurns < 0) {
                return@withLock
            }
            val (savedImageTurns, savedMediaTurns) = latestSavedHistoryValues
            if (imageTurns == savedImageTurns && mediaTurns == savedMediaTurns) {
                onHistoryErrorChange(null)
                return@withLock
            }
            try {
                apiPreferences.saveMaxImageHistoryUserTurns(imageTurns)
                apiPreferences.saveMaxMediaHistoryUserTurns(mediaTurns)
                onHistoryErrorChange(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(
                    CONTEXT_SUMMARY_LOG_TAG,
                    "Failed to save history retention settings",
                    e,
                )
                onHistoryErrorChange(errorSaveFailed)
            }
        }
    }

    RegisterModelConfigSaveAction(
        coordinator = saveCoordinator,
        key = "context-summary:history"
    ) { persistHistory() }

    LaunchedEffect(apiPreferences) {
        snapshotFlow { historyInputsProvider() }
            .drop(1)
            .debounce(700)
            .distinctUntilChanged()
            .collect { persistHistory() }
    }
}

@Composable
private fun ContextSummaryCustomRulesAutoSaveEffect(
    currentConfig: ModelConfigData?,
    summaryCustomRulesInputProvider: () -> String,
    modelConfigManager: ModelConfigManager,
    saveCoordinator: ModelConfigSaveCoordinator,
    saveMutex: Mutex,
    errorSaveFailed: String,
    onSummaryErrorChange: (String?) -> Unit
) {
    val latestConfig by rememberUpdatedState(currentConfig)

    suspend fun persistRules(configSnapshot: ModelConfigData?) {
        val configId = configSnapshot?.id ?: return
        saveMutex.withLock {
            val rulesText = summaryCustomRulesInputProvider()
            val current = modelConfigManager.getModelConfig(configId) ?: return@withLock
            if (current.summaryCustomRules == rulesText) {
                onSummaryErrorChange(null)
                return@withLock
            }
            try {
                modelConfigManager.updateSummarySettings(
                    configId = current.id,
                    enableSummary = current.enableSummary,
                    summaryTokenThreshold = current.summaryTokenThreshold,
                    enableSummaryByMessageCount = current.enableSummaryByMessageCount,
                    summaryMessageCountThreshold = current.summaryMessageCountThreshold,
                    summaryCustomRules = rulesText
                )
                onSummaryErrorChange(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(
                    CONTEXT_SUMMARY_LOG_TAG,
                    "Failed to save custom summary rules",
                    e,
                )
                onSummaryErrorChange(errorSaveFailed)
            }
        }
    }

    val configId = currentConfig?.id
    if (configId != null) {
        RegisterModelConfigSaveAction(
            coordinator = saveCoordinator,
            key = "context-summary:custom-rules:$configId"
        ) { persistRules(currentConfig) }
    }

    LaunchedEffect(currentConfig?.id) {
        if (currentConfig?.id == null) return@LaunchedEffect
        snapshotFlow { summaryCustomRulesInputProvider() }
            .drop(1)
            .debounce(700)
            .distinctUntilChanged()
            .collect { persistRules(latestConfig) }
    }
}

@Composable
private fun RenderContextSummaryConfigSections(
    showWindow: Boolean,
    componentBackgroundColor: Color,
    contextLengthInput: String,
    onContextLengthInputChange: (String) -> Unit,
    maxContextLengthInput: String,
    onMaxContextLengthInputChange: (String) -> Unit,
    contextError: String?,
    enableSummary: Boolean,
    onEnableSummaryChange: (Boolean) -> Unit,
    summaryTokenThresholdInput: String,
    useAbsoluteSummaryThreshold: Boolean,
    onUseAbsoluteSummaryThresholdChange: (Boolean) -> Unit,
    summaryTokenLimitInput: String,
    onSummaryTokenLimitInputChange: (String) -> Unit,
    onSummaryTokenThresholdInputChange: (String) -> Unit,
    enableSummaryByMessageCount: Boolean,
    onEnableSummaryByMessageCountChange: (Boolean) -> Unit,
    summaryMessageCountThresholdInput: String,
    onSummaryMessageCountThresholdInputChange: (String) -> Unit,
    summaryCustomRulesInput: String,
    onSummaryCustomRulesInputChange: (String) -> Unit,
    summaryError: String?
) {
    if (showWindow) {
        SectionTitle(
            text = stringResource(id = R.string.settings_context_title),
            icon = Icons.Default.Analytics
        )
        SettingsInfoBanner(
            text = stringResource(id = R.string.settings_context_card_content),
            backgroundColor = componentBackgroundColor
        )
        SettingsInputField(
            title = stringResource(id = R.string.settings_context_length),
            subtitle = stringResource(id = R.string.settings_context_length_subtitle),
            value = contextLengthInput,
            onValueChange = onContextLengthInputChange,
            unitText = "K",
            backgroundColor = componentBackgroundColor,
            allowDecimal = true,
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
        )
        SettingsInputField(
            title = stringResource(id = R.string.settings_max_context_length),
            subtitle = stringResource(id = R.string.settings_max_context_length_subtitle),
            value = maxContextLengthInput,
            onValueChange = onMaxContextLengthInputChange,
            unitText = "K",
            backgroundColor = componentBackgroundColor,
            allowDecimal = true,
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done)
        )
        contextError?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        return
    }
    SectionTitle(
        text = stringResource(id = R.string.settings_summary_title),
        icon = Icons.Default.Summarize
    )
    SettingsSwitchRow(
        title = stringResource(id = R.string.settings_enable_summary),
        subtitle = stringResource(id = R.string.settings_enable_summary_desc),
        checked = enableSummary,
        onCheckedChange = onEnableSummaryChange,
        backgroundColor = componentBackgroundColor
    )
    if (!enableSummary) {
        summaryError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        return
    }
    SettingsSwitchRow(
        title = stringResource(R.string.settings_summary_absolute),
        subtitle = stringResource(R.string.settings_summary_absolute_desc),
        checked = useAbsoluteSummaryThreshold,
        onCheckedChange = onUseAbsoluteSummaryThresholdChange,
        enabled = enableSummary,
        backgroundColor = componentBackgroundColor,
    )
    if (useAbsoluteSummaryThreshold) {
        SettingsInputField(
            title = stringResource(R.string.settings_summary_token_limit),
            subtitle = stringResource(R.string.settings_summary_token_limit_desc),
            value = summaryTokenLimitInput,
            onValueChange = onSummaryTokenLimitInputChange,
            enabled = enableSummary && useAbsoluteSummaryThreshold,
            backgroundColor = componentBackgroundColor,
            allowDecimal = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    } else {
        SettingsInputField(
            title = stringResource(id = R.string.settings_summary_threshold),
            subtitle = stringResource(id = R.string.settings_summary_threshold_subtitle),
            value = summaryTokenThresholdInput,
            onValueChange = onSummaryTokenThresholdInputChange,
            backgroundColor = componentBackgroundColor,
            enabled = enableSummary && !useAbsoluteSummaryThreshold,
            allowDecimal = true,
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
        )
    }
    SettingsSwitchRow(
        title = stringResource(id = R.string.settings_enable_summary_by_message_count),
        subtitle = stringResource(id = R.string.settings_enable_summary_by_message_count_desc),
        checked = enableSummaryByMessageCount,
        onCheckedChange = onEnableSummaryByMessageCountChange,
        backgroundColor = componentBackgroundColor,
        enabled = enableSummary
    )
    if (enableSummaryByMessageCount) {
        SettingsInputField(
            title = stringResource(id = R.string.settings_summary_message_count_threshold),
            subtitle = stringResource(id = R.string.settings_summary_message_count_threshold_subtitle),
            value = summaryMessageCountThresholdInput,
            onValueChange = onSummaryMessageCountThresholdInputChange,
            unitText = stringResource(id = R.string.model_config_unit_items),
            backgroundColor = componentBackgroundColor,
            enabled = enableSummary && enableSummaryByMessageCount
        )
    }
    summaryError?.let {
        Text(
            text = it,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }

    Spacer(modifier = Modifier.size(8.dp))
    SettingsMultilineTextField(
        title = stringResource(id = R.string.settings_summary_custom_rules),
        subtitle = stringResource(id = R.string.settings_summary_custom_rules_desc),
        value = summaryCustomRulesInput,
        onValueChange = onSummaryCustomRulesInputChange,
        backgroundColor = componentBackgroundColor,
        enabled = enableSummary
    )
}

@Composable
private fun RenderHistoryRetentionSection(
    componentBackgroundColor: Color,
    maxImageHistoryUserTurnsInput: String,
    onMaxImageHistoryUserTurnsInputChange: (String) -> Unit,
    maxMediaHistoryUserTurnsInput: String,
    onMaxMediaHistoryUserTurnsInputChange: (String) -> Unit,
    onReset: () -> Unit,
    historyError: String?
) {
    SectionTitle(
        text = stringResource(id = R.string.settings_history_retention_title),
        icon = Icons.Default.History
    )
    SettingsInputField(
        title = stringResource(id = R.string.settings_max_image_history_user_turns),
        subtitle = stringResource(id = R.string.settings_max_image_history_user_turns_subtitle),
        value = maxImageHistoryUserTurnsInput,
        onValueChange = onMaxImageHistoryUserTurnsInputChange,
        unitText = stringResource(id = R.string.context_unit_times),
        backgroundColor = componentBackgroundColor
    )

    SettingsInputField(
        title = stringResource(id = R.string.settings_max_media_history_user_turns),
        subtitle = stringResource(id = R.string.settings_max_media_history_user_turns_subtitle),
        value = maxMediaHistoryUserTurnsInput,
        onValueChange = onMaxMediaHistoryUserTurnsInputChange,
        unitText = stringResource(id = R.string.context_unit_times),
        backgroundColor = componentBackgroundColor
    )

    Button(
        onClick = onReset,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
            )
    ) {
        Icon(imageVector = Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = stringResource(id = R.string.context_reset_all_settings), style = MaterialTheme.typography.bodyLarge)
    }

    historyError?.let {
        Text(
            text = it,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
        )
    }
}

private fun formatFloatValue(value: Float?): String {
    return ModelConfigInputPolicy.formatDecimal(value)
}

private fun buildBoundConfigDisplayName(config: ModelConfigData?, fallbackConfigId: String): String {
    val effectiveConfig = config ?: return fallbackConfigId.ifBlank { FunctionalConfigManager.DEFAULT_CONFIG_ID }
    return if (effectiveConfig.name.isBlank()) {
        effectiveConfig.id
    } else {
        effectiveConfig.name
    }
}

@Composable
private fun ChatRequestLimitSection(
    preferences: ApiPreferences,
    backgroundColor: Color,
    snackbar: SnackbarHostState,
) {
    val selected by preferences.chatRequestLimitFlow.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val saveError = stringResource(R.string.model_config_error_save_failed)
    var saving by remember { mutableStateOf(false) }
    SectionTitle(stringResource(R.string.chat_request_limit), Icons.Default.Analytics)
    Column(
        Modifier.fillMaxWidth().clip(KiyoriUiShapes.small).background(backgroundColor).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.chat_request_limit_detail, ApiPreferences.DEFAULT_CHAT_REQUEST_LIMIT),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ApiPreferences.CHAT_REQUEST_LIMITS.forEach { limit ->
                val active = selected == limit
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .clip(KiyoriUiShapes.small)
                        .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                        .selectable(active, enabled = selected != null && !saving, role = Role.RadioButton) {
                            if (active || saving) return@selectable
                            saving = true
                            scope.launch {
                                try {
                                    preferences.saveChatRequestLimit(limit)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    AppLogger.e(CONTEXT_SUMMARY_LOG_TAG, "Cannot save chat request limit", error)
                                    snackbar.showSnackbar(saveError)
                                } finally {
                                    saving = false
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        limit.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubagentEngineSettingsEntrySection(
    preferences: ApiPreferences,
    backgroundColor: Color,
) {
    val maxDepth by preferences.subagentMaxDepthFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH,
    )
    val maxConcurrent by preferences.subagentMaxConcurrentFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MAX_CONCURRENT,
    )
    val modelSelectionEnabled by preferences.subagentModelSelectionEnabledFlow.collectAsState(
        initial = ApiPreferences.DEFAULT_SUBAGENT_MODEL_SELECTION_ENABLED,
    )
    var drawerOpen by remember { mutableStateOf(false) }

    SectionTitle("子智能体引擎", Icons.Default.AccountTree)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.small)
            .background(backgroundColor)
            .clickable { drawerOpen = true }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "委派深度、并发上限与模型白名单",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "最大深度 $maxDepth 层 · 最大并发 $maxConcurrent 个 · ${if (modelSelectionEnabled) "允许白名单选模" else "继承父对话模型"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "配置",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }

    if (drawerOpen) {
        com.kiyori.feature.chat.components.SubagentSettingsDrawer(
            onDismiss = { drawerOpen = false },
        )
    }
}

@Composable
private fun BoundModelConfigCard(configDisplayName: String, backgroundColor: Color) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(KiyoriUiShapes.small)
                .background(backgroundColor)
                .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = stringResource(id = R.string.context_summary_current_model_config, configDisplayName),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.size(2.dp))
        Text(
            text = stringResource(id = R.string.context_summary_bound_config_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsInfoBanner(text: String, backgroundColor: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(KiyoriUiShapes.small)
                .background(backgroundColor)
                .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

@Composable
private fun SectionTitle(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = kiyoriIconColor(icon),
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    backgroundColor: Color,
    enabled: Boolean = true
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(KiyoriUiShapes.small)
                .background(backgroundColor)
                .toggleable(value = checked, enabled = enabled, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onCheckedChange)
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .alpha(contentAlpha),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        com.kiyori.ui.components.KiyoriSwitch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}

@Composable
private fun SettingsInputField(
    title: String,
    subtitle: String,
    value: String,
    onValueChange: (String) -> Unit,
    unitText: String? = null,
    backgroundColor: Color,
    enabled: Boolean = true,
    allowDecimal: Boolean = false,
    keyboardOptions: KeyboardOptions =
        KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
) {
    val focusManager = LocalFocusManager.current
    val contentAlpha = if (enabled) 1f else 0.38f
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(KiyoriUiShapes.small)
                .background(backgroundColor)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .alpha(contentAlpha),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = value,
                onValueChange = { newText ->
                    if (enabled) {
                        onValueChange(if (allowDecimal) filterDecimalInput(newText) else newText.filter { it.isDigit() })
                    }
                },
                enabled = enabled,
                modifier =
                    Modifier.width(if (allowDecimal) 88.dp else 72.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, KiyoriUiShapes.small)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                textStyle =
                    MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = keyboardOptions,
                keyboardActions = KeyboardActions(onDone = { if (enabled) focusManager.clearFocus() }),
                singleLine = true
            )
            if (unitText != null) {
                Text(
                    text = unitText,
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        ),
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }
    }
}

private fun filterDecimalInput(input: String): String {
    var dotSeen = false
    val result = StringBuilder()
    input.forEachIndexed { index, c ->
        when {
            c.isDigit() -> result.append(c)
            (c == '.' || c == ',') && !dotSeen -> {
                dotSeen = true
                if (result.isEmpty() && index == 0) result.append("0.") else result.append(c)
            }
        }
    }
    return result.toString().replace(',', '.')
}

@Composable
private fun SettingsMultilineTextField(
    title: String,
    subtitle: String,
    value: String,
    onValueChange: (String) -> Unit,
    backgroundColor: Color,
    enabled: Boolean = true
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(KiyoriUiShapes.small)
                .background(backgroundColor)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .alpha(contentAlpha)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        BasicTextField(
            value = value,
            onValueChange = { newText ->
                if (enabled) {
                    onValueChange(newText)
                }
            },
            enabled = enabled,
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = 80.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, KiyoriUiShapes.small)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            textStyle =
                MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.primary,
                ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = stringResource(id = R.string.settings_summary_custom_rules_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }
                innerTextField()
            }
        )
    }
}
