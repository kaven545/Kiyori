package com.kiyori.feature.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationArtifactMasking
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMultiplier
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSceneChange
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.player.Anime4KMode
import com.kiyori.runtime.player.PlayerDecoderBackend
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.PlayerSettingsStore
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 读取当前设备主屏实际最高刷新率，帮助用户精准匹配插帧输出帧率上限。 */
internal fun detectDeviceDisplayRefreshHz(context: Context): Int? =
    runCatching {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        val rates =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && display != null) {
                display.supportedModes.map { it.refreshRate } + display.refreshRate
            } else {
                listOfNotNull(display?.refreshRate)
            }
        rates.maxOrNull()?.takeIf { it.isFinite() && it >= 30f }?.roundToInt()
    }.getOrNull()

internal fun recommendedMaxOutputFpsForDisplay(refreshHz: Int?): Int =
    when {
        refreshHz == null -> 120
        refreshHz >= 138 -> 144
        refreshHz >= 110 -> 120
        refreshHz >= 84 -> 90
        else -> 60
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerFrameInterpolationPanelContent(
    session: PlayerSession,
    state: PlayerSessionState,
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    onOpenAnime4K: () -> Unit,
) {
    val context = LocalContext.current
    val current = state.frameInterpolation
    val telemetry = state.frameInterpolationTelemetry
    val displayRefreshHz = remember(context) { detectDeviceDisplayRefreshHz(context) }
    val recommendedFpsCap = remember(displayRefreshHz) { recommendedMaxOutputFpsForDisplay(displayRefreshHz) }
    // 不以 current.mode 为 remember 键，避免关闭总开关后遗忘用户刚刚选择的档位（如动漫专精）。
    var lastSelectedActiveMode by
        remember {
            mutableStateOf(
                when {
                    current.mode.enabled -> current.mode
                    settings.frameInterpolation.mode.enabled -> settings.frameInterpolation.mode
                    else -> PlayerFrameInterpolationMode.ANIME
                },
            )
        }
    LaunchedEffect(current.mode) {
        if (current.mode.enabled) {
            lastSelectedActiveMode = current.mode
        }
    }

    // 1. 实时状态与性能遥测卡片（VFI v3 逐相位防撕裂 + 超分协同状态）
    FrameInterpolationStatusCard(
        mode = current.mode,
        multiplier = current.multiplier,
        anime4KMode = state.anime4KMode,
        telemetry = telemetry,
    )

    // 2. 软解性能提示（当开启超分或插帧但仍为软件解码时，提供一键切硬解复制入口，绝不静默切换）
    if (state.decoderBackend == PlayerDecoderBackend.SOFTWARE &&
        (current.enabled || state.anime4KMode != Anime4KMode.OFF)
    ) {
        PlayerSoftwareDecoderAdvisoryCard(
            onSwitchToHardwareCopy = { store.setDecoderBackend(PlayerDecoderBackend.MEDIACODEC_COPY) },
        )
    }

    // 3. 总开关（支持播放中热切换，不中断进度、不与超分冲突）
    PlayerPanelToggle(
        title = "开启 GPU 光流插帧 (VFI v3)",
        description = "逐相位双向光流投影 + 轮廓吸附防撕裂 + 超分协同降载，支持 2×–5× / 满帧输出",
        checked = current.enabled,
    ) { enabled ->
        val nextMode = if (enabled) lastSelectedActiveMode else PlayerFrameInterpolationMode.OFF
        session.setFrameInterpolation(current.copy(mode = nextMode))
    }

    // 4. 一键协同场景预设（同时优化超分 + 插帧参数，彻底告别动态撕裂）
    PlayerSectionLabel(
        "一键画质协同方案",
        "原子同步超分与 VFI v3 防撕裂参数，兼顾画质锐度、帧率节拍与功耗",
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val isAnimeMax =
            state.anime4KMode == Anime4KMode.ANIME_ULTRA &&
                current.mode == PlayerFrameInterpolationMode.ANIME &&
                current.multiplier == PlayerFrameInterpolationMultiplier.AUTO_TARGET
        val isAnimeClean =
            state.anime4KMode == Anime4KMode.ANIME_DENOISE_ULTRA &&
                current.mode == PlayerFrameInterpolationMode.ANIME &&
                current.artifactMasking == PlayerFrameInterpolationArtifactMasking.STRONG
        val isCinema =
            state.anime4KMode == Anime4KMode.REAL_FSR &&
                current.mode == PlayerFrameInterpolationMode.CINEMA
        val isAllOff = state.anime4KMode == Anime4KMode.OFF && !current.enabled

        FilterChip(
            selected = isAnimeMax,
            onClick = {
                lastSelectedActiveMode = PlayerFrameInterpolationMode.ANIME
                session.applyVisualEnhancementCombo(
                    anime4KMode = Anime4KMode.ANIME_ULTRA,
                    frameInterpolation =
                        current.copy(
                            mode = PlayerFrameInterpolationMode.ANIME,
                            multiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
                            artifactMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
                            sceneChangeMode = PlayerFrameInterpolationSceneChange.REPEAT_CLEAN,
                            maxOutputFps = recommendedFpsCap,
                            subtitleGuard = true,
                        ),
                )
            },
            label = { Text("番剧满血防撕裂") },
        )
        FilterChip(
            selected = isAnimeClean,
            onClick = {
                lastSelectedActiveMode = PlayerFrameInterpolationMode.ANIME
                session.applyVisualEnhancementCombo(
                    anime4KMode = Anime4KMode.ANIME_DENOISE_ULTRA,
                    frameInterpolation =
                        current.copy(
                            mode = PlayerFrameInterpolationMode.ANIME,
                            multiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
                            artifactMasking = PlayerFrameInterpolationArtifactMasking.STRONG,
                            sceneChangeMode = PlayerFrameInterpolationSceneChange.REPEAT_CLEAN,
                            maxOutputFps = recommendedFpsCap,
                            subtitleGuard = true,
                        ),
                )
            },
            label = { Text("流媒体番剧纯净") },
        )
        FilterChip(
            selected = isCinema,
            onClick = {
                lastSelectedActiveMode = PlayerFrameInterpolationMode.CINEMA
                session.applyVisualEnhancementCombo(
                    anime4KMode = Anime4KMode.REAL_FSR,
                    frameInterpolation =
                        current.copy(
                            mode = PlayerFrameInterpolationMode.CINEMA,
                            multiplier = PlayerFrameInterpolationMultiplier.AUTO_TARGET,
                            artifactMasking = PlayerFrameInterpolationArtifactMasking.MEDIUM,
                            sceneChangeMode = PlayerFrameInterpolationSceneChange.REPEAT_CLEAN,
                            maxOutputFps = recommendedFpsCap,
                            subtitleGuard = true,
                        ),
                )
            },
            label = { Text("影院写实 FSR") },
        )
        FilterChip(
            selected = isAllOff,
            onClick = {
                session.applyVisualEnhancementCombo(
                    anime4KMode = Anime4KMode.OFF,
                    frameInterpolation = current.copy(mode = PlayerFrameInterpolationMode.OFF),
                )
            },
            label = { Text("全部关闭") },
        )
    }

    // 5. 插帧倍率与目标帧率策略
    PlayerSectionLabel("插帧倍率", current.multiplier.description)
    PlayerChoiceRow(
        options =
            PlayerFrameInterpolationMultiplier.entries.map { it.shortLabel to it },
        value = current.multiplier,
    ) { multiplier ->
        session.setFrameInterpolation(current.copy(multiplier = multiplier))
    }

    // 6. 光流引擎画质档位
    PlayerSectionLabel("光流引擎档位", "乒乓金字塔 + 矢量中值边缘屏障滤波，热切换不黑屏、不中断播放")
    listOf(
        PlayerFrameInterpolationMode.ANIME,
        PlayerFrameInterpolationMode.ULTRA,
        PlayerFrameInterpolationMode.BALANCED,
        PlayerFrameInterpolationMode.CINEMA,
    ).forEach { mode ->
        val icon =
            when (mode) {
                PlayerFrameInterpolationMode.ULTRA -> Icons.Outlined.Speed
                PlayerFrameInterpolationMode.ANIME -> Icons.Outlined.AutoAwesome
                PlayerFrameInterpolationMode.CINEMA -> Icons.Outlined.MovieFilter
                else -> Icons.Outlined.Tune
            }
        val title =
            when (mode) {
                PlayerFrameInterpolationMode.ANIME -> "${mode.displayName} · 番剧防撕裂推荐"
                PlayerFrameInterpolationMode.ULTRA -> "${mode.displayName} · 旗舰高精度"
                else -> mode.displayName
            }
        PlayerPanelAction(
            title = title,
            description = mode.description,
            icon = icon,
            selected = current.mode == mode,
        ) {
            lastSelectedActiveMode = mode
            session.setFrameInterpolation(current.copy(mode = mode))
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    // 7. SVPlayer 级高级微调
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
        title =
            if (displayRefreshHz != null) {
                "最高输出帧率上限 · 当前屏幕 ${displayRefreshHz}Hz"
            } else {
                "最高输出帧率上限"
            },
        detail = "自动对齐无缝高刷切换；建议与屏幕刷新率一致以获得最稳节拍",
    )
    PlayerChoiceRow(
        options = PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS.map { "${it} fps" to it },
        value = current.maxOutputFps,
    ) { cap ->
        session.setFrameInterpolation(current.copy(maxOutputFps = cap))
    }

    PlayerPanelToggle(
        title = "字幕与静态文字保护",
        description = "3×3 膨胀锁定高对比度 ASS/SRT 字幕与台标零位移，高倍插帧下边缘零拉扯",
        checked = current.subtitleGuard,
    ) { guard ->
        session.setFrameInterpolation(current.copy(subtitleGuard = guard))
    }

    PlayerPanelToggle(
        title = "显示实时帧率浮标",
        description = "在播放画面左上角轻量化展示倍率、源/输出帧率与 GPU 光流耗时",
        checked = current.showFpsHud,
    ) { hud ->
        session.setFrameInterpolation(current.copy(showFpsHud = hud))
    }

    PlayerPanelToggle(
        title = "新视频自动保持插帧模式",
        description = "开启后切换剧集或打开新视频时沿用当前插帧档位与倍率",
        checked = settings.rememberFrameInterpolation,
    ) { remember ->
        store.setRememberFrameInterpolation(
            enabled = remember,
            syncSettings = if (remember) current else null,
        )
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    // 8. 与超分画质协同快捷入口
    PlayerPanelAction(
        title = "超分画质（已支持 VFI v3 超分协同）",
        description =
            if (state.anime4KMode == Anime4KMode.OFF) {
                "当前未开启超分 · 开启后自动启用抗混叠采样与防二次过锐化协同"
            } else {
                "当前并行运行：${formatAnime4KMode(state.anime4KMode).first} · 已自动启用防撕裂协同"
            },
        icon = Icons.Outlined.AutoAwesome,
        selected = state.anime4KMode != Anime4KMode.OFF,
        onClick = onOpenAnime4K,
    )
}

@Composable
internal fun PlayerSoftwareDecoderAdvisoryCard(
    onSwitchToHardwareCopy: () -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.control,
        color = Color(0xFF2B261C),
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFFE5B85C).copy(alpha = 0.35f), KiyoriUiShapes.control),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Bolt,
                    contentDescription = null,
                    tint = Color(0xFFFFD166),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "建议切换为硬解复制 (MediaCodec Copy)",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFFFE3A3),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "当前使用 CPU 软件解码，与高倍超分/光流插帧同开容易出现送帧抖动。切换硬解复制可显著降低延迟并保持完整超分兼容性。",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.78f),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                AssistChip(
                    onClick = onSwitchToHardwareCopy,
                    label = { Text("一键切换硬解复制", fontSize = 11.sp) },
                    colors =
                        AssistChipDefaults.assistChipColors(
                            containerColor = Color(0xFFFFD166).copy(alpha = 0.18f),
                            labelColor = Color(0xFFFFE3A3),
                        ),
                )
            }
        }
    }
}

