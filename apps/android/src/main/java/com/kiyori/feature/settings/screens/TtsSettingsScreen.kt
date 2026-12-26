package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.ui.speech.*
import kotlinx.coroutines.*

private enum class TtsPanel(val title: Int) {
    ENGINE(R.string.ki_voice_engine), VOICE(R.string.ki_voice_voices),
    ADVANCED(R.string.ki_voice_advanced), TEST(R.string.ki_voice_listen),
}

private fun TtsProfile.issue(): Int? = when {
    name.isBlank() -> R.string.ki_voice_name_needed
    serviceType == VoiceServiceType.VITS_TTS && vitsConfig.packagePath.isBlank() -> R.string.ki_voice_need_path
    serviceType == VoiceServiceType.HTTP_TTS && httpConfig.urlTemplate.isBlank() -> R.string.ki_voice_need_endpoint
    OfficialTtsPresets.validate(serviceType, httpConfig) != null -> R.string.ki_voice_needs_config
    else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TtsSettingsScreen(onBack: () -> Unit, onWorkbench: () -> Unit) {
    val model: TtsProfilesViewModel = viewModel(key = "tts-profiles")
    val test: TtsWorkbenchViewModel = viewModel(key = "tts-settings-test")
    val state by model.state.collectAsState()
    val testState by test.state.collectAsState()
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val current = LocalIsCurrentScreen.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val feedback = rememberKiyoriSnackbarFeedback()
    val profile = state.draft?.edited
    val creating = state.draft?.creating == true
    val conflict = state.draft?.dirty == true && state.draft?.original != state.snapshot?.current
    var panel by rememberSaveable { mutableStateOf(TtsPanel.ENGINE) }
    var epoch by remember { mutableIntStateOf(0) }
    val invalidFields = remember(profile?.id, profile?.serviceType, creating, epoch) {
        mutableStateMapOf<String, Boolean>()
    }
    val invalidJson = invalidFields.values.any { it }
    val invalidRules = remember(profile?.cleanerRegexs) {
        profile?.cleanerRegexs?.any { runCatching { Regex(it) }.isFailure } == true
    }
    val dirty = state.draft?.dirty == true || invalidJson
    val issue = when {
        invalidJson -> R.string.ki_voice_fix_json
        invalidRules -> R.string.ki_voice_fix_regex
        else -> profile?.issue()
    }
    var leave by remember { mutableStateOf<(() -> Unit)?>(null) }
    var add by rememberSaveable { mutableStateOf(false) }
    val defaultText = stringResource(R.string.ki_voice_sample)
    var testText by remember { mutableStateOf(defaultText) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!test.hasPendingExport) exporting = false }
    var lookup by remember(profile?.id, profile?.serviceType) { mutableStateOf(false) }
    var voices by remember(profile?.id, profile?.serviceType, creating, epoch) {
        mutableStateOf<List<Pair<String, String>>>(emptyList())
    }
    var lookupError by remember(profile?.id, profile?.serviceType, creating, epoch) { mutableStateOf<Int?>(null) }
    LaunchedEffect(lookup, profile?.id, profile?.serviceType) {
        if (!lookup || profile == null) return@LaunchedEffect
        lookupError = null
        try {
            voices = withTimeout(30_000) {
                val engine = VoiceServiceFactory.createVoiceService(context, profile)
                try {
                    withContext(Dispatchers.IO) {
                        engine.getAvailableVoices().map { it.id to "${it.name} ${it.locale}" }
                    }
                } finally { engine.shutdown() }
            }
            if (voices.isEmpty()) lookupError = R.string.ki_voice_empty
        } catch (_: TimeoutCancellationException) {
            lookupError = R.string.ki_voice_timeout
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            lookupError = R.string.ki_voice_lookup_failed
        } finally { lookup = false }
    }
    val busy = state.saving || testState.busy || lookup || exporting
    val canSave = dirty && !conflict && !busy && issue == null
    fun discard() { model.discard(); epoch++ }
    fun guard(action: () -> Unit) {
        if (!busy) { if (dirty) leave = action else action() }
    }
    fun back() {
        when {
            testState.busy -> test.cancel()
            lookup -> lookup = false
            else -> guard(onBack)
        }
    }
    BackHandler(enabled = current) { back() }
    LaunchedEffect(current) { if (!current) { test.cancel(); lookup = false } }
    DisposableEffect(test, lifecycle, profile?.id, profile?.serviceType) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { test.cancel(); lookup = false }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); test.cancel(); lookup = false }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { target ->
        scope.launch {
            try {
                if (test.exportTo(target)) feedback.show(context.getString(R.string.ki_voice_export_success))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                test.reportError(context.getString(R.string.ki_voice_save_failed))
            } finally { exporting = false }
        }
    }
    val scrollState = rememberScrollState()
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_text_to_speech),
        onBack = ::back,
        snackbarHostState = feedback.hostState,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(scrollState).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.error?.let { err ->
                    AssistantInlineBanner(
                        message = err,
                        tone = KiyoriSemanticTone.RED,
                        actionLabel = stringResource(R.string.ki_voice_reload),
                        onAction = if (!busy) model::reload else null,
                    )
                }
                if (state.snapshot != null || state.error == null) SpeechProfileControls(
                    activeId = state.snapshot?.current?.id,
                    options = state.snapshot?.profiles.orEmpty().map {
                        it.id to stringResource(R.string.ki_voice_label, it.name, ttsTitle(it.serviceType))
                    },
                    enabled = !busy,
                    creating = creating,
                    conflict = conflict,
                    onNew = { guard { add = true } },
                    onSelect = { id -> guard { model.select(id); panel = TtsPanel.ENGINE } },
                    onDelete = model::delete,
                    onDiscard = ::discard,
                )
                if (profile != null) {
                    val panelLabels = TtsPanel.entries.map { stringResource(it.title) }
                    AssistantSections(
                        titles = panelLabels,
                        selected = panel.ordinal,
                        onSelect = { idx ->
                            if (!busy && !invalidJson) {
                                panel = TtsPanel.entries[idx]
                            }
                        },
                    )
                    key(profile.id, profile.serviceType, state.draft?.original?.updatedAt, creating, epoch) {
                        when (panel) {
                            TtsPanel.ENGINE -> TtsEnginePanel(profile, busy, model::edit)
                            TtsPanel.VOICE -> TtsVoicePanel(
                                profile, busy, lookup,
                                onQuery = { lookup = !lookup },
                                voices = voices, error = lookupError, edit = model::edit,
                            )
                            TtsPanel.ADVANCED -> TtsAdvancedSettings(
                                profile, !busy, { field, invalid -> invalidFields[field] = invalid }, model::edit,
                            )
                            TtsPanel.TEST -> SpeechConfigCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    KiyoriSemanticIconBadge(
                                        imageVector = Icons.Outlined.RecordVoiceOver,
                                        tone = KiyoriSemanticTone.PURPLE,
                                        contentDescription = null,
                                        containerSize = 34.dp,
                                        iconSize = 18.dp,
                                        toneIsAuthoritative = true,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.ki_voice_test_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.primaryText,
                                        )
                                        Text(
                                            text = stringResource(R.string.ki_voice_preview_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                    testState.artifact?.let { artifact ->
                                        AssistantStatusPill(
                                            text = stringResource(R.string.ki_voice_elapsed, artifact.elapsedMs),
                                            tone = KiyoriSemanticTone.GREEN,
                                        )
                                    }
                                }
                                SettingsTextField(
                                    title = stringResource(R.string.ki_voice_preview_text),
                                    value = testText, singleLine = false, minLines = 3, maxLines = 6,
                                    enabled = !busy, onValueChange = { testText = it },
                                )
                                if (testState.busy) {
                                    LinearProgressIndicator(
                                        strokeCap = StrokeCap.Round,
                                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = testState.stage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                            modifier = Modifier.weight(1f),
                                        )
                                        TextButton(onClick = test::cancel) {
                                            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    }
                                } else {
                                    Button(
                                        onClick = { test.synthesize(profile, testText) },
                                        enabled = !busy && issue == null && testText.isNotBlank(),
                                        shape = KiyoriUiShapes.control,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                                    ) {
                                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.ki_voice_synth))
                                    }
                                    if (testState.stage.isNotBlank()) {
                                        Text(
                                            text = testState.stage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText,
                                        )
                                    }
                                }
                                testState.error?.let { err ->
                                    AssistantInlineBanner(message = err, tone = KiyoriSemanticTone.RED)
                                }
                                testState.artifact?.let { artifact ->
                                    TtsAudioPreview(artifact, !busy) {
                                        test.prepareExport()?.let {
                                            try {
                                                exporting = true
                                                exporter.launch(it)
                                            } catch (_: Exception) {
                                                exporting = false
                                                test.cancelExport()
                                                test.reportError(context.getString(R.string.ki_voice_save_failed))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    issue?.let {
                        AssistantInlineBanner(
                            message = stringResource(it),
                            tone = KiyoriSemanticTone.RED,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (dirty) {
                            Button(
                                onClick = { model.save { feedback.show(context.getString(R.string.ki_voice_saved)) } },
                                enabled = canSave,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(if (creating) R.string.ki_voice_save else R.string.ki_voice_update))
                            }
                        }
                        OutlinedButton(
                            onClick = { guard(onWorkbench) },
                            enabled = !busy,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ki_voice_open))
                        }
                    }
                }
            }
        }
    }
    if (add) {
        var name by rememberSaveable { mutableStateOf("") }
        var type by rememberSaveable { mutableStateOf(VoiceServiceType.SIMPLE_TTS) }
        KiyoriAlertDialog(
            onDismissRequest = { add = false },
            title = { Text(stringResource(R.string.ki_voice_new_profile)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsTextField(title = stringResource(R.string.ki_voice_default_name), value = name, onValueChange = { name = it })
                    SpeechProfileDropdown(ttsTitle(type), !busy, VoiceServiceType.entries.map {
                        it.name to ttsTitle(it)
                    }, type.name) { type = VoiceServiceType.valueOf(it) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { model.create(name, type); add = false; panel = TtsPanel.ENGINE; epoch++ },
                    enabled = !busy && state.snapshot != null && name.isNotBlank(),
                ) { Text(stringResource(R.string.ki_voice_new_draft)) }
            },
            dismissButton = { TextButton(onClick = { add = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    leave?.let { action ->
        KiyoriAlertDialog(
            onDismissRequest = { if (!state.saving) leave = null },
            title = { Text(stringResource(R.string.ki_voice_unsaved)) },
            text = { Text(state.error ?: stringResource(R.string.ki_voice_leave)) },
            confirmButton = {
                TextButton(onClick = {
                    model.save {
                        leave = null
                        if (scope.isActive) action()
                    }
                }, enabled = canSave) { Text(stringResource(R.string.ki_voice_save_next)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { discard(); leave = null; action() }) {
                    Text(stringResource(R.string.ki_voice_revert))
                }
            },
        )
    }
}
