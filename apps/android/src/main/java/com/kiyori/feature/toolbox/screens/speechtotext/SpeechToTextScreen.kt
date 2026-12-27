package com.kiyori.feature.toolbox.screens.speechtotext

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.SttProfile
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.integration.ai.onboarding.launchKiyoriApplicationPermissionSettings
import com.kiyori.runtime.api.speech.SherpaSttModels
import com.kiyori.runtime.api.speech.SpeechPcmAudio
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.ui.speech.SherpaSttModelCard
import com.kiyori.ui.speech.SpeechCapabilityBadges
import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import com.kiyori.ui.speech.SpeechProfilesViewModel
import com.kiyori.ui.speech.descriptionRes
import com.kiyori.ui.speech.languageLabelRes
import com.kiyori.ui.speech.supportedLanguages
import com.kiyori.ui.speech.titleRes
import com.kiyori.ui.speech.validateSpeechProfile
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class TranscriptionStopAction { STOP, STOP_AND_RETURN }

// 每次点按拥有独立的回调身份。配置可能含凭据，只保存在当前页面的内存中。
internal class RecordingPermissionRequest(val profile: SttProfile, val language: String) {
    fun matches(current: SttProfile?, selectedLanguage: String, saving: Boolean, sherpaReady: Boolean): Boolean =
        !saving && current == profile && selectedLanguage == language &&
            (profile.serviceType != SpeechServiceType.SHERPA_NCNN || sherpaReady) &&
            validateSpeechProfile(profile.serviceType, profile.httpConfig) == null &&
            profile.serviceType.supportedLanguages().let { it.isEmpty() || language in it }
}

internal class RecordingPermissionSlot {
    var pending by mutableStateOf<RecordingPermissionRequest?>(null)
        private set

    fun begin(profile: SttProfile, language: String) {
        if (pending == null) pending = RecordingPermissionRequest(profile, language)
    }

    fun consume(request: RecordingPermissionRequest): Boolean {
        if (pending !== request) return false
        clear()
        return true
    }

    fun clear() { pending = null }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SpeechToTextScreen(
    onSettings: () -> Unit,
    onBack: () -> Unit,
    model: SpeechToTextViewModel = viewModel(key = "speech-workbench"),
    profilesModel: SpeechProfilesViewModel = viewModel(key = "speech-profiles"),
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val scope = rememberCoroutineScope()
    val state by model.state.collectAsState()
    val profiles by profilesModel.state.collectAsState()
    val sherpaModelState by SherpaSttModels.state.collectAsState()
    val profile = state.activeProfile ?: profiles.snapshot?.current
    val currentScreen = LocalIsCurrentScreen.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var fileMode by rememberSaveable { mutableStateOf(false) }
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var fileName by rememberSaveable { mutableStateOf("") }
    var fileSizeBytes by rememberSaveable { mutableLongStateOf(-1L) }
    var language by rememberSaveable { mutableStateOf("zh") }
    var clearDialog by rememberSaveable { mutableStateOf(false) }
    var stopAction by rememberSaveable { mutableStateOf<TranscriptionStopAction?>(null) }
    var exitAfterCancel by remember { mutableStateOf(false) }
    val permissionSlot = remember(lifecycleOwner, model, profilesModel) { RecordingPermissionSlot() }
    var exporting by remember { mutableStateOf(false) }

    val supportedLanguages = remember(profile?.serviceType) {
        profile?.serviceType?.supportedLanguages().orEmpty()
    }
    LaunchedEffect(supportedLanguages) {
        if (supportedLanguages.isNotEmpty() && language !in supportedLanguages) {
            language = if ("zh" in supportedLanguages) "zh" else supportedLanguages.first()
        }
    }

    val profileValidationRes = remember(profile) {
        profile?.let { validateSpeechProfile(it.serviceType, it.httpConfig) }
    }
    val fileExceedsLimit = fileMode && fileSizeBytes > SpeechPcmAudio.MAX_BYTES

    fun hasMicrophonePermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    DisposableEffect(lifecycleOwner, model, permissionSlot, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    permissionSlot.clear()
                    model.cancel()
                }
                Lifecycle.Event.ON_RESUME -> {
                    // 从应用详情页回来只更新提示，录音必须由用户重新发起。
                    if (model.state.value.microphoneDenied && hasMicrophonePermission()) model.onMicrophoneGranted()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            permissionSlot.clear()
            model.cancel()
        }
    }
    DisposableEffect(currentScreen, permissionSlot) {
        onDispose { permissionSlot.clear() }
    }
    LaunchedEffect(currentScreen) { if (!currentScreen) model.cancel() }
    LaunchedEffect(state.busy, exitAfterCancel) {
        if (!state.busy && exitAfterCancel) {
            exitAfterCancel = false
            onBack()
        }
    }
    fun requestStopAndReturn() {
        if (!exitAfterCancel) stopAction = TranscriptionStopAction.STOP_AND_RETURN
    }
    BackHandler(enabled = currentScreen && (state.busy || exitAfterCancel || exporting || profiles.saving)) {
        if (state.busy) requestStopAndReturn()
    }

