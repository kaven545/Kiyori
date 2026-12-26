package com.kiyori.feature.settings.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.voice.HttpTtsResponsePipelineStep
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences.TtsProfile
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.runtime.api.voice.*
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import com.kiyori.ui.components.settings.SettingsTextField
import com.kiyori.ui.speech.*
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Composable
internal fun TtsEnginePanel(
    profile: TtsProfile,
    busy: Boolean,
    edit: ((TtsProfile) -> TtsProfile) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var reveal by remember(profile.id, profile.serviceType) { mutableStateOf(false) }
    var linkFailed by remember(profile.serviceType) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = LocalIsCurrentScreen.current
    LaunchedEffect(current) { if (!current) reveal = false }
    DisposableEffect(lifecycle, profile.id, profile.serviceType) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) reveal = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    SpeechConfigCard {
        SettingsTextField(title = stringResource(R.string.ki_voice_default_name), value = profile.name, enabled = !busy, onValueChange = { edit { p -> p.copy(name = it) } })
        SpeechProfileDropdown(ttsTitle(profile.serviceType), !busy,
            VoiceServiceType.entries.map { it.name to ttsTitle(it) }, profile.serviceType.name) { id ->
            val type = VoiceServiceType.valueOf(id)
            edit { if (it.serviceType == type) it else it.copy(serviceType = type, httpConfig = OfficialTtsPresets.config(type)) }
        }
        OfficialTtsPresets.presets[profile.serviceType]?.let { preset ->
            val hint = when (profile.serviceType) {
                VoiceServiceType.DOUBAO_WEB_TTS -> R.string.ki_voice_account_hint
                VoiceServiceType.XFYUN_WEB_TTS -> R.string.ki_voice_web_hint
                else -> R.string.ki_voice_paid_hint
            }
            AssistantInlineBanner(
                message = stringResource(hint),
                tone = KiyoriSemanticTone.BLUE,
                actionLabel = stringResource(R.string.ki_voice_docs),
                onAction = {
                    linkFailed = try { uriHandler.openUri(preset.documentation); false } catch (_: Exception) { true }
                },
            )
            if (linkFailed) {
                AssistantInlineBanner(
                    message = stringResource(R.string.ki_voice_docs_failed),
                    tone = KiyoriSemanticTone.RED,
                )
            }
        }
        if (profile.serviceType == VoiceServiceType.SIMPLE_TTS) {
            AssistantInlineBanner(
                message = stringResource(R.string.ki_voice_system),
                tone = KiyoriSemanticTone.CYAN,
            )
        }
        if (profile.serviceType == VoiceServiceType.VITS_TTS) {
            SettingsTextField(title = stringResource(R.string.ki_voice_package), value = profile.vitsConfig.packagePath, enabled = !busy,
                onValueChange = { value -> edit { it.copy(vitsConfig = it.vitsConfig.copy(packagePath = value)) } })
            SettingsTextField(title = stringResource(R.string.ki_voice_speaker), value = profile.vitsConfig.speakerId, enabled = !busy,
                onValueChange = { value -> edit { it.copy(vitsConfig = it.vitsConfig.copy(speakerId = value)) } })
        }
        if (profile.serviceType !in setOf(VoiceServiceType.SIMPLE_TTS, VoiceServiceType.VITS_TTS, VoiceServiceType.XFYUN_WEB_TTS, VoiceServiceType.DOUBAO_WEB_TTS)) {
            SettingsTextField(title = stringResource(R.string.ki_voice_endpoint), value = profile.httpConfig.urlTemplate, enabled = !busy, onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(urlTemplate = it)) } })
            SettingsTextField(title = if (profile.serviceType == VoiceServiceType.XFYUN_TTS) stringResource(R.string.ki_voice_xf_auth) else stringResource(R.string.ki_voice_api_key), value = profile.httpConfig.apiKey,
                enabled = !busy, onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(apiKey = it)) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(), trailingContent = {
                    IconButton(onClick = { reveal = !reveal }) { Icon(if (reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, stringResource(if (reveal) R.string.hide_api_key else R.string.show_api_key)) }
                })
            if (profile.serviceType == VoiceServiceType.XFYUN_TTS) {
                SettingsTextField(title = stringResource(R.string.ki_voice_app_id), value = profile.httpConfig.appId, enabled = !busy, onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(appId = it)) } })
                SettingsTextField(title = stringResource(R.string.ki_voice_xf_secret), value = profile.httpConfig.apiSecret, enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(), onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(apiSecret = it)) } })
            }
            if (profile.serviceType == VoiceServiceType.VOLCENGINE_TTS) SettingsTextField(title = stringResource(R.string.ki_voice_resource), value = profile.httpConfig.resourceId, enabled = !busy,
                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(resourceId = it)) } })
            else if (profile.serviceType != VoiceServiceType.XFYUN_TTS) SettingsTextField(title = if (profile.serviceType == VoiceServiceType.DOUBAO_TTS) stringResource(R.string.ki_voice_legacy) else stringResource(R.string.ki_voice_model), value = profile.httpConfig.modelName, enabled = !busy,
                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(modelName = it)) } })
        }
    }
}

