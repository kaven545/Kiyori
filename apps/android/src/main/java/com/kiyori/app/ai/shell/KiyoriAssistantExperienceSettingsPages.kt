package com.kiyori.app.ai.shell

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.assistant.components.AvatarConfigSection
import com.kiyori.feature.assistant.components.AvatarPreviewSection
import com.kiyori.feature.assistant.components.VoiceAutoAttachGrid
import com.kiyori.feature.assistant.viewmodel.AssistantConfigViewModel
import com.kiyori.feature.settings.components.AssistantHeading
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.feature.settings.components.AssistantStatusPill
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.api.speech.PersonalWakeEnrollment
import com.kiyori.runtime.avatar.impl.factory.AvatarControllerFactoryImpl
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal val KIYORI_AVATAR_SETTINGS_PAGE_TITLE_RES = R.string.kiyori_avatar_settings_title
internal val KIYORI_VOICE_WAKEUP_SETTINGS_PAGE_TITLE_RES =
    R.string.kiyori_voice_wakeup_settings_title

@Composable
internal fun KiyoriAvatarSettingsPage(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val viewModel: AssistantConfigViewModel =
        viewModel(factory = AssistantConfigViewModel.Factory(context))
    val uiState by viewModel.uiState.collectAsState()
    val avatarControllerFactory = remember { AvatarControllerFactoryImpl() }
    val avatarController =
        uiState.currentAvatarModel?.let { model ->
            // createController 是 @Composable 且各实现内部以 remember(model) 复用控制器；
            // 以模型作为 key 明确归属，避免重组时错误复用其它模型的渲染资源。
            key(model) { avatarControllerFactory.createController(model) }
        }
    val snackbarHostState = remember { SnackbarHostState() }
    val operationSuccessMessage = stringResource(R.string.operation_success)
    val errorOccurredMessage = stringResource(R.string.error_occurred_simple)
    var isPreviewCollapsed by rememberSaveable { mutableStateOf(false) }

    val zipFileLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let(viewModel::importAvatarFromZip)
            }
        }

    val openAvatarPicker = {
        zipFileLauncher.launch(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(
                    Intent.EXTRA_MIME_TYPES,
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "model/vnd.autodesk.fbx",
                        "model/fbx",
                        "application/fbx",
                        "model/gltf-binary",
                        "model/gltf+json",
                        "video/mp4",
                        "application/octet-stream",
                    ),
                )
            },
        )
    }

    LaunchedEffect(uiState.operationSuccess, uiState.errorMessage) {
        when {
            uiState.operationSuccess -> {
                snackbarHostState.showSnackbar(operationSuccessMessage)
                viewModel.clearOperationSuccess()
            }
            uiState.errorMessage != null -> {
                snackbarHostState.showSnackbar(
                    uiState.errorMessage ?: errorOccurredMessage,
                )
                viewModel.clearErrorMessage()
            }
        }
    }

    Box(modifier = modifier) {
        KiyoriCollapsingSettingsPage(
            title = stringResource(KIYORI_AVATAR_SETTINGS_PAGE_TITLE_RES),
            onBack = navigation.onClick,
            snackbarHostState = snackbarHostState,
            modifier = Modifier.fillMaxWidth(),
        ) {
            item(key = "avatar_preview") {
                val settingsColors = LocalKiyoriSettingsColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    color = settingsColors.cardBackground,
                    border = BorderStroke(0.6.dp, settingsColors.divider),
                    shape = KiyoriUiShapes.card,
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AssistantHeading(
                                title = stringResource(R.string.assistant_ws_preview),
                                detail = uiState.currentAvatarConfig?.name,
                                modifier = Modifier.weight(1f),
                                emphasized = true,
                            )
                            TextButton(onClick = { isPreviewCollapsed = !isPreviewCollapsed }) {
                                Icon(
                                    imageVector = if (isPreviewCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    stringResource(
                                        if (isPreviewCollapsed) R.string.model_config_expand
                                        else R.string.model_config_collapse
                                    )
                                )
                            }
                        }
                        AnimatedVisibility(visible = !isPreviewCollapsed) {
                            AvatarPreviewSection(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).aspectRatio(1.55f),
                                uiState = uiState,
                                avatarController = avatarController,
                                onPreviewError = viewModel::updateErrorMessage,
                            )
                        }
                    }
                }
            }
            item(key = "avatar_configuration") {
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.avatar_config),
                    description = stringResource(R.string.kiyori_avatar_configuration_desc),
                ) {
                    AvatarConfigSection(
                        viewModel = viewModel,
                        uiState = uiState,
                        avatarController = avatarController,
                        onImportClick = openAvatarPicker,
                    )
                }
            }
        }

        if (uiState.isLoading || uiState.isImporting) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                        .zIndex(2f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        text =
                            if (uiState.isImporting) {
                                stringResource(R.string.importing_model)
                            } else {
                                stringResource(R.string.processing)
                            },
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriVoiceWakeupSettingsPage(
    onOpenTtsSettings: () -> Unit = {},
    onOpenSttSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val wakePrefs = remember { WakeWordPreferences(context.applicationContext) }
    val modelConfigManager = remember(context) { ModelConfigManager(context.applicationContext) }
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val wakeListeningEnabled by
        wakePrefs.alwaysListeningEnabledFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_ALWAYS_LISTENING_ENABLED,
        )
    val wakePhrase by
        wakePrefs.wakePhraseFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_WAKE_PHRASE,
        )
    val wakePhraseRegexEnabled by
        wakePrefs.wakePhraseRegexEnabledFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_WAKE_PHRASE_REGEX_ENABLED,
        )
    val wakeRecognitionMode by
        wakePrefs.wakeRecognitionModeFlow.collectAsState(
            initial = WakeWordPreferences.WakeRecognitionMode.STT,
        )
    val personalWakeTemplates by
        wakePrefs.personalWakeTemplatesFlow.collectAsState(initial = emptyList())
    val inactivityTimeoutSeconds by
        wakePrefs.voiceCallInactivityTimeoutSecondsFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_VOICE_CALL_INACTIVITY_TIMEOUT_SECONDS,
        )
    val wakeGreetingEnabled by
        wakePrefs.wakeGreetingEnabledFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_WAKE_GREETING_ENABLED,
        )
    val wakeGreetingText by
        wakePrefs.wakeGreetingTextFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_WAKE_GREETING_TEXT,
        )
    val wakeCreateNewChatOnWakeEnabled by
        wakePrefs.wakeCreateNewChatOnWakeEnabledFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_WAKE_CREATE_NEW_CHAT_ON_WAKE_ENABLED,
        )
    val autoNewChatGroup by
        wakePrefs.autoNewChatGroupFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_AUTO_NEW_CHAT_GROUP,
        )
    val voiceAutoAttachEnabled by
        wakePrefs.voiceAutoAttachEnabledFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_VOICE_AUTO_ATTACH_ENABLED,
        )
    val voiceAutoAttachItems by
        wakePrefs.voiceAutoAttachItemsFlow.collectAsState(
            initial = WakeWordPreferences.getDefaultVoiceAutoAttachItems(context),
        )
    val voiceModelOverrideEnabled by
        wakePrefs.voiceModelOverrideEnabledFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_VOICE_MODEL_OVERRIDE_ENABLED,
        )
    val voiceModelConfigId by wakePrefs.voiceModelConfigIdFlow.collectAsState(initial = "")
    val voiceModelIndex by wakePrefs.voiceModelIndexFlow.collectAsState(initial = 0)
    val voiceThinkingPolicy by
        wakePrefs.voiceThinkingPolicyFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_VOICE_THINKING_POLICY,
        )
    val voiceThinkingQualityLevel by
        wakePrefs.voiceThinkingQualityLevelFlow.collectAsState(
            initial = WakeWordPreferences.DEFAULT_VOICE_THINKING_QUALITY_LEVEL,
        )
    val modelConfigIds by modelConfigManager.configListFlow.collectAsState(initial = emptyList())
    var availableVoiceModels by remember { mutableStateOf<List<Triple<String, Int, String>>>(emptyList()) }
    LaunchedEffect(modelConfigIds) {
        availableVoiceModels = modelConfigIds.flatMap { cfgId ->
            runCatching {
                val cfg = modelConfigManager.getModelConfigFlow(cfgId).first()
                val models = cfg.modelName.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (models.isEmpty()) {
                    listOf(Triple(cfgId, 0, cfg.name.ifBlank { cfgId }))
                } else {
                    models.mapIndexed { idx, modelName ->
                        val label = if (models.size > 1) "${cfg.name} · $modelName" else "${cfg.name} ($modelName)"
                        Triple(cfgId, idx, label)
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
    val voiceWakeupUpdateFailedMessage = stringResource(R.string.voice_wakeup_update_failed)
    val microphonePermissionDeniedMessage = stringResource(R.string.microphone_permission_denied_toast)

    var wakeSection by rememberSaveable { mutableIntStateOf(0) }
    var wakePhraseInput by rememberSaveable { mutableStateOf("") }
    var inactivityTimeoutInput by rememberSaveable { mutableStateOf("") }
    var wakeGreetingTextInput by rememberSaveable { mutableStateOf("") }
    var autoNewChatGroupInput by rememberSaveable { mutableStateOf("") }
    var wakePhraseDirty by rememberSaveable { mutableStateOf(false) }
    var inactivityTimeoutDirty by rememberSaveable { mutableStateOf(false) }
    var wakeGreetingTextDirty by rememberSaveable { mutableStateOf(false) }
    var autoNewChatGroupDirty by rememberSaveable { mutableStateOf(false) }
    var wakePhraseRegexCheckRequested by rememberSaveable { mutableStateOf(false) }
    var activeSelectionSheet by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var activeSelectionSearchable by remember { mutableStateOf(false) }
    var personalWakeConfigDialogVisible by rememberSaveable { mutableStateOf(false) }
    var clearPersonalWakeConfirmVisible by rememberSaveable { mutableStateOf(false) }

    fun updateWakeSetting(
        operationName: String,
        onSuccess: () -> Unit = {},
        action: suspend () -> Unit,
    ) {
        coroutineScope.launch {
            try {
                action()
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.e(
                    "KiyoriVoiceWakeupSettings",
                    "$operationName failed",
                    error,
                )
                snackbarHostState.showSnackbar(
                    voiceWakeupUpdateFailedMessage,
                )
            }
        }
    }

    LaunchedEffect(wakePrefs) {
        try {
            wakePrefs.migrateWakePhraseIfNeeded()
            wakePrefs.migrateVoiceAutoAttachItemsIfNeeded()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e(
                "KiyoriVoiceWakeupSettings",
                "Voice auto-attachment migration failed",
                error,
            )
            snackbarHostState.showSnackbar(
                voiceWakeupUpdateFailedMessage,
            )
        }
    }

    // 本地草稿只在用户未编辑时跟随持久值回流；清空输入不再因 Flow 回流而被强制回填。
    LaunchedEffect(wakePhrase) {
        when {
            wakePhrase == wakePhraseInput -> wakePhraseDirty = false
            !wakePhraseDirty -> wakePhraseInput = wakePhrase
        }
    }
    LaunchedEffect(inactivityTimeoutSeconds) {
        val persisted = inactivityTimeoutSeconds.toString()
        when {
            persisted == inactivityTimeoutInput -> inactivityTimeoutDirty = false
            !inactivityTimeoutDirty -> inactivityTimeoutInput = persisted
        }
    }
    LaunchedEffect(wakeGreetingText) {
        when {
            wakeGreetingText == wakeGreetingTextInput -> wakeGreetingTextDirty = false
            !wakeGreetingTextDirty -> wakeGreetingTextInput = wakeGreetingText
        }
    }
    LaunchedEffect(autoNewChatGroup) {
        when {
            autoNewChatGroup == autoNewChatGroupInput -> autoNewChatGroupDirty = false
            !autoNewChatGroupDirty -> autoNewChatGroupInput = autoNewChatGroup
        }
    }
    val wakePhraseRegexInvalid =
        (wakePhraseRegexEnabled || wakePhraseRegexCheckRequested) &&
            !isValidWakePhraseRegex(wakePhraseInput)

    val requestMicPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            if (isGranted) {
                updateWakeSetting("Enable background wake listening") {
                    wakePrefs.saveAlwaysListeningEnabled(true)
                }
            } else {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        microphonePermissionDeniedMessage,
                    )
                }
            }
        }

    Box(modifier = modifier) {
        KiyoriCollapsingSettingsPage(
            title = stringResource(KIYORI_VOICE_WAKEUP_SETTINGS_PAGE_TITLE_RES),
            onBack = navigation.onClick,
            snackbarHostState = snackbarHostState,
            modifier = Modifier.fillMaxWidth(),
        ) {
            item(key = "wake_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                            KiyoriSettingsRow(
                                title = stringResource(R.string.voice_wakeup_always_listen_title),
                                description = stringResource(R.string.voice_wakeup_always_listen_desc),
                                kind = KiyoriSettingsRowKind.TOGGLE,
                                icon = Icons.Default.Mic,
                                iconTone = KiyoriSemanticTone.BLUE,
                                checked = wakeListeningEnabled,
                                onClick = {
                                    if (!wakeListeningEnabled) {
                                        val granted =
                                            ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.RECORD_AUDIO,
                                            ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            updateWakeSetting("Enable background wake listening") {
                                                wakePrefs.saveAlwaysListeningEnabled(true)
                                            }
                                        } else {
                                            requestMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    } else {
                                        updateWakeSetting("Disable background wake listening") {
                                            wakePrefs.saveAlwaysListeningEnabled(false)
                                        }
                                    }
                                },
                            )
                        }
                    }
                    AssistantSections(
                        titles = listOf(
                            stringResource(R.string.assistant_ws_wake),
                            stringResource(R.string.assistant_ws_thinking),
                            stringResource(R.string.assistant_ws_response),
                            stringResource(R.string.assistant_ws_attachments),
                        ),
                        selected = wakeSection,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    ) { wakeSection = it }
                }
            }
            if (wakeSection == 0) item(key = "wake_recognition") {
                val sttModeLabel = stringResource(R.string.voice_wakeup_mode_stt)
                val personalModeLabel = stringResource(R.string.voice_wakeup_mode_personal)
                val modeTitle = stringResource(R.string.voice_wakeup_mode_label)
                val currentModeLabel =
                    when (wakeRecognitionMode) {
                        WakeWordPreferences.WakeRecognitionMode.STT -> sttModeLabel
                        WakeWordPreferences.WakeRecognitionMode.PERSONAL_TEMPLATE -> personalModeLabel
                    }
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.kiyori_voice_wakeup_recognition_title),
                    description =
                        stringResource(R.string.kiyori_voice_wakeup_recognition_desc),
                ) {
                    KiyoriSettingsRow(
                        title = modeTitle,
                        description = stringResource(R.string.assistant_ws_wake_methods),
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Tune,
                        iconTone = KiyoriSemanticTone.CYAN,
                        value = currentModeLabel,
                        onClick = {
                            activeSelectionSearchable = false
                            activeSelectionSheet = KiyoriSettingsSelection(
                                title = modeTitle,
                                currentValue = currentModeLabel,
                                options = listOf(
                                    KiyoriSettingsSelectionOption(
                                        label = sttModeLabel,
                                        description = "按唤醒词文字触发，默认「开始对话」",
                                        selected = wakeRecognitionMode == WakeWordPreferences.WakeRecognitionMode.STT,
                                        onSelect = {
                                            updateWakeSetting("Select STT wake recognition") {
                                                wakePrefs.saveWakeRecognitionMode(WakeWordPreferences.WakeRecognitionMode.STT)
                                            }
                                        },
                                    ),
                                    KiyoriSettingsSelectionOption(
                                        label = personalModeLabel,
                                        description = "使用本地录制的个人声纹模板唤醒",
                                        selected = wakeRecognitionMode == WakeWordPreferences.WakeRecognitionMode.PERSONAL_TEMPLATE,
                                        onSelect = {
                                            updateWakeSetting("Select personal wake recognition") {
                                                wakePrefs.saveWakeRecognitionMode(WakeWordPreferences.WakeRecognitionMode.PERSONAL_TEMPLATE)
                                            }
                                        },
                                    ),
                                ),
                            )
                        },
                    )
                    if (wakeRecognitionMode == WakeWordPreferences.WakeRecognitionMode.STT) {
                        KiyoriOutlinedTextField(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP.dp,
                                        vertical = 8.dp,
                                    ),
                            value = wakePhraseInput,
                            onValueChange = { newValue ->
                                wakePhraseInput = newValue
                                wakePhraseDirty = true
                                // 正则模式下先保留可编辑草稿，语法合法后再落盘，避免半截表达式破坏匹配。
                                if (!wakePhraseRegexEnabled || isValidWakePhraseRegex(newValue)) {
                                    updateWakeSetting("Update wake phrase") {
                                        wakePrefs.saveWakePhrase(newValue)
                                    }
                                }
                            },
                            singleLine = true,
                            label = { Text(stringResource(R.string.voice_wakeup_phrase_label)) },
                            placeholder = {
                                Text(stringResource(R.string.voice_wakeup_phrase_supporting))
                            },
                            isError = wakePhraseRegexInvalid,
                            supportingText = if (wakePhraseRegexInvalid) {
                                { Text(stringResource(R.string.voice_wakeup_regex_invalid)) }
                            } else null,
                            colors =
                                kiyoriSettingsOutlinedTextFieldColors(),
                        )
                        KiyoriSettingsRow(
                            title = stringResource(R.string.voice_wakeup_regex_title),
                            description = stringResource(R.string.voice_wakeup_regex_desc),
                            kind = KiyoriSettingsRowKind.TOGGLE,
                            icon = Icons.Outlined.Tune,
                            iconTone = KiyoriSemanticTone.GREEN,
                            checked = wakePhraseRegexEnabled,
                            onClick = {
                                val enabling = !wakePhraseRegexEnabled
                                if (enabling && !isValidWakePhraseRegex(wakePhraseInput)) {
                                    wakePhraseRegexCheckRequested = true
                                } else {
                                    wakePhraseRegexCheckRequested = false
                                    updateWakeSetting("Update wake phrase regex mode") {
                                        if (wakePhraseInput != wakePhrase) {
                                            wakePrefs.saveWakePhrase(wakePhraseInput)
                                        }
                                        wakePrefs.saveWakePhraseRegexEnabled(enabling)
                                    }
                                }
                            },
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            AssistantStatusPill(
                                text = stringResource(R.string.assistant_ws_samples, personalWakeTemplates.size),
                                tone = if (personalWakeTemplates.size >= 3) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.ORANGE,
                                showDot = personalWakeTemplates.isNotEmpty(),
                            )
                        }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal =
                                            KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP.dp,
                                        vertical = 8.dp,
                                    ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                modifier = Modifier.weight(1f),
                                shape = KiyoriUiShapes.control,
                                onClick = { personalWakeConfigDialogVisible = true },
                            ) {
                                Text(stringResource(R.string.voice_wakeup_personal_configure))
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                shape = KiyoriUiShapes.control,
                                enabled = personalWakeTemplates.isNotEmpty(),
                                onClick = { clearPersonalWakeConfirmVisible = true },
                            ) {
                                Text(stringResource(R.string.voice_wakeup_personal_clear))
                            }
                        }
                        if (personalWakeTemplates.isEmpty()) {
                            Text(
                                text = stringResource(R.string.voice_wakeup_personal_no_templates),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier =
                                    Modifier.padding(
                                        start = 18.dp,
                                        end = 18.dp,
                                        bottom = 8.dp,
                                    ),
                            )
                        }
                    }
                }
            }

            if (wakeSection == 1) item(key = "voice_model_and_thinking") {
                val followChat = stringResource(R.string.assistant_ws_voice_follow)
                val selectedModelLabel = remember(availableVoiceModels, voiceModelConfigId, voiceModelIndex, followChat) {
                    availableVoiceModels.firstOrNull {
                        it.first == voiceModelConfigId && it.second == voiceModelIndex
                    }?.third ?: availableVoiceModels.firstOrNull { it.first == voiceModelConfigId }?.third
                        ?: followChat
                }
                val thinkingPolicyLabel = when (voiceThinkingPolicy) {
                    WakeWordPreferences.VoiceThinkingPolicy.FORCE_OFF -> stringResource(R.string.assistant_ws_no_thinking)
                    WakeWordPreferences.VoiceThinkingPolicy.FOLLOW_CHAT -> stringResource(R.string.assistant_ws_voice_follow)
                    WakeWordPreferences.VoiceThinkingPolicy.FORCE_ON -> stringResource(R.string.assistant_ws_thinking_level, voiceThinkingQualityLevel)
                }
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.assistant_ws_thinking),
                    description = stringResource(R.string.assistant_ws_voice_only),
                ) {
                    KiyoriSettingsRow(
                        title = stringResource(R.string.assistant_ws_voice_override),
                        description = stringResource(R.string.assistant_ws_voice_override_hint),
                        kind = KiyoriSettingsRowKind.TOGGLE,
                        icon = Icons.Outlined.Memory,
                        iconTone = KiyoriSemanticTone.BLUE,
                        checked = voiceModelOverrideEnabled,
                        onClick = {
                            val nextEnabled = !voiceModelOverrideEnabled
                            val targetConfig = voiceModelConfigId.ifBlank { availableVoiceModels.firstOrNull()?.first.orEmpty() }
                            val targetIndex = if (voiceModelConfigId.isBlank()) availableVoiceModels.firstOrNull()?.second ?: 0 else voiceModelIndex
                            updateWakeSetting("Toggle voice model override") {
                                wakePrefs.saveVoiceModelOverride(nextEnabled, targetConfig, targetIndex)
                            }
                        },
                    )
                    if (voiceModelOverrideEnabled) {
                        KiyoriSettingsDivider()
                        KiyoriSettingsRow(
                            title = "语音专属模型",
                            description = "选择响应更快的轻量或对话专用模型",
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            icon = Icons.Outlined.AutoAwesome,
                            iconTone = KiyoriSemanticTone.CYAN,
                            value = selectedModelLabel,
                            enabled = availableVoiceModels.isNotEmpty(),
                            onClick = {
                                activeSelectionSearchable = availableVoiceModels.size > 6
                                activeSelectionSheet = KiyoriSettingsSelection(
                                    title = "选择语音专属模型",
                                    currentValue = selectedModelLabel,
                                    options = availableVoiceModels.map { (cfgId, idx, label) ->
                                        KiyoriSettingsSelectionOption(
                                            label = label,
                                            selected = cfgId == voiceModelConfigId && idx == voiceModelIndex,
                                            onSelect = {
                                                updateWakeSetting("Select voice model") {
                                                    wakePrefs.saveVoiceModelOverride(true, cfgId, idx)
                                                }
                                            },
                                        )
                                    },
                                )
                            },
                        )
                    }
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "语音思考策略",
                        description = "独立控制语音对话是否启用模型深度思考",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Psychology,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        value = thinkingPolicyLabel,
                        onClick = {
                            activeSelectionSearchable = false
                            activeSelectionSheet = KiyoriSettingsSelection(
                                title = "语音思考策略",
                                currentValue = thinkingPolicyLabel,
                                options = listOf(
                                    KiyoriSettingsSelectionOption(
                                        label = "关闭思考（低延迟推荐）",
                                        description = "强制关闭深度思考，显著缩短首句开口等待时间",
                                        selected = voiceThinkingPolicy == WakeWordPreferences.VoiceThinkingPolicy.FORCE_OFF,
                                        onSelect = {
                                            updateWakeSetting("Set voice thinking force off") {
                                                wakePrefs.saveVoiceThinkingPolicy(WakeWordPreferences.VoiceThinkingPolicy.FORCE_OFF)
                                            }
                                        },
                                    ),
                                    KiyoriSettingsSelectionOption(
                                        label = "跟随主对话",
                                        description = "沿用主聊天页当前的思考开关与思考强度",
                                        selected = voiceThinkingPolicy == WakeWordPreferences.VoiceThinkingPolicy.FOLLOW_CHAT,
                                        onSelect = {
                                            updateWakeSetting("Set voice thinking follow chat") {
                                                wakePrefs.saveVoiceThinkingPolicy(WakeWordPreferences.VoiceThinkingPolicy.FOLLOW_CHAT)
                                            }
                                        },
                                    ),
                                    KiyoriSettingsSelectionOption(
                                        label = "强制开启思考",
                                        description = "始终开启思考，并按下方独立思考强度档位执行",
                                        selected = voiceThinkingPolicy == WakeWordPreferences.VoiceThinkingPolicy.FORCE_ON,
                                        onSelect = {
                                            updateWakeSetting("Set voice thinking force on") {
                                                wakePrefs.saveVoiceThinkingPolicy(WakeWordPreferences.VoiceThinkingPolicy.FORCE_ON)
                                            }
                                        },
                                    ),
                                ),
                            )
                        },
                    )
                    if (voiceThinkingPolicy == WakeWordPreferences.VoiceThinkingPolicy.FORCE_ON) {
                        KiyoriSettingsDivider()
                        val qualityHint = when (voiceThinkingQualityLevel) {
                            1 -> "1 级 · 极速轻思考"
                            2 -> "2 级 · 平衡响应"
                            3 -> "3 级 · 标准推理"
                            4 -> "4 级 · 较深推理"
                            else -> "5 级 · 深度思考（首音较慢）"
                        }
                        KiyoriSettingsSliderRow(
                            title = "语音思考强度等级",
                            description = "仅在「强制开启思考」时生效，等级越低语音响应越快",
                            value = voiceThinkingQualityLevel.toFloat(),
                            valueRange = 1f..5f,
                            steps = 3,
                            valueLabel = qualityHint,
                            defaultValue = WakeWordPreferences.DEFAULT_VOICE_THINKING_QUALITY_LEVEL.toFloat(),
                            onValueChange = { raw ->
                                val level = raw.roundToInt().coerceIn(1, 5)
                                if (level != voiceThinkingQualityLevel) {
                                    updateWakeSetting("Set voice thinking quality level") {
                                        wakePrefs.saveVoiceThinkingQualityLevel(level)
                                    }
                                }
                            },
                            onValueChangeFinished = { committed ->
                                val level = committed.roundToInt().coerceIn(1, 5)
                                updateWakeSetting("Commit voice thinking quality level") {
                                    wakePrefs.saveVoiceThinkingQualityLevel(level)
                                }
                            },
                            onReset = {
                                updateWakeSetting("Reset voice thinking quality level") {
                                    wakePrefs.saveVoiceThinkingQualityLevel(WakeWordPreferences.DEFAULT_VOICE_THINKING_QUALITY_LEVEL)
                                }
                            },
                        )
                    }
                }
            }

            if (wakeSection == 2) item(key = "wake_response") {
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.kiyori_voice_wakeup_response_title),
                    description = stringResource(R.string.kiyori_voice_wakeup_response_desc),
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(15, 20, 45, 0).forEach { sec ->
                            val label = if (sec == 0) stringResource(R.string.assistant_ws_never)
                                else stringResource(R.string.assistant_ws_seconds, sec)
                            FilterChip(
                                selected = inactivityTimeoutSeconds == sec,
                                onClick = {
                                    inactivityTimeoutInput = sec.toString()
                                    inactivityTimeoutDirty = false
                                    updateWakeSetting("Select inactivity timeout preset") {
                                        wakePrefs.saveVoiceCallInactivityTimeoutSeconds(sec)
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    KiyoriOutlinedTextField(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP.dp,
                                    vertical = 8.dp,
                                ),
                        value = inactivityTimeoutInput,
                        onValueChange = { newValue ->
                            inactivityTimeoutDirty = true
                            val filtered = newValue.filter(Char::isDigit)
                            val parsed = filtered.toIntOrNull()
                            if (parsed == null) {
                                inactivityTimeoutInput = filtered
                            } else {
                                // 允许设为 0（永不自动退出），默认 20 秒，仅在等待开口时计时。
                                val bounded = parsed.coerceIn(0, 600)
                                inactivityTimeoutInput = bounded.toString()
                                updateWakeSetting("Update voice inactivity timeout") {
                                    wakePrefs.saveVoiceCallInactivityTimeoutSeconds(
                                        bounded,
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        label = {
                            Text(stringResource(R.string.voice_wakeup_inactivity_timeout_label))
                        },
                        placeholder = {
                            Text("0 表示永不自动退出，默认 20 秒")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors =
                            kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    KiyoriSettingsRow(
                        title = stringResource(R.string.voice_wakeup_greeting_title),
                        description = stringResource(R.string.voice_wakeup_greeting_desc),
                        kind = KiyoriSettingsRowKind.TOGGLE,
                        icon = Icons.Default.RecordVoiceOver,
                        iconTone = KiyoriSemanticTone.CYAN,
                        checked = wakeGreetingEnabled,
                        onClick = {
                            updateWakeSetting("Update wake greeting") {
                                wakePrefs.saveWakeGreetingEnabled(!wakeGreetingEnabled)
                            }
                        },
                    )
                    KiyoriOutlinedTextField(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP.dp,
                                    vertical = 8.dp,
                                ),
                        value = wakeGreetingTextInput,
                        onValueChange = { newValue ->
                            wakeGreetingTextInput = newValue
                            wakeGreetingTextDirty = true
                            updateWakeSetting("Update wake greeting text") {
                                wakePrefs.saveWakeGreetingText(newValue)
                            }
                        },
                        enabled = wakeGreetingEnabled,
                        singleLine = true,
                        label = { Text(stringResource(R.string.voice_wakeup_greeting_text_label)) },
                        placeholder = {
                            Text(stringResource(R.string.voice_wakeup_greeting_text_supporting))
                        },
                        colors =
                            kiyoriSettingsOutlinedTextFieldColors(),
                    )
                    KiyoriSettingsRow(
                        title = stringResource(R.string.voice_wakeup_create_new_chat_title),
                        description = stringResource(R.string.voice_wakeup_create_new_chat_desc),
                        kind = KiyoriSettingsRowKind.TOGGLE,
                        icon = Icons.Outlined.Tune,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        checked = wakeCreateNewChatOnWakeEnabled,
                        onClick = {
                            updateWakeSetting("Update wake chat creation") {
                                wakePrefs.saveWakeCreateNewChatOnWakeEnabled(
                                    !wakeCreateNewChatOnWakeEnabled,
                                )
                            }
                        },
                    )
                    KiyoriOutlinedTextField(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = KIYORI_SETTINGS_FIELD_HORIZONTAL_PADDING_DP.dp,
                                    vertical = 8.dp,
                                ),
                        value = autoNewChatGroupInput,
                        onValueChange = { newValue ->
                            autoNewChatGroupInput = newValue
                            autoNewChatGroupDirty = true
                            updateWakeSetting("Update wake chat group") {
                                wakePrefs.saveAutoNewChatGroup(newValue)
                            }
                        },
                        enabled = wakeCreateNewChatOnWakeEnabled,
                        singleLine = true,
                        label = {
                            Text(stringResource(R.string.voice_wakeup_auto_new_chat_group_label))
                        },
                        placeholder = {
                            Text(
                                stringResource(
                                    R.string.voice_wakeup_auto_new_chat_group_supporting,
                                    WakeWordPreferences.DEFAULT_AUTO_NEW_CHAT_GROUP,
                                ),
                            )
                        },
                        colors =
                            kiyoriSettingsOutlinedTextFieldColors(),
                    )
                }
            }

            if (wakeSection == 3) item(key = "wake_attachments") {
                KiyoriSettingsGroupSection(
                    title = stringResource(R.string.kiyori_voice_wakeup_attachments_title),
                    description =
                        stringResource(R.string.kiyori_voice_wakeup_attachments_desc),
                ) {
                    KiyoriSettingsRow(
                        title = stringResource(R.string.voice_keyword_attachments_enabled_title),
                        description = stringResource(R.string.voice_keyword_attachments_enabled_desc),
                        kind = KiyoriSettingsRowKind.TOGGLE,
                        icon = Icons.Default.RecordVoiceOver,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        checked = voiceAutoAttachEnabled,
                        onClick = {
                            updateWakeSetting("Update voice auto-attachments") {
                                wakePrefs.saveVoiceAutoAttachEnabled(!voiceAutoAttachEnabled)
                            }
                        },
                    )
                    if (voiceAutoAttachEnabled) {
                        VoiceAutoAttachGrid(
                            items = voiceAutoAttachItems,
                            onItemsChange = { newItems ->
                                updateWakeSetting("Update voice auto-attachment items") {
                                    wakePrefs.saveVoiceAutoAttachItems(newItems)
                                }
                            },
                        )
                    }
                }
            }

            item(key = "voice_services_links") {
                KiyoriHubSettingsSection(
                    title = "语音服务",
                    footer = "文本转语音与语音识别引擎在系统工具箱中统一配置，此处提供直达入口。",
                ) {
                    KiyoriHubSettingsRow(
                        title = stringResource(R.string.tool_tts),
                        subtitle = "配置语音播报引擎、音色与语速",
                        icon = Icons.Default.RecordVoiceOver,
                        tinted = false,
                        onClick = onOpenTtsSettings,
                    )
                    KiyoriHubRowDivider(hasLeadingIcon = true)
                    KiyoriHubSettingsRow(
                        title = stringResource(R.string.tool_speech_recognition),
                        subtitle = "配置语音转文字引擎与识别语言",
                        icon = Icons.Default.Mic,
                        tinted = false,
                        onClick = onOpenSttSettings,
                    )
                }
            }
        }

        activeSelectionSheet?.let { selection ->
            KiyoriSettingsSelectionSheet(
                selection = selection,
                searchable = activeSelectionSearchable,
                onDismiss = { activeSelectionSheet = null },
                onSelect = { option ->
                    activeSelectionSheet = null
                    option.onSelect()
                },
            )
        }

        if (personalWakeConfigDialogVisible) {
            PersonalWakeConfigDialog(
                context = context,
                onDismiss = { personalWakeConfigDialogVisible = false },
                onSave = { templates ->
                    updateWakeSetting(
                        operationName = "Save personal wake templates",
                        onSuccess = { personalWakeConfigDialogVisible = false },
                    ) {
                        wakePrefs.savePersonalWakeTemplates(templates)
                    }
                },
            )
        }

        if (clearPersonalWakeConfirmVisible) {
            KiyoriAlertDialog(
                onDismissRequest = { clearPersonalWakeConfirmVisible = false },
                title = {
                    Text(stringResource(R.string.voice_wakeup_personal_clear_confirm_title))
                },
                text = {
                    Text(stringResource(R.string.voice_wakeup_personal_clear_confirm_message))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            updateWakeSetting(
                                operationName = "Clear personal wake templates",
                                onSuccess = { clearPersonalWakeConfirmVisible = false },
                            ) {
                                wakePrefs.savePersonalWakeTemplates(emptyList())
                            }
                        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.voice_wakeup_personal_clear))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { clearPersonalWakeConfirmVisible = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }

    }
}

@Composable
private fun PersonalWakeConfigDialog(
    context: android.content.Context,
    onDismiss: () -> Unit,
    onSave: (List<WakeWordPreferences.PersonalWakeTemplate>) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    var step1 by remember { mutableStateOf<FloatArray?>(null) }
    var step2 by remember { mutableStateOf<FloatArray?>(null) }
    var step3 by remember { mutableStateOf<FloatArray?>(null) }
    var recordingStep by remember { mutableIntStateOf(0) }
    var recordingError by remember { mutableStateOf<String?>(null) }
    var pendingRecordIndex by remember { mutableStateOf<Int?>(null) }
    val recorded = listOfNotNull(step1, step2, step3).size
    val idle = recordingStep == 0 && pendingRecordIndex == null
    val canSave = recorded == 3 && idle

    fun startRecording(index: Int) {
        recordingStep = index
        recordingError = null
        coroutineScope.launch {
            try {
                val feature = PersonalWakeEnrollment.recordOneTemplate(context)
                if (feature == null) {
                    recordingError = context.getString(R.string.voice_wakeup_personal_record_failed)
                } else {
                    when (index) {
                        1 -> step1 = feature
                        2 -> step2 = feature
                        3 -> step3 = feature
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.e(
                    "PersonalWakeConfigDialog",
                    "Personal wake template recording failed",
                    error,
                )
                recordingError =
                    context.getString(R.string.voice_wakeup_personal_record_failed)
            } finally {
                recordingStep = 0
            }
        }
    }

    val recordPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { granted ->
            val index = pendingRecordIndex
            pendingRecordIndex = null
            if (granted && index != null) {
                startRecording(index)
            } else if (!granted) {
                recordingError = context.getString(R.string.voice_wakeup_personal_record_failed)
            }
        }

    KiyoriAlertDialog(
        onDismissRequest = { if (recordingStep == 0) onDismiss() },
        title = { Text(stringResource(R.string.voice_wakeup_personal_config_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.assistant_ws_samples, recorded))
                LinearProgressIndicator(progress = { recorded / 3f }, modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.voice_wakeup_personal_config_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                recordingError?.let { errorMessage ->
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                listOf(
                    1 to step1,
                    2 to step2,
                    3 to step3,
                ).forEach { (index, value) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stringResource(R.string.voice_wakeup_personal_config_step, index), Modifier.weight(1f))
                        val label =
                            when {
                                recordingStep == index ->
                                    stringResource(R.string.voice_wakeup_personal_config_recording)
                                value != null ->
                                    stringResource(R.string.voice_wakeup_personal_config_record_done)
                                else ->
                                    stringResource(R.string.voice_wakeup_personal_config_record)
                            }
                        Button(
                            onClick = {
                                if (ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO,
                                    ) == PackageManager.PERMISSION_GRANTED
                                ) {
                                    startRecording(index)
                                } else {
                                    pendingRecordIndex = index
                                    recordingError = null
                                    recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            enabled = idle,
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        listOfNotNull(step1, step2, step3).map { features ->
                            WakeWordPreferences.PersonalWakeTemplate(features = features.toList())
                        },
                    )
                },
            ) {
                Text(stringResource(R.string.voice_wakeup_personal_config_save))
            }
        },
        dismissButton = {
            TextButton(
                enabled = idle,
                onClick = onDismiss,
            ) {
                Text(stringResource(R.string.voice_wakeup_personal_config_cancel))
            }
        },
    )
}

internal fun isValidWakePhraseRegex(pattern: String): Boolean =
    pattern.isBlank() || runCatching { Regex(pattern) }.isSuccess
