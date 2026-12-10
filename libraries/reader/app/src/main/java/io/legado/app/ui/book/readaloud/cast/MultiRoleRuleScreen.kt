package io.legado.app.ui.book.readaloud.cast

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.ReaderHost
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem

/**
 * 朗读设置 hub（设置 → 朗读与听书）。
 */
@Composable
fun MultiRoleRuleRouteScreen(
    onBackClick: () -> Unit,
    onNavigateToVoicePool: () -> Unit,
    onNavigateToRecognition: () -> Unit,
    onNavigateToEngines: () -> Unit,
    onNavigateToBgmPool: () -> Unit,
    onNavigateToVoiceEffect: () -> Unit,
    onNavigateToCapsuleStyle: () -> Unit,
    onNavigateToRegexCast: () -> Unit,
) {
    val context = LocalContext.current
    val embeddedKiyori = LocalReaderDesign.current != null

    ReaderSettingsPage(
        title = "朗读与听书",
        onBack = onBackClick,
    ) {
        if (embeddedKiyori) {
            SplicedColumnGroup(title = "Kiyori 统一语音") {
                ClickableSettingItem(
                    title = "语音引擎与 TTS 中转",
                    description = "配置主软件统一语音合成引擎、音色与中转服务",
                    onClick = {
                        context.startActivity(
                            ReaderHost.ttsSettingsIntent(
                                context = context,
                                openRelayWorkbench = false,
                            )
                        )
                    },
                )
            }
        }
        SplicedColumnGroup(title = "声音、音效与胶囊") {
            ClickableSettingItem(
                title = stringResource(R.string.cast_voice_pool),
                description = stringResource(R.string.cast_voice_pool_summary),
                onClick = onNavigateToVoicePool,
            )
            ClickableSettingItem(
                title = stringResource(R.string.cast_bgm_pool),
                description = stringResource(R.string.cast_bgm_pool_summary),
                onClick = onNavigateToBgmPool,
            )
            ClickableSettingItem(
                title = stringResource(R.string.voice_effect),
                description = stringResource(R.string.voice_effect_hub_summary),
                onClick = onNavigateToVoiceEffect,
            )
            ClickableSettingItem(
                title = stringResource(R.string.capsule_style_title),
                description = stringResource(R.string.capsule_style_hub_summary),
                onClick = onNavigateToCapsuleStyle,
            )
        }
        SplicedColumnGroup(title = "引擎与多角色识别") {
            ClickableSettingItem(
                title = stringResource(R.string.read_aloud_engines_and_voices),
                description = stringResource(R.string.cast_tts_engines_summary),
                onClick = onNavigateToEngines,
            )
            ClickableSettingItem(
                title = stringResource(R.string.multi_role_recognition),
                description = stringResource(R.string.multi_role_recognition_summary),
                onClick = onNavigateToRecognition,
            )
            ClickableSettingItem(
                title = stringResource(R.string.regex_cast_rule),
                description = stringResource(R.string.regex_cast_rule_summary),
                onClick = onNavigateToRegexCast,
            )
        }
    }
}