@Composable
internal fun ttsTitle(type: VoiceServiceType): String = stringResource(
    when (type) {
        VoiceServiceType.SIMPLE_TTS -> R.string.ki_voice_tts_system
        VoiceServiceType.HTTP_TTS -> R.string.ki_voice_tts_custom
        VoiceServiceType.OPENAI_WS_TTS -> R.string.ki_voice_tts_realtime
        VoiceServiceType.SILICONFLOW_TTS -> R.string.ki_voice_tts_silicon
        VoiceServiceType.MINIMAX_TTS -> R.string.ki_voice_tts_minimax
        VoiceServiceType.MIMO_TTS -> R.string.ki_voice_tts_mimo
        VoiceServiceType.DOUBAO_TTS -> R.string.ki_voice_tts_doubao
        VoiceServiceType.OPENAI_TTS -> R.string.ki_voice_tts_openai
        VoiceServiceType.VITS_TTS -> R.string.ki_voice_tts_vits
        VoiceServiceType.ZHIPU_TTS -> R.string.ki_voice_tts_zhipu
        VoiceServiceType.ALIYUN_TTS -> R.string.ki_voice_tts_aliyun
        VoiceServiceType.VOLCENGINE_TTS -> R.string.ki_voice_tts_volc
        VoiceServiceType.XFYUN_TTS -> R.string.ki_voice_tts_xf
        VoiceServiceType.XFYUN_WEB_TTS -> R.string.ki_voice_tts_xf_web
        VoiceServiceType.DOUBAO_WEB_TTS -> R.string.ki_voice_tts_doubao_web
    }
)

