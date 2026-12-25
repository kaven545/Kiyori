package com.kiyori.app.ai.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.ui.speech.titleRes

internal const val KIYORI_VOICE_CENTER_PAGE_TITLE = "语音"

internal enum class KiyoriVoiceCenterAction {
    OPEN_STT_SETTINGS,
    OPEN_TTS_SETTINGS,
    OPEN_VOICE_WAKEUP,
    OPEN_READER_READ_ALOUD,
    OPEN_STT_WORKBENCH,
    OPEN_TTS_WORKBENCH,
}

internal data class KiyoriVoiceCenterEntrySpec(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val iconTone: KiyoriSemanticTone,
    val action: KiyoriVoiceCenterAction,
)

internal data class KiyoriVoiceCenterGroupSpec(
    val id: String,
    val title: String,
    val entries: List<KiyoriVoiceCenterEntrySpec>,
    val footer: String? = null,
)

/**
 * 统一语音设置中心目录（对齐 dsh-Go 语音配置层级与设计稿 07）：
 * 1. 识别与合成（语音识别、语音合成）
 * 2. 对话与阅读（语音唤醒、朗读与听书）
 * 3. 语音工具（语音转文字、文字转语音工作台快捷入口）
 */
internal val kiyoriVoiceCenterSections: List<KiyoriVoiceCenterGroupSpec> =
    listOf(
        KiyoriVoiceCenterGroupSpec(
            id = "recognition_and_synthesis",
            title = "识别与合成",
            entries = listOf(
                KiyoriVoiceCenterEntrySpec(
                    title = "语音识别",
                    subtitle = "离线模型、在线服务、热词与识别语言",
                    icon = Icons.Outlined.Mic,
                    iconTone = KiyoriSemanticTone.BLUE,
                    action = KiyoriVoiceCenterAction.OPEN_STT_SETTINGS,
                ),
                KiyoriVoiceCenterEntrySpec(
                    title = "语音合成",
                    subtitle = "合成引擎、音色、语速音调、试听与本地中转",
                    icon = Icons.Outlined.GraphicEq,
                    iconTone = KiyoriSemanticTone.PURPLE,
                    action = KiyoriVoiceCenterAction.OPEN_TTS_SETTINGS,
                ),
            ),
        ),
        KiyoriVoiceCenterGroupSpec(
            id = "conversation_and_reading",
            title = "对话与阅读",
            entries = listOf(
                KiyoriVoiceCenterEntrySpec(
                    title = "语音唤醒",
                    subtitle = "始终监听、唤醒词与语音通话行为",
                    icon = Icons.Outlined.RecordVoiceOver,
                    iconTone = KiyoriSemanticTone.CYAN,
                    action = KiyoriVoiceCenterAction.OPEN_VOICE_WAKEUP,
                ),
                KiyoriVoiceCenterEntrySpec(
                    title = "朗读与听书",
                    subtitle = "音色池、多角色与背景音乐",
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    iconTone = KiyoriSemanticTone.GREEN,
                    action = KiyoriVoiceCenterAction.OPEN_READER_READ_ALOUD,
                ),
            ),
        ),
        KiyoriVoiceCenterGroupSpec(
            id = "voice_tools",
            title = "语音工具",
            entries = listOf(
                KiyoriVoiceCenterEntrySpec(
                    title = "语音转文字",
                    subtitle = "打开实时听写与音视频转录工作台",
                    icon = Icons.Outlined.MicNone,
                    iconTone = KiyoriSemanticTone.ORANGE,
                    action = KiyoriVoiceCenterAction.OPEN_STT_WORKBENCH,
                ),
                KiyoriVoiceCenterEntrySpec(
                    title = "文字转语音",
                    subtitle = "打开文本与文件合成导出工作台",
                    icon = Icons.Outlined.VolumeUp,
                    iconTone = KiyoriSemanticTone.PINK,
                    action = KiyoriVoiceCenterAction.OPEN_TTS_WORKBENCH,
                ),
            ),
            footer = "设置页仅展示当前配置摘要，进入本页不会自动开始录音、下载模型或启动后台服务。",
        ),
    )

