package com.kiyori.feature.settings.screens

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.ai.assistance.operit.data.model.getModelByIndex
import com.ai.assistance.operit.data.model.getModelList
import com.ai.assistance.operit.data.model.getValidModelIndex
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.util.AssetCopyUtils
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantHeading
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantNoMatches
import com.kiyori.ui.components.settings.workspace.AssistantSearch
import com.kiyori.feature.settings.components.ExpandableStatusText
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.platform.util.MediaPoolManager
import com.kiyori.runtime.api.chat.llmprovider.AIServiceFactory
import com.kiyori.runtime.api.chat.llmprovider.MediaCapabilityProbe
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkBuilder
import com.kiyori.runtime.api.chat.llmprovider.ModelConnectionTestOutcome
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val FUNCTIONAL_CONFIG_LOG_TAG = "FunctionalConfigScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FunctionalConfigScreen(
        onBackPressed: () -> Unit = {},
        onNavigateToModelConfig: () -> Unit = {},
        initialFunctionType: FunctionType? = null,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    var query by rememberSaveable { mutableStateOf("") }
    var anchorConsumed by rememberSaveable(initialFunctionType) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // 配置管理器
    val functionalConfigManager = remember { FunctionalConfigManager(context) }
    val modelConfigManager = remember { ModelConfigManager(context) }

    // 配置映射状态
    val configMappingWithIndex =
            functionalConfigManager.functionConfigMappingWithIndexFlow.collectAsState(initial = emptyMap())

    // 配置摘要列表
    var configSummaries by remember { mutableStateOf<List<ModelConfigSummary>>(emptyList()) }

    // UI状态
    var isLoading by remember { mutableStateOf(true) }
    var hasLoadError by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var loadRetryToken by remember { mutableIntStateOf(0) }

    fun showMessage(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    // 加载配置摘要
    LaunchedEffect(loadRetryToken) {
        isLoading = true
        hasLoadError = false
        try {
            modelConfigManager.configSummariesFlow.collect { summaries ->
                configSummaries = summaries
                isLoading = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppLogger.e(FUNCTIONAL_CONFIG_LOG_TAG, "Failed to load model summaries", error)
            hasLoadError = true
            showMessage(localizedResources.getString(R.string.functional_config_load_failed))
        } finally {
            isLoading = false
        }
    }

    val targetAnchor = when (initialFunctionType) {
        FunctionType.CHAT -> KiyoriSettingsAnchor.FUNCTIONAL_CHAT
        FunctionType.UI_CONTROLLER -> KiyoriSettingsAnchor.FUNCTIONAL_UI_CONTROLLER
        else -> null
    }

    KiyoriSpotFocusScope(targetAnchor = targetAnchor) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_function_models),
        onBack = onBackPressed,
        snackbarHostState = snackbarHostState,
    ) { paddingValues ->
        if (isLoading) {
            Box(
                    modifier = Modifier.fillMaxSize().padding(paddingValues),
                    contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
        } else if (hasLoadError) {
            Box(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriStateMessage(
                    title = stringResource(R.string.functional_config_load_failed),
                    icon = Icons.Default.ErrorOutline,
                    iconTint = MaterialTheme.colorScheme.error,
                    iconContainerColor = MaterialTheme.colorScheme.errorContainer,
                    action = {
                        FilledTonalButton(
                            onClick = { loadRetryToken += 1 },
                            shape = KiyoriUiShapes.control,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.toolbox_retry))
                        }
                    },
                )
            }
        } else {
            val configsById = remember(configSummaries) { configSummaries.associateBy { it.id } }
            val search = query.trim()
            val tasks = FunctionType.entries.filter { type ->
                val mapping = configMappingWithIndex.value[type]
                val config = configsById[mapping?.configId ?: FunctionalConfigManager.DEFAULT_CONFIG_ID]
                val title = getFunctionDisplayName(type)
                val description = getFunctionDescription(type)
                search.isEmpty() || title.contains(search, ignoreCase = true) ||
                    description.contains(search, ignoreCase = true) ||
                    config?.name?.contains(search, ignoreCase = true) == true ||
                    config?.let { getModelByIndex(it.modelName, mapping?.modelIndex ?: 0) }
                        ?.contains(search, ignoreCase = true) == true
            }
            LaunchedEffect(initialFunctionType, anchorConsumed, isLoading, tasks) {
                if (!anchorConsumed && initialFunctionType != null && !isLoading) {
                    val idx = tasks.indexOf(initialFunctionType)
                    if (idx >= 0) {
                        anchorConsumed = true
                        listState.animateScrollToItem(idx + 1)
                    }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "assignment_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistantSearch(query, stringResource(R.string.assistant_ws_functions)) { query = it }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.assistant_ws_matches, tasks.size, FunctionType.entries.size),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = onNavigateToModelConfig) {
                                Text(stringResource(R.string.manage_all_model_configs))
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
                if (tasks.isEmpty()) {
                    item { AssistantNoMatches { query = "" } }
                }
                items(tasks, key = { it.name }) { functionType ->
                    val currentConfigMapping =
                            configMappingWithIndex.value[functionType]
                                    ?: FunctionConfigMapping(FunctionalConfigManager.DEFAULT_CONFIG_ID, 0)
                    val currentConfig = configsById[currentConfigMapping.configId]

                    // Dispose the probe and its result when the assignment changes.
                    val cardAnchor = when (functionType) {
                        FunctionType.CHAT -> KiyoriSettingsAnchor.FUNCTIONAL_CHAT
                        FunctionType.UI_CONTROLLER -> KiyoriSettingsAnchor.FUNCTIONAL_UI_CONTROLLER
                        else -> null
                    }
                    key(currentConfigMapping.configId, currentConfigMapping.modelIndex, currentConfig?.modelName) {
                        FunctionConfigCard(
                                functionType = functionType,
                                currentConfig = currentConfig,
                                currentModelIndex = currentConfigMapping.modelIndex,
                                availableConfigs = configSummaries,
                                onConfigSelected = { configId, modelIndex ->
                                    scope.launch {
                                        functionalConfigManager.setConfigForFunction(
                                                functionType,
                                                configId,
                                                modelIndex
                                        )
                                        // 刷新服务实例
                                        EnhancedAIService.refreshServiceForFunction(
                                                context,
                                                functionType
                                        )
                                        showMessage(localizedResources.getString(R.string.config_saved))
                                    }
                                },
                                onMessage = ::showMessage,
                                modifier = if (cardAnchor != null) {
                                    Modifier.kiyoriSpotAnchor(cardAnchor, cornerRadius = 20.dp)
                                } else {
                                    Modifier
                                },
                        )
                    }
                }

                if (search.isEmpty()) item(key = "reset_all") {
                    // 重置按钮
                    OutlinedButton(
                            onClick = {
                                showResetDialog = true
                            },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            shape = KiyoriUiShapes.control,
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(id = R.string.reset_all_functions_to_default))
                    }

                }
            }
        }
    }
    }

    if (showResetDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.functional_config_reset_title)) },
            text = { Text(stringResource(R.string.functional_config_reset_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        scope.launch {
                            functionalConfigManager.resetAllFunctionConfigs()
                            EnhancedAIService.refreshAllServices(context)
                            snackbarHostState.showSnackbar(
                                localizedResources.getString(R.string.functional_config_reset_done)
                            )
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
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.cancel_action))
                }
            },
        )
    }
}