@Composable
internal fun TtsVoicePanel(
    profile: TtsProfile,
    busy: Boolean,
    loading: Boolean,
    onQuery: (() -> Unit)?,
    voices: List<Pair<String, String>>,
    error: Int?,
    edit: ((TtsProfile) -> TtsProfile) -> Unit,
) {
    SpeechConfigCard {
        val catalog = remember(profile.serviceType) { OfficialTtsPresets.voices(profile.serviceType) }
        val available = remember(catalog, voices) { (catalog + voices).distinctBy { it.first } }
        if (available.isNotEmpty()) {
            var query by remember(profile.id, profile.serviceType) { mutableStateOf("") }
            SettingsTextField(title = stringResource(R.string.ki_voice_search), value = query, enabled = !busy, onValueChange = { query = it })
            val selectedVoice = if (profile.serviceType == VoiceServiceType.VITS_TTS) profile.vitsConfig.speakerId else profile.httpConfig.voiceId
            val matches = remember(available, query) {
                available.filter { it.first.contains(query.trim(), true) || it.second.contains(query.trim(), true) }
            }
            if (matches.isEmpty()) Text(stringResource(R.string.ki_voice_no_results))
            else SpeechProfileDropdown(
                available.firstOrNull { it.first == selectedVoice }?.second
                    ?: selectedVoice.ifBlank { stringResource(R.string.ki_voice_choose) },
                !busy, matches, selectedVoice,
            ) { voice ->
                edit { if (it.serviceType == VoiceServiceType.VITS_TTS) it.copy(vitsConfig = it.vitsConfig.copy(speakerId = voice))
                    else it.copy(httpConfig = it.httpConfig.copy(voiceId = voice)) }
            }
        }
        if (profile.serviceType != VoiceServiceType.VITS_TTS) {
            SettingsTextField(title = stringResource(R.string.ki_voice_voice_id), value = profile.httpConfig.voiceId, enabled = !busy,
                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(voiceId = it)) } })
            if (profile.serviceType == VoiceServiceType.SIMPLE_TTS) SettingsTextField(title = stringResource(R.string.ki_voice_locale), value = profile.httpConfig.localeTag, enabled = !busy,
                onValueChange = { edit { p -> p.copy(httpConfig = p.httpConfig.copy(localeTag = it)) } })
        }
        if (onQuery != null) {
            OutlinedButton(onClick = onQuery, enabled = !busy || loading, shape = KiyoriUiShapes.control) {
                Text(stringResource(if (loading) android.R.string.cancel else R.string.ki_voice_get))
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        }
        if (profile.serviceType == VoiceServiceType.ALIYUN_TTS) {
            Text(stringResource(R.string.ki_voice_native), style = MaterialTheme.typography.bodySmall)
        } else {
            VoiceSlider(stringResource(R.string.ki_voice_speed), profile.speechRate, !busy) { value ->
                edit { it.copy(speechRate = value) }
            }
        }
        if (profile.serviceType in setOf(VoiceServiceType.SIMPLE_TTS, VoiceServiceType.XFYUN_TTS,
                VoiceServiceType.HTTP_TTS, VoiceServiceType.DOUBAO_WEB_TTS)) {
            VoiceSlider(stringResource(R.string.ki_voice_pitch), profile.pitch, !busy) { value ->
                edit { it.copy(pitch = value) }
            }
        }
    }
}

