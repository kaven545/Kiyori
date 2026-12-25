package com.kiyori.feature.browser

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.browser.browser.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors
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
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("独立加密保存于本机，不发送表单、密码或 Cookie。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("翻译服务", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BrowserTranslationProvider.entries.forEach { provider ->
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = provider.label,
                        selected = draft.provider == provider,
                        enabled = editable,
                        onClick = {
                            if (draft.provider == provider) return@KiyoriCapsuleChip
                            saving = true
                            scope.launch {
                                try { draft = store.load(provider); showKey = false; error = null }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { error = "无法读取此服务的配置" }
                                finally { saving = false }
                            }
                        },
                        compact = true,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { TranslationChoice("源语言", draft.source, browserTranslationLanguages, editable) { draft = draft.copy(source = it) } }
                Box(Modifier.weight(1f)) { TranslationChoice("目标语言", draft.target, browserTranslationLanguages.filterKeys { it != "auto" }, editable) { draft = draft.copy(target = it) } }
            }
            KiyoriOutlinedTextField(draft.endpoint, { draft = draft.copy(endpoint = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("接口地址") }, singleLine = true, enabled = editable)
            if (draft.provider == BrowserTranslationProvider.BAIDU) KiyoriOutlinedTextField(draft.appId, { draft = draft.copy(appId = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("百度 APP ID") }, singleLine = true, enabled = editable)
            KiyoriOutlinedTextField(draft.key, { draft = draft.copy(key = it.trim()) }, Modifier.fillMaxWidth(), label = { Text(if (draft.provider == BrowserTranslationProvider.BAIDU) "百度密钥" else "API Key") }, singleLine = true, enabled = editable,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "隐藏" else "显示") } })
            if (draft.provider == BrowserTranslationProvider.MICROSOFT) KiyoriOutlinedTextField(draft.region, { draft = draft.copy(region = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("区域（可选）") }, singleLine = true, enabled = editable)
            if (draft.provider in setOf(BrowserTranslationProvider.MODEL, BrowserTranslationProvider.DEEPSEEK)) {
                KiyoriOutlinedTextField(draft.model, { draft = draft.copy(model = it.trim()) }, Modifier.fillMaxWidth(), label = { Text("模型名称") }, singleLine = true, enabled = editable)
                if (summaries.isNotEmpty()) {
                    Text("从已有 AI 配置一键填充", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        summaries.forEach { summary ->
                            AssistChip(
                                enabled = editable,
                                onClick = {
                                    saving = true
                                    scope.launch {
                                        try {
                                            val source = requireNotNull(manager.getModelConfig(summary.id))
                                            val key = if (source.useMultipleApiKeys) {
                                                val enabled = source.apiKeyPool.filter { it.isEnabled }
                                                require(enabled.size == 1) { "多 Key 配置请手动填写翻译 Key" }; enabled.single().key
                                            } else source.apiKey
                                            draft = draft.copy(endpoint = source.apiEndpoint, model = source.modelName, key = key)
                                            error = null
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (e: Exception) { error = e.message ?: "无法填充此配置" }
                                        finally { saving = false }
                                    }
                                },
                                label = { Text("${summary.name} · ${summary.modelName}") },
                                shape = KiyoriUiShapes.control,
                            )
                        }
                    }
                }
            }
            TextButton(onClick = { uriHandler.openUri(draft.provider.help) }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("官方配置文档 ↗") }
            val problem = error ?: loadError
            if (problem != null) Surface(color = MaterialTheme.colorScheme.errorContainer, shape = KiyoriUiShapes.control) {
                Text(problem, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(10.dp))
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { confirmClear = true }, enabled = !busy && !saving) { Text("清除", color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            OutlinedButton(enabled = !busy && !saving, shape = KiyoriUiShapes.control, onClick = {
                try { validateTranslationConfig(draft); testResult = null; testDialog = true }
                catch (validation: IllegalArgumentException) { error = validation.message ?: "配置无效" }
            }) { Text("测试") }
            Button(enabled = !busy && !saving, shape = KiyoriUiShapes.control, onClick = {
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
                catch (validation: IllegalArgumentException) { error = validation.message ?: "配置无效" }
            }) { Text("保存") }
        }
        }
    }
    if (confirmClear) KiyoriAlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("清除翻译配置？") },
        text = { Text("将删除本机保存的翻译服务配置与密钥，不影响 AI 对话配置。") },
        confirmButton = { TextButton(onClick = {
            confirmClear = false
            saving = true
            scope.launch {
                try { if (onClear()) draft = BrowserTranslationConfig() }
                finally { saving = false }
            }
        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清除") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
    if (testDialog) KiyoriAlertDialog(onDismissRequest = { testJob?.cancel(); testDialog = false }, title = { Text("测试连接") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(testResult ?: "向 ${draft.provider.label} 发送测试句 \"Hello, world!\" 验证接口与密钥。", style = MaterialTheme.typography.bodyMedium)
            if (testRunning) LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = KiyoriSemanticTone.BLUE.resolveColors().icon,
            )
        } },
        confirmButton = {
            if (!testRunning && testResult == null) TextButton(onClick = {
                val frozen = draft.copy(source = "auto")
                testRunning = true
                testJob = scope.launch {
                    try {
                        val translated = BrowserTranslationClient().translate(frozen, listOf("Hello, world!")).firstOrNull().orEmpty()
                        testResult = "连接成功\nHello, world! → ${translated.ifBlank { "(空结果)" }}"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { testResult = if (failure is BrowserTranslationException) failure.message else "测试失败，请检查接口、密钥与网络。" }
                    finally { testRunning = false }
                }
            }) { Text("开始测试") }
        },
        dismissButton = { TextButton(onClick = { testJob?.cancel(); testDialog = false }) { Text(if (testRunning) "取消" else "关闭") } })
}

@Composable
internal fun <T> TranslationChoice(label: String, selected: T, choices: Map<T, String>, enabled: Boolean = true, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control) {
                Text((choices[selected] ?: "请选择") + " ▾", maxLines = 1)
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { (value, title) -> DropdownMenuItem(text = { Text(title) }, onClick = { expanded = false; onSelect(value) }) }
            }
        }
    }
}