@Composable
private fun FrameInterpolationStatusCard(
    mode: PlayerFrameInterpolationMode,
    multiplier: PlayerFrameInterpolationMultiplier,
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
    val multBadge =
        if (telemetry.active && telemetry.effectiveMultiplier > 1.1f) {
            formatEffectiveMultiplier(telemetry.effectiveMultiplier)
        } else {
            multiplier.shortLabel
        }
    val statusText =
        when {
            !mode.enabled -> "未开启 · 原帧直通"
            telemetry.active -> "$multBadge VFI v3 · ${mode.shortLabel}"
            else -> telemetry.bypassReasonLabel() ?: "已开启 · 等待视频帧"
        }
    val gpuTimeColor =
        when {
            telemetry.gpuTimeMs <= 0.05f -> Color.White
            telemetry.gpuTimeMs <= 6.5f -> Color(0xFF66E3A6)
            telemetry.gpuTimeMs <= 12.0f -> Color(0xFFFFD166)
            else -> Color(0xFFFF8A8A)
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
                        text = "+超分协同 ${formatAnime4KControlMode(anime4KMode)}",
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TelemetryMetric(
                        label = "帧率变换",
                        value = formatFpsTransition(telemetry),
                        modifier = Modifier.weight(1.35f),
                    )
                    TelemetryMetric(
                        label = "管线耗时",
                        value =
                            if (telemetry.gpuTimeMs > 0.05f) {
                                String.format(Locale.US, "%.1f ms", telemetry.gpuTimeMs)
                            } else {
                                "—"
                            },
                        valueColor = gpuTimeColor,
                        modifier = Modifier.weight(0.85f),
                    )
                    TelemetryMetric(
                        label = "切镜/静帧",
                        value = "${telemetry.sceneCuts} / ${telemetry.duplicateSkips}",
                        modifier = Modifier.weight(0.85f),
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
    valueColor: Color = Color.White,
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
            color = valueColor,
            fontSize = 11.sp,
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
    val multLabel =
        if (telemetry.active && telemetry.effectiveMultiplier > 1.1f) {
            formatEffectiveMultiplier(telemetry.effectiveMultiplier)
        } else {
            cfg.multiplier.shortLabel
        }
    val text =
        buildString {
            append(multLabel)
            append(' ')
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
                append(" · 协同超分")
                append(formatAnime4KControlMode(state.anime4KMode))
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

internal fun formatEffectiveMultiplier(multiplier: Float): String {
    val nearest = multiplier.roundToInt()
    return if (abs(multiplier - nearest) < 0.08f) {
        "${nearest}×"
    } else {
        String.format(Locale.US, "%.1f×", multiplier)
    }
}

internal fun formatFpsTransition(telemetry: PlayerFrameInterpolationTelemetry): String {
    if (telemetry.sourceFps < 1f) return "— → —"
    val src = String.format(Locale.US, "%.0f", telemetry.sourceFps)
    val dstValue =
        when {
            telemetry.outputFps > 1f -> telemetry.outputFps
            telemetry.targetFps > 1f -> telemetry.targetFps
            else -> telemetry.sourceFps * telemetry.effectiveMultiplier.coerceAtLeast(1f)
        }
    val dst = String.format(Locale.US, "%.0f", dstValue)
    return "$src→$dst fps"
}

internal fun formatInterpolationDiagnosticSummary(state: PlayerSessionState): String {
    val cfg = state.frameInterpolation
    if (!cfg.enabled) return "关闭"
    val t = state.frameInterpolationTelemetry
    return buildString {
        append(cfg.mode.displayName)
        append(" · ")
        append(
            if (t.active && t.effectiveMultiplier > 1.1f) {
                formatEffectiveMultiplier(t.effectiveMultiplier)
            } else {
                cfg.multiplier.shortLabel
            },
        )
        if (state.anime4KMode != Anime4KMode.OFF) {
            append(" · 超分协同")
        }
        if (t.active && t.sourceFps > 1f) {
            append(" · ")
            append(formatFpsTransition(t))
            append(String.format(Locale.US, " · %.1fms", t.gpuTimeMs))
            append(" · 切镜 ${t.sceneCuts} / 静帧 ${t.duplicateSkips}")
        } else {
            t.bypassReasonLabel()?.let { reason ->
                append(" · ")
                append(reason)
            }
        }
    }
}