@Composable
private fun VoiceSlider(title: String, value: Float, enabled: Boolean, change: (Float) -> Unit) {
    val clamped = value.coerceIn(0.5f, 2f)
    KiyoriSettingsSliderRow(
        title = title,
        value = clamped,
        valueRange = 0.5f..2f,
        steps = 29,
        valueLabel = String.format(Locale.US, "%.2f×", clamped),
        defaultValue = 1f,
        enabled = enabled,
        onValueChange = { raw -> change((raw * 20f).roundToInt() / 20f) },
        onValueChangeFinished = {},
        onReset = { change(1f) },
        modifier = Modifier.semantics { contentDescription = title },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TtsAdvancedSettings(
    profile: TtsProfile,
    enabled: Boolean,
    onInvalid: (String, Boolean) -> Unit,
    edit: ((TtsProfile) -> TtsProfile) -> Unit,
) {
    // 清洗正则使用本地草稿保留用户正在输入的换行；只要空白行之外的规则发生编辑，
    // 就同步为已过滤的规则列表，保存时仍只持久化有效（非空）规则。
    var cleanerRegexDraft by remember(profile.id, profile.serviceType) {
        mutableStateOf(profile.cleanerRegexs.joinToString("\n"))
    }
    SpeechConfigCard {
        if (profile.serviceType == VoiceServiceType.HTTP_TTS) {
            SpeechProfileDropdown(profile.httpConfig.httpMethod, enabled, listOf("GET" to "GET", "POST" to "POST")) { method -> edit { it.copy(httpConfig = it.httpConfig.copy(httpMethod = method)) } }
            SettingsTextField(title = stringResource(R.string.ki_voice_content_type), value = profile.httpConfig.contentType, enabled = enabled, onValueChange = { value -> edit { it.copy(httpConfig = it.httpConfig.copy(contentType = value)) } })
            SettingsTextField(title = stringResource(R.string.ki_voice_body), value = profile.httpConfig.requestBody, enabled = enabled, singleLine = false, minLines = 3, onValueChange = { value -> edit { it.copy(httpConfig = it.httpConfig.copy(requestBody = value)) } })
            JsonConfigField(stringResource(R.string.ki_voice_headers), Json.encodeToString(profile.httpConfig.headers), enabled, onInvalid, sensitive = true) { raw ->
                val headers = Json.decodeFromString<Map<String, String>>(raw); edit { it.copy(httpConfig = it.httpConfig.copy(headers = headers)) }
            }
            JsonConfigField(stringResource(R.string.ki_voice_pipeline), HttpTtsResponsePipelineStep.encodeList(profile.httpConfig.responsePipeline), enabled, onInvalid) { raw ->
                val pipeline = HttpTtsResponsePipelineStep.parseList(raw); edit { it.copy(httpConfig = it.httpConfig.copy(responsePipeline = pipeline)) }
            }
            val modes = SpeechServicesPreferences.HttpTtsRateParameterMode.entries.map {
                val label = when (it) {
                    SpeechServicesPreferences.HttpTtsRateParameterMode.DIRECT -> R.string.ki_voice_rate_direct
                    SpeechServicesPreferences.HttpTtsRateParameterMode.OFFSET_PERCENT -> R.string.ki_voice_rate_offset
                }
                it.name to stringResource(label)
            }
            Text(stringResource(R.string.ki_voice_rate_mapping))
            val selected = profile.httpConfig.rateParameterMode.name
            SpeechProfileDropdown(modes.first { it.first == selected }.second, enabled, modes, selected) { mode ->
                edit { it.copy(httpConfig = it.httpConfig.copy(rateParameterMode = SpeechServicesPreferences.HttpTtsRateParameterMode.valueOf(mode))) }
            }
        }
        if (profile.serviceType == VoiceServiceType.VITS_TTS) {
            JsonConfigField(stringResource(R.string.ki_voice_model_options), Json.encodeToString(profile.vitsConfig.options), enabled, onInvalid) { raw ->
                val options = Json.decodeFromString<Map<String, String>>(raw); edit { it.copy(vitsConfig = it.vitsConfig.copy(options = options)) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val cleanerPresets = listOf(
                stringResource(R.string.ki_voice_skip_code) to "```[\\s\\S]*?```",
                stringResource(R.string.ki_voice_skip_urls) to "https?://\\S+",
                stringResource(R.string.ki_voice_skip_md) to "[*_~`#>]+",
            )
            cleanerPresets.forEach { (label, regex) ->
                val active = profile.cleanerRegexs.contains(regex)
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = label,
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
                )
            }
        }
        SettingsTextField(title = stringResource(R.string.ki_voice_clean), value = cleanerRegexDraft, enabled = enabled,
            singleLine = false, minLines = 3, onValueChange = { value ->
                cleanerRegexDraft = value
                edit { it.copy(cleanerRegexs = value.lines().filter(String::isNotBlank)) }
            })
        Text(stringResource(R.string.ki_voice_clean_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun JsonConfigField(title: String, stored: String, enabled: Boolean, onInvalid: (String, Boolean) -> Unit, sensitive: Boolean = false, onValid: (String) -> Unit) {
    var raw by remember { mutableStateOf(stored) }
    var invalid by remember { mutableStateOf(false) }
    var reveal by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = LocalIsCurrentScreen.current
    LaunchedEffect(current) { if (!current) reveal = false }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) reveal = false }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    SettingsTextField(title = title, value = raw, enabled = enabled, singleLine = false, minLines = 3, maxLines = 8,
        keyboardOptions = if (sensitive) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        visualTransformation = if (sensitive && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        trailingContent = if (sensitive) {
            {
                IconButton(onClick = { reveal = !reveal }) {
                    Icon(
                        if (reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        stringResource(if (reveal) R.string.hide_api_key else R.string.show_api_key),
                    )
                }
            }
        } else null,
        onValueChange = { raw = it; invalid = try { onValid(it); false } catch (failure: Exception) { true }; onInvalid(title, invalid) })
    if (invalid) Text(stringResource(R.string.ki_voice_invalid_json), color = MaterialTheme.colorScheme.error)
}