@Composable
fun FunctionConfigCard(
        functionType: FunctionType,
        currentConfig: ModelConfigSummary?,
        currentModelIndex: Int,
        availableConfigs: List<ModelConfigSummary>,
        onConfigSelected: (String, Int) -> Unit,
        onMessage: (String) -> Unit,
        modifier: Modifier = Modifier,
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var expandedConfigId by remember { mutableStateOf<String?>(null) } // 记录当前展开的配置的模型列表
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val functionalGrepIntent = stringResource(R.string.functional_config_test_grep_intent)
    val functionalGrepDisplayPath = stringResource(R.string.functional_config_test_grep_display_path)
    val functionalGrepCandidatesDigest = stringResource(R.string.functional_config_test_grep_candidates_digest)
    val functionalUiControllerPrompt = stringResource(R.string.functional_config_test_ui_controller_prompt)
    val functionalMemoryPrompt = stringResource(R.string.functional_config_test_memory_prompt)
    val scope = rememberCoroutineScope()
    val modelConfigManager = remember { ModelConfigManager(context) }
    var isTestingConnection by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<FunctionTestDisplay?>(null) }

    var mediaSupportWarningResId by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(functionType, currentConfig?.id) {
        mediaSupportWarningResId = null
        if (
            functionType != FunctionType.IMAGE_RECOGNITION &&
            functionType != FunctionType.AUDIO_RECOGNITION &&
            functionType != FunctionType.VIDEO_RECOGNITION &&
            functionType != FunctionType.UI_CONTROLLER
        ) {
            return@LaunchedEffect
        }

        val configId = currentConfig?.id ?: FunctionalConfigManager.DEFAULT_CONFIG_ID
        val fullConfig: ModelConfigData = try {
            modelConfigManager.getModelConfigFlow(configId).first()
        } catch (e: Exception) {
            AppLogger.e(
                FUNCTIONAL_CONFIG_LOG_TAG,
                "Failed to inspect media support for ${functionType.name}",
                e,
            )
            return@LaunchedEffect
        }

        val isSupported = when (functionType) {
            FunctionType.IMAGE_RECOGNITION,
            FunctionType.UI_CONTROLLER -> fullConfig.enableDirectImageProcessing
            FunctionType.AUDIO_RECOGNITION -> fullConfig.enableDirectAudioProcessing
            FunctionType.VIDEO_RECOGNITION -> fullConfig.enableDirectVideoProcessing
            else -> true
        }

        if (!isSupported) {
            mediaSupportWarningResId = when (functionType) {
                FunctionType.IMAGE_RECOGNITION,
                FunctionType.UI_CONTROLLER -> R.string.functional_config_warning_image_unsupported
                FunctionType.AUDIO_RECOGNITION -> R.string.functional_config_warning_audio_unsupported
                FunctionType.VIDEO_RECOGNITION -> R.string.functional_config_warning_video_unsupported
                else -> null
            }
        }
    }

    val showAutoGlmError: () -> Unit = {
        if (functionType == FunctionType.CHAT) {
            onMessage(localizedResources.getString(R.string.chat_autoglm_warning))
        }
    }

    val (fnIcon, fnTone) = functionTypeVisualMeta(functionType)
    KiyoriSettingsGroupCard(
            modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 功能标题和描述
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KiyoriSemanticIconBadge(
                        imageVector = fnIcon,
                        tone = fnTone,
                        contentDescription = null,
                        containerSize = 36.dp,
                        iconSize = 19.dp,
                        toneIsAuthoritative = true,
                    )
                    AssistantHeading(
                        title = getFunctionDisplayName(functionType),
                        detail = getFunctionDescription(functionType),
                        modifier = Modifier.weight(1f),
                    )
                }

                // 当前配置
                Surface(
                        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                        shape = KiyoriUiShapes.control,
                        color = settingsColors.pageBackground,
                        border = BorderStroke(0.6.dp, settingsColors.divider),
                ) {
                    Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                    text = stringResource(
                                        id = R.string.current_config_label,
                                        currentConfig?.name ?: stringResource(R.string.assistant_ws_missing)
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = settingsColors.primaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                            )

                            if (currentConfig != null) {
                                val modelList = getModelList(currentConfig.modelName)
                                val displayModel = if (modelList.size > 1) {
                                    getModelByIndex(currentConfig.modelName, currentModelIndex)
                                } else {
                                    currentConfig.modelName
                                }
                                Text(
                                        text = stringResource(id = R.string.model_label, displayModel),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = settingsColors.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            // 测试按钮
                            FilledTonalButton(
                                enabled = currentConfig != null && !isTestingConnection,
                                onClick = {
                                    if (isTestingConnection) return@FilledTonalButton
                                    isTestingConnection = true
                                    scope.launch {
                                        testResult = null
                                        val cleanupTasks = mutableListOf<() -> Unit>()
                                        try {
                                            val configId =
                                                    currentConfig?.id
                                                            ?: FunctionalConfigManager.DEFAULT_CONFIG_ID
                                            val fullConfig =
                                                    modelConfigManager.getModelConfigFlow(configId).first()

                                            // 根据 modelIndex 选择具体的模型
                                            val actualIndex = getValidModelIndex(fullConfig.modelName, currentModelIndex)
                                            val selectedModelName = getModelByIndex(fullConfig.modelName, actualIndex)
                                            val configWithSelectedModel = fullConfig.copy(modelName = selectedModelName)

                                            // Local inference services hold native MNN/llama resources.
                                            // Only create one when a branch actually needs the raw service,
                                            // and always release it below even on failure/cancellation.
                                            val lazyService = lazy {
                                                AIServiceFactory.createService(
                                                    config = configWithSelectedModel,
                                                    modelConfigManager = modelConfigManager,
                                                    context = context
                                                )
                                            }
                                            val service by lazyService
                                            try {
                                                val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
                                                val result = when (functionType) {
                                                FunctionType.SUMMARY -> {
                                                    val enhancedService = EnhancedAIService.getInstance(context)
                                                    val sampleMessages =
                                                        listOf(
                                                            "user" to "Connection test: summarize this short dialog.",
                                                            "assistant" to "Sure, I can help with summaries."
                                                        )
                                                    enhancedService.generateSummary(sampleMessages)
                                                }
                                                FunctionType.TITLE_GENERATION -> {
                                                    val enhancedService = EnhancedAIService.getInstance(context)
                                                    enhancedService.generateConversationTitle(
                                                        userText = localizedResources.getString(R.string.functional_config_test_title_generation_user_text)
                                                    )
                                                }
                                                FunctionType.TRANSLATION -> {
                                                    val enhancedService = EnhancedAIService.getInstance(context)
                                                    enhancedService.translateText("Connection test: translate me.")
                                                }
                                                FunctionType.IMAGE_RECOGNITION -> {
                                                    val imageFile =
                                                        AssetCopyUtils.copyAssetToCache(
                                                            context,
                                                            MediaCapabilityProbe.IMAGE_ASSET_PATH
                                                        )
                                                    val imageId = ImagePoolManager.addImage(imageFile.absolutePath)
                                                    if (imageId == "error") {
                                                        throw IllegalStateException("Failed to create test image")
                                                    }
                                                    cleanupTasks.add {
                                                        ImagePoolManager.removeImage(imageId)
                                                        if (!imageFile.delete() && imageFile.exists()) {
                                                            AppLogger.w(
                                                                FUNCTIONAL_CONFIG_LOG_TAG,
                                                                "Failed to delete temporary image test asset",
                                                            )
                                                        }
                                                    }
                                                    val prompt =
                                                        buildString {
                                                            append(MediaLinkBuilder.image(context, imageId))
                                                            append("\n")
                                                            append(MediaCapabilityProbe.IMAGE_PROMPT)
                                                        }
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    )
                                                        .collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                FunctionType.AUDIO_RECOGNITION -> {
                                                    val audioFile =
                                                        AssetCopyUtils.copyAssetToCache(
                                                            context,
                                                            MediaCapabilityProbe.AUDIO_ASSET_PATH
                                                        )
                                                    val audioId = MediaPoolManager.addMedia(audioFile.absolutePath, "audio/mpeg")
                                                    if (audioId == "error") {
                                                        throw IllegalStateException("Failed to create test audio")
                                                    }
                                                    cleanupTasks.add {
                                                        MediaPoolManager.removeMedia(audioId)
                                                        if (!audioFile.delete() && audioFile.exists()) {
                                                            AppLogger.w(
                                                                FUNCTIONAL_CONFIG_LOG_TAG,
                                                                "Failed to delete temporary audio test asset",
                                                            )
                                                        }
                                                    }
                                                    val prompt =
                                                        buildString {
                                                            append(MediaLinkBuilder.audio(context, audioId))
                                                            append("\n")
                                                            append(MediaCapabilityProbe.AUDIO_PROMPT)
                                                        }
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    )
                                                        .collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                FunctionType.VIDEO_RECOGNITION -> {
                                                    val videoFile =
                                                        AssetCopyUtils.copyAssetToCache(
                                                            context,
                                                            MediaCapabilityProbe.VIDEO_ASSET_PATH
                                                        )
                                                    val videoId = MediaPoolManager.addMedia(videoFile.absolutePath, "video/mp4")
                                                    if (videoId == "error") {
                                                        throw IllegalStateException("Failed to create test video")
                                                    }
                                                    cleanupTasks.add {
                                                        MediaPoolManager.removeMedia(videoId)
                                                        if (!videoFile.delete() && videoFile.exists()) {
                                                            AppLogger.w(
                                                                FUNCTIONAL_CONFIG_LOG_TAG,
                                                                "Failed to delete temporary video test asset",
                                                            )
                                                        }
                                                    }
                                                    val prompt =
                                                        buildString {
                                                            append(MediaLinkBuilder.video(context, videoId))
                                                            append("\n")
                                                            append(MediaCapabilityProbe.VIDEO_PROMPT)
                                                        }
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    )
                                                        .collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                FunctionType.GREP -> {
                                                    val prompt =
                                                        FunctionalPrompts.grepContextSelectPrompt(
                                                            intent = functionalGrepIntent,
                                                            displayPath = functionalGrepDisplayPath,
                                                            candidatesDigest = functionalGrepCandidatesDigest,
                                                            maxResults = 1,
                                                            useEnglish = useEnglish
                                                        )
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    )
                                                        .collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                FunctionType.UI_CONTROLLER -> {
                                                    val systemPrompt = FunctionalPrompts.uiControllerPrompt(useEnglish)
                                                    val userPrompt =
                                                        functionalUiControllerPrompt
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(
                                                            PromptTurn(kind = PromptTurnKind.SYSTEM, content = systemPrompt),
                                                            PromptTurn(kind = PromptTurnKind.USER, content = userPrompt)
                                                        ),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    ).collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                FunctionType.MEMORY -> {
                                                    val existingMemoriesPrompt =
                                                        FunctionalPrompts.knowledgeGraphNoExistingMemoriesMessage(useEnglish)
                                                    val existingFoldersPrompt =
                                                        FunctionalPrompts.knowledgeGraphExistingFoldersPrompt(emptyList(), useEnglish)
                                                    val systemPrompt =
                                                        FunctionalPrompts.buildKnowledgeGraphExtractionPrompt(
                                                            duplicatesPromptPart = "",
                                                            existingMemoriesPrompt = existingMemoriesPrompt,
                                                            existingFoldersPrompt = existingFoldersPrompt,
                                                            useEnglish = useEnglish,
                                                            memoryExtractionCustomRules = ""
                                                        )
                                                    val userPrompt =
                                                        functionalMemoryPrompt
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(
                                                            PromptTurn(kind = PromptTurnKind.SYSTEM, content = systemPrompt),
                                                            PromptTurn(kind = PromptTurnKind.USER, content = userPrompt)
                                                        ),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    ).collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                FunctionType.CHAT -> {
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(PromptTurn(kind = PromptTurnKind.USER, content = "Hi")),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    )
                                                        .collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                FunctionType.ROLE_RESPONSE_PLANNER -> {
                                                    val parameters =
                                                        modelConfigManager.getModelParametersForSnapshot(configWithSelectedModel)
                                                    val prompt =
                                                        "Connection test: return {\"order\":[{\"id\":\"test\",\"speak\":true}]} only."
                                                    val buffer = StringBuilder()
                                                    service.sendMessage(
                                                        context,
                                                        listOf(PromptTurn(kind = PromptTurnKind.USER, content = prompt)),
                                                        parameters,
                                                        stream = false,
                                                        enableRetry = false
                                                    )
                                                        .collect { chunk -> buffer.append(chunk) }
                                                    buffer.toString()
                                                }
                                                }
                                                testResult =
                                                    FunctionTestDisplay.fromResponse(
                                                        context = context,
                                                        functionType = functionType,
                                                        response = result
                                                    )
                                            } finally {
                                                if (lazyService.isInitialized()) {
                                                    try {
                                                        lazyService.value.release()
                                                    } catch (releaseError: Exception) {
                                                        AppLogger.e(
                                                            FUNCTIONAL_CONFIG_LOG_TAG,
                                                            "Failed to release functional test AIService",
                                                            releaseError,
                                                        )
                                                    }
                                                }
                                            }
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (e: Exception) {
                                            AppLogger.e(
                                                FUNCTIONAL_CONFIG_LOG_TAG,
                                                "Functional model connection test failed for ${functionType.name}",
                                                e,
                                            )
                                            testResult =
                                                FunctionTestDisplay(
                                                    outcome = ModelConnectionTestOutcome.FAILED,
                                                    message =
                                                        localizedResources.getString(
                                                            R.string.test_connection_failed,
                                                            e.message ?: ""
                                                        )
                                                )
                                        } finally {
                                            isTestingConnection = false
                                            cleanupTasks.forEach { task ->
                                                try {
                                                    task()
                                                } catch (cleanupError: Exception) {
                                                    AppLogger.w(
                                                        FUNCTIONAL_CONFIG_LOG_TAG,
                                                        "Functional model test cleanup failed",
                                                        cleanupError,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 38.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = KiyoriUiShapes.control
                            ) {
                                if (isTestingConnection) {
                                    CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                            Icons.Default.Dns,
                                            contentDescription = stringResource(id = R.string.test_connection_desc),
                                            modifier = Modifier.size(15.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(id = R.string.test), style = MaterialTheme.typography.labelMedium)
                            }
                            Icon(
                                    imageVector =
                                            if (expanded) Icons.Default.KeyboardArrowUp
                                            else Icons.Default.KeyboardArrowDown,
                                    contentDescription = stringResource(id = R.string.expand_desc),
                                    tint = settingsColors.secondaryText
                            )
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(visible = mediaSupportWarningResId != null) {
                    mediaSupportWarningResId?.let { warningResId ->
                        AssistantInlineBanner(
                            message = stringResource(id = warningResId),
                            isError = true,
                            icon = Icons.Default.Warning,
                        )
                    }
                }

                // 测试结果显示
                androidx.compose.animation.AnimatedVisibility(
                    visible = testResult != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    testResult?.let { result ->
                        val color = when (result.outcome) {
                            ModelConnectionTestOutcome.PASSED -> MaterialTheme.colorScheme.primary
                            ModelConnectionTestOutcome.UNVERIFIED -> MaterialTheme.colorScheme.tertiary
                            ModelConnectionTestOutcome.FAILED -> MaterialTheme.colorScheme.error
                        }
                        val icon = when (result.outcome) {
                            ModelConnectionTestOutcome.PASSED -> Icons.Default.CheckCircle
                            ModelConnectionTestOutcome.UNVERIFIED -> Icons.Default.Info
                            ModelConnectionTestOutcome.FAILED -> Icons.Default.Warning
                        }
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = if (result.outcome == ModelConnectionTestOutcome.FAILED) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                            } else {
                                settingsColors.pageBackground
                            },
                            border = BorderStroke(0.6.dp, color.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = color,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                ExpandableStatusText(
                                    text = result.message,
                                    color = color,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { testResult = null },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.close),
                                        tint = settingsColors.secondaryText,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 配置列表
            Box(modifier = Modifier.fillMaxWidth()) {
                androidx.compose.animation.AnimatedVisibility(visible = expanded) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                                text = stringResource(id = R.string.select_config),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(bottom = 8.dp)
                        )

                        availableConfigs.forEach { config ->
                            val isSelected =
                                    config.id ==
                                            (currentConfig?.id
                                                    ?: FunctionalConfigManager.DEFAULT_CONFIG_ID)
                            val modelList = getModelList(config.modelName)
                            val hasMultipleModels = modelList.size > 1
                            val isExpanded = expandedConfigId == config.id

                            Column(modifier = Modifier.fillMaxWidth()) {
                                Surface(
                                        modifier =
                                                Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                                    if (hasMultipleModels) {
                                                        // 如果有多个模型，切换展开状态
                                                        expandedConfigId = if (isExpanded) null else config.id
                                                    } else {
                                                        // 如果只有一个模型，直接选择
                                                        val singleModelName = modelList.firstOrNull().orEmpty()
                                                        if (functionType == FunctionType.CHAT && singleModelName.contains("autoglm", ignoreCase = true)) {
                                                            showAutoGlmError()
                                                        } else {
                                                            onConfigSelected(config.id, 0)
                                                            expanded = false
                                                        }
                                                    }
                                                },
                                        shape = KiyoriUiShapes.control,
                                        color =
                                                if (isSelected) settingsColors.accent.copy(alpha = 0.10f)
                                                else settingsColors.pageBackground,
                                        border =
                                                BorderStroke(
                                                        width = if (isSelected) 1.dp else 0.6.dp,
                                                        color =
                                                                if (isSelected)
                                                                        settingsColors.accent.copy(alpha = 0.55f)
                                                                else
                                                                        settingsColors.divider
                                                )
                                ) {
                                    Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isSelected && !hasMultipleModels) {
                                            Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = stringResource(id = R.string.selected_desc),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                    text = config.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight =
                                                            if (isSelected) FontWeight.Bold
                                                            else FontWeight.Normal,
                                                    color =
                                                            if (isSelected)
                                                                    MaterialTheme.colorScheme.primary
                                                            else MaterialTheme.colorScheme.onSurface
                                            )

                                            if (hasMultipleModels) {
                                                Text(
                                                        text = stringResource(R.string.functional_config_model_count, modelList.size),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else {
                                                Text(
                                                        text = config.modelName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        
                                        if (hasMultipleModels) {
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                
                                // 如果有多个模型且已展开，显示模型列表
                                androidx.compose.animation.AnimatedVisibility(visible = hasMultipleModels && isExpanded) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 8.dp)
                                    ) {
                                        // 计算有效索引一次，避免重复计算
                                        val validIndex = getValidModelIndex(config.modelName, currentModelIndex)
                                        modelList.forEachIndexed { index, modelName ->
                                            val isModelSelected = isSelected && validIndex == index
                                            Surface(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 2.dp)
                                                    .clickable {
                                                        if (functionType == FunctionType.CHAT && modelName.contains("autoglm", ignoreCase = true)) {
                                                            showAutoGlmError()
                                                        } else {
                                                            onConfigSelected(config.id, index)
                                                            expanded = false
                                                            expandedConfigId = null
                                                        }
                                                    },
                                                shape = KiyoriUiShapes.small,
                                                color = if (isModelSelected)
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                                else
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (isModelSelected) {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = stringResource(id = R.string.selected_desc),
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                    }
                                                    Text(
                                                        text = modelName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isModelSelected) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isModelSelected)
                                                            MaterialTheme.colorScheme.primary
                                                        else
                                                            MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }

            HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(0.3f)
            )
        }
    }
}

// 获取功能类型的显示名称
@Composable
fun getFunctionDisplayName(functionType: FunctionType): String {
    return when (functionType) {
        FunctionType.CHAT -> stringResource(id = R.string.function_type_chat)
        FunctionType.SUMMARY -> stringResource(id = R.string.function_type_summary)
        FunctionType.TITLE_GENERATION -> stringResource(id = R.string.function_type_title_generation)
        FunctionType.MEMORY -> stringResource(id = R.string.function_type_memory)
        FunctionType.UI_CONTROLLER -> stringResource(id = R.string.function_type_ui_controller)
        FunctionType.TRANSLATION -> stringResource(id = R.string.function_type_translation)
        FunctionType.GREP -> stringResource(id = R.string.function_type_grep)
        FunctionType.ROLE_RESPONSE_PLANNER -> stringResource(id = R.string.function_type_role_response_planner)
        FunctionType.IMAGE_RECOGNITION -> stringResource(id = R.string.function_type_image_recognition)
        FunctionType.AUDIO_RECOGNITION -> stringResource(id = R.string.function_type_audio_recognition)
        FunctionType.VIDEO_RECOGNITION -> stringResource(id = R.string.function_type_video_recognition)
    }
}

// 获取功能类型的描述
@Composable
fun getFunctionDescription(functionType: FunctionType): String {
    return  when (functionType) {
        FunctionType.CHAT -> stringResource(id = R.string.function_desc_chat)
        FunctionType.SUMMARY -> stringResource(id = R.string.function_desc_summary)
        FunctionType.TITLE_GENERATION -> stringResource(id = R.string.function_desc_title_generation)
        FunctionType.MEMORY -> stringResource(id = R.string.function_desc_memory)
        FunctionType.UI_CONTROLLER -> stringResource(id = R.string.function_desc_ui_controller)
        FunctionType.TRANSLATION -> stringResource(id = R.string.function_desc_translation)
        FunctionType.GREP -> stringResource(id = R.string.function_desc_grep)
        FunctionType.ROLE_RESPONSE_PLANNER -> stringResource(id = R.string.function_desc_role_response_planner)
        FunctionType.IMAGE_RECOGNITION -> stringResource(id = R.string.function_desc_image_recognition)
        FunctionType.AUDIO_RECOGNITION -> stringResource(id = R.string.function_desc_audio_recognition)
        FunctionType.VIDEO_RECOGNITION -> stringResource(id = R.string.function_desc_video_recognition)
    }
}

private fun functionTypeVisualMeta(functionType: FunctionType): Pair<ImageVector, KiyoriSemanticTone> =
    when (functionType) {
        FunctionType.CHAT -> Icons.AutoMirrored.Filled.Chat to KiyoriSemanticTone.BLUE
        FunctionType.SUMMARY -> Icons.Default.Summarize to KiyoriSemanticTone.CYAN
        FunctionType.TITLE_GENERATION -> Icons.Default.Title to KiyoriSemanticTone.PURPLE
        FunctionType.MEMORY -> Icons.Default.Psychology to KiyoriSemanticTone.PURPLE
        FunctionType.UI_CONTROLLER -> Icons.Default.TouchApp to KiyoriSemanticTone.BLUE
        FunctionType.TRANSLATION -> Icons.Default.Translate to KiyoriSemanticTone.GREEN
        FunctionType.GREP -> Icons.Default.Search to KiyoriSemanticTone.CYAN
        FunctionType.ROLE_RESPONSE_PLANNER -> Icons.Outlined.AutoAwesome to KiyoriSemanticTone.ORANGE
        FunctionType.IMAGE_RECOGNITION -> Icons.Default.Image to KiyoriSemanticTone.PINK
        FunctionType.AUDIO_RECOGNITION -> Icons.Default.GraphicEq to KiyoriSemanticTone.ORANGE
        FunctionType.VIDEO_RECOGNITION -> Icons.Default.Videocam to KiyoriSemanticTone.RED
    }

private data class FunctionTestDisplay(
    val outcome: ModelConnectionTestOutcome,
    val message: String
) {
    companion object {
        fun fromResponse(
            context: android.content.Context,
            functionType: FunctionType,
            response: String
        ): FunctionTestDisplay {
            val understoodRes =
                when (functionType) {
                    FunctionType.IMAGE_RECOGNITION -> R.string.test_media_image_understood
                    FunctionType.AUDIO_RECOGNITION -> R.string.test_media_audio_understood
                    FunctionType.VIDEO_RECOGNITION -> R.string.test_media_video_understood
                    else -> null
                }
            val unverifiedRes =
                when (functionType) {
                    FunctionType.IMAGE_RECOGNITION -> R.string.test_media_image_unverified
                    FunctionType.AUDIO_RECOGNITION -> R.string.test_media_audio_unverified
                    FunctionType.VIDEO_RECOGNITION -> R.string.test_media_video_unverified
                    else -> null
                }
            if (understoodRes == null || unverifiedRes == null) {
                return FunctionTestDisplay(
                    outcome = ModelConnectionTestOutcome.PASSED,
                    message =
                        response.ifBlank {
                            context.getString(R.string.test_connection_success)
                        }
                )
            }
            val matched =
                when (functionType) {
                    FunctionType.IMAGE_RECOGNITION -> MediaCapabilityProbe.matchesImage(response)
                    FunctionType.AUDIO_RECOGNITION -> MediaCapabilityProbe.matchesAudio(response)
                    FunctionType.VIDEO_RECOGNITION -> MediaCapabilityProbe.matchesVideo(response)
                    else -> false
                }
            return if (matched) {
                FunctionTestDisplay(
                    outcome = ModelConnectionTestOutcome.PASSED,
                    message = context.getString(understoodRes)
                )
            } else {
                FunctionTestDisplay(
                    outcome = ModelConnectionTestOutcome.UNVERIFIED,
                    message = context.getString(unverifiedRes)
                )
            }
        }
    }
}
