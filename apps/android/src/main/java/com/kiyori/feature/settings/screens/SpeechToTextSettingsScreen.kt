package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.api.speech.OfficialSttPresets
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import com.kiyori.ui.speech.SpeechProfilesViewModel
import com.kiyori.ui.speech.descriptionRes
import com.kiyori.ui.speech.titleRes
import com.kiyori.ui.speech.validateSpeechProfile

/** 与工具箱同一 profiles；编辑草稿显式保存，试用只打开工作台，不自动发送。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpeechToTextSettingsScreen(onBack: () -> Unit, onWorkbench: () -> Unit) {
    val model: SpeechProfilesViewModel = viewModel(key = "speech-profiles")
    val uriHandler = LocalUriHandler.current
    val state by model.state.collectAsState()
    val currentScreen = LocalIsCurrentScreen.current
    val snapshot = state.snapshot
    val draft = state.draft
    var addDialog by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newType by remember { mutableStateOf(SpeechServiceType.SHERPA_NCNN) }
    var revealKey by remember { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    var savedNotice by remember { mutableStateOf(false) }
    val edited = draft?.edited
    val validation = edited?.let { validateSpeechProfile(it.serviceType, it.httpConfig) }
    val dirty = draft?.dirty == true
    LaunchedEffect(snapshot?.current?.id, edited?.serviceType) { revealKey = false }

    fun guarded(action: () -> Unit) {
        if (state.saving) return
        if (dirty) leaving = action else action()
    }
    BackHandler(enabled = currentScreen) { guarded(onBack) }
    KiyoriSettingsWorkspacePage(title = stringResource(R.string.screen_title_speech_to_text), onBack = { guarded(onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.speech_stt_settings_description), style = MaterialTheme.typography.bodyMedium)
                state.error?.let { message ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = KiyoriUiShapes.card) {
                        Text(message, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                if (snapshot == null && state.error != null) TextButton(onClick = model::reload) {
                    Text(stringResource(R.string.speech_stt_reload))
                }
                SpeechConfigCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.speech_stt_service), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { guarded { addDialog = true } }, enabled = !state.saving && snapshot != null,
                            shape = KiyoriUiShapes.control) { Text(stringResource(R.string.new_action)) }
                    }
                    SpeechProfileDropdown(
                        value = snapshot?.current?.name ?: stringResource(R.string.speech_stt_loading),
                        enabled = !state.saving,
                        options = snapshot?.profiles.orEmpty().map { it.id to (it.name + " · " + stringResource(it.serviceType.titleRes())) },
                        onSelect = { id -> guarded { savedNotice = false; model.select(id) } },
                    )
                    // 只在选择菜单中管理非当前配置，避免每个配置占据一整行挤走表单。
                    var deleting by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { deleting = true }, enabled = !state.saving && snapshot?.profiles.orEmpty().size > 1) {
                            Text(stringResource(R.string.speech_stt_delete_profile))
                        }
                        DropdownMenu(deleting, onDismissRequest = { deleting = false }) {
                            snapshot?.profiles?.filter { it.id != snapshot.current.id }?.forEach { profile ->
                                DropdownMenuItem(text = { Text(profile.name) }, onClick = { deleting = false; deleteId = profile.id })
                            }
                        }
                    }
                }
                if (edited != null) SpeechConfigCard {
                    Text(stringResource(R.string.speech_stt_engine), style = MaterialTheme.typography.titleMedium)
                    SettingsTextField(value = edited.name, onValueChange = { value -> savedNotice = false; model.edit { it.copy(name = value) } },
                        title = stringResource(R.string.speech_stt_profile_name), singleLine = true, enabled = !state.saving)
                    SpeechEnginePicker(edited.serviceType, !state.saving) { type ->
                        savedNotice = false
                        model.edit { if (it.serviceType == type) it else it.copy(serviceType = type,
                            httpConfig = OfficialSttPresets.defaultConfig(type)) }
                    }
                    Text(stringResource(edited.serviceType.descriptionRes()), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OfficialSttPresets.presets[edited.serviceType]?.let { preset ->
                        TextButton(onClick = { uriHandler.openUri(preset.documentation) }) { Text(stringResource(R.string.speech_stt_official_docs)) }
                        Text(stringResource(R.string.speech_stt_paid_notice), style = MaterialTheme.typography.bodySmall)
                    }
                    if (OfficialSttPresets.needsConfiguration(edited.serviceType)) {
                        SettingsTextField(value = edited.httpConfig.endpointUrl, onValueChange = { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(endpointUrl = value)) } },
                            title = stringResource(R.string.speech_stt_endpoint), singleLine = true,
                            enabled = !state.saving)
                        SettingsTextField(value = edited.httpConfig.apiKey, onValueChange = { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(apiKey = value)) } },
                            title = if (edited.serviceType == SpeechServiceType.TENCENT_STT) "SecretKey" else "API Key", singleLine = true, enabled = !state.saving,
                            visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingContent = { IconButton(onClick = { revealKey = !revealKey }) {
                                Icon(if (revealKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    stringResource(if (revealKey) R.string.hide_api_key else R.string.show_api_key))
                            } })
                        if (edited.serviceType == SpeechServiceType.XFYUN_STT || edited.serviceType == SpeechServiceType.TENCENT_STT) {
                            SettingsTextField(value = edited.httpConfig.appId, onValueChange = { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(appId = value)) } },
                                title = "AppID", singleLine = true,
                                enabled = !state.saving)
                            if (edited.serviceType == SpeechServiceType.TENCENT_STT) {
                                SettingsTextField(value = edited.httpConfig.accessKey, onValueChange = { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(accessKey = value)) } },
                                    title = "SecretID", singleLine = true, enabled = !state.saving,
                                    visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation())
                            } else {
                                SettingsTextField(value = edited.httpConfig.apiSecret, onValueChange = { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(apiSecret = value)) } },
                                    title = "APISecret", singleLine = true, enabled = !state.saving,
                                    visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation())
                            }
                        }
                        SettingsTextField(value = edited.httpConfig.modelName, onValueChange = { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(modelName = value)) } },
                            title = stringResource(when (edited.serviceType) {
                                SpeechServiceType.VOLCENGINE_STT -> R.string.speech_stt_resource_id
                                SpeechServiceType.XFYUN_STT -> R.string.speech_stt_domain
                                SpeechServiceType.TENCENT_STT -> R.string.speech_stt_engine_name
                                else -> R.string.speech_stt_model
                            }), singleLine = true,
                            enabled = !state.saving)
                    }
                    validation?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    if (edited.name.isBlank()) Text(stringResource(R.string.speech_stt_profile_required), color = MaterialTheme.colorScheme.error)
                    Button(onClick = { model.save { savedNotice = true } }, enabled = dirty && !state.saving && validation == null && edited.name.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) { Text(stringResource(R.string.speech_stt_save_config)) }
                    if (dirty) Text(stringResource(R.string.speech_stt_unsaved), style = MaterialTheme.typography.bodySmall)
                    else if (savedNotice) Text(stringResource(R.string.speech_stt_saved_config), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = { guarded(onWorkbench) }, enabled = snapshot != null && !state.saving,
                    modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                    Text(stringResource(R.string.speech_stt_try_workbench))
                }
                Text(stringResource(R.string.speech_stt_try_detail), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    if (addDialog) KiyoriAlertDialog(onDismissRequest = { if (!state.saving) addDialog = false }, title = { Text(stringResource(R.string.speech_stt_add_profile)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsTextField(value = newName, onValueChange = { newName = it }, title = stringResource(R.string.speech_stt_profile_name), singleLine = true, enabled = !state.saving)
            SpeechEnginePicker(newType, !state.saving) { newType = it }
            Text(stringResource(newType.descriptionRes()), style = MaterialTheme.typography.bodySmall)
        } }, confirmButton = { TextButton(enabled = newName.isNotBlank() && !state.saving, onClick = {
            model.create(newName, newType) { newName = ""; addDialog = false; savedNotice = false }
        }) { Text(stringResource(R.string.speech_stt_add_profile)) } }, dismissButton = { TextButton(enabled = !state.saving, onClick = { addDialog = false }) { Text(stringResource(android.R.string.cancel)) } })
    if (leaving != null) KiyoriAlertDialog(onDismissRequest = { leaving = null }, title = { Text(stringResource(R.string.speech_stt_unsaved)) },
        text = { Text(stringResource(R.string.speech_stt_discard_detail)) }, confirmButton = { TextButton(onClick = {
            val action = leaving; leaving = null; model.discard(); action?.invoke()
        }) { Text(stringResource(R.string.speech_stt_discard)) } }, dismissButton = { TextButton(onClick = { leaving = null }) { Text(stringResource(android.R.string.cancel)) } })
    if (deleteId != null) KiyoriAlertDialog(onDismissRequest = { deleteId = null }, title = { Text(stringResource(R.string.speech_stt_delete_profile)) },
        text = { Text(stringResource(R.string.speech_stt_delete_detail)) }, confirmButton = { TextButton(enabled = !state.saving, onClick = {
            deleteId?.let(model::delete); deleteId = null
        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.speech_stt_delete_profile)) } }, dismissButton = { TextButton(onClick = { deleteId = null }) { Text(stringResource(android.R.string.cancel)) } })
}

@Composable
private fun SpeechEnginePicker(value: SpeechServiceType, enabled: Boolean, onChange: (SpeechServiceType) -> Unit) {
    Text(stringResource(R.string.speech_stt_engine), style = MaterialTheme.typography.bodyMedium)
    SpeechProfileDropdown(value = stringResource(value.titleRes()), enabled = enabled,
        options = SpeechServiceType.entries.map { it.name to stringResource(it.titleRes()) },
        onSelect = { onChange(SpeechServiceType.valueOf(it)) })
}
