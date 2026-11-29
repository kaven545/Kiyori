package io.legado.app.ui.book.read.sheet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.domain.gateway.ReadAloudSettingsGateway
import io.legado.app.domain.model.settings.ReadAloudTimerMode
import io.legado.app.embedded.KiyoriTtsCatalog
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.ReaderHost
import io.legado.app.embedded.ReaderTtsBridge
import io.legado.app.model.ReadAloud
import io.legado.app.ui.book.read.ReadBookIntent
import io.legado.app.ui.book.read.ReadBookUiState
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.settingItem.TinyClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.TinySliderSettingItem
import io.legado.app.ui.widget.components.settingItem.TinySwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext

/**
 * 经典朗读控制面板的内容。
 *
 * 采用 Material 3 分组卡片与对称媒体控制栏；在 Kiyori 嵌入模式下提供统一语音配置快速切换与中转入口。
 */
@Composable
fun ReadAloudContent(
    state: ReadBookUiState,
    onIntent: (ReadBookIntent) -> Unit,
    onDismissRequest: () -> Unit,
    onOpenChapterList: () -> Unit,
    onGoToBackground: () -> Unit,
    onOpenMainMenu: () -> Unit,
    onShowReadAloudConfig: () -> Unit,
    onShowTimerSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val embeddedKiyori = LocalReaderDesign.current != null
    val ttsSpeechRate = state.readAloudTtsSpeechRate
    var speechRatePreview by remember(ttsSpeechRate) { mutableFloatStateOf(ttsSpeechRate.toFloat()) }
    var bgmVolumePreview by remember(state.bgmVolume) {
        mutableFloatStateOf(state.bgmVolume * 100f)
    }

    var kiyoriCatalog by remember { mutableStateOf<KiyoriTtsCatalog?>(null) }
    var activeKiyoriProfileId by remember { mutableStateOf("") }
    LaunchedEffect(embeddedKiyori) {
        if (embeddedKiyori) {
            val catalog = withContext(Dispatchers.IO) { ReaderTtsBridge.listProfiles(context) }
            kiyoriCatalog = catalog
            if (catalog != null) {
                activeKiyoriProfileId = catalog.currentProfileId
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Kiyori 统一语音快捷卡片
        if (embeddedKiyori) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Kiyori 统一语音",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val activeItem = kiyoriCatalog?.profiles?.firstOrNull { it.id == activeKiyoriProfileId }
                            Text(
                                text = activeItem?.let { "${it.name} · ${it.engineTitle}" }
                                    ?: "与软件语音引擎保持同步",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            onClick = { context.startActivity(ReaderHost.ttsSettingsIntent(context, openRelayWorkbench = false)) },
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("设置")
                        }
                        TextButton(
                            onClick = { context.startActivity(ReaderHost.ttsSettingsIntent(context, openRelayWorkbench = true)) },
                        ) {
                            Icon(Icons.Outlined.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("中转")
                        }
                    }

                    val profiles = kiyoriCatalog?.profiles.orEmpty()
                    if (profiles.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            profiles.forEach { profile ->
                                val selected = profile.id == activeKiyoriProfileId
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                ReaderTtsBridge.selectProfile(context, profile.id)
                                            }
                                            if (ok) {
                                                activeKiyoriProfileId = profile.id
                                                runCatching {
                                                    val gateway = GlobalContext.get().get<ReadAloudSettingsGateway>()
                                                    gateway.update { settings ->
                                                        settings.copy(
                                                            ttsEngine = ReaderTtsBridge.engineSelectionJson(
                                                                profileId = profile.id,
                                                                displayName = "Kiyori · ${profile.name}",
                                                            ),
                                                        )
                                                    }
                                                    ReadAloud.upReadAloudClass()
                                                }
                                                context.toastOnUi("已切换语音：${profile.name}")
                                            }
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = profile.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 对称 Material 3 媒体传输控制栏
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MediumTonalButton(
                        onClick = { onIntent(ReadBookIntent.ReadAloudPrevParagraph) },
                        icon = Icons.Default.SkipPrevious,
                        contentDescription = stringResource(R.string.prev_sentence),
                    )
                    FilledIconButton(
                        onClick = { onIntent(ReadBookIntent.ReadAloudTogglePause) },
                        modifier = Modifier.size(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = if (state.isReadAloudPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = stringResource(
                                if (state.isReadAloudPaused) R.string.audio_play else R.string.legado_md3_pause,
                            ),
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    MediumTonalButton(
                        onClick = {
                            onIntent(ReadBookIntent.ReadAloudStop)
                            onDismissRequest()
                        },
                        icon = Icons.Default.Stop,
                        contentDescription = stringResource(R.string.stop),
                    )
                    MediumTonalButton(
                        onClick = { onIntent(ReadBookIntent.ReadAloudNextParagraph) },
                        icon = Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.next_sentence),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MediumTonalButton(
                        onClick = { onIntent(ReadBookIntent.ReadAloudPrevChapter) },
                        text = stringResource(R.string.previous_chapter),
                        modifier = Modifier.weight(1f),
                    )
                    MediumTonalButton(
                        onClick = { onIntent(ReadBookIntent.ReadAloudNextChapter) },
                        text = stringResource(R.string.next_chapter),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        TinyClickableSettingItem(
            title = stringResource(R.string.set_timer),
            description = readAloudTimerSummary(state),
            onClick = onShowTimerSettings,
        )

        TinySliderSettingItem(
            title = stringResource(R.string.cast_bgm_master_volume),
            value = state.bgmVolume * 100f,
            valueRange = 0f..100f,
            steps = 19,
            valueFormat = { "${it.toInt()}%" },
            onValueChange = { bgmVolumePreview = it },
            onValueChangeFinished = {
                onIntent(ReadBookIntent.SetBgmVolume(bgmVolumePreview / 100f))
            },
        )

        TinySwitchSettingItem(
            title = stringResource(R.string.flow_sys),
            checked = state.readAloudTtsFollowSys,
            onCheckedChange = {
                onIntent(ReadBookIntent.SetReadAloudTtsFollowSys(it))
            },
        )

        TinySliderSettingItem(
            title = stringResource(R.string.read_aloud_speed),
            description = stringResource(R.string.read_aloud_speed_summary),
            value = ttsSpeechRate.toFloat(),
            valueRange = 0f..80f,
            steps = 79,
            enabled = !state.readAloudTtsFollowSys,
            onValueChange = { speechRatePreview = it },
            onValueChangeFinished = {
                onIntent(ReadBookIntent.SetReadAloudTtsSpeechRate(speechRatePreview.toInt()))
            },
        )

        Spacer(Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            ActionButton(
                icon = Icons.Default.Menu,
                label = stringResource(R.string.main_menu),
                onClick = onOpenMainMenu,
            )
            ActionButton(
                icon = Icons.AutoMirrored.Filled.List,
                label = stringResource(R.string.chapter_list),
                onClick = onOpenChapterList,
            )
            ActionButton(
                icon = Icons.Default.VisibilityOff,
                label = stringResource(R.string.to_backstage),
                onClick = onGoToBackground,
            )
            ActionButton(
                icon = Icons.Default.Settings,
                label = stringResource(R.string.setting),
                onClick = onShowReadAloudConfig,
            )
            ActionButton(
                icon = Icons.Default.Headphones,
                label = stringResource(R.string.switch_to_read_aloud_player),
                onClick = { onIntent(ReadBookIntent.OpenReadAloudPlayer) },
            )
        }
    }
}

/**
 * 定时入口的摘要：按当前模式显示剩余分钟或剩余章数，未开启显示「关闭」。
 */
@Composable
private fun readAloudTimerSummary(state: ReadBookUiState): String = when {
    state.readAloudTimerMode == ReadAloudTimerMode.Chapter.storageValue &&
            state.readAloudTimerChapters > 0 ->
        stringResource(R.string.timer_chapters, state.readAloudTimerChapters)

    state.readAloudTimerMode == ReadAloudTimerMode.Minute.storageValue &&
            state.readAloudTtsTimer > 0 ->
        stringResource(R.string.timer_m, state.readAloudTtsTimer)

    else -> stringResource(R.string.legado_md3_close)
}

@Composable
private fun ActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MediumTonalButton(
            onClick = onClick,
            icon = icon,
            contentDescription = label,
        )
        Spacer(Modifier.height(4.dp))
        AppText(
            text = label,
            style = LegadoTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
