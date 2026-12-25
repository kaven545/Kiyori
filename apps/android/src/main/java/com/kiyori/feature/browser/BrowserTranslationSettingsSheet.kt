package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.runtime.browser.browser.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSheetIconButton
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
    KiyoriBrowserTheme {
        val mist = kiyoriMistBackdropColors()
        val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !saving && !busy }) { dismissDrawer ->
            Column(Modifier.fillMaxSize()) {
                WebSessionDrawerHeader(
                    title = "网页翻译设置",
                    leadingIcon = Icons.Outlined.Translate,
                    tone = WebSessionBrowserMenuTone.SETTINGS,
                    keepActionsWithTitle = true,
                    actions = {
                        KiyoriSheetIconButton(
                            icon = Icons.Outlined.Close,
                            contentDescription = "关闭翻译设置",
                            enabled = !saving && !busy,
                            modifier = Modifier.size(48.dp),
                            onClick = dismissDrawer,
                        )
                    },
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KiyoriInlineNotice(
                        title = "本机加密存储",
                        message = "翻译配置独立加密保存于本机，不发送表单、密码或 Cookie。",
                        icon = Icons.Outlined.Lock,
                        tone = KiyoriSemanticTone.BLUE,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        WebSessionSectionLabel("翻译服务与语言", tone = KiyoriSemanticTone.BLUE)
                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    BrowserTranslationProvider.entries.forEach { provider ->
                                        KiyoriCapsuleChip(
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
                                HorizontalDivider(
                                    thickness = KiyoriSurfaceTokens.outlineWidth,
                                    color = mist.rowDivider,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.weight(1f)) {
                                        TranslationChoice("源语言", draft.source, browserTranslationLanguages, editable) {
                                            draft = draft.copy(source = it)
                                        }
                                    }
                                    Box(Modifier.weight(1f)) {
                                        TranslationChoice("目标语言", draft.target, browserTranslationLanguages.filterKeys { it != "auto" }, editable) {
                                            draft = draft.copy(target = it)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        WebSessionSectionLabel("接口与密钥", tone = KiyoriSemanticTone.BLUE)
                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 18.dp,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                KiyoriOutlinedTextField(
                                    draft.endpoint,
                                    { draft = draft.copy(endpoint = it.trim()) },
                                    Modifier.fillMaxWidth(),
                                    label = { Text("接口地址") },
                                    singleLine = true,
                                    enabled = editable,
                                )
                                if (draft.provider == BrowserTranslationProvider.BAIDU) {
                                    KiyoriOutlinedTextField(
                                        draft.appId,
                                        { draft = draft.copy(appId = it.trim()) },
                                        Modifier.fillMaxWidth(),
                                        label = { Text("百度 APP ID") },
                                        singleLine = true,
                                        enabled = editable,
                                    )
                                }
                                KiyoriOutlinedTextField(
                                    draft.key,
                                    { draft = draft.copy(key = it.trim()) },
                                    Modifier.fillMaxWidth(),
                                    label = { Text(if (draft.provider == BrowserTranslationProvider.BAIDU) "百度密钥" else "API Key") },
                                    singleLine = true,
                                    enabled = editable,
                                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        TextButton(
                                            onClick = { showKey = !showKey },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Text(if (showKey) "隐藏" else "显示")
                                        }
                                    },
                                )
                                if (draft.provider == BrowserTranslationProvider.MICROSOFT) {
                                    KiyoriOutlinedTextField(
                                        draft.region,
                                        { draft = draft.copy(region = it.trim()) },
                                        Modifier.fillMaxWidth(),
                                        label = { Text("区域（可选）") },
                                        singleLine = true,
                                        enabled = editable,
                                    )
                                }
                                if (draft.provider in setOf(BrowserTranslationProvider.MODEL, BrowserTranslationProvider.DEEPSEEK)) {
                                    KiyoriOutlinedTextField(
                                        draft.model,
                                        { draft = draft.copy(model = it.trim()) },
                                        Modifier.fillMaxWidth(),
                                        label = { Text("模型名称") },
                                        singleLine = true,
                                        enabled = editable,
                                    )
                                }
                                TextButton(
                                    onClick = { uriHandler.openUri(draft.provider.help) },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("官方配置文档 ↗")
                                }
                            }
                        }
                    }

                    if (draft.provider in setOf(BrowserTranslationProvider.MODEL, BrowserTranslationProvider.DEEPSEEK) && summaries.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            WebSessionSectionLabel("从已有 AI 配置一键填充", tone = KiyoriSemanticTone.PURPLE)
                            KiyoriGlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 18.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    summaries.forEach { summary ->
                                        KiyoriCapsuleChip(
                                            label = "${summary.name} · ${summary.modelName}",
                                            selected = draft.model == summary.modelName && summary.modelName.isNotBlank(),
                                            enabled = editable,
                                            compact = true,
                                            onClick = {
                                                saving = true
                                                scope.launch {
                                                    try {
                                                        val source = requireNotNull(manager.getModelConfig(summary.id))
                                                        val key = if (source.useMultipleApiKeys) {
                                                            val enabled = source.apiKeyPool.filter { it.isEnabled }
                                                            require(enabled.size == 1) { "多 Key 配置请手动填写翻译 Key" }
                                                            enabled.single().key
                                                        } else source.apiKey
                                                        draft = draft.copy(endpoint = source.apiEndpoint, model = source.modelName, key = key)
                                                        error = null
                                                    } catch (cancelled: CancellationException) { throw cancelled }
                                                    catch (e: Exception) { error = e.message ?: "无法填充此配置" }
                                                    finally { saving = false }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val problem = error ?: loadError
                    if (problem != null) {
                        KiyoriInlineNotice(
                            title = "配置提示",
                            message = problem,
                            icon = Icons.Outlined.ErrorOutline,
                            tone = KiyoriSemanticTone.RED,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.chromeHairline,
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(mist.chromeFill.copy(alpha = if (isDark) 0.35f else 0.48f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { confirmClear = true },
                        enabled = editable,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("清除", color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.weight(1f))
                    val testInteraction = remember { MutableInteractionSource() }
                    OutlinedButton(
                        enabled = editable,
                        interactionSource = testInteraction,
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = mist.pillFill,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .kiyoriPressScale(testInteraction, enabled = editable),
                        onClick = {
                            try { validateTranslationConfig(draft); testResult = null; testDialog = true }
                            catch (validation: IllegalArgumentException) { error = validation.message ?: "配置无效" }
                        },
                    ) { Text("测试") }
                    KiyoriPrimaryButton(
                        text = "保存",
                        enabled = editable,
                        onClick = {
                            try {
                                val candidate = draft
                                validateTranslationConfig(candidate)
                                saving = true
                                scope.launch {
                                    try {
                                        val saved = onSave(candidate)
                                        saving = false
                                        if (saved) dismissDrawer()
                                    } finally { saving = false }
                                }
                            } catch (validation: IllegalArgumentException) { error = validation.message ?: "配置无效" }
                        },
                    )
                }
            }
        }
    }
    if (confirmClear) KiyoriAlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("清除翻译配置？") },
        text = { Text("将删除本机保存的翻译服务配置与密钥，不影响 AI 对话配置。") },
        confirmButton = {
            TextButton(
                onClick = {
                    confirmClear = false
                    saving = true
                    scope.launch {
                        try { if (onClear()) draft = BrowserTranslationConfig() }
                        finally { saving = false }
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("清除") }
        },
        dismissButton = {
            TextButton(
                onClick = { confirmClear = false },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("取消") }
        },
    )
    if (testDialog) KiyoriAlertDialog(
        onDismissRequest = { testJob?.cancel(); testDialog = false },
        title = { Text("测试连接") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    testResult ?: "向 ${draft.provider.label} 发送测试句 \"Hello, world!\" 验证接口与密钥。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (testRunning) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = KiyoriSemanticTone.BLUE.resolveColors().icon,
                )
            }
        },
        confirmButton = {
            if (!testRunning && testResult == null) TextButton(
                onClick = {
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
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("开始测试") }
        },
        dismissButton = {
            TextButton(
                onClick = { testJob?.cancel(); testDialog = false },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (testRunning) "取消" else "关闭") }
        },
    )
}

@Composable
internal fun <T> TranslationChoice(label: String, selected: T, choices: Map<T, String>, enabled: Boolean = true, onSelect: (T) -> Unit) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Box {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .alpha(if (enabled) 1f else 0.45f)
                    .kiyoriPressScale(interaction, enabled = enabled)
                    .clip(KiyoriUiShapes.control)
                    .clickable(
                        interactionSource = interaction,
                        indication = ripple(),
                        enabled = enabled,
                        role = Role.Button,
                        onClick = { expanded = true },
                    ),
                shape = KiyoriUiShapes.control,
                color = mist.pillFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = choices[selected] ?: "请选择",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                shape = WebSessionBrowserPopupShape,
                containerColor = mist.sheetFallbackFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.sheetHairline),
                shadowElevation = WebSessionBrowserPopupElevation,
            ) {
                choices.forEach { (value, title) ->
                    val isSelected = value == selected
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else null,
                        modifier = Modifier.heightIn(min = 48.dp),
                        onClick = { expanded = false; onSelect(value) },
                    )
                }
            }
        }
    }
}
