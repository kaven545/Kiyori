package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.voice.HttpTtsResponsePipelineStep
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.api.voice.*
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.ui.speech.*
import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Composable
internal fun TtsSettingsScreen(onBack: () -> Unit, onWorkbench: () -> Unit) {
    val model: TtsProfilesViewModel = viewModel(key = "tts-profiles")
    val test: TtsWorkbenchViewModel = viewModel(key = "tts-settings-test")
    val state by model.state.collectAsState()
    val testState by test.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val current = LocalIsCurrentScreen.current
    val profile = state.draft?.edited
    val invalidFields = remember { mutableStateMapOf<String, Boolean>() }
    var draftEpoch by remember { mutableIntStateOf(0) }
    val invalidJson = invalidFields.values.any { it }
    val invalidRules = profile?.cleanerRegexs?.any { runCatching { Regex(it) }.isFailure } == true
    val dirty = state.draft?.dirty == true || invalidJson
    var leave by remember { mutableStateOf<(() -> Unit)?>(null) }
    var add by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var newType by remember { mutableStateOf(VoiceServiceType.SIMPLE_TTS) }
    var delete by remember { mutableStateOf<String?>(null) }
    var reveal by remember { mutableStateOf(false) }
    var voices by remember(profile?.serviceType, profile?.id) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loadingVoices by remember { mutableStateOf(false) }
    var testText by remember { mutableStateOf("你好，欢迎使用 Kiyori。这里是文字转语音测试。") }
    var testStartMs by remember { mutableLongStateOf(0L) }
    var lastTestLatencyMs by remember { mutableStateOf<Long?>(null) }
    var saved by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val busy = state.saving || testState.busy || loadingVoices || exporting
    LaunchedEffect(testState.artifact, testState.busy) {
        if (!testState.busy && testStartMs > 0L && testState.artifact != null) {
            lastTestLatencyMs = (System.currentTimeMillis() - testStartMs).coerceAtLeast(1L)
            testStartMs = 0L
        } else if (!testState.busy && testState.error != null) {
            testStartMs = 0L
        }
    }
    LaunchedEffect(profile?.id, profile?.serviceType) { invalidFields.clear(); reveal = false; saved = false }
    fun guard(action: () -> Unit) { if (!busy) { if (dirty) leave = action else action() } }
    BackHandler(enabled = current) { if (testState.busy) test.cancel() else guard(onBack) }
    LaunchedEffect(current) { if (!current) test.cancel() }
    DisposableEffect(test) { onDispose { test.cancel() } }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { target ->
        scope.launch {
            try { test.exportTo(target) } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) { test.reportError("导出失败，请检查目标目录和存储空间") }
            finally { exporting = false }
        }
    }
    KiyoriSettingsWorkspacePage(title = stringResource(R.string.screen_title_text_to_speech), onBack = { guard(onBack) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // 顶部当前音色与并发流式状态摘要卡
                profile?.let { activeProfile ->
                    val currentVoice = if (activeProfile.serviceType == VoiceServiceType.VITS_TTS) {
                        activeProfile.vitsConfig.speakerId.ifBlank { "默认说话人" }
                    } else {
                        activeProfile.httpConfig.voiceId.ifBlank { "默认音色" }
                    }
                    SpeechConfigCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.RecordVoiceOver,
                                tone = KiyoriSemanticTone.PURPLE,
                                contentDescription = null,
                                containerSize = 44.dp,
                                iconSize = 22.dp,
                                toneIsAuthoritative = true,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "${activeProfile.name} · ${OfficialTtsPresets.title(activeProfile.serviceType)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = buildString {
                                        append("音色：$currentVoice · 语速 ${"%.2f".format(activeProfile.speechRate)}×")
                                        lastTestLatencyMs?.let { append(" · 实测合成 ${it}ms") }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = "已启用自适应首句快切与 3 路并发预取管线，长段回复播报自动消除句间等待。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text("管理朗读与合成使用的语音配置。编辑后保存；测试使用当前草稿，不更改已保存配置。", style = MaterialTheme.typography.bodyMedium)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = model::reload, enabled = !busy) { Text("重新读取") } }
                SpeechConfigCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("语音配置", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { guard { add = true } }, enabled = !busy && state.snapshot != null, shape = KiyoriUiShapes.control) { Text("新建") }
                    }
                    SpeechProfileDropdown(state.snapshot?.current?.name ?: "正在加载", !busy,
                        state.snapshot?.profiles.orEmpty().map { it.id to "${it.name} · ${OfficialTtsPresets.title(it.serviceType)}" }) { id -> guard { model.select(id); saved = false } }
                    var deleting by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { deleting = true }, enabled = !busy && state.snapshot?.profiles.orEmpty().size > 1) { Text("删除其他配置") }
                        DropdownMenu(deleting, onDismissRequest = { deleting = false }) {
                            state.snapshot?.profiles?.filter { it.id != state.snapshot?.current?.id }?.forEach { item ->
                                DropdownMenuItem(text = { Text(item.name) }, onClick = { deleting = false; delete = item.id })
                            }
                        }
                    }
                }
                if (profile != null) {
                    fun edit(change: (TtsProfile) -> TtsProfile) { saved = false; model.edit(change) }
                    SpeechConfigCard {
                        Text("引擎与平台", style = MaterialTheme.typography.titleMedium)
                        SettingsTextField(title = "配置名称", value = profile.name, enabled = !busy, onValueChange = { edit { p -> p.copy(name = it) } })
                        SpeechProfileDropdown(OfficialTtsPresets.title(profile.serviceType), !busy,
                            VoiceServiceType.entries.map { it.name to OfficialTtsPresets.title(it) }) { id ->
                            val type = VoiceServiceType.valueOf(id)
                            edit { if (it.serviceType == type) it else it.copy(serviceType = type, httpConfig = OfficialTtsPresets.config(type)) }
                        }
                        OfficialTtsPresets.presets[profile.serviceType]?.let { preset ->
                            Text(preset.billing, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { uriHandler.openUri(preset.documentation) }) { Text("官方文档与音色说明") }
                        }
                        if (profile.serviceType == VoiceServiceType.SIMPLE_TTS) Text("使用设备已安装的 TTS 引擎与语言包；网络音色是否收费由系统引擎决定。", style = MaterialTheme.typography.bodySmall)
                        if (profile.serviceType !in setOf(VoiceServiceType.SIMPLE_TTS, VoiceServiceType.VITS_TTS, VoiceServiceType.XFYUN_WEB_TTS, VoiceServiceType.DOUBAO_WEB_TTS)) {
                            SettingsTextField(title = "服务地址", value = profile.httpConfig.urlTemplate, enabled = !busy, onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(urlTemplate = it)) } })
                            SettingsTextField(title = if (profile.serviceType == VoiceServiceType.XFYUN_TTS) "APIPassword / APIKey" else "API Key", value = profile.httpConfig.apiKey,
                                enabled = !busy, onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(apiKey = it)) } },
                                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(), trailingContent = {
                                    IconButton(onClick = { reveal = !reveal }) { Icon(if (reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, "显示或隐藏凭据") }
                                })
                            if (profile.serviceType == VoiceServiceType.XFYUN_TTS) {
                                SettingsTextField(title = "AppID", value = profile.httpConfig.appId, enabled = !busy, onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(appId = it)) } })
                                SettingsTextField(title = "APISecret（使用 APIPassword 时留空）", value = profile.httpConfig.apiSecret, enabled = !busy,
                                    visualTransformation = PasswordVisualTransformation(), onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(apiSecret = it)) } })
                            }
                            if (profile.serviceType == VoiceServiceType.VOLCENGINE_TTS) SettingsTextField(title = "资源 ID", value = profile.httpConfig.resourceId, enabled = !busy,
                                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(resourceId = it)) } })
                            else if (profile.serviceType != VoiceServiceType.XFYUN_TTS) SettingsTextField(title = if (profile.serviceType == VoiceServiceType.DOUBAO_TTS) "AppID（旧 V1）" else "模型 ID", value = profile.httpConfig.modelName, enabled = !busy,
                                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(modelName = it)) } })
                        }
                    }
                    SpeechConfigCard {
                        Text("音色与朗读参数", style = MaterialTheme.typography.titleMedium)
                        val catalog = OfficialTtsPresets.voices(profile.serviceType)
                        val available = (catalog + voices).distinctBy { it.first }
                        if (available.isNotEmpty()) {
                            var query by remember(profile.id, profile.serviceType) { mutableStateOf("") }
                            SettingsTextField(title = "查找音色", value = query, enabled = !busy, onValueChange = { query = it })
                            val selectedVoice = if (profile.serviceType == VoiceServiceType.VITS_TTS) profile.vitsConfig.speakerId else profile.httpConfig.voiceId
                            SpeechProfileDropdown(available.firstOrNull { it.first == selectedVoice }?.second ?: selectedVoice,
                                !busy, available.filter { it.first.contains(query, true) || it.second.contains(query, true) }) { voice ->
                                edit { if (it.serviceType == VoiceServiceType.VITS_TTS) it.copy(vitsConfig = it.vitsConfig.copy(speakerId = voice))
                                    else it.copy(httpConfig = it.httpConfig.copy(voiceId = voice)) }
                            }
                        }
                        if (profile.serviceType != VoiceServiceType.VITS_TTS) {
                            SettingsTextField(title = "音色 ID（可填写自定义或克隆音色）", value = profile.httpConfig.voiceId, enabled = !busy,
                                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(voiceId = it)) } })
                            if (profile.serviceType == VoiceServiceType.SIMPLE_TTS) SettingsTextField(title = "语言标签（留空使用系统语言）", value = profile.httpConfig.localeTag, enabled = !busy,
                                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(localeTag = it)) } })
                        }
                            OutlinedButton(onClick = {
                                loadingVoices = true
                                scope.launch {
                                    var engine: VoiceService? = null
                                    try {
                                        val service = VoiceServiceFactory.createVoiceService(context, profile).also { engine = it }
                                        voices = withTimeout(30_000) { withContext(Dispatchers.IO) { service.getAvailableVoices().map { it.id to "${it.name} ${it.locale}" } } }
                                        if (voices.isEmpty()) test.reportError("该引擎没有音色查询接口，请使用预设或手动填写 ID")
                                    } catch (cancelled: CancellationException) { throw cancelled
                                    } catch (failure: Exception) { test.reportError("无法获取音色，请检查引擎、语言包和配置")
                                    } finally { try { engine?.shutdown() } finally { loadingVoices = false } }
                                }
                            }, enabled = !busy, shape = KiyoriUiShapes.control) { Text(if (loadingVoices) "正在获取" else "获取可用音色") }
                        Text("语速 ${"%.2f".format(profile.speechRate)}×")
                        Slider(profile.speechRate.coerceIn(0.5f, 2f), { value -> edit { it.copy(speechRate = value) } }, valueRange = 0.5f..2f, enabled = !busy && profile.serviceType != VoiceServiceType.ALIYUN_TTS)
                        if (profile.serviceType == VoiceServiceType.ALIYUN_TTS) Text("此 Qwen 接口使用模型原生语速。", style = MaterialTheme.typography.bodySmall)
                        if (profile.serviceType in setOf(VoiceServiceType.SIMPLE_TTS, VoiceServiceType.XFYUN_TTS, VoiceServiceType.HTTP_TTS, VoiceServiceType.DOUBAO_WEB_TTS)) {
                            Text("音调 ${"%.2f".format(profile.pitch)}×")
                            Slider(profile.pitch.coerceIn(0.5f, 2f), { value -> edit { it.copy(pitch = value) } }, valueRange = 0.5f..2f, enabled = !busy)
                        }
                    }
                    key(profile.id, profile.serviceType, state.draft?.original?.updatedAt, draftEpoch) {
                        TtsAdvancedSettings(profile, !busy, invalidJson, { field, invalid -> invalidFields[field] = invalid }, ::edit)
                    }
                    if (invalidJson) Text("请先修正高级设置中的 JSON", color = MaterialTheme.colorScheme.error)
                    if (invalidRules) Text("清洗规则包含无效正则表达式，请修正后保存", color = MaterialTheme.colorScheme.error)
                    SpeechConfigCard {
                        Text("测试当前配置", style = MaterialTheme.typography.titleMedium)
                        SettingsTextField(title = "测试文字", value = testText, singleLine = false, minLines = 3, maxLines = 6, enabled = !busy, onValueChange = { testText = it })
                        Text("点击测试才会发送文字到所选平台，云端测试可能消耗额度。", style = MaterialTheme.typography.bodySmall)
                        val validation = OfficialTtsPresets.validate(profile.serviceType, profile.httpConfig)
                        validation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    lastTestLatencyMs = null
                                    testStartMs = System.currentTimeMillis()
                                    test.synthesize(profile, testText)
                                },
                                enabled = !busy && !invalidJson && validation == null && testText.isNotBlank(),
                                shape = KiyoriUiShapes.control,
                            ) { Text("合成测试") }
                            if (testState.busy) OutlinedButton(onClick = test::cancel, shape = KiyoriUiShapes.control) { Text("取消") }
                        }
                        lastTestLatencyMs?.let { ms ->
                            Text("本次合成耗时：${ms} ms", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        if (testState.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (testState.stage.isNotBlank()) Text(testState.stage, style = MaterialTheme.typography.bodySmall)
                        testState.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        testState.artifact?.let { artifact -> TtsAudioPreview(artifact, !busy) {
                            test.prepareExport()?.let { exporting = true; exporter.launch(it) }
                        } }
                    }
                    if (saved) Text("配置已保存", color = MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { model.save { saved = true } }, enabled = !busy && !invalidJson && !invalidRules && dirty && profile.name.isNotBlank(), shape = KiyoriUiShapes.control) { Text("保存配置") }
                        OutlinedButton(onClick = { guard(onWorkbench) }, enabled = !busy, shape = KiyoriUiShapes.control) { Text("打开合成工作台") }
                    }
                }
            }
        }
    }
    if (add) KiyoriAlertDialog(onDismissRequest = { if (!busy) add = false }, title = { Text("新建语音配置") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsTextField(title = "名称", value = name, onValueChange = { name = it }, enabled = !busy)
            SpeechProfileDropdown(OfficialTtsPresets.title(newType), !busy, VoiceServiceType.entries.map { it.name to OfficialTtsPresets.title(it) }) { newType = VoiceServiceType.valueOf(it) }
        }
    }, confirmButton = { TextButton(onClick = { model.create(name, newType) { add = false; name = "" } }, enabled = !busy && name.isNotBlank()) { Text("创建") } }, dismissButton = { TextButton(onClick = { add = false }, enabled = !busy) { Text("取消") } })
    if (leave != null) KiyoriAlertDialog(onDismissRequest = { leave = null }, title = { Text("有未保存的更改") }, text = { Text("保存后继续，或放弃当前草稿。") },
        confirmButton = { TextButton(onClick = { val action = leave; model.save { leave = null; action?.invoke() } }, enabled = profile?.name?.isNotBlank() == true && !busy && !invalidJson && !invalidRules) { Text("保存并继续") } },
        dismissButton = { TextButton(onClick = { val action = leave; model.discard(); invalidFields.clear(); draftEpoch++; leave = null; action?.invoke() }) { Text("放弃更改") } })
    if (delete != null) KiyoriAlertDialog(onDismissRequest = { delete = null }, title = { Text("删除配置？") }, text = { Text("该操作不删除系统音色或平台账号。") },
        confirmButton = { TextButton(onClick = { delete?.let(model::delete); delete = null }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除") } }, dismissButton = { TextButton(onClick = { delete = null }) { Text("取消") } })
}

@Composable
private fun TtsAdvancedSettings(profile: TtsProfile, enabled: Boolean, invalid: Boolean,
    onInvalid: (String, Boolean) -> Unit, edit: ((TtsProfile) -> TtsProfile) -> Unit) {
    var expanded by remember(profile.id) { mutableStateOf(false) }
    // 清洗正则使用本地草稿保留用户正在输入的换行；只要空白行之外的规则发生编辑，
    // 就同步为已过滤的规则列表，保存时仍只持久化有效（非空）规则。
    var cleanerRegexDraft by remember(profile.id, profile.serviceType) {
        mutableStateOf(profile.cleanerRegexs.joinToString("\n"))
    }
    SpeechConfigCard {
        TextButton(onClick = { expanded = !expanded }, enabled = !invalid || !expanded) { Text(if (expanded) "收起高级设置" else "高级设置") }
        if (expanded) {
            if (profile.serviceType == VoiceServiceType.HTTP_TTS) {
                SpeechProfileDropdown(profile.httpConfig.httpMethod, enabled, listOf("GET" to "GET", "POST" to "POST")) { method -> edit { it.copy(httpConfig = it.httpConfig.copy(httpMethod = method)) } }
                SettingsTextField(title = "Content-Type", value = profile.httpConfig.contentType, enabled = enabled, onValueChange = { value -> edit { it.copy(httpConfig = it.httpConfig.copy(contentType = value)) } })
                SettingsTextField(title = "请求正文（支持 {text}、{voice}、{rate} 等变量）", value = profile.httpConfig.requestBody, enabled = enabled, singleLine = false, minLines = 3, onValueChange = { value -> edit { it.copy(httpConfig = it.httpConfig.copy(requestBody = value)) } })
                JsonConfigField("请求头 JSON", Json.encodeToString(profile.httpConfig.headers), enabled, onInvalid) { raw ->
                    val headers = Json.decodeFromString<Map<String, String>>(raw); edit { it.copy(httpConfig = it.httpConfig.copy(headers = headers)) }
                }
                JsonConfigField("响应处理链 JSON", HttpTtsResponsePipelineStep.encodeList(profile.httpConfig.responsePipeline), enabled, onInvalid) { raw ->
                    val pipeline = HttpTtsResponsePipelineStep.parseList(raw); edit { it.copy(httpConfig = it.httpConfig.copy(responsePipeline = pipeline)) }
                }
                SpeechProfileDropdown(profile.httpConfig.rateParameterMode.name, enabled, SpeechServicesPreferences.HttpTtsRateParameterMode.entries.map { it.name to it.name }) { mode ->
                    edit { it.copy(httpConfig = it.httpConfig.copy(rateParameterMode = SpeechServicesPreferences.HttpTtsRateParameterMode.valueOf(mode))) }
                }
            }
            if (profile.serviceType == VoiceServiceType.VITS_TTS) {
                SettingsTextField(title = "模型包路径", value = profile.vitsConfig.packagePath, enabled = enabled, onValueChange = { value -> edit { it.copy(vitsConfig = it.vitsConfig.copy(packagePath = value)) } })
                SettingsTextField(title = "Speaker ID", value = profile.vitsConfig.speakerId, enabled = enabled, onValueChange = { value -> edit { it.copy(vitsConfig = it.vitsConfig.copy(speakerId = value)) } })
                JsonConfigField("模型选项 JSON", Json.encodeToString(profile.vitsConfig.options), enabled, onInvalid) { raw ->
                    val options = Json.decodeFromString<Map<String, String>>(raw); edit { it.copy(vitsConfig = it.vitsConfig.copy(options = options)) }
                }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val cleanerPresets = listOf(
                    "忽略代码块" to "```[\\s\\S]*?```",
                    "忽略网址链接" to "https?://\\S+",
                    "忽略 Markdown 标记" to "[*_~`#>]+",
                )
                cleanerPresets.forEach { (label, regex) ->
                    val active = profile.cleanerRegexs.contains(regex)
                    FilterChip(
                        selected = active,
                        enabled = enabled,
                        onClick = {
                            val updated = if (active) {
                                profile.cleanerRegexs.filterNot { it == regex }
                            } else {
                                profile.cleanerRegexs + regex
                            }
                            cleanerRegexDraft = updated.joinToString("\n")
                            edit { it.copy(cleanerRegexs = updated) }
                        },
                        label = { Text(label) },
                    )
                }
            }
            SettingsTextField(title = "朗读清洗正则（每行一条，仅影响自动朗读）", value = cleanerRegexDraft, enabled = enabled,
                singleLine = false, minLines = 3, onValueChange = { value ->
                    cleanerRegexDraft = value
                    edit { it.copy(cleanerRegexs = value.lines().filter(String::isNotBlank)) }
                })
            Text("工作台按输入原文合成，不自动删除括号、代码或标点。", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun JsonConfigField(title: String, stored: String, enabled: Boolean, onInvalid: (String, Boolean) -> Unit, onValid: (String) -> Unit) {
    var raw by remember { mutableStateOf(stored) }
    var invalid by remember { mutableStateOf(false) }
    SettingsTextField(title = title, value = raw, enabled = enabled, singleLine = false, minLines = 3,
        onValueChange = { raw = it; invalid = try { onValid(it); false } catch (failure: Exception) { true }; onInvalid(title, invalid) })
    if (invalid) Text("JSON 无效，尚未应用该字段，请修正后保存", color = MaterialTheme.colorScheme.error)
}
