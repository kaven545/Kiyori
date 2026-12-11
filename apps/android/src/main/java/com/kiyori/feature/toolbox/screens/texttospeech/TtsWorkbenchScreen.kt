package com.kiyori.feature.toolbox.screens.texttospeech

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import com.kiyori.runtime.api.voice.relay.KiyoriHttpTtsRelayServer
import com.kiyori.runtime.api.voice.relay.KiyoriTtsRelayConfig
import com.kiyori.runtime.api.voice.relay.TtsRelayLogEntry
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import com.kiyori.ui.speech.TtsAudioPreview
import com.kiyori.ui.speech.TtsProfilesViewModel
import com.kiyori.ui.speech.TtsRelayUiState
import com.kiyori.ui.speech.TtsRelayViewModel
import com.kiyori.ui.speech.TtsWorkbenchViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TtsWorkbenchScreen(onSettings: () -> Unit, onBack: () -> Unit) {
    val model: TtsWorkbenchViewModel = viewModel(key = "tts-workbench")
    val profilesModel: TtsProfilesViewModel = viewModel(key = "tts-profiles")
    val relayModel: TtsRelayViewModel = viewModel(key = "tts-relay")
    val state by model.state.collectAsState()
    val profiles by profilesModel.state.collectAsState()
    val relayState by relayModel.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = LocalIsCurrentScreen.current

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var fileMode by rememberSaveable { mutableStateOf(false) }
    var encoding by rememberSaveable { mutableStateOf("UTF-8") }
    var mp3 by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exported by remember { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    var exit by rememberSaveable { mutableStateOf(false) }
    var clearRelayLogsDialog by rememberSaveable { mutableStateOf(false) }
    var exitAfterCancel by remember { mutableStateOf(false) }
    val reducedMotion = rememberKiyoriReducedMotion()
    val busy = state.busy || profiles.saving || exporting
    val profile = profiles.snapshot?.current
    val textOverLimit = state.text.length > 50_000

    BackHandler(enabled = current && busy) { if (state.busy && !exitAfterCancel) exit = true }
    LaunchedEffect(state.busy, exitAfterCancel) {
        if (!state.busy && exitAfterCancel) { exitAfterCancel = false; onBack() }
    }
    LaunchedEffect(current) {
        if (current) {
            relayModel.refreshSystemEngineStatus()
            profilesModel.reload()
        } else {
            model.cancel()
            relayModel.stopPreview()
        }
    }
    DisposableEffect(model, relayModel, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> relayModel.refreshSystemEngineStatus()
                Lifecycle.Event.ON_STOP -> if (!exporting) {
                    model.cancel()
                    relayModel.stopPreview()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            model.cancel()
            relayModel.stopPreview()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) { exported = false; model.import(uri, encoding) }
    }
    val feedback = rememberKiyoriSnackbarFeedback()
    val exportWav = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        scope.launch {
            try {
                exported = model.exportTo(uri)
                if (exported) feedback.show("WAV 音频已导出")
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { model.reportError("导出失败，请检查目标目录和存储空间") }
            finally { exporting = false }
        }
    }
    val exportMp3 = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")) { uri ->
        scope.launch {
            try {
                exported = model.exportTo(uri)
                if (exported) feedback.show("MP3 音频已导出")
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { model.reportError("导出失败，请检查目标目录和存储空间") }
            finally { exporting = false }
        }
    }

    fun copyToClipboard(label: String, text: String, toast: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        feedback.show(toast)
    }

    fun openSystemTtsSettings() {
        val intents = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(android.provider.Settings.ACTION_SETTINGS),
        )
        for (intent in intents) {
            val launched = runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }
        feedback.show("无法打开系统文字转语音设置，请在系统设置中搜索「文字转语音」")
    }

    KiyoriSettingsWorkspacePage(
        title = "文本转语音 · 中转器",
        snackbarHostState = feedback.hostState,
        onBack = { if (state.busy && !exitAfterCancel) exit = true else if (!busy) onBack() },
        headerAction = {
            IconButton(onClick = onSettings, enabled = !busy) {
                Icon(Icons.Outlined.Settings, "语音引擎设置")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶部双模式分段切换：TTS 中转器 / 文本与文件合成
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {
                        SegmentedButtonDefaults.Icon(active = selectedTab == 0) {
                            Icon(Icons.Outlined.Hub, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    },
                ) {
                    Text("TTS 中转器", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {
                        SegmentedButtonDefaults.Icon(active = selectedTab == 1) {
                            Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    },
                ) {
                    Text("文本 / 文件合成", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        KiyoriMotion.sharedHorizontalTransition(
                            forward = targetState > initialState,
                            reducedMotion = reducedMotion,
                        )
                    },
                    label = "ttsWorkbenchTab",
                ) { activeTab ->
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (activeTab == 0) {
                            TtsRelayHubContent(
                                relayState = relayState,
                                profiles = profiles.snapshot?.profiles.orEmpty(),
                                currentProfile = profile,
                                busy = busy,
                                onSelectRelayProfile = relayModel::setRelayProfileId,
                                onToggleSystemTts = relayModel::setSystemTtsEnabled,
                                onOpenSystemTtsSettings = ::openSystemTtsSettings,
                                onToggleHttpServer = relayModel::toggleHttpServer,
                                onSaveHttpConfig = { port, token ->
                                    relayModel.saveHttpConfig(port, token)
                                    feedback.show("中转端口与令牌已保存")
                                },
                                onSelectFormat = relayModel::setDefaultFormat,
                                onPreview = { relayModel.previewRelay() },
                                onOpenVoiceSettings = onSettings,
                                onCopy = ::copyToClipboard,
                                onClearLogs = { clearRelayLogsDialog = true },
                            )
                        } else {
                            Text(
                                "输入文字或导入文档，使用 Kiyori 统一语音配置生成可试听、可导出的音频文件。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SpeechConfigCard {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("当前语音配置", style = MaterialTheme.typography.titleMedium)
                                    TextButton(onClick = onSettings, enabled = !busy) { Text("管理配置") }
                                }
                                SpeechProfileDropdown(
                                    value = profile?.name ?: "正在加载",
                                    enabled = !busy,
                                    options = profiles.snapshot?.profiles.orEmpty().map {
                                        it.id to "${it.name} · ${OfficialTtsPresets.title(it.serviceType)}"
                                    },
                                    selectedId = profile?.id,
                                    onSelect = profilesModel::select,
                                )
                                profile?.let {
                                    Text(
                                        "${OfficialTtsPresets.title(it.serviceType)} · ${it.httpConfig.voiceId.ifBlank { "引擎默认音色" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    OfficialTtsPresets.presets[it.serviceType]?.billing?.let { notice ->
                                        Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                profiles.error?.let {
                                    Text(it, color = MaterialTheme.colorScheme.error)
                                    TextButton(onClick = profilesModel::reload) { Text("重新读取") }
                                }
                            }
                            SpeechConfigCard {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = !fileMode, onClick = { fileMode = false }, label = { Text("输入文字") }, enabled = !busy)
                                    FilterChip(selected = fileMode, onClick = { fileMode = true }, label = { Text("文件转语音") }, enabled = !busy)
                                }
                                if (fileMode) {
                                    Text(
                                        "支持 TXT、Markdown、DOCX、含文字的 PDF；25 MiB / 50,000 字符。扫描 PDF 请先识别为文字。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    SpeechProfileDropdown(
                                        value = "文本编码：$encoding",
                                        enabled = !busy,
                                        options = listOf("UTF-8" to "UTF-8", "UTF-16LE" to "UTF-16 LE", "UTF-16BE" to "UTF-16 BE", "GB18030" to "GB18030（中文旧文件）"),
                                        selectedId = encoding,
                                        onSelect = { encoding = it },
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            picker.launch(
                                                arrayOf(
                                                    "text/plain",
                                                    "text/markdown",
                                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                                    "application/pdf",
                                                ),
                                            )
                                        },
                                        enabled = !busy,
                                        shape = KiyoriUiShapes.control,
                                    ) { Text("选择文件并提取文字") }
                                    if (state.source.isNotBlank()) Text(state.source, style = MaterialTheme.typography.bodySmall)
                                }
                                SettingsTextField(
                                    title = if (fileMode) "文件正文（可编辑）" else "需要合成的文字",
                                    value = state.text,
                                    onValueChange = { model.edit(it); exported = false },
                                    enabled = !busy,
                                    singleLine = false,
                                    minLines = 5,
                                    maxLines = 12,
                                    placeholder = "在这里输入或粘贴文字",
                                )
                                Text(
                                    if (textOverLimit) {
                                        "${state.text.length} / 50,000 字符 · 已超出上限，请精简文本后再合成"
                                    } else {
                                        "${state.text.length} / 50,000 字符 · 长文本按顺序完整合成"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (textOverLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                SpeechProfileDropdown(
                                    value = if (mp3) "MP3 · 较小文件" else "WAV · 无损音频",
                                    enabled = !busy,
                                    options = listOf("wav" to "WAV · 无损音频", "mp3" to "MP3 · 较小文件"),
                                    selectedId = if (mp3) "mp3" else "wav",
                                    onSelect = { mp3 = it == "mp3" },
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { profile?.let { exported = false; model.synthesize(it, mp3 = mp3) } },
                                        enabled = !busy && profile != null && state.text.isNotBlank() && !textOverLimit,
                                        shape = KiyoriUiShapes.control,
                                    ) { Text("生成语音") }
                                    OutlinedButton(
                                        onClick = { clear = true },
                                        enabled = !busy && (state.text.isNotBlank() || state.artifact != null),
                                        shape = KiyoriUiShapes.control,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    ) { Text("清空") }
                                    if (state.busy) {
                                        OutlinedButton(onClick = model::cancel, shape = KiyoriUiShapes.control) { Text("取消") }
                                    }
                                }
                                if (state.busy) {
                                    if (state.total > 0) {
                                        LinearProgressIndicator(
                                            progress = { state.completed.toFloat() / state.total },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    } else {
                                        LinearProgressIndicator(Modifier.fillMaxWidth())
                                    }
                                }
                                if (state.stage.isNotBlank()) Text(state.stage, style = MaterialTheme.typography.bodySmall)
                                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                            state.artifact?.let { artifact ->
                                SpeechConfigCard {
                                    Text("生成结果", style = MaterialTheme.typography.titleMedium)
                                    TtsAudioPreview(artifact, !busy) {
                                        model.prepareExport()?.let { filename ->
                                            exporting = true
                                            if (artifact.file.extension == "mp3") exportMp3.launch(filename) else exportWav.launch(filename)
                                        }
                                    }
                                    if (exported) Text("音频已导出", color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        "合成耗时 ${"%.1f".format(artifact.elapsedMs / 1000.0)} 秒",
                                        modifier = Modifier.fillMaxWidth(),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (clear) KiyoriConfirmDialog(
        title = "清空文字和生成结果？",
        message = "已导出的文件保留，原始文档不会被修改。",
        confirmText = "清空",
        destructive = true,
        busy = busy,
        onConfirm = { model.clear(); exported = false; clear = false },
        onDismiss = { clear = false },
    )
    if (exit) KiyoriConfirmDialog(
        title = "取消当前任务并返回？",
        message = "已发送的云端请求可能已经消耗额度。",
        confirmText = "取消任务并返回",
        dismissText = "继续合成",
        destructive = true,
        onConfirm = { exitAfterCancel = true; model.cancel(); exit = false },
        onDismiss = { exit = false },
    )
    if (clearRelayLogsDialog) KiyoriConfirmDialog(
        title = "清空中转请求记录？",
        message = "将清空当前显示的最近请求日志与统计，不影响已保存的语音配置。",
        confirmText = "清空记录",
        destructive = true,
        onConfirm = {
            relayModel.clearLogs()
            clearRelayLogsDialog = false
            feedback.show("已清空中转记录")
        },
        onDismiss = { clearRelayLogsDialog = false },
    )
}

@Composable
private fun TtsRelayHubContent(
    relayState: TtsRelayUiState,
    profiles: List<TtsProfile>,
    currentProfile: TtsProfile?,
    busy: Boolean,
    onSelectRelayProfile: (String) -> Unit,
    onToggleSystemTts: (Boolean) -> Unit,
    onOpenSystemTtsSettings: () -> Unit,
    onToggleHttpServer: (Boolean) -> Unit,
    onSaveHttpConfig: (Int, String) -> Unit,
    onSelectFormat: (String) -> Unit,
    onPreview: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onCopy: (label: String, text: String, toast: String) -> Unit,
    onClearLogs: () -> Unit,
) {
    val config = relayState.config
    val telemetry = relayState.telemetry
    val effectiveProfile = profiles.firstOrNull { it.id == config.relayProfileId } ?: currentProfile
    val recursionRisk = relayState.isSystemDefaultEngine && effectiveProfile?.serviceType == VoiceServiceType.SIMPLE_TTS

    var portInput by remember(config.httpPort) { mutableStateOf(config.httpPort.toString()) }
    var tokenInput by remember(config.httpAccessToken) { mutableStateOf(config.httpAccessToken) }

    Text(
        "将 Kiyori 统一管理的云端 / HTTP / 本地 VITS 语音能力封装为系统 TTS 引擎与本地 HTTP 中转服务，同时供「阅读」模块与手机上其他软件直接调用。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // 1. 中转语音源卡片
    SpeechConfigCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("统一语音源", style = MaterialTheme.typography.titleMedium)
            }
            TextButton(onClick = onOpenVoiceSettings, enabled = !busy) { Text("引擎与音色设置") }
        }
        val profileOptions = buildList {
            add("" to "跟随 Kiyori 当前活动配置（${currentProfile?.name ?: "默认"}）")
            profiles.forEach { item ->
                add(item.id to "${item.name} · ${OfficialTtsPresets.title(item.serviceType)}")
            }
        }
        val selectedLabel = if (config.relayProfileId.isBlank()) {
            "跟随 Kiyori 当前活动配置（${currentProfile?.name ?: "默认"}）"
        } else {
            profiles.firstOrNull { it.id == config.relayProfileId }
                ?.let { "${it.name} · ${OfficialTtsPresets.title(it.serviceType)}" }
                ?: "跟随 Kiyori 当前活动配置"
        }
        SpeechProfileDropdown(
            value = selectedLabel,
            enabled = !busy,
            options = profileOptions,
            selectedId = config.relayProfileId,
            onSelect = onSelectRelayProfile,
        )
        effectiveProfile?.let { active ->
            Text(
                "当前生效：${active.name} · ${OfficialTtsPresets.title(active.serviceType)} · ${active.httpConfig.voiceId.ifBlank { "默认音色" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (recursionRisk) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        "当前配置为「系统 TTS」，而 Kiyori 正是系统默认 TTS 引擎；继续中转会产生递归调用。请切换为豆包、MiniMax、MiMo、OpenAI、自定义 HTTP 或本地 VITS 配置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = onPreview,
                enabled = !busy && !relayState.previewing && !recursionRisk,
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (relayState.previewing) "正在试听…" else "一键试听测试")
            }
            OutlinedButton(
                onClick = onOpenVoiceSettings,
                enabled = !busy,
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("新增 / 编辑语音配置")
            }
        }
        relayState.previewMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        relayState.previewError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }

    // 2. Android 系统 TTS 引擎卡片
    SpeechConfigCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("Android 系统 TTS 引擎", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (relayState.isSystemDefaultEngine) {
                            "已选为系统默认引擎 · 其他软件可直接调用"
                        } else {
                            "在系统文字转语音设置中选择「Kiyori 语音引擎」"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (relayState.isSystemDefaultEngine) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Switch(
                checked = config.systemTtsEnabled,
                onCheckedChange = onToggleSystemTts,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onOpenSystemTtsSettings,
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("打开系统 TTS 设置")
            }
        }
        Text(
            "启用后，微信读书、静读天下、Legado、浏览器等任意支持系统朗读的软件均可直接选用 Kiyori 语音引擎，且在系统音色列表中可按配置单独切换。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    // 3. 本地 HTTP TTS 中转服务卡片
    SpeechConfigCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.Lan, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("本地 HTTP 中转服务", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (telemetry.httpServerRunning) {
                            "运行中 · http://127.0.0.1:${telemetry.httpPort}"
                        } else {
                            "已停止 · 仅监听本机回环 127.0.0.1"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (telemetry.httpServerRunning) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Switch(
                checked = telemetry.httpServerRunning,
                onCheckedChange = onToggleHttpServer,
            )
        }

        telemetry.httpError?.let { err ->
            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        val parsedPort = portInput.toIntOrNull()
        val portValid = parsedPort != null && parsedPort in 1024..65535
        val configDirty = portInput != config.httpPort.toString() || tokenInput != config.httpAccessToken

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            KiyoriOutlinedTextField(
                value = portInput,
                onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("监听端口") },
                placeholder = { Text(KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT.toString()) },
                isError = portInput.isNotEmpty() && !portValid,
                supportingText = if (portInput.isNotEmpty() && !portValid) {
                    { Text("端口需在 1024–65535 之间") }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            KiyoriOutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                modifier = Modifier.weight(1.4f),
                singleLine = true,
                label = { Text("访问令牌（可选）") },
                placeholder = { Text("留空则本机免鉴权") },
            )
        }
        if (configDirty) {
            Text(
                "参数有未保存修改，点击「保存参数」生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                SpeechProfileDropdown(
                    value = if (config.defaultFormat == KiyoriTtsRelayConfig.FORMAT_MP3) {
                        "默认返回格式：MP3"
                    } else {
                        "默认返回格式：WAV"
                    },
                    enabled = !busy,
                    options = listOf(
                        KiyoriTtsRelayConfig.FORMAT_WAV to "WAV（低延迟，推荐）",
                        KiyoriTtsRelayConfig.FORMAT_MP3 to "MP3（较小体积）",
                    ),
                    selectedId = config.defaultFormat,
                    onSelect = onSelectFormat,
                )
            }
            FilledTonalButton(
                onClick = {
                    val targetPort = parsedPort ?: KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT
                    onSaveHttpConfig(targetPort, tokenInput)
                },
                enabled = !busy && (portInput.isBlank() || portValid),
                shape = KiyoriUiShapes.control,
            ) {
                Text("保存参数")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        Text("一键导出给其他软件使用", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        val activePort = if (telemetry.httpServerRunning) telemetry.httpPort else config.httpPort
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val json = KiyoriHttpTtsRelayServer.buildLegadoHttpTtsJson(
                        name = "Kiyori 中转 · ${effectiveProfile?.name ?: "默认"}",
                        port = activePort,
                        token = config.httpAccessToken,
                        format = config.defaultFormat,
                    )
                    onCopy("Legado HTTP TTS JSON", json, "已复制阅读 HTTP TTS 导入 JSON")
                },
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制阅读 HTTP TTS JSON")
            }
            OutlinedButton(
                onClick = {
                    onCopy(
                        "OpenAI TTS Endpoint",
                        KiyoriHttpTtsRelayServer.buildOpenAiBaseUrl(activePort),
                        "已复制 OpenAI 兼容语音端点",
                    )
                },
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制 OpenAI 接口")
            }
            OutlinedButton(
                onClick = {
                    onCopy(
                        "HTTP GET URL Template",
                        KiyoriHttpTtsRelayServer.buildGetUrlTemplate(activePort, config.httpAccessToken, config.defaultFormat),
                        "已复制 GET 朗读模板地址",
                    )
                },
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制 GET 模板")
            }
        }

        Surface(
            shape = KiyoriUiShapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "GET  http://127.0.0.1:$activePort/tts?text=...&rate=1.0&format=${config.defaultFormat}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "POST http://127.0.0.1:$activePort/v1/audio/speech  (OpenAI TTS API)",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "GET  http://127.0.0.1:$activePort/v1/voices  |  /health",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // 4. 运行统计与实时中转日志卡片
    SpeechConfigCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("中转统计与最近请求", style = MaterialTheme.typography.titleMedium)
            if (telemetry.recentLogs.isNotEmpty()) {
                TextButton(
                    onClick = onClearLogs,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("清空记录") }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RelayMetricChip("总请求", telemetry.totalRequests.toString(), Modifier.weight(1f))
            RelayMetricChip("成功", telemetry.successRequests.toString(), Modifier.weight(1f))
            RelayMetricChip("失败", telemetry.failedRequests.toString(), Modifier.weight(1f))
            RelayMetricChip("均耗时", if (telemetry.averageLatencyMs > 0) "${telemetry.averageLatencyMs}ms" else "-", Modifier.weight(1f))
        }
        if (telemetry.recentLogs.isEmpty()) {
            Text(
                "暂无中转记录。在「内置阅读」朗读、使用系统 TTS 或外部软件调用 HTTP 接口后，这里会显示脱敏的请求耗时与状态。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                telemetry.recentLogs.take(10).forEach { entry ->
                    RelayLogRow(entry)
                }
            }
        }
    }
}

@Composable
private fun RelayMetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun RelayLogRow(entry: TtsRelayLogEntry) {
    val timeText = remember(entry.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(entry.timestampMs))
    }
    Surface(
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${entry.source.label} · ${entry.profileName}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "$timeText · ${entry.charCount}字 · ${entry.latencyMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (entry.succeeded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            entry.errorSummary?.let { err ->
                Text(
                    err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