internal fun formatVoiceCenterSttSummary(
    profileName: String?,
    engineLabel: String?,
): String {
    val cleanProfile = profileName?.trim().orEmpty()
    val cleanEngine = engineLabel?.trim().orEmpty()
    return when {
        cleanProfile.isNotEmpty() && cleanEngine.isNotEmpty() &&
            !cleanProfile.equals(cleanEngine, ignoreCase = true) -> "$cleanProfile · $cleanEngine"
        cleanEngine.isNotEmpty() -> cleanEngine
        cleanProfile.isNotEmpty() -> cleanProfile
        else -> "系统默认"
    }
}

internal fun formatVoiceCenterTtsSummary(
    profileName: String?,
    engineLabel: String?,
    voiceId: String?,
): String {
    val cleanEngine = engineLabel?.trim().orEmpty()
    val cleanProfile = profileName?.trim().orEmpty()
    val cleanVoice = voiceId?.trim().orEmpty()
    val primary = cleanProfile.ifEmpty { cleanEngine }.ifEmpty { "默认音色" }
    return when {
        cleanVoice.isNotEmpty() && !primary.contains(cleanVoice, ignoreCase = true) ->
            "$primary · $cleanVoice"
        cleanEngine.isNotEmpty() && cleanProfile.isNotEmpty() &&
            !cleanProfile.equals(cleanEngine, ignoreCase = true) ->
            "$cleanProfile · $cleanEngine"
        else -> primary
    }
}

internal fun formatVoiceCenterWakeupSummary(
    enabled: Boolean,
    wakePhrase: String?,
    recognitionMode: WakeWordPreferences.WakeRecognitionMode,
): String {
    if (!enabled) return "已关闭"
    val cleanPhrase = wakePhrase?.trim().orEmpty()
    return when {
        recognitionMode == WakeWordPreferences.WakeRecognitionMode.PERSONAL_TEMPLATE -> "已开启 · 个人声纹"
        cleanPhrase.isNotEmpty() -> "已开启 · $cleanPhrase"
        else -> "已开启"
    }
}

@StringRes
private fun voiceCenterTtsTypeTitleRes(type: VoiceServiceType): Int =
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

/**
 * 统一语音设置中心页：仅只读订阅当前 STT / TTS / 语音唤醒偏好以生成一行状态摘要，
 * 绝不在进入时触发录音、模型下载或后台服务启动。
 */
