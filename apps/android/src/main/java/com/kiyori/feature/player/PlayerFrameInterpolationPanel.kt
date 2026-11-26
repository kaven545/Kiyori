package com.kiyori.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationArtifactMasking
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSceneChange
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.player.Anime4KMode
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.PlayerSettingsStore
import java.util.Locale

@Composable
internal fun PlayerFrameInterpolationPanelContent(
    session: PlayerSession,
    state: PlayerSessionState,
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    onOpenAnime4K: () -> Unit,
) {
    val current = state.frameInterpolation
    val telemetry = state.frameInterpolationTelemetry
    // 不以 current.mode 为 remember 键，避免关闭总开关后遗忘用户刚刚选择的档位（如动画专精）。
    var lastSelectedActiveMode by
        remember {
            mutableStateOf(
                when {
                    current.mode.enabled -> current.mode
                    settings.frameInterpolation.mode.enabled -> settings.frameInterpolation.mode
                    else -> PlayerFrameInterpolationMode.ULTRA
                },
            )
        }
    LaunchedEffect(current.mode) {
        if (current.mode.enabled) {
            lastSelectedActiveMode = current.mode
        }
    }

    // 1. 实时状态与性能遥测卡片
    FrameInterpolationStatusCard(
        mode = current.mode,
        anime4KMode = state.anime4KMode,
        telemetry = telemetry,
    )

    // 2. 总开关（支持播放中热切换，不中断进度、不与超分冲突）
    PlayerPanelToggle(
        title = "开启 GPU 光流二倍插帧 (2×)",
        description = "多尺度双向光流 + 遮挡感知合成（非 MPV 伪插帧）；可与 Anime4K 超分同时开启",
        checked = current.enabled,
    ) { enabled ->
        val nextMode = if (enabled) lastSelectedActiveMode else PlayerFrameInterpolationMode.OFF
        session.setFrameInterpolation(current.copy(mode = nextMode))
    }

    // 3. 光流引擎画质档位（参考 SVPlayer，默认适配骁龙 8e6 旗舰算力）
    PlayerSectionLabel("光流引擎档位", "已针对骁龙 8 系旗舰 Adreno GPU 优化，切换即时生效")
    listOf(
        PlayerFrameInterpolationMode.ULTRA,
        PlayerFrameInterpolationMode.BALANCED,
        PlayerFrameInterpolationMode.ANIME,
        PlayerFrameInterpolationMode.CINEMA,
    ).forEach { mode ->
        val icon =
            when (mode) {
                PlayerFrameInterpolationMode.ULTRA -> Icons.Outlined.Speed
                PlayerFrameInterpolationMode.ANIME -> Icons.Outlined.AutoAwesome
                PlayerFrameInterpolationMode.CINEMA -> Icons.Outlined.MovieFilter
                else -> Icons.Outlined.Tune
            }
        PlayerPanelAction(
            title =
                if (mode == PlayerFrameInterpolationMode.ULTRA) {
                    "${mode.displayName} · 旗舰推荐"
                } else {
                    mode.displayName
                },
            description = mode.description,
            icon = icon,
            selected = current.mode == mode,
        ) {
            lastSelectedActiveMode = mode
            session.setFrameInterpolation(current.copy(mode = mode))
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    // 4. SVPlayer 级高级微调
    PlayerSectionLabel("伪影抑制 (Artifact Masking)", current.artifactMasking.description)
    PlayerChoiceRow(
        options =
            PlayerFrameInterpolationArtifactMasking.entries.map { it.displayName to it },
        value = current.artifactMasking,
    ) { masking ->
        session.setFrameInterpolation(current.copy(artifactMasking = masking))
    }

    PlayerSectionLabel("场景切换处理", current.sceneChangeMode.description)
    PlayerChoiceRow(
        options =
            PlayerFrameInterpolationSceneChange.entries.map { it.displayName to it },
        value = current.sceneChangeMode,
    ) { sceneMode ->
        session.setFrameInterpolation(current.copy(sceneChangeMode = sceneMode))
    }

    PlayerSectionLabel(
        "最高输出帧率上限",
        "片源 2× 超过上限或高倍速播放时自动无缝直通，避免掉帧与发热",
    )
    PlayerChoiceRow(
        options = PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS.map { "${it} fps" to it },
        value = current.maxOutputFps,
    ) { cap ->
        session.setFrameInterpolation(current.copy(maxOutputFps = cap))
    }

    PlayerPanelToggle(
        title = "字幕与静态文字保护",
        description = "识别高对比度 ASS/SRT 字幕与台标并锁定零位移，防止文字边缘拉扯变形",
        checked = current.subtitleGuard,
    ) { guard ->
        session.setFrameInterpolation(current.copy(subtitleGuard = guard))
    }

    PlayerPanelToggle(
        title = "显示实时帧率浮标",
        description = "在播放画面左上角轻量化展示源帧率、输出帧率与 GPU 耗时",
        checked = current.showFpsHud,
    ) { hud ->
        session.setFrameInterpolation(current.copy(showFpsHud = hud))
    }

    PlayerPanelToggle(
        title = "新视频自动保持插帧模式",
        description = "开启后切换剧集或打开新视频时沿用当前插帧档位",
        checked = settings.rememberFrameInterpolation,
    ) { remember ->
        store.setRememberFrameInterpolation(remember)
        if (remember) {
            store.setFrameInterpolation(current)
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    // 5. 与 Anime4K 超分协同快捷入口
    PlayerPanelAction(
        title = "Anime4K 超分（可与插帧同时开启）",
        description =
            if (state.anime4KMode == Anime4KMode.OFF) {
                "当前未开启超分 · 开启后先由 MPV 执行超分，再由 GPU 光流合成 2× 帧率"
            } else {
                "当前已并行运行：${formatAnime4KMode(state.anime4KMode).first} · 点击切换超分档位"
            },
        icon = Icons.Outlined.AutoAwesome,
        selected = state.anime4KMode != Anime4KMode.OFF,
        onClick = onOpenAnime4K,
    )
}

@Composable
private fun FrameInterpolationStatusCard(
    mode: PlayerFrameInterpolationMode,
    anime4KMode: Anime4KMode,
    telemetry: PlayerFrameInterpolationTelemetry,
) {
    val activeAccent =
        when {
            !mode.enabled -> Color.White.copy(alpha = 0.45f)
            telemetry.active -> Color(0xFF66E3A6)
            telemetry.bypassReasonId == "unsupported" -> Color(0xFFFF8A8A)
            else -> PlayerAccent
        }
    val statusText =
        when {
            !mode.enabled -> "未开启 · 原始帧率直通"
            telemetry.active -> "2× GPU 光流实时合成中 · ${mode.shortLabel}"
            else -> telemetry.bypassReasonLabel() ?: "已开启 · 等待视频帧"
        }

    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(activeAccent),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (mode.enabled && anime4KMode != Anime4KMode.OFF) {
                    Text(
                        text = "+超分 ${anime4KMode.name.replace("_PLUS", "+")}",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (mode.enabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TelemetryMetric(
                        label = "帧率变换",
                        value = formatFpsTransition(telemetry),
                        modifier = Modifier.weight(1.1f),
                    )
                    TelemetryMetric(
                        label = "GPU 耗时",
                        value =
                            if (telemetry.gpuTimeMs > 0.05f) {
                                String.format(Locale.US, "%.1f ms", telemetry.gpuTimeMs)
                            } else {
                                "—"
                            },
                        modifier = Modifier.weight(0.9f),
                    )
                    TelemetryMetric(
                        label = "切镜/跳过",
                        value = "${telemetry.sceneCuts} / ${telemetry.duplicateSkips}",
                        modifier = Modifier.weight(0.95f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PlayerInterpolationFpsHud(
    state: PlayerSessionState,
    modifier: Modifier = Modifier,
) {
    val cfg = state.frameInterpolation
    if (!cfg.enabled || !cfg.showFpsHud) return
    val telemetry = state.frameInterpolationTelemetry
    val dotColor =
        when {
            telemetry.active -> Color(0xFF66E3A6)
            telemetry.bypassReasonId == "unsupported" -> Color(0xFFFF8A8A)
            else -> PlayerAccent
        }
    val text =
        buildString {
            append("2× ")
            append(cfg.mode.shortLabel)
            if (telemetry.active && telemetry.sourceFps > 1f) {
                append(" · ")
                append(formatFpsTransition(telemetry))
                if (telemetry.gpuTimeMs > 0.05f) {
                    append(String.format(Locale.US, " · %.1fms", telemetry.gpuTimeMs))
                }
            } else {
                telemetry.bypassReasonLabel()?.let { reason ->
                    append(" · ")
                    append(reason)
                }
            }
            if (state.anime4KMode != Anime4KMode.OFF) {
                append(" · 超分")
                append(state.anime4KMode.name.replace("_PLUS", "+"))
            }
        }
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xA610131A))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun formatFpsTransition(telemetry: PlayerFrameInterpolationTelemetry): String {
    if (telemetry.sourceFps < 1f) return "— → —"
    val src = String.format(Locale.US, "%.0f", telemetry.sourceFps)
    val dst =
        String.format(
            Locale.US,
            "%.0f",
            if (telemetry.outputFps > 1f) telemetry.outputFps else telemetry.sourceFps * 2f,
        )
    return "$src→$dst fps"
}

internal fun formatInterpolationDiagnosticSummary(state: PlayerSessionState): String {
    val cfg = state.frameInterpolation
    if (!cfg.enabled) return "关闭"
    val t = state.frameInterpolationTelemetry
    return buildString {
        append(cfg.mode.displayName)
        if (t.active && t.sourceFps > 1f) {
            append(" · ")
            append(formatFpsTransition(t))
            append(String.format(Locale.US, " · GPU %.1fms", t.gpuTimeMs))
            append(" · 切镜 ${t.sceneCuts} / 重复跳过 ${t.duplicateSkips}")
        } else {
            t.bypassReasonLabel()?.let { reason ->
                append(" · ")
                append(reason)
            }
        }
    }
}