    // 不复用旧 launcher，避免离场后迟到的授权结果消费新一轮请求。
    permissionSlot.pending?.let { request ->
        key(request) {
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (!permissionSlot.consume(request) || !currentScreen || fileMode ||
                    !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || model.state.value.busy
                ) return@rememberLauncherForActivityResult
                val latest = profilesModel.state.value
                when {
                    !granted || !hasMicrophonePermission() ->
                        model.reportMicrophoneDenied(localizedResources.getString(R.string.speech_stt_mic_denied))
                    !request.matches(latest.snapshot?.current, language, latest.saving, SherpaSttModels.state.value.isReady) ->
                        model.reportError(localizedResources.getString(R.string.speech_stt_record_again))
                    else -> model.start(request.profile, request.language)
                }
            }
            LaunchedEffect(request) {
                if (permissionSlot.pending !== request) return@LaunchedEffect
                if (!currentScreen || fileMode || model.state.value.busy ||
                    !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                ) {
                    permissionSlot.consume(request)
                    return@LaunchedEffect
                }
                try {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    if (permissionSlot.consume(request)) {
                        model.reportError(localizedResources.getString(R.string.kiyori_settings_operation_failed))
                    }
                }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null && !state.busy) {
            uri = selected
            fileName = ""
            fileSizeBytes = -1L
            scope.launch {
                val metadata = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.query(
                            selected,
                            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                                val resolvedName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                                val resolvedSize = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                                resolvedName to resolvedSize
                            } else {
                                "" to -1L
                            }
                        } ?: ("" to -1L)
                    } catch (_: Exception) {
                        "" to -1L
                    }
                }
                if (uri == selected) {
                    fileName = metadata.first
                    fileSizeBytes = metadata.second
                }
            }
        }
    }
    val feedback = rememberKiyoriSnackbarFeedback()
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { target ->
        val text = model.takeExport()
        if (target != null && text != null) {
            exporting = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        checkNotNull(context.contentResolver.openOutputStream(target, "wt")).bufferedWriter(Charsets.UTF_8).use { it.write(text) }
                    }
                    feedback.show(localizedResources.getString(R.string.speech_stt_saved))
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (_: Exception) { model.reportError(localizedResources.getString(R.string.speech_stt_export_failed))
                } finally { exporting = false }
            }
        }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_speech_to_text),
        snackbarHostState = feedback.hostState,
        onBack = {
            if (state.busy) requestStopAndReturn()
            else if (!exitAfterCancel && !exporting && !profiles.saving) onBack()
        },
        headerAction = {
            IconButton(onClick = onSettings, enabled = !state.busy && !profiles.saving && !exporting) {
                Icon(Icons.Outlined.Settings, stringResource(R.string.speech_stt_manage))
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 模式分段切换（录音听写 / 文件转写）
                KiyoriSegmentedPill(
                    options = listOf(
                        KiyoriSegmentedOption(value = false, label = stringResource(R.string.speech_stt_record_tab)),
                        KiyoriSegmentedOption(value = true, label = stringResource(R.string.speech_stt_file_tab)),
                    ),
                    selectedValue = fileMode,
                    onSelect = {
                        if (!state.busy) {
                            if (it) permissionSlot.clear()
                            fileMode = it
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                // 识别配置卡片
                SpeechConfigCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.speech_stt_service),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        profile?.let {
                            SpeechCapabilityBadges(type = it.serviceType)
                        }
                    }

                    SpeechProfileDropdown(
                        value = profile?.name ?: stringResource(R.string.speech_stt_loading),
                        enabled = !state.busy && !profiles.saving,
                        selectedId = profile?.id,
                        options = profiles.snapshot?.profiles.orEmpty().map {
                            it.id to (it.name + " · " + stringResource(it.serviceType.titleRes()))
                        },
                        onSelect = profilesModel::select,
                    )

                    profile?.let { selected ->
                        Text(
                            text = stringResource(selected.serviceType.descriptionRes()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // 本地 Sherpa NCNN 模型按需下载/离线导入卡片
                        if (selected.serviceType == SpeechServiceType.SHERPA_NCNN) {
                            SherpaSttModelCard(
                                allowDelete = false,
                                enabled = !state.busy && !profiles.saving,
                                onFeedback = feedback::show,
                            )
                        }

                        // 配置不完整内联提醒 + 快速跳转设置
                        if (profileValidationRes != null) {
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
                                        imageVector = Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(profileValidationRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = onSettings,
                                        enabled = !state.busy && !profiles.saving
                                    ) {
                                        Text(stringResource(R.string.speech_stt_configure_now))
                                    }
                                }
                            }
                        }

                        // 动态语言选项（仅展示所选引擎实际支持的语种）
                        if (supportedLanguages.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.speech_stt_language),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    supportedLanguages.forEach { code ->
                                        KiyoriCapsuleChip(
                                            label = stringResource(languageLabelRes(code)),
                                            selected = language == code,
                                            onClick = { language = code },
                                            enabled = !state.busy,
                                            compact = true,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 音频文件选择器卡片 / 录音提示
                    AnimatedContent(
                        targetState = fileMode,
                        transitionSpec = {
                            KiyoriMotion.sharedHorizontalTransition(forward = targetState, reducedMotion = reducedMotion)
                        },
                        label = "sttInputMode",
                    ) { isFileMode ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isFileMode) {
                                if (uri != null) {
                                    Surface(
                                        shape = KiyoriUiShapes.control,
                                        color = if (fileExceedsLimit) {
                                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow
                                        },
                                        border = BorderStroke(
                                            1.dp,
                                            if (fileExceedsLimit) {
                                                MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Surface(
                                                    shape = KiyoriUiShapes.control,
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                    modifier = Modifier.size(38.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.AudioFile,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = fileName.ifBlank { stringResource(R.string.speech_stt_file_tab) },
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    if (fileSizeBytes >= 0L) {
                                                        Text(
                                                            text = formatAudioFileSize(fileSizeBytes),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (fileExceedsLimit) {
                                                                MaterialTheme.colorScheme.error
                                                            } else {
                                                                MaterialTheme.colorScheme.onSurfaceVariant
                                                            }
                                                        )
                                                    }
                                                }
                                                TextButton(
                                                    onClick = { picker.launch(arrayOf("audio/*")) },
                                                    enabled = !state.busy
                                                ) {
                                                    Text(stringResource(R.string.speech_stt_change_file))
                                                }
                                                IconButton(
                                                    onClick = {
                                                        uri = null
                                                        fileName = ""
                                                        fileSizeBytes = -1L
                                                    },
                                                    enabled = !state.busy,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Close,
                                                        contentDescription = stringResource(R.string.speech_stt_clear_file),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                            if (fileExceedsLimit) {
                                                Text(
                                                    text = stringResource(R.string.speech_stt_file_too_large),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { picker.launch(arrayOf("audio/*")) },
                                        enabled = !state.busy,
                                        shape = KiyoriUiShapes.control,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.AudioFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.speech_stt_select_file))
                                    }
                                    Text(
                                        text = stringResource(R.string.speech_stt_no_file),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.speech_stt_input_limits),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 错误提示横幅
                (state.error ?: profiles.error)?.let { message ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = KiyoriUiShapes.card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = message,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            if (state.microphoneDenied) {
                                TextButton(
                                    enabled = !state.busy && permissionSlot.pending == null,
                                    onClick = {
                                        try {
                                            launchKiyoriApplicationPermissionSettings(context)
                                        } catch (_: RuntimeException) {
                                            model.reportMicrophoneDenied(localizedResources.getString(R.string.cannot_open_permission_settings))
                                        }
                                    },
                                ) { Text(stringResource(R.string.speech_stt_manage_mic)) }
                            }
                            IconButton(
                                onClick = { model.dismissError(); profilesModel.dismissError() },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.speech_stt_error_dismiss),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                if (profiles.snapshot == null && profiles.error != null) {
                    TextButton(onClick = profilesModel::reload) {
                        Text(stringResource(R.string.speech_stt_reload))
                    }
                }

                // 实时流式中间预览条（仅预览，最终确认后才追加到下方正文）
                AnimatedVisibility(
                    visible = state.interimText.isNotBlank(),
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.speech_stt_live_preview),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = state.interimText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // 转写正文卡片
                SpeechConfigCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.speech_stt_document),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        KiyoriStatusBadge(
                            label = stringResource(R.string.speech_stt_characters, state.text.length),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    SettingsTextField(
                        title = "",
                        value = state.text,
                        onValueChange = model::editText,
                        readOnly = state.busy,
                        singleLine = false,
                        placeholder = stringResource(R.string.speech_stt_placeholder),
                        minLines = 5,
                        maxLines = 12
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TextButton(
                            enabled = state.text.isNotBlank(),
                            onClick = {
                                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                    .setPrimaryClip(
                                        ClipData.newPlainText(
                                            localizedResources.getString(R.string.speech_stt_document),
                                            state.text
                                        )
                                    )
                                feedback.show(localizedResources.getString(R.string.speech_stt_copied))
                            }
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.speech_stt_copy))
                        }
                        TextButton(
                            enabled = state.text.isNotBlank() && !state.busy,
                            onClick = {
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, state.text),
                                        null
                                    )
                                )
                            }
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.speech_stt_share))
                        }
                        TextButton(
                            enabled = state.text.isNotBlank() && !state.busy && !exporting,
                            onClick = { model.prepareExport(); exporter.launch("transcription.txt") }
                        ) {
                            Icon(Icons.Outlined.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.speech_stt_save))
                        }
                        TextButton(
                            onClick = { clearDialog = true },
                            enabled = !state.busy && (state.text.isNotEmpty() || state.elapsedMillis > 0),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.speech_stt_clear))
                        }
                    }
                }
            }

            // 底部常驻工作台操作坞
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier
                        .navigationBarsPadding()
                        .widthIn(max = 840.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WorkbenchPhaseStatusRow(
                        phase = state.phase,
                        elapsedMillis = state.elapsedMillis
                    )

                    if (state.phase == TranscriptionPhase.RECORDING) {
                        RecordingWaveformBar(
                            volume = state.volume,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp)
                        )
                    } else if (state.busy) {
                        val progress = state.progress
                        if (progress != null && progress < 1f) {
                            LinearProgressIndicator(
                                progress = { progress },
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            LinearProgressIndicator(
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isRecordingPhase = state.phase == TranscriptionPhase.RECORDING
                        val localModelReady = profile?.serviceType != SpeechServiceType.SHERPA_NCNN || sherpaModelState.isReady
                        val primaryEnabled = profile != null &&
                            permissionSlot.pending == null &&
                            !profiles.saving &&
                            (isRecordingPhase || (!state.busy && localModelReady)) &&
                            (!fileMode || (uri != null && !fileExceedsLimit))

                        Button(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = KiyoriUiShapes.control,
                            colors = if (isRecordingPhase) {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                            enabled = primaryEnabled,
                            onClick = {
                                if (isRecordingPhase) model.finishRecording()
                                else if (permissionSlot.pending == null) profile?.let { selected ->
                                    val problem = validateSpeechProfile(selected.serviceType, selected.httpConfig)
                                    if (problem != null) model.reportError(localizedResources.getString(problem))
                                    else if (fileMode) model.start(selected, language, uri)
                                    else {
                                        val latest = profilesModel.state.value
                                        if (!currentScreen || model.state.value.busy ||
                                            !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                                        ) return@let
                                        if (!RecordingPermissionRequest(selected, language).matches(
                                                latest.snapshot?.current, language, latest.saving, SherpaSttModels.state.value.isReady
                                            )
                                        ) {
                                            model.reportError(localizedResources.getString(R.string.speech_stt_record_again))
                                        } else if (hasMicrophonePermission()) {
                                            model.start(selected, language)
                                        } else {
                                            permissionSlot.begin(selected, language)
                                        }
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = when {
                                    isRecordingPhase -> Icons.Outlined.Stop
                                    fileMode -> Icons.Outlined.GraphicEq
                                    else -> Icons.Outlined.Mic
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    if (isRecordingPhase) R.string.speech_stt_finish_record
                                    else if (fileMode) R.string.speech_stt_start_file
                                    else R.string.speech_stt_start_record
                                )
                            )
                        }

                        if (state.busy) {
                            OutlinedButton(
                                onClick = { stopAction = TranscriptionStopAction.STOP },
                                enabled = state.phase != TranscriptionPhase.CANCELLING,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(stringResource(R.string.speech_stt_cancel))
                            }
                        }
                    }
                }
            }
        }
    }

    if (clearDialog) KiyoriConfirmDialog(
        title = stringResource(R.string.speech_stt_clear_confirm),
        message = stringResource(R.string.speech_stt_clear_detail),
        confirmText = stringResource(R.string.speech_stt_clear),
        destructive = true,
        busy = state.busy,
        onConfirm = { model.clear(); clearDialog = false },
        onDismiss = { clearDialog = false },
    )
    stopAction?.let { action ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.speech_stt_cancel_confirm),
            message = stringResource(R.string.speech_stt_cancel_detail),
            confirmText = stringResource(R.string.speech_stt_cancel_confirm),
            dismissText = stringResource(R.string.speech_stt_keep_working),
            destructive = true,
            onConfirm = {
                stopAction = null
                // 识别可能在弹窗打开时完成，只有确认后才允许自动返回。
                exitAfterCancel = action == TranscriptionStopAction.STOP_AND_RETURN
                model.cancel()
            },
            onDismiss = { stopAction = null },
        )
    }
}

