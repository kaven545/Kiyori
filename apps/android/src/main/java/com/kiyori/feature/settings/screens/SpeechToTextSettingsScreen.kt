package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.SttPostProcessPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.platform.accounts.doubao.DoubaoAccountRepository
import com.kiyori.runtime.api.speech.OfficialSttPresets
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.runtime.api.speech.SttTranscriptPostProcessor
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsSwitchRow
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import kotlinx.coroutines.launch
import com.kiyori.ui.speech.SherpaSttModelCard
import com.kiyori.ui.speech.SpeechCapabilityBadges
import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import com.kiyori.ui.speech.SpeechProfileControls
import com.kiyori.ui.speech.SpeechProfilesViewModel
import com.kiyori.ui.speech.descriptionRes
import com.kiyori.ui.speech.titleRes
import com.kiyori.ui.speech.validateSpeechProfile

/** 与工具箱同一 profiles；编辑草稿显式保存，试用只打开工作台，不自动发送。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpeechToTextSettingsScreen(onBack: () -> Unit, onWorkbench: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val model: SpeechProfilesViewModel = viewModel(key = "speech-profiles")
    val uriHandler = LocalUriHandler.current
    val state by model.state.collectAsState()
    val currentScreen = LocalIsCurrentScreen.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val doubaoAccountRepo = remember(context) { DoubaoAccountRepository.getInstance(context) }
    val doubaoAccount by doubaoAccountRepo.account.collectAsState()
    val postProcessPrefs = remember(context) { SttPostProcessPreferences(context.applicationContext) }
    val postProcessOptions by postProcessPrefs.optionsFlow.collectAsState(initial = SttTranscriptPostProcessor.Options())
    val postProcessScope = androidx.compose.runtime.rememberCoroutineScope()
    var hotwordsDraft by remember { mutableStateOf("") }
    var hotwordsDirty by remember { mutableStateOf(false) }
    LaunchedEffect(postProcessOptions.hotwordsRaw) {
        if (!hotwordsDirty) hotwordsDraft = postProcessOptions.hotwordsRaw
    }
    val snapshot = state.snapshot
    val draft = state.draft
    var addDialog by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newType by remember { mutableStateOf(SpeechServiceType.SHERPA_NCNN) }
    var revealKey by remember { mutableStateOf(false) }
    var revealSecondarySecret by remember { mutableStateOf(false) }
    val conflict = draft?.dirty == true && draft.original != snapshot?.current
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    var savedNotice by remember { mutableStateOf(false) }
    var pendingDeleteNoticeId by remember { mutableStateOf<String?>(null) }
    val edited = draft?.edited
    val validation = edited?.let { validateSpeechProfile(it.serviceType, it.httpConfig) }
    val dirty = draft?.dirty == true

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(snapshot?.current?.id, edited?.serviceType, currentScreen) {
        revealKey = false
        revealSecondarySecret = false
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                revealKey = false
                revealSecondarySecret = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun guarded(action: () -> Unit) {
        if (state.saving) return
        if (dirty) leaving = action else action()
    }
    BackHandler(enabled = currentScreen) { guarded(onBack) }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_speech_to_text),
        snackbarHostState = feedback.hostState,
        onBack = { guarded(onBack) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                state.error?.let { message ->
                    AssistantInlineBanner(
                        message = message,
                        tone = KiyoriSemanticTone.RED,
                        actionLabel = if (snapshot == null) stringResource(R.string.speech_stt_reload) else null,
                        onAction = if (snapshot == null && !state.saving) model::reload else null,
                    )
                }

                SpeechProfileControls(
                    activeId = snapshot?.current?.id,
                    options = snapshot?.profiles.orEmpty().map {
                        it.id to stringResource(R.string.ki_voice_label, it.name, stringResource(it.serviceType.titleRes()))
                    },
                    enabled = !state.saving,
                    creating = draft?.creating == true,
                    conflict = conflict,
                    onNew = { guarded { addDialog = true } },
                    onSelect = { id -> guarded { savedNotice = false; model.select(id) } },
                    onDelete = { id -> pendingDeleteNoticeId = id; model.delete(id) },
                    onDiscard = model::discard,
                )

                // 引擎详情与凭据表单卡片
                if (edited != null) SpeechConfigCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.speech_stt_engine),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        SpeechCapabilityBadges(type = edited.serviceType)
                    }

                    SettingsTextField(
                        value = edited.name,
                        onValueChange = { value -> savedNotice = false; model.edit { it.copy(name = value) } },
                        title = stringResource(R.string.speech_stt_profile_name),
                        singleLine = true,
                        enabled = !state.saving
                    )

                    SpeechEnginePicker(edited.serviceType, !state.saving) { type ->
                        savedNotice = false
                        model.edit {
                            if (it.serviceType == type) it
                            else it.copy(serviceType = type, httpConfig = OfficialSttPresets.defaultConfig(type))
                        }
                    }

                    Text(
                        text = stringResource(edited.serviceType.descriptionRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 本地 Sherpa NCNN 按需离线模型管理（支持下载、离线导入与释放空间）
                    if (edited.serviceType == SpeechServiceType.SHERPA_NCNN) {
                        SherpaSttModelCard(
                            allowDelete = true,
                            enabled = !state.saving,
                            onFeedback = feedback::show,
                        )
                    }

                    // 豆包网页版账号状态说明
                    if (edited.serviceType == SpeechServiceType.DOUBAO_WEB_STT) {
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = if (doubaoAccount != null) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AccountCircle,
                                    contentDescription = null,
                                    tint = if (doubaoAccount != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (doubaoAccount != null) R.string.speech_stt_doubao_account_signed_in
                                        else R.string.speech_stt_doubao_account_guest
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    OfficialSttPresets.presets[edited.serviceType]?.let { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(onClick = { uriHandler.openUri(preset.documentation) }) {
                                Text(stringResource(R.string.speech_stt_official_docs))
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.speech_stt_paid_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (OfficialSttPresets.needsConfiguration(edited.serviceType)) {
                        SettingsTextField(
                            value = edited.httpConfig.endpointUrl,
                            onValueChange = { value ->
                                savedNotice = false
                                model.edit { it.copy(httpConfig = it.httpConfig.copy(endpointUrl = value)) }
                            },
                            title = stringResource(R.string.speech_stt_endpoint),
                            singleLine = true,
                            enabled = !state.saving
                        )
                        SettingsTextField(
                            value = edited.httpConfig.apiKey,
                            onValueChange = { value ->
                                savedNotice = false
                                model.edit { it.copy(httpConfig = it.httpConfig.copy(apiKey = value)) }
                            },
                            title = if (edited.serviceType == SpeechServiceType.TENCENT_STT) "SecretKey" else "API Key",
                            singleLine = true,
                            enabled = !state.saving,
                            visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingContent = {
                                IconButton(onClick = { revealKey = !revealKey }) {
                                    Icon(
                                        if (revealKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        stringResource(if (revealKey) R.string.hide_api_key else R.string.show_api_key)
                                    )
                                }
                            }
                        )
                        if (edited.serviceType == SpeechServiceType.XFYUN_STT || edited.serviceType == SpeechServiceType.TENCENT_STT) {
                            SettingsTextField(
                                value = edited.httpConfig.appId,
                                onValueChange = { value ->
                                    savedNotice = false
                                    model.edit { it.copy(httpConfig = it.httpConfig.copy(appId = value)) }
                                },
                                title = "AppID",
                                singleLine = true,
                                enabled = !state.saving
                            )
                            if (edited.serviceType == SpeechServiceType.TENCENT_STT) {
                                SettingsTextField(
                                    value = edited.httpConfig.accessKey,
                                    onValueChange = { value ->
                                        savedNotice = false
                                        model.edit { it.copy(httpConfig = it.httpConfig.copy(accessKey = value)) }
                                    },
                                    title = "SecretID",
                                    singleLine = true,
                                    enabled = !state.saving,
                                    visualTransformation = if (revealSecondarySecret) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingContent = {
                                        IconButton(onClick = { revealSecondarySecret = !revealSecondarySecret }) {
                                            Icon(
                                                if (revealSecondarySecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                stringResource(if (revealSecondarySecret) R.string.speech_stt_hide_secret else R.string.speech_stt_show_secret)
                                            )
                                        }
                                    }
                                )
                            } else {
                                SettingsTextField(
                                    value = edited.httpConfig.apiSecret,
                                    onValueChange = { value ->
                                        savedNotice = false
                                        model.edit { it.copy(httpConfig = it.httpConfig.copy(apiSecret = value)) }
                                    },
                                    title = "APISecret",
                                    singleLine = true,
                                    enabled = !state.saving,
                                    visualTransformation = if (revealSecondarySecret) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingContent = {
                                        IconButton(onClick = { revealSecondarySecret = !revealSecondarySecret }) {
                                            Icon(
                                                if (revealSecondarySecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                stringResource(if (revealSecondarySecret) R.string.speech_stt_hide_secret else R.string.speech_stt_show_secret)
                                            )
                                        }
                                    }
                                )
                            }
                        }
                        SettingsTextField(
                            value = edited.httpConfig.modelName,
                            onValueChange = { value ->
                                savedNotice = false
                                model.edit { it.copy(httpConfig = it.httpConfig.copy(modelName = value)) }
                            },
                            title = stringResource(
                                when (edited.serviceType) {
                                    SpeechServiceType.VOLCENGINE_STT -> R.string.speech_stt_resource_id
                                    SpeechServiceType.XFYUN_STT -> R.string.speech_stt_domain
                                    SpeechServiceType.TENCENT_STT -> R.string.speech_stt_engine_name
                                    else -> R.string.speech_stt_model
                                }
                            ),
                            singleLine = true,
                            enabled = !state.saving
                        )
                    }

                    val inlineErrorRes = when {
                        edited.name.isBlank() -> R.string.speech_stt_profile_required
                        validation != null -> validation
                        else -> null
                    }
                    if (inlineErrorRes != null) {
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(inlineErrorRes),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            model.save {
                                savedNotice = true
                                feedback.show(localizedResources.getString(R.string.speech_stt_saved_config))
                            }
                        },
                        enabled = dirty && !conflict && !state.saving && validation == null && edited.name.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = KiyoriUiShapes.control
                    ) {
                        Text(stringResource(if (draft?.creating == true) R.string.ki_voice_save else R.string.ki_voice_update))
                    }
                    if (dirty) {
                        Text(
                            text = stringResource(R.string.speech_stt_unsaved),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (savedNotice) {
                        Text(
                            text = stringResource(R.string.speech_stt_saved_config),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 识别文本后处理与自定义热词
                SpeechConfigCard {
                    Text(
                        text = stringResource(R.string.ki_speech_postprocess_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.ki_speech_postprocess_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KiyoriSettingsSwitchRow(
                        title = stringResource(R.string.ki_speech_postprocess_enable),
                        description = stringResource(R.string.ki_speech_postprocess_enable_desc),
                        checked = postProcessOptions.enabled,
                        onCheckedChange = { checked ->
                            postProcessScope.launch { postProcessPrefs.saveEnabled(checked) }
                        },
                    )
                    if (postProcessOptions.enabled) {
                        KiyoriSettingsSwitchRow(
                            title = stringResource(R.string.ki_speech_postprocess_trim_period),
                            description = stringResource(R.string.ki_speech_postprocess_trim_period_desc),
                            checked = postProcessOptions.trimShortTrailingPeriod,
                            onCheckedChange = { checked ->
                                postProcessScope.launch { postProcessPrefs.saveTrimShortTrailingPeriod(checked) }
                            },
                        )
                        KiyoriSettingsSwitchRow(
                            title = stringResource(R.string.ki_speech_postprocess_cjk_spacing),
                            description = stringResource(R.string.ki_speech_postprocess_cjk_spacing_desc),
                            checked = postProcessOptions.normalizeCjkLatinSpacing,
                            onCheckedChange = { checked ->
                                postProcessScope.launch { postProcessPrefs.saveNormalizeCjkLatinSpacing(checked) }
                            },
                        )
                        SettingsTextField(
                            title = stringResource(R.string.ki_speech_postprocess_hotwords_label),
                            value = hotwordsDraft,
                            singleLine = false,
                            minLines = 3,
                            maxLines = 6,
                            enabled = !state.saving,
                            onValueChange = { next ->
                                hotwordsDraft = next
                                hotwordsDirty = true
                            },
                        )
                        if (hotwordsDirty) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Button(
                                    onClick = {
                                        val payload = hotwordsDraft
                                        hotwordsDirty = false
                                        postProcessScope.launch {
                                            postProcessPrefs.saveHotwordsRaw(payload)
                                            feedback.show(localizedResources.getString(R.string.ki_speech_postprocess_hotwords_saved))
                                        }
                                    },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text(stringResource(R.string.ki_speech_postprocess_hotwords_save))
                                }
                            }
                        }
                    }
                }

                // 打开工作台试用
                OutlinedButton(
                    onClick = { guarded(onWorkbench) },
                    enabled = snapshot != null && !state.saving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = KiyoriUiShapes.control
                ) {
                    Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.speech_stt_try_workbench))
                }
                Text(
                    text = stringResource(R.string.speech_stt_try_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (addDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!state.saving) addDialog = false },
            title = { Text(stringResource(R.string.speech_stt_add_profile)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        title = stringResource(R.string.speech_stt_profile_name),
                        singleLine = true,
                        enabled = !state.saving
                    )
                    SpeechEnginePicker(newType, !state.saving) { newType = it }
                    SpeechCapabilityBadges(type = newType)
                    Text(
                        text = stringResource(newType.descriptionRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank() && !state.saving,
                    onClick = {
                        model.create(newName, newType)
                        newName = ""
                        addDialog = false
                        savedNotice = false
                    }
                ) {
                    Text(stringResource(R.string.ki_voice_new_draft))
                }
            },
            dismissButton = {
                TextButton(enabled = !state.saving, onClick = { addDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    if (leaving != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.speech_stt_unsaved),
            message = stringResource(R.string.speech_stt_discard_detail),
            confirmText = stringResource(R.string.speech_stt_discard),
            dismissText = stringResource(android.R.string.cancel),
            destructive = true,
            onConfirm = {
                val action = leaving
                leaving = null
                model.discard()
                action?.invoke()
            },
            onDismiss = { leaving = null }
        )
    }

    // 删除成功提示必须等待异步写入完成，失败时由 state.error 呈现真实错误。
    LaunchedEffect(state.saving, state.error, pendingDeleteNoticeId) {
        if (pendingDeleteNoticeId != null && !state.saving) {
            pendingDeleteNoticeId = null
            if (state.error == null) {
                feedback.show(localizedResources.getString(R.string.speech_stt_profile_deleted))
            }
        }
    }
}

@Composable
private fun SpeechEnginePicker(value: SpeechServiceType, enabled: Boolean, onChange: (SpeechServiceType) -> Unit) {
    Text(
        text = stringResource(R.string.speech_stt_engine),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    SpeechProfileDropdown(
        value = stringResource(value.titleRes()),
        enabled = enabled,
        selectedId = value.name,
        options = SpeechServiceType.entries.map { it.name to stringResource(it.titleRes()) },
        onSelect = { onChange(SpeechServiceType.valueOf(it)) }
    )
}
