package com.kiyori.feature.browser

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.runtime.browser.browser.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserTranslationSettingsSheet(
    config: BrowserTranslationConfig?, loadError: String?, busy: Boolean,
    onSave: suspend (BrowserTranslationConfig) -> Boolean, onClear: suspend () -> Boolean, onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { ModelConfigManager(context) }
    var draft by remember(config) { mutableStateOf(config ?: BrowserTranslationConfig()) }
    var summaries by remember { mutableStateOf<List<ModelConfigSummary>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var showKey by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var testDialog by remember { mutableStateOf(false) }
    var testRunning by remember { mutableStateOf(false) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    var testResult by remember { mutableStateOf<String?>(null) }
    val store = remember(context) { BrowserTranslationConfigStore(context) }
    val editable = !busy && !saving
    LaunchedEffect(manager) {
        try { summaries = manager.getAllConfigSummaries().filter { it.apiProtocol == ApiProtocol.OPENAI_CHAT_COMPLETIONS } }
        catch (_: Exception) { error = "无法读取 AI 模型配置" }
    }
    // 写入期间不能先销毁抽屉协程，否则原子文件可能已提交，UI 却取消在提交确认之前。
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !saving && !busy }) { dismissDrawer ->
        Column(Modifier.fillMaxSize()) {
        WebSessionDrawerHeader("网页翻译设置", Icons.Outlined.Translate, WebSessionBrowserMenuTone.SETTINGS,
            actions = { IconButton(onClick = dismissDrawer, enabled = !saving && !busy) { Icon(Icons.Outlined.Close, "关闭翻译设置") } })
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("独立配置 · 加密保存到本机", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("保存后自动翻译当前网页及后续新增、显现的正文，可能按字符或 Token 收费。一次打开累计上限 800 段 / 60000 字符；恢复原文暂停请求，再点翻译复用已有译文。不发送表单、密码或 Cookie，不自动重试。", style = MaterialTheme.typography.bodySmall)
            Text("免费自建 LibreTranslate、DeepL Free 与其他商业接口均需遵循供应商额度。托管服务可能要求 Key；不会自动注册、切换服务或后台翻译。", style = MaterialTheme.typography.bodySmall)
            TranslationChoice("翻译服务", draft.provider, BrowserTranslationProvider.entries.associateWith { it.label }, enabled = !busy && !saving) { provider ->
                saving = true
                scope.launch {
                    try { draft = store.load(provider); showKey = false; error = null }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { error = "无法读取此服务的配置" }
                    finally { saving = false }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { TranslationChoice("源语言", draft.source, browserTranslationLanguages, editable) { draft = draft.copy(source = it) } }
                Box(Modifier.weight(1f)) { TranslationChoice("目标语言", draft.target, browserTranslationLanguages.filterKeys { it != "auto" }, editable) { draft = draft.copy(target = it) } }
            }
            KiyoriOutlinedTextField(draft.endpoint, { draft = draft.copy(endpoint = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("完整接口地址") }, singleLine = true, enabled = editable,
                supportingText = { Text("HTTPS；仅 localhost / 127.0.0.1 允许 HTTP。本机服务仍受 Android 网络策略约束。") })
            if (draft.provider == BrowserTranslationProvider.BAIDU) KiyoriOutlinedTextField(draft.appId, { draft = draft.copy(appId = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("百度 APP ID") }, singleLine = true, enabled = editable)
            KiyoriOutlinedTextField(draft.key, { draft = draft.copy(key = it.trim()) }, Modifier.fillMaxWidth(), label = { Text(if (draft.provider == BrowserTranslationProvider.BAIDU) "百度密钥" else "API Key（按服务要求）") }, singleLine = true, enabled = editable,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "隐藏" else "显示") } })
            if (draft.provider == BrowserTranslationProvider.MICROSOFT) KiyoriOutlinedTextField(draft.region, { draft = draft.copy(region = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("资源区域（按资源要求填写）") }, singleLine = true, enabled = editable)
            if (draft.provider in setOf(BrowserTranslationProvider.MODEL, BrowserTranslationProvider.DEEPSEEK)) {
                KiyoriOutlinedTextField(draft.model, { draft = draft.copy(model = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("翻译模型名称") }, singleLine = true, enabled = editable)
                Text("支持 Chat Completions 协议；不沿用聊天记录、工具、系统提示词或轮换池。复制 AI 配置后可独立编辑。其他协议不会被转换或替代。", style = MaterialTheme.typography.bodySmall)
                summaries.forEach { summary ->
                    TextButton(enabled = editable, onClick = {
                        saving = true
                        scope.launch {
                            try {
                                val source = requireNotNull(manager.getModelConfig(summary.id))
                                val key = if (source.useMultipleApiKeys) {
                                    val enabled = source.apiKeyPool.filter { it.isEnabled }
                                    require(enabled.size == 1) { "请独立配置翻译 Key" }; enabled.single().key
                                } else source.apiKey
                                draft = draft.copy(endpoint = source.apiEndpoint, model = source.modelName, key = key)
                                error = null
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { error = "无法复制此配置；多 Key 配置请手动指定翻译 Key" }
                            finally { saving = false }
                        }
                    }) { Text("复制 AI 配置：${summary.name} · ${summary.modelName}") }
                }
            }
            TextButton(onClick = { uriHandler.openUri(draft.provider.help) }) { Text("打开官方配置文档 ↗") }
            val problem = error ?: loadError
            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { confirmClear = true }, enabled = !busy && !saving) { Text("清除全部配置", color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.weight(1f))
                TextButton(enabled = !busy && !saving, onClick = {
                    try { validateTranslationConfig(draft); testResult = null; testDialog = true }
                    catch (validation: IllegalArgumentException) { error = validation.message ?: "翻译配置无效" }
                }) { Text("测试连接") }
                Button(enabled = !busy && !saving, onClick = {
                    try {
                        val candidate = draft
                        validateTranslationConfig(candidate)
                        saving = true
                        scope.launch {
                            try {
                                val saved = onSave(candidate)
                                saving = false
                                if (saved) dismissDrawer()
                            }
                            finally { saving = false }
                        }
                    }
                    catch (validation: IllegalArgumentException) { error = validation.message ?: "翻译配置无效" }
                }) { Text("保存") }
            }
        }
        }
    }
    if (confirmClear) KiyoriAlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("清除翻译配置？") },
        text = { Text("删除本机保存的全部翻译服务配置和密钥。AI 对话原有设置不受影响。") },
        confirmButton = { TextButton(onClick = {
            confirmClear = false
            saving = true
            scope.launch {
                try { if (onClear()) draft = BrowserTranslationConfig() }
                finally { saving = false }
            }
        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清除") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
    if (testDialog) KiyoriAlertDialog(onDismissRequest = { testJob?.cancel(); testDialog = false }, title = { Text("测试翻译服务") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(testResult ?: "将固定测试文字 Hello, world! 发送至 ${draft.provider.label}，可能产生少量费用。不发送网页，不保存配置。")
            if (testRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
        } },
        confirmButton = {
            if (!testRunning && testResult == null) TextButton(onClick = {
                val frozen = draft.copy(source = "auto")
                testRunning = true
                testJob = scope.launch {
                    try {
                        BrowserTranslationClient().translate(frozen, listOf("Hello, world!"))
                        testResult = "测试成功，服务返回了有效译文。点击保存后用于网页翻译。"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { testResult = if (failure is BrowserTranslationException) failure.message else "测试失败，请检查接口、密钥、额度、网络和响应格式。" }
                    finally { testRunning = false }
                }
            }) { Text("开始测试") }
        },
        dismissButton = { TextButton(onClick = { testJob?.cancel(); testDialog = false }) { Text(if (testRunning) "取消" else "关闭") } })
}

@Composable
internal fun <T> TranslationChoice(label: String, selected: T, choices: Map<T, String>, enabled: Boolean = true, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled) { Text((choices[selected] ?: "请选择") + " ▾") }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { (value, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { expanded = false; onSelect(value) }) }
            }
        }
    }
}
