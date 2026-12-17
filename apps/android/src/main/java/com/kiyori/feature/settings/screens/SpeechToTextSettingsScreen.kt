package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.SttPostProcessPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.settings.components.KiyoriSettingsSwitchRow
import com.kiyori.platform.accounts.doubao.DoubaoAccountRepository
import com.kiyori.runtime.api.speech.OfficialSttPresets
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.runtime.api.speech.SttTranscriptPostProcessor
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.SettingsTextField
import kotlinx.coroutines.launch
import com.kiyori.ui.speech.SherpaSttModelCard
import com.kiyori.ui.speech.SpeechCapabilityBadges
import com.kiyori.ui.speech.SpeechConfigCard
import com.kiyori.ui.speech.SpeechProfileDropdown
import com.kiyori.ui.speech.SpeechProfilesViewModel
import com.kiyori.ui.speech.descriptionRes
import com.kiyori.ui.speech.titleRes
import com.kiyori.ui.speech.validateSpeechProfile

/** 与工具箱同一 profiles；编辑草稿显式保存，试用只打开工作台，不自动发送。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpeechToTextSettingsScreen(onBack: () -> Unit, onWorkbench: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val model: SpeechProfilesViewModel = viewModel(key = "speech-profiles")
    val uriHandler = LocalUriHandler.current
    val state by model.state.collectAsState()
    val currentScreen = LocalIsCurrentScreen.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val doubaoAccountRepo = remember(context) { DoubaoAccountRepository.getInstance(context) }
    val doubaoAccount by doubaoAccountRepo.account.collectAsState()
    val postProcessPrefs = remember(context) { SttPostProcessPreferences(context.applicationContext) }
    val postProcessOptions by postProcessPrefs.optionsFlow.collectAsState(initial = SttTranscriptPostProcessor.Options())
    val postProcessScope = androidx.compose.runtime.rememberCoroutineScope()
    var hotwordsDraft by remember { mutableStateOf("") }
    var hotwordsDirty by remember { mutableStateOf(false) }
    LaunchedEffect(postProcessOptions.hotwordsRaw) {
        if (!hotwordsDirty) hotwordsDraft = postProcessOptions.hotwordsRaw
    }
    val snapshot = state.snapshot
    val draft = state.draft
    var addDialog by rememberSaveable { mutableStateOf(false) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newType by remember { mutableStateOf(SpeechServiceType.SHERPA_NCNN) }
    var revealKey by remember { mutableStateOf(false) }
    var revealSecondarySecret by remember { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    var savedNotice by remember { mutableStateOf(false) }
    var pendingDeleteNoticeId by remember { mutableStateOf<String?>(null) }
    val edited = draft?.edited
    val validation = edited?.let { validateSpeechProfile(it.serviceType, it.httpConfig) }
    val dirty = draft?.dirty == true

    LaunchedEffect(snapshot?.current?.id, edited?.serviceType) {
        revealKey = false
        revealSecondarySecret = false
    }

    fun guarded(action: () -> Unit) {
        if (state.saving) return
        if (dirty) leaving = action else action()
    }
    BackHandler(enabled = currentScreen) { guarded(onBack) }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_speech_to_text),
        snackbarHostState = feedback.hostState,
        onBack = { guarded(onBack) }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 顶部当前活跃引擎状态卡：一眼掌握当前 STT 引擎、能力徽章与快速试说入口
                snapshot?.current?.let { activeProfile ->
                    SpeechConfigCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.GraphicEq,
                                tone = KiyoriSemanticTone.CYAN,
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
                                    text = activeProfile.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(activeProfile.serviceType.titleRes()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = { guarded(onWorkbench) },
                                enabled = !state.saving,
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("试说")
                            }
                        }
                        SpeechCapabilityBadges(type = activeProfile.serviceType)
                    }
                }

                Text(
                    text = stringResource(R.string.speech_stt_settings_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                state.error?.let { message ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = KiyoriUiShapes.card,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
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
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (snapshot == null && state.error != null) {
                    TextButton(onClick = model::reload) {
                        Text(stringResource(R.string.speech_stt_reload))
                    }
                }

                // 配置切换与管理卡片
                SpeechConfigCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.speech_stt_service),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { guarded { addDialog = true } },
                            enabled = !state.saving && snapshot != null,
                            shape = KiyoriUiShapes.control
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.new_action))
                        }
                    }
                    SpeechProfileDropdown(
                        value = snapshot?.current?.name ?: stringResource(R.string.speech_stt_loading),
                        enabled = !state.saving,
                        selectedId = snapshot?.current?.id,
                        options = snapshot?.profiles.orEmpty().map {
                            it.id to (it.name + " · " + stringResource(it.serviceType.titleRes()))
                        },
                        onSelect = { id -> guarded { savedNotice = false; model.select(id) } },
                    )
                    var deleting by remember { mutableStateOf(false) }
                    if (snapshot?.profiles.orEmpty().size > 1) {
                        Box {
                            TextButton(
                                onClick = { deleting = true },
                                enabled = !state.saving,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.speech_stt_delete_profile))
                            }
                            DropdownMenu(deleting, onDismissRequest = { deleting = false }) {
                                snapshot?.profiles?.filter { it.id != snapshot.current.id }?.forEach { profile ->
                                    DropdownMenuItem(
                                        text = { Text(profile.name) },
                                        onClick = { deleting = false; deleteId = profile.id }
                                    )
                                }
                            }
                        }
                    }
                }

                // 引擎详情与凭据表单卡片
                if (edited != null) SpeechConfigCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.speech_stt_engine),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        SpeechCapabilityBadges(type = edited.serviceType)
                    }

                    SettingsTextField(
                        value = edited.name,
                        onValueChange = { value -> savedNotice = false; model.edit { it.copy(name = value) } },
                        title = stringResource(R.string.speech_stt_profile_name),
                        singleLine = true,
                        enabled = !state.saving
                    )

                    SpeechEnginePicker(edited.serviceType, !state.saving) { type ->
                        savedNotice = false
                        model.edit {
                            if (it.serviceType == type) it
                            else it.copy(serviceType = type, httpConfig = OfficialSttPresets.defaultConfig(type))
                        }
                    }

                    Text(
                        text = stringResource(edited.serviceType.descriptionRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 本地 Sherpa NCNN 按需离线模型管理（支持下载、离线导入与释放空间）
                    if (edited.serviceType == SpeechServiceType.SHERPA_NCNN) {
                        SherpaSttModelCard(
                            allowDelete = true,
                            enabled = !state.saving,
                            onFeedback = feedback::show,
                        )
                    }

                    // 豆包网页版账号状态说明
                    if (edited.serviceType == SpeechServiceType.DOUBAO_WEB_STT) {
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = if (doubaoAccount != null) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AccountCircle,
                                    contentDescription = null,
                                    tint = if (doubaoAccount != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (doubaoAccount != null) R.string.speech_stt_doubao_account_signed_in
                                        else R.string.speech_stt_doubao_account_guest
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    OfficialSttPresets.presets[edited.serviceType]?.let { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(onClick = { uriHandler.openUri(preset.documentation) }) {
                                Text(stringResource(R.string.speech_stt_official_docs))
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.speech_stt_paid_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (OfficialSttPresets.needsConfiguration(edited.serviceType)) {
                        SettingsTextField(
                            value = edited.httpConfig.endpointUrl,
                            onValueChange = { value ->
                                savedNotice = false
                                model.edit { it.copy(httpConfig = it.httpConfig.copy(endpointUrl = value)) }
                            },
                            title = stringResource(R.string.speech_stt_endpoint),
                            singleLine = true,
                            enabled = !state.saving
                        )
                        SettingsTextField(
                            value = edited.httpConfig.apiKey,
                            onValueChange = { value ->
                                savedNotice = false
                                model.edit { it.copy(httpConfig = it.httpConfig.copy(apiKey = value)) }
                            },
                            title = if (edited.serviceType == SpeechServiceType.TENCENT_STT) "SecretKey" else "API Key",
                            singleLine = true,
                            enabled = !state.saving,
                            visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingContent = {
                                IconButton(onClick = { revealKey = !revealKey }) {
                                    Icon(
                                        if (revealKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        stringResource(if (revealKey) R.string.hide_api_key else R.string.show_api_key)
                                    )
                                }
                            }
                        )
                        if (edited.serviceType == SpeechServiceType.XFYUN_STT || edited.serviceType == SpeechServiceType.TENCENT_STT) {
                            SettingsTextField(
                                value = edited.httpConfig.appId,
                                onValueChange = { value ->
                                    savedNotice = false
                                    model.edit { it.copy(httpConfig = it.httpConfig.copy(appId = value)) }
                                },
                                title = "AppID",
                                singleLine = true,
                                enabled = !state.saving
                            )
                            if (edited.serviceType == SpeechServiceType.TENCENT_STT) {
                                SettingsTextField(
                                    value = edited.httpConfig.accessKey,
                                    onValueChange = { value ->
                                        savedNotice = false
                                        model.edit { it.copy(httpConfig = it.httpConfig.copy(accessKey = value)) }
                                    },
                                    title = "SecretID",
                                    singleLine = true,
                                    enabled = !state.saving,
                                    visualTransformation = if (revealSecondarySecret) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingContent = {
                                        IconButton(onClick = { revealSecondarySecret = !revealSecondarySecret }) {
                                            Icon(
                                                if (revealSecondarySecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                stringResource(if (revealSecondarySecret) R.string.speech_stt_hide_secret else R.string.speech_stt_show_secret)
                                            )
                                        }
                                    }
                                )
                            } else {
                                SettingsTextField(
                                    value = edited.httpConfig.apiSecret,
                                    onValueChange = { value ->
                                        savedNotice = false
                                        model.edit { it.copy(httpConfig = it.httpConfig.copy(apiSecret = value)) }
                                    },
                                    title = "APISecret",
                                    singleLine = true,
                                    enabled = !state.saving,
                                    visualTransformation = if (revealSecondarySecret) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingContent = {
                                        IconButton(onClick = { revealSecondarySecret = !revealSecondarySecret }) {
                                            Icon(
                                                if (revealSecondarySecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                stringResource(if (revealSecondarySecret) R.string.speech_stt_hide_secret else R.string.speech_stt_show_secret)
                                            )
                                        }
                                    }
                                )
                            }
                        }
                        SettingsTextField(
                            value = edited.httpConfig.modelName,
                            onValueChange = { value ->
                                savedNotice = false
                                model.edit { it.copy(httpConfig = it.httpConfig.copy(modelName = value)) }
                            },
                            title = stringResource(
                                when (edited.serviceType) {
                                    SpeechServiceType.VOLCENGINE_STT -> R.string.speech_stt_resource_id
                                    SpeechServiceType.XFYUN_STT -> R.string.speech_stt_domain
                                    SpeechServiceType.TENCENT_STT -> R.string.speech_stt_engine_name
                                    else -> R.string.speech_stt_model
                                }
                            ),
                            singleLine = true,
                            enabled = !state.saving
                        )
                    }

                    val inlineErrorRes = when {
                        edited.name.isBlank() -> R.string.speech_stt_profile_required
                        validation != null -> validation
                        else -> null
                    }
                    if (inlineErrorRes != null) {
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
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(inlineErrorRes),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            model.save {
                                savedNotice = true
                                feedback.show(localizedResources.getString(R.string.speech_stt_saved_config))
                            }
                        },
                        enabled = dirty && !state.saving && validation == null && edited.name.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = KiyoriUiShapes.control
                    ) {
                        Text(stringResource(R.string.speech_stt_save_config))
                    }
                    if (dirty) {
                        Text(
                            text = stringResource(R.string.speech_stt_unsaved),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (savedNotice) {
                        Text(
                            text = stringResource(R.string.speech_stt_saved_config),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 识别文本后处理与自定义热词
                SpeechConfigCard {
                    Text(
                        text = "识别文本后处理与热词",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "在语音识别结果提交前自动修正专有名词、清理短句末尾冗余句号并规范空格（实时生效）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KiyoriSettingsSwitchRow(
                        title = "启用识别结果后处理",
                        description = "统一应用于全屏语音对话与语音唤醒输入",
                        checked = postProcessOptions.enabled,
                        onCheckedChange = { checked ->
                            postProcessScope.launch { postProcessPrefs.saveEnabled(checked) }
                        },
                    )
                    if (postProcessOptions.enabled) {
                        KiyoriSettingsSwitchRow(
                            title = "短句自动去除末尾句号",
                            description = "14 字以内的单句语音指令去除尾部句号，输入更利落",
                            checked = postProcessOptions.trimShortTrailingPeriod,
                            onCheckedChange = { checked ->
                                postProcessScope.launch { postProcessPrefs.saveTrimShortTrailingPeriod(checked) }
                            },
                        )
                        KiyoriSettingsSwitchRow(
                            title = "中英文与数字间自动加空格",
                            description = "保留 URL 与路径完整，提升中英混说排版观感",
                            checked = postProcessOptions.normalizeCjkLatinSpacing,
                            onCheckedChange = { checked ->
                                postProcessScope.launch { postProcessPrefs.saveNormalizeCjkLatinSpacing(checked) }
                            },
                        )
                        SettingsTextField(
                            title = "自定义热词替换表（每行一条，支持 误识别=正确词）",
                            value = hotwordsDraft,
                            singleLine = false,
                            minLines = 3,
                            maxLines = 6,
                            enabled = !state.saving,
                            onValueChange = { next ->
                                hotwordsDraft = next
                                hotwordsDirty = true
                            },
                        )
                        if (hotwordsDirty) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Button(
                                    onClick = {
                                        val payload = hotwordsDraft
                                        hotwordsDirty = false
                                        postProcessScope.launch {
                                            postProcessPrefs.saveHotwordsRaw(payload)
                                            feedback.show("热词表已保存")
                                        }
                                    },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text("保存热词表")
                                }
                            }
                        }
                    }
                }

                // 打开工作台试用
                OutlinedButton(
                    onClick = { guarded(onWorkbench) },
                    enabled = snapshot != null && !state.saving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = KiyoriUiShapes.control
                ) {
                    Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.speech_stt_try_workbench))
                }
                Text(
                    text = stringResource(R.string.speech_stt_try_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (addDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!state.saving) addDialog = false },
            title = { Text(stringResource(R.string.speech_stt_add_profile)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        title = stringResource(R.string.speech_stt_profile_name),
                        singleLine = true,
                        enabled = !state.saving
                    )
                    SpeechEnginePicker(newType, !state.saving) { newType = it }
                    SpeechCapabilityBadges(type = newType)
                    Text(
                        text = stringResource(newType.descriptionRes()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank() && !state.saving,
                    onClick = {
                        model.create(newName, newType) {
                            newName = ""
                            addDialog = false
                            savedNotice = false
                            feedback.show(localizedResources.getString(R.string.speech_stt_profile_created))
                        }
                    }
                ) {
                    Text(stringResource(R.string.speech_stt_add_profile))
                }
            },
            dismissButton = {
                TextButton(enabled = !state.saving, onClick = { addDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    if (leaving != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.speech_stt_unsaved),
            message = stringResource(R.string.speech_stt_discard_detail),
            confirmText = stringResource(R.string.speech_stt_discard),
            dismissText = stringResource(android.R.string.cancel),
            destructive = true,
            onConfirm = {
                val action = leaving
                leaving = null
                model.discard()
                action?.invoke()
            },
            onDismiss = { leaving = null }
        )
    }

    if (deleteId != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.speech_stt_delete_profile),
            message = stringResource(R.string.speech_stt_delete_detail),
            confirmText = stringResource(R.string.speech_stt_delete_profile),
            dismissText = stringResource(android.R.string.cancel),
            destructive = true,
            busy = state.saving,
            onConfirm = {
                deleteId?.let { id ->
                    pendingDeleteNoticeId = id
                    model.delete(id)
                }
                deleteId = null
            },
            onDismiss = { deleteId = null }
        )
    }

    // 删除成功提示必须等待异步写入完成，失败时由 state.error 呈现真实错误。
    LaunchedEffect(state.saving, state.error, pendingDeleteNoticeId) {
        if (pendingDeleteNoticeId != null && !state.saving) {
            pendingDeleteNoticeId = null
            if (state.error == null) {
                feedback.show(localizedResources.getString(R.string.speech_stt_profile_deleted))
            }
        }
    }
}

@Composable
private fun SpeechEnginePicker(value: SpeechServiceType, enabled: Boolean, onChange: (SpeechServiceType) -> Unit) {
    Text(
        text = stringResource(R.string.speech_stt_engine),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    SpeechProfileDropdown(
        value = stringResource(value.titleRes()),
        enabled = enabled,
        selectedId = value.name,
        options = SpeechServiceType.entries.map { it.name to stringResource(it.titleRes()) },
        onSelect = { onChange(SpeechServiceType.valueOf(it)) }
    )
}
