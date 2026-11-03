package com.kiyori.feature.toolbox.screens.speechtotext

import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import com.kiyori.ui.speech.SpeechProfilesViewModel
import com.kiyori.ui.speech.descriptionRes
import com.kiyori.ui.speech.titleRes
import com.kiyori.ui.speech.validateSpeechProfile
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalResources

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpeechToTextScreen(onSettings: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val scope = rememberCoroutineScope()
    val model: SpeechToTextViewModel = viewModel(key = "speech-workbench")
    val profilesModel: SpeechProfilesViewModel = viewModel(key = "speech-profiles")
    val state by model.state.collectAsState()
    val profiles by profilesModel.state.collectAsState()
    val profile = state.activeProfile ?: profiles.snapshot?.current
    val currentScreen = LocalIsCurrentScreen.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var fileMode by rememberSaveable { mutableStateOf(false) }
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var fileName by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf("zh") }
    var clearDialog by rememberSaveable { mutableStateOf(false) }
    var cancelDialog by rememberSaveable { mutableStateOf(false) }
    var exitAfterCancel by remember { mutableStateOf(false) }
    var pendingPermissionProfile by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, model) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) model.cancel() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); model.cancel() }
    }
    LaunchedEffect(currentScreen) { if (!currentScreen) model.cancel() }
    LaunchedEffect(state.busy, exitAfterCancel) { if (!state.busy && exitAfterCancel) { exitAfterCancel = false; onBack() } }
    BackHandler(enabled = currentScreen && (state.busy || exporting || profiles.saving)) {
        if (state.busy) { cancelDialog = true; exitAfterCancel = true }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requestedProfile = pendingPermissionProfile
        pendingPermissionProfile = null
        if (granted && currentScreen && profile?.id == requestedProfile && !state.busy) profile?.let { model.start(it, language) }
        else if (!granted) model.reportError(localizedResources.getString(R.string.speech_stt_mic_denied))
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null && !state.busy) {
            uri = selected
            fileName = ""
            scope.launch {
                val resolvedName = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.query(selected, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }.orEmpty()
                    } catch (error: Exception) { "" }
                }
                if (uri == selected) fileName = resolvedName
            }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { target ->
        val text = model.takeExport()
        if (target != null && text != null) {
            exporting = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        checkNotNull(context.contentResolver.openOutputStream(target, "wt")).bufferedWriter(Charsets.UTF_8).use { it.write(text) }
                    }
                    Toast.makeText(context, R.string.speech_stt_saved, Toast.LENGTH_SHORT).show()
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (error: Exception) { model.reportError(localizedResources.getString(R.string.speech_stt_export_failed))
                } finally { exporting = false }
            }
        }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_speech_to_text),
        onBack = { if (state.busy) { cancelDialog = true; exitAfterCancel = true } else if (!exporting && !profiles.saving) onBack() },
        headerAction = {
            IconButton(onClick = onSettings, enabled = !state.busy && !profiles.saving && !exporting) {
                Icon(Icons.Outlined.Settings, stringResource(R.string.speech_stt_manage))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 840.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !fileMode, onClick = { fileMode = false }, enabled = !state.busy,
                        label = { Text(stringResource(R.string.speech_stt_record_tab)) })
                    FilterChip(selected = fileMode, onClick = { fileMode = true }, enabled = !state.busy,
                        label = { Text(stringResource(R.string.speech_stt_file_tab)) })
                }
                SpeechConfigCard {
                    Text(stringResource(R.string.speech_stt_service), style = MaterialTheme.typography.titleMedium)
                    SpeechProfileDropdown(
                        value = profile?.name ?: stringResource(R.string.speech_stt_loading),
                        enabled = !state.busy && !profiles.saving,
                        options = profiles.snapshot?.profiles.orEmpty().map { it.id to (it.name + " · " + stringResource(it.serviceType.titleRes())) },
                        onSelect = profilesModel::select,
                    )
                    profile?.let {
                        Text(stringResource(it.serviceType.titleRes()), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(it.serviceType.descriptionRes()), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (com.kiyori.runtime.api.speech.OfficialSttPresets.needsConfiguration(it.serviceType) &&
                            it.serviceType != SpeechServiceType.TENCENT_STT) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.speech_stt_language), style = MaterialTheme.typography.labelMedium)
                                FilterChip(language == "zh", { language = "zh" }, label = { Text(stringResource(R.string.speech_stt_zh)) }, enabled = !state.busy)
                                FilterChip(language == "en", { language = "en" }, label = { Text(stringResource(R.string.speech_stt_en)) }, enabled = !state.busy)
                            }
                        }
                    }
                    if (fileMode) {
                        OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                            Text(fileName.ifBlank { stringResource(R.string.speech_stt_select_file) })
                        }
                        Text(stringResource(R.string.speech_stt_no_file), style = MaterialTheme.typography.bodySmall)
                    } else Text(stringResource(R.string.speech_stt_input_limits), style = MaterialTheme.typography.bodySmall)

                }

                (state.error ?: profiles.error)?.let { message ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = KiyoriUiShapes.card) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                            IconButton(onClick = { model.dismissError(); profilesModel.dismissError() }) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.speech_stt_error_dismiss))
                            }
                        }
                    }
                }
                if (profiles.snapshot == null && profiles.error != null) TextButton(onClick = profilesModel::reload) {
                    Text(stringResource(R.string.speech_stt_reload))
                }
                SpeechConfigCard {
                    SettingsTextField(title = stringResource(R.string.speech_stt_document), value = state.text,
                        onValueChange = model::editText, readOnly = state.busy, singleLine = false,
                        placeholder = stringResource(R.string.speech_stt_placeholder), minLines = 5, maxLines = 12)
                    Text(stringResource(R.string.speech_stt_characters, state.text.length), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { clearDialog = true }, enabled = !state.busy && (state.text.isNotEmpty() || state.elapsedMillis > 0)) {
                            Text(stringResource(R.string.speech_stt_clear))
                        }
                        TextButton(enabled = state.text.isNotBlank(), onClick = {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText(localizedResources.getString(R.string.speech_stt_document), state.text))
                        }) { Text(stringResource(R.string.speech_stt_copy)) }
                        TextButton(enabled = state.text.isNotBlank() && !state.busy, onClick = {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, state.text), null))
                        }) { Text(stringResource(R.string.speech_stt_share)) }
                        TextButton(enabled = state.text.isNotBlank() && !state.busy && !exporting, onClick = { model.prepareExport(); exporter.launch("transcription.txt") }) {
                            Text(stringResource(R.string.speech_stt_save))
                        }
                    }
                }
            }
            Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.widthIn(max = 840.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(when (state.phase) {
                            TranscriptionPhase.IDLE -> R.string.speech_stt_ready
                            TranscriptionPhase.PREPARING -> R.string.speech_stt_preparing
                            TranscriptionPhase.RECORDING -> R.string.speech_stt_recording
                            TranscriptionPhase.DECODING -> R.string.speech_stt_decoding
                            TranscriptionPhase.TRANSCRIBING -> R.string.speech_stt_transcribing
                            TranscriptionPhase.CANCELLING -> R.string.speech_stt_cancelling
                        }), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                        Text("%02d:%02d".format(state.elapsedMillis / 60000, state.elapsedMillis / 1000 % 60), style = MaterialTheme.typography.labelMedium)
                    }
                    if (state.phase == TranscriptionPhase.RECORDING) LinearProgressIndicator(progress = { state.volume }, modifier = Modifier.fillMaxWidth())
                    else if (state.busy) {
                        val progress = state.progress
                        if (progress != null && progress < 1f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Button(modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control,
                        enabled = profile != null && !profiles.saving && (!state.busy || state.phase == TranscriptionPhase.RECORDING) && (!fileMode || uri != null),
                        onClick = {
                            if (state.phase == TranscriptionPhase.RECORDING) model.finishRecording()
                            else profile?.let { selected ->
                                val problem = validateSpeechProfile(selected.serviceType, selected.httpConfig)
                                if (problem != null) model.reportError(localizedResources.getString(problem))
                                else if (fileMode) model.start(selected, language, uri)
                                else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) model.start(selected, language)
                                else { pendingPermissionProfile = selected.id; permission.launch(Manifest.permission.RECORD_AUDIO) }
                            }
                        }) {
                        Text(stringResource(if (state.phase == TranscriptionPhase.RECORDING) R.string.speech_stt_finish_record else if (fileMode) R.string.speech_stt_start_file else R.string.speech_stt_start_record))
                    }
                    if (state.busy) TextButton(onClick = { cancelDialog = true; exitAfterCancel = false }, enabled = state.phase != TranscriptionPhase.CANCELLING,
                        modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.speech_stt_cancel)) }
                }
            }
        }
    }
    if (clearDialog) AlertDialog(onDismissRequest = { clearDialog = false }, title = { Text(stringResource(R.string.speech_stt_clear_confirm)) },
        text = { Text(stringResource(R.string.speech_stt_clear_detail)) }, confirmButton = { TextButton(onClick = { model.clear(); clearDialog = false }) { Text(stringResource(R.string.speech_stt_clear)) } },
        dismissButton = { TextButton(onClick = { clearDialog = false }) { Text(stringResource(android.R.string.cancel)) } })
    if (cancelDialog) AlertDialog(onDismissRequest = { cancelDialog = false; exitAfterCancel = false }, title = { Text(stringResource(R.string.speech_stt_cancel_confirm)) },
        text = { Text(stringResource(R.string.speech_stt_cancel_detail)) }, confirmButton = { TextButton(onClick = { cancelDialog = false; model.cancel() }) { Text(stringResource(R.string.speech_stt_cancel_confirm)) } },
        dismissButton = { TextButton(onClick = { cancelDialog = false; exitAfterCancel = false }) { Text(stringResource(R.string.speech_stt_keep_working)) } })
}