@Composable
private fun WorkbenchPhaseStatusRow(
    phase: TranscriptionPhase,
    elapsedMillis: Long
) {
    val colors = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    val dotColor by animateColorAsState(
        targetValue = when (phase) {
            TranscriptionPhase.RECORDING -> colors.error
            TranscriptionPhase.PREPARING, TranscriptionPhase.DECODING, TranscriptionPhase.TRANSCRIBING -> colors.primary
            TranscriptionPhase.CANCELLING -> colors.tertiary
            TranscriptionPhase.IDLE -> colors.outline
        },
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "workbench_phase_dot"
    )
    val pulseAlpha = if (phase != TranscriptionPhase.IDLE && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "workbench_status_pulse")
        val animated by transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "workbench_pulse_alpha"
        )
        animated
    } else if (phase != TranscriptionPhase.IDLE) {
        1f
    } else {
        0.7f
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(pulseAlpha)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = stringResource(
                    when (phase) {
                        TranscriptionPhase.IDLE -> R.string.speech_stt_ready
                        TranscriptionPhase.PREPARING -> R.string.speech_stt_preparing
                        TranscriptionPhase.RECORDING -> R.string.speech_stt_recording
                        TranscriptionPhase.DECODING -> R.string.speech_stt_decoding
                        TranscriptionPhase.TRANSCRIBING -> R.string.speech_stt_transcribing
                        TranscriptionPhase.CANCELLING -> R.string.speech_stt_cancelling
                    }
                ),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = String.format(Locale.US, "%02d:%02d", elapsedMillis / 60000, elapsedMillis / 1000 % 60),
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun RecordingWaveformBar(
    volume: Float,
    modifier: Modifier = Modifier
) {
    val barCount = 32
    val samples = remember {
        mutableStateListOf<Float>().apply {
            repeat(barCount) { add(0.08f) }
        }
    }
    LaunchedEffect(volume) {
        if (samples.isNotEmpty()) {
            samples.removeAt(0)
            samples.add(volume.coerceIn(0.06f, 1f))
        }
    }
    val activeColor = MaterialTheme.colorScheme.primary
    val subtleColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)

    Canvas(modifier = modifier) {
        val gap = 3.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
        val minBarHeight = 4.dp.toPx()
        val maxBarHeight = size.height
        val centerY = size.height / 2f

        samples.forEachIndexed { index, amp ->
            val x = index * (barWidth + gap)
            val height = (minBarHeight + amp * (maxBarHeight - minBarHeight)).coerceIn(minBarHeight, maxBarHeight)
            val top = centerY - height / 2f
            val isRecent = index >= barCount - 8
            drawRoundRect(
                color = if (isRecent) activeColor else subtleColor,
                topLeft = Offset(x, top),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

private fun formatAudioFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}
