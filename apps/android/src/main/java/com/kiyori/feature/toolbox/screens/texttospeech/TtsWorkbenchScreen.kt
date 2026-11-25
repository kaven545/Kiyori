package com.kiyori.feature.toolbox.screens.texttospeech

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import com.kiyori.ui.speech.TtsAudioPreview
import com.kiyori.ui.speech.TtsProfilesViewModel
import com.kiyori.ui.speech.TtsWorkbenchViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TtsWorkbenchScreen(onSettings: () -> Unit, onBack: () -> Unit) {
    val model: TtsWorkbenchViewModel = viewModel(key = "tts-workbench")
    val profilesModel: TtsProfilesViewModel = viewModel(key = "tts-profiles")
    val state by model.state.collectAsState()
    val profiles by profilesModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = LocalIsCurrentScreen.current
    var fileMode by rememberSaveable { mutableStateOf(false) }
    var encoding by rememberSaveable { mutableStateOf("UTF-8") }
    var mp3 by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exported by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    var exit by remember { mutableStateOf(false) }
    var exitAfterCancel by remember { mutableStateOf(false) }
    val busy = state.busy || profiles.saving || exporting
    val profile = profiles.snapshot?.current
    BackHandler(enabled = current && busy) { if (state.busy && !exitAfterCancel) exit = true }
    LaunchedEffect(state.busy, exitAfterCancel) {
        if (!state.busy && exitAfterCancel) { exitAfterCancel = false; onBack() }
    }
    LaunchedEffect(current) { if (!current) model.cancel() }
    DisposableEffect(model, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP && !exporting) model.cancel() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); model.cancel() }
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
            } catch (error: Exception) { model.reportError("导出失败，请检查目标目录和存储空间") }
            finally { exporting = false }
        }
    }
    val exportMp3 = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")) { uri ->
        scope.launch {
            try {
                exported = model.exportTo(uri)
                if (exported) feedback.show("MP3 音频已导出")
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) { model.reportError("导出失败，请检查目标目录和存储空间") }
            finally { exporting = false }
        }
    }
    KiyoriSettingsWorkspacePage(
        title = "文本转语音",
        snackbarHostState = feedback.hostState,
        onBack = { if (state.busy && !exitAfterCancel) exit = true else if (!busy) onBack() },
        headerAction = { IconButton(onClick = onSettings, enabled = !busy) { Icon(Icons.Outlined.Settings, "语音设置") } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding(), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("输入文字或导入文件，生成可试听、可导出的语音。", style = MaterialTheme.typography.bodyMedium)
                SpeechConfigCard {
                    Text("语音配置", style = MaterialTheme.typography.titleMedium)
                    SpeechProfileDropdown(profile?.name ?: "正在加载", !busy, profiles.snapshot?.profiles.orEmpty().map {
                        it.id to "${it.name} · ${OfficialTtsPresets.title(it.serviceType)}"
                    }, profilesModel::select)
                    profile?.let {
                        Text("${OfficialTtsPresets.title(it.serviceType)} · ${it.httpConfig.voiceId.ifBlank { "引擎默认音色" }}", style = MaterialTheme.typography.bodySmall)
                        OfficialTtsPresets.presets[it.serviceType]?.billing?.let { notice -> Text(notice, style = MaterialTheme.typography.bodySmall) }
                    }
                    profiles.error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = profilesModel::reload) { Text("重新读取") } }
                }
                SpeechConfigCard {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !fileMode, onClick = { fileMode = false }, label = { Text("输入文字") }, enabled = !busy)
                        FilterChip(selected = fileMode, onClick = { fileMode = true }, label = { Text("文件转语音") }, enabled = !busy)
                    }
                    if (fileMode) {
                        Text("支持 TXT、Markdown、DOCX、含文字的 PDF；25 MiB / 50,000 字符。扫描 PDF 请先识别为文字。", style = MaterialTheme.typography.bodySmall)
                        SpeechProfileDropdown("文本编码：$encoding", !busy, listOf("UTF-8" to "UTF-8", "UTF-16LE" to "UTF-16 LE", "UTF-16BE" to "UTF-16 BE", "GB18030" to "GB18030（中文旧文件）")) { encoding = it }
                        OutlinedButton(onClick = { picker.launch(arrayOf("text/plain", "text/markdown", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/pdf")) }, enabled = !busy,
                            shape = KiyoriUiShapes.control) { Text("选择文件并提取文字") }
                        if (state.source.isNotBlank()) Text(state.source, style = MaterialTheme.typography.bodySmall)
                    }
                    SettingsTextField(title = if (fileMode) "文件正文（可编辑）" else "需要合成的文字", value = state.text,
                        onValueChange = { model.edit(it); exported = false }, enabled = !busy, singleLine = false, minLines = 5, maxLines = 12,
                        placeholder = "在这里输入或粘贴文字")
                    Text("${state.text.length} / 50,000 字符 · 长文本按顺序完整合成", style = MaterialTheme.typography.labelSmall)
                    SpeechProfileDropdown(if (mp3) "MP3 · 较小文件" else "WAV · 无损音频", !busy, listOf("wav" to "WAV · 无损音频", "mp3" to "MP3 · 较小文件")) { mp3 = it == "mp3" }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { profile?.let { exported = false; model.synthesize(it, mp3 = mp3) } }, enabled = !busy && profile != null && state.text.isNotBlank(), shape = KiyoriUiShapes.control) { Text("生成语音") }
                        OutlinedButton(onClick = { clear = true }, enabled = !busy && (state.text.isNotBlank() || state.artifact != null), shape = KiyoriUiShapes.control) { Text("清空") }
                        if (state.busy) OutlinedButton(onClick = model::cancel, shape = KiyoriUiShapes.control) { Text("取消") }
                    }
                    if (state.busy) {
                        if (state.total > 0) LinearProgressIndicator(progress = { state.completed.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (state.stage.isNotBlank()) Text(state.stage, style = MaterialTheme.typography.bodySmall)
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                state.artifact?.let { artifact -> SpeechConfigCard {
                    Text("生成结果", style = MaterialTheme.typography.titleMedium)
                    TtsAudioPreview(artifact, !busy) {
                        model.prepareExport()?.let { filename ->
                            exporting = true
                            if (artifact.file.extension == "mp3") exportMp3.launch(filename) else exportWav.launch(filename)
                        }
                    }
                    if (exported) Text("音频已导出", color = MaterialTheme.colorScheme.primary)
                    Text("合成耗时 ${"%.1f".format(artifact.elapsedMs / 1000.0)} 秒", modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        style = MaterialTheme.typography.labelSmall)
                } }
            }
        }
    }
    if (clear) KiyoriConfirmDialog(
        title = "清空文字和生成结果？", message = "已导出的文件保留，原始文档不会被修改。",
        confirmText = "清空", destructive = true, busy = busy,
        onConfirm = { model.clear(); exported = false; clear = false }, onDismiss = { clear = false },
    )
    if (exit) KiyoriConfirmDialog(
        title = "取消当前任务并返回？", message = "已发送的云端请求可能已经消耗额度。",
        confirmText = "取消任务并返回", dismissText = "继续合成",
        onConfirm = { exitAfterCancel = true; model.cancel(); exit = false }, onDismiss = { exit = false },
    )
}