@Composable
internal fun KiyoriVoiceCenterSettingsPage(
    onBack: () -> Unit,
    onOpenSttSettings: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onOpenVoiceWakeupSettings: () -> Unit,
    onOpenReaderReadAloud: () -> Unit,
    onOpenSttWorkbench: () -> Unit,
    onOpenTtsWorkbench: () -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val speechPrefs = remember(context) { SpeechServiceProfilesPreferences(context.applicationContext) }
    val wakePrefs = remember(context) { WakeWordPreferences(context.applicationContext) }

    val sttSnapshot by speechPrefs.sttProfilesSnapshotFlow.collectAsState(initial = null)
    val ttsSnapshot by speechPrefs.ttsProfilesSnapshotFlow.collectAsState(initial = null)
    val wakeListeningEnabled by wakePrefs.alwaysListeningEnabledFlow.collectAsState(
        initial = WakeWordPreferences.DEFAULT_ALWAYS_LISTENING_ENABLED,
    )
    val wakePhrase by wakePrefs.wakePhraseFlow.collectAsState(
        initial = WakeWordPreferences.DEFAULT_WAKE_PHRASE,
    )
    val wakeRecognitionMode by wakePrefs.wakeRecognitionModeFlow.collectAsState(
        initial = WakeWordPreferences.WakeRecognitionMode.STT,
    )

    val sttEngineLabel = sttSnapshot?.current?.serviceType?.let { stringResource(it.titleRes()) }
    val sttSummary = remember(sttSnapshot?.current?.name, sttEngineLabel) {
        formatVoiceCenterSttSummary(
            profileName = sttSnapshot?.current?.name,
            engineLabel = sttEngineLabel,
        )
    }

    val ttsCurrent = ttsSnapshot?.current
    val ttsEngineLabel = ttsCurrent?.serviceType?.let { stringResource(voiceCenterTtsTypeTitleRes(it)) }
    val ttsVoiceId = remember(ttsCurrent) {
        when (ttsCurrent?.serviceType) {
            VoiceServiceType.VITS_TTS -> ttsCurrent.vitsConfig.speakerId
            else -> ttsCurrent?.httpConfig?.voiceId
        }
    }
    val ttsSummary = remember(ttsCurrent?.name, ttsEngineLabel, ttsVoiceId) {
        formatVoiceCenterTtsSummary(
            profileName = ttsCurrent?.name,
            engineLabel = ttsEngineLabel,
            voiceId = ttsVoiceId,
        )
    }

    val wakeSummary = remember(wakeListeningEnabled, wakePhrase, wakeRecognitionMode) {
        formatVoiceCenterWakeupSummary(
            enabled = wakeListeningEnabled,
            wakePhrase = wakePhrase,
            recognitionMode = wakeRecognitionMode,
        )
    }

    KiyoriCollapsingSettingsPage(
        title = KIYORI_VOICE_CENTER_PAGE_TITLE,
        onBack = onBack,
        headerAction = onOpenSearch?.let { openSearch ->
            {
                val colors = LocalKiyoriSettingsColors.current
                Box(
                    modifier = Modifier
                        .size(KiyoriTopBarGeometry.action.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = openSearch)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "搜索设置",
                        tint = colors.primaryText,
                        modifier = Modifier.size(KiyoriTopBarGeometry.icon.dp),
                    )
                }
            }
        },
        modifier = modifier,
    ) {
        items(
            items = kiyoriVoiceCenterSections,
            key = KiyoriVoiceCenterGroupSpec::id,
        ) { group ->
            KiyoriSettingsSection(
                title = group.title,
                footer = group.footer,
            ) {
                group.entries.forEachIndexed { index, entry ->
                    val trailingValue = when (entry.action) {
                        KiyoriVoiceCenterAction.OPEN_STT_SETTINGS -> sttSummary
                        KiyoriVoiceCenterAction.OPEN_TTS_SETTINGS -> ttsSummary
                        KiyoriVoiceCenterAction.OPEN_VOICE_WAKEUP -> wakeSummary
                        KiyoriVoiceCenterAction.OPEN_READER_READ_ALOUD -> "阅读配置"
                        KiyoriVoiceCenterAction.OPEN_STT_WORKBENCH,
                        KiyoriVoiceCenterAction.OPEN_TTS_WORKBENCH,
                        -> null
                    }
                    KiyoriSettingsRow(
                        title = entry.title,
                        description = entry.subtitle,
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = entry.icon,
                        iconTone = entry.iconTone,
                        value = trailingValue,
                        onClick = {
                            when (entry.action) {
                                KiyoriVoiceCenterAction.OPEN_STT_SETTINGS -> onOpenSttSettings()
                                KiyoriVoiceCenterAction.OPEN_TTS_SETTINGS -> onOpenTtsSettings()
                                KiyoriVoiceCenterAction.OPEN_VOICE_WAKEUP -> onOpenVoiceWakeupSettings()
                                KiyoriVoiceCenterAction.OPEN_READER_READ_ALOUD -> onOpenReaderReadAloud()
                                KiyoriVoiceCenterAction.OPEN_STT_WORKBENCH -> onOpenSttWorkbench()
                                KiyoriVoiceCenterAction.OPEN_TTS_WORKBENCH -> onOpenTtsWorkbench()
                            }
                        },
                    )
                    if (index != group.entries.lastIndex) {
                        KiyoriSettingsDivider()
                    }
                }
            }
        }
    }
}
