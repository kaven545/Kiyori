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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalIsCurrentScreen
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsWorkspacePage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.speechtotext.SpeechProfilesViewModel
import com.kiyori.feature.toolbox.screens.speechtotext.descriptionRes
import com.kiyori.feature.toolbox.screens.speechtotext.titleRes
import com.kiyori.feature.toolbox.screens.speechtotext.validateSpeechProfile
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.runtime.api.speech.OfficialSttPresets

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
    var expanded by remember { mutableStateOf(false) }
    var addDialog by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newType by remember { mutableStateOf(SpeechServiceType.DOUBAO_WEB_STT) }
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
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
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
                KiyoriSettingsGroupSection(title = stringResource(R.string.speech_stt_service), description = "") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExposedDropdownMenuBox(expanded, onExpandedChange = { if (!state.saving) expanded = it }) {
                            OutlinedTextField(value = snapshot?.current?.name ?: stringResource(R.string.speech_stt_loading), onValueChange = {}, readOnly = true,
                                enabled = !state.saving, label = { Text(stringResource(R.string.speech_stt_service)) }, shape = KiyoriUiShapes.field,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth())
                            ExposedDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                snapshot?.profiles?.forEach { profile ->
                                    DropdownMenuItem(text = { Text(profile.name + " · " + stringResource(profile.serviceType.titleRes())) },
                                        onClick = { expanded = false; guarded { savedNotice = false; model.select(profile.id) } })
                                }
                            }
                        }
                        OutlinedButton(onClick = { guarded { addDialog = true } }, enabled = !state.saving && snapshot != null) {
                            Text(stringResource(R.string.speech_stt_add_profile))
                        }
                        snapshot?.profiles?.filter { it.id != snapshot.current.id }?.forEach { profile ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(profile.name, Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { deleteId = profile.id }, enabled = !state.saving) { Text(stringResource(R.string.speech_stt_delete_profile)) }
                            }
                        }
                    }
                }
                if (edited != null) KiyoriSettingsGroupSection(title = stringResource(R.string.speech_stt_engine), description = "") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(value = edited.name, onValueChange = { value -> savedNotice = false; model.edit { it.copy(name = value) } },
                            label = { Text(stringResource(R.string.speech_stt_profile_name)) }, singleLine = true, enabled = !state.saving,
                            modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.field)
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
                            OutlinedTextField(edited.httpConfig.endpointUrl, { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(endpointUrl = value)) } },
                                label = { Text(stringResource(R.string.speech_stt_endpoint)) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                                enabled = !state.saving, shape = KiyoriUiShapes.field)
                            OutlinedTextField(edited.httpConfig.apiKey, { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(apiKey = value)) } },
                                label = { Text(if (edited.serviceType == SpeechServiceType.TENCENT_STT) "SecretKey" else "API Key") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.saving,
                                visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = { IconButton(onClick = { revealKey = !revealKey }) {
                                    Icon(if (revealKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        stringResource(if (revealKey) R.string.hide_api_key else R.string.show_api_key))
                                } }, shape = KiyoriUiShapes.field)
                            if (edited.serviceType == SpeechServiceType.XFYUN_STT || edited.serviceType == SpeechServiceType.TENCENT_STT) {
                                OutlinedTextField(edited.httpConfig.appId, { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(appId = value)) } },
                                    label = { Text("AppID") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    enabled = !state.saving, shape = KiyoriUiShapes.field)
                                if (edited.serviceType == SpeechServiceType.TENCENT_STT) {
                                    OutlinedTextField(edited.httpConfig.accessKey, { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(accessKey = value)) } },
                                        label = { Text("SecretID") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.saving,
                                        visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(), shape = KiyoriUiShapes.field)
                                } else {
                                    OutlinedTextField(edited.httpConfig.apiSecret, { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(apiSecret = value)) } },
                                        label = { Text("APISecret") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.saving,
                                        visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(), shape = KiyoriUiShapes.field)
                                }
                            }
                            OutlinedTextField(edited.httpConfig.modelName, { value -> savedNotice = false; model.edit { it.copy(httpConfig = it.httpConfig.copy(modelName = value)) } },
                                label = { Text(stringResource(when (edited.serviceType) {
                                    SpeechServiceType.VOLCENGINE_STT -> R.string.speech_stt_resource_id
                                    SpeechServiceType.XFYUN_STT -> R.string.speech_stt_domain
                                    SpeechServiceType.TENCENT_STT -> R.string.speech_stt_engine_name
                                    else -> R.string.speech_stt_model
                                })) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                                enabled = !state.saving, shape = KiyoriUiShapes.field)
                        }
                        validation?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        if (edited.name.isBlank()) Text(stringResource(R.string.speech_stt_profile_required), color = MaterialTheme.colorScheme.error)
                        Button(onClick = { model.save { savedNotice = true } }, enabled = dirty && !state.saving && validation == null && edited.name.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) { Text(stringResource(R.string.speech_stt_save_config)) }
                        if (dirty) Text(stringResource(R.string.speech_stt_unsaved), style = MaterialTheme.typography.bodySmall)
                        else if (savedNotice) Text(stringResource(R.string.speech_stt_saved_config), style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedButton(onClick = { guarded(onWorkbench) }, enabled = snapshot != null && !state.saving, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.speech_stt_try_workbench))
                }
                Text(stringResource(R.string.speech_stt_try_detail), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    if (addDialog) AlertDialog(onDismissRequest = { if (!state.saving) addDialog = false }, title = { Text(stringResource(R.string.speech_stt_add_profile)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(newName, { newName = it }, label = { Text(stringResource(R.string.speech_stt_profile_name)) }, singleLine = true, enabled = !state.saving)
            SpeechEnginePicker(newType, !state.saving) { newType = it }
            Text(stringResource(newType.descriptionRes()), style = MaterialTheme.typography.bodySmall)
        } }, confirmButton = { TextButton(enabled = newName.isNotBlank() && !state.saving, onClick = {
            model.create(newName, newType) { newName = ""; addDialog = false; savedNotice = false }
        }) { Text(stringResource(R.string.speech_stt_add_profile)) } }, dismissButton = { TextButton(enabled = !state.saving, onClick = { addDialog = false }) { Text(stringResource(android.R.string.cancel)) } })
    if (leaving != null) AlertDialog(onDismissRequest = { leaving = null }, title = { Text(stringResource(R.string.speech_stt_unsaved)) },
        text = { Text(stringResource(R.string.speech_stt_discard_detail)) }, confirmButton = { TextButton(onClick = {
            val action = leaving; leaving = null; model.discard(); action?.invoke()
        }) { Text(stringResource(R.string.speech_stt_discard)) } }, dismissButton = { TextButton(onClick = { leaving = null }) { Text(stringResource(android.R.string.cancel)) } })
    if (deleteId != null) AlertDialog(onDismissRequest = { deleteId = null }, title = { Text(stringResource(R.string.speech_stt_delete_profile)) },
        text = { Text(stringResource(R.string.speech_stt_delete_detail)) }, confirmButton = { TextButton(enabled = !state.saving, onClick = {
            deleteId?.let(model::delete); deleteId = null
        }) { Text(stringResource(R.string.speech_stt_delete_profile)) } }, dismissButton = { TextButton(onClick = { deleteId = null }) { Text(stringResource(android.R.string.cancel)) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeechEnginePicker(value: SpeechServiceType, enabled: Boolean, onChange: (SpeechServiceType) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, onExpandedChange = { if (enabled) expanded = it }) {
        OutlinedTextField(stringResource(value.titleRes()), {}, readOnly = true, enabled = enabled,
            label = { Text(stringResource(R.string.speech_stt_engine)) }, shape = KiyoriUiShapes.field,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth())
        ExposedDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            SpeechServiceType.entries.forEach { type ->
                DropdownMenuItem(text = { Text(stringResource(type.titleRes())) }, onClick = { onChange(type); expanded = false })
            }
        }
    }
}
