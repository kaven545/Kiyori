package com.kiyori.app.ai.shell

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ExitToApp
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.QueuePlayNext
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.ai.assistance.operit.core.player.PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationArtifactMasking
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMode
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationMultiplier
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSceneChange
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.player.PlayerAudioSettings
import com.kiyori.feature.player.PlayerControlSettingsContent
import com.kiyori.feature.player.PlayerDanmakuSettingsContent
import com.kiyori.feature.player.PlayerSubtitleSettings
import com.kiyori.feature.player.PlayerVideoColorSettingsContent
import com.kiyori.feature.player.PlayerVisualPreset
import com.kiyori.feature.player.PlayerVisualPresetCategory
import com.kiyori.feature.player.detectDeviceDisplayRefreshHz
import com.kiyori.feature.player.formatVideoColorSummary
import com.kiyori.feature.player.recommendedMaxOutputFpsForDisplay
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BrowserDownloadEngine
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.BrowserDownloadSettings
import com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore
import com.kiyori.runtime.player.Anime4KMode
import com.kiyori.runtime.player.PLAYER_DOUBLE_TAP_SEEK_OPTIONS
import com.kiyori.runtime.player.PLAYER_SEEK_STEP_OPTIONS
import com.kiyori.runtime.player.PLAYER_SPEED_OPTIONS
import com.kiyori.runtime.player.PlayerBackgroundBehavior
import com.kiyori.runtime.player.PlayerDecoderBackend
import com.kiyori.runtime.player.PlayerDefaultVideoPlayer
import com.kiyori.runtime.player.PlayerDoubleTapAction
import com.kiyori.runtime.player.PlayerFullscreenExitBehavior
import com.kiyori.runtime.player.PlayerNetworkCachePolicy
import com.kiyori.runtime.player.PlayerQueueEndBehavior
import com.kiyori.runtime.player.PlayerRenderingEngine
import com.kiyori.runtime.player.PlayerRenderingProfile
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.PlayerSettingsStore
import com.kiyori.runtime.player.formatPlayerSpeedLabel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage

internal const val KIYORI_PLAYER_SETTINGS_PAGE_TITLE = "视频播放器"
internal const val KIYORI_PLAYER_DETAIL_FRAME_INTERPOLATION = "GPU 光流插帧设置"
internal const val KIYORI_PLAYER_DETAIL_SUBTITLE = "字幕样式"
internal const val KIYORI_PLAYER_DETAIL_AUDIO = "声音处理"
internal const val KIYORI_PLAYER_DETAIL_VIDEO_COLOR = "画面调色"
internal const val KIYORI_PLAYER_DETAIL_DANMAKU = "弹幕设置"
internal const val KIYORI_PLAYER_DETAIL_CONTROLS = "界面与播放"

internal enum class KiyoriPlayerSettingsDependency {
    ALWAYS,
    DOUBLE_TAP_SEEK,
    REMEMBER_ANIME4K,
    REMEMBER_FRAME_INTERPOLATION,
}

internal enum class KiyoriPlayerSettingsAction {
    SELECT_DEFAULT_VIDEO_PLAYER,
    SELECT_DEFAULT_SPEED,
    TOGGLE_REMEMBER_PLAYBACK_SPEED,
    TOGGLE_AUTO_PLAY_NEXT,
    SELECT_QUEUE_END_BEHAVIOR,
    TOGGLE_REMEMBER_ANIME4K,
    SELECT_DEFAULT_ANIME4K,
    TOGGLE_REMEMBER_FRAME_INTERPOLATION,
    SELECT_DEFAULT_FRAME_INTERPOLATION,
    OPEN_FRAME_INTERPOLATION_ADVANCED,
    SELECT_DOUBLE_TAP_ACTION,
    SELECT_DOUBLE_TAP_SEEK_STEP,
    TOGGLE_LONG_PRESS_SPEED_BOOST,
    SELECT_SEEK_STEP,
    TOGGLE_PRECISE_SEEKING,
    TOGGLE_CHAPTER_BAR,
    TOGGLE_SEEKBAR_THUMBNAIL,
    SELECT_NETWORK_CACHE_POLICY,
    SELECT_SCREENSHOT_DIRECTORY,
    SELECT_VIDEO_DOWNLOAD_DIRECTORY,
    TOGGLE_FOLLOW_GRAVITY_ROTATION,
    SELECT_FULLSCREEN_EXIT_BEHAVIOR,
    SELECT_BACKGROUND_BEHAVIOR,
    SELECT_DECODER_BACKEND,
    SELECT_RENDERING_PROFILE,
    SELECT_RENDERING_ENGINE,
}

internal data class KiyoriPlayerSettingsEntrySpec(
    val title: String,
    val description: String,
    val kind: KiyoriSettingsRowKind,
    val action: KiyoriPlayerSettingsAction,
    val dependency: KiyoriPlayerSettingsDependency = KiyoriPlayerSettingsDependency.ALWAYS,
)

internal data class KiyoriPlayerSettingsGroupSpec(
    val title: String,
    val description: String,
    val entries: List<KiyoriPlayerSettingsEntrySpec>,
)

private fun playerNavigationSpec(
    title: String,
    description: String,
    action: KiyoriPlayerSettingsAction,
    dependency: KiyoriPlayerSettingsDependency = KiyoriPlayerSettingsDependency.ALWAYS,
) = KiyoriPlayerSettingsEntrySpec(
    title = title,
    description = description,
    kind = KiyoriSettingsRowKind.NAVIGATION,
    action = action,
    dependency = dependency,
)

private fun playerToggleSpec(
    title: String,
    description: String,
    action: KiyoriPlayerSettingsAction,
) = KiyoriPlayerSettingsEntrySpec(
    title = title,
    description = description,
    kind = KiyoriSettingsRowKind.TOGGLE,
    action = action,
)

internal val kiyoriPlayerSettingsGroups =
    listOf(
        KiyoriPlayerSettingsGroupSpec(
            title = "播放与连播",
            description = "控制默认播放器、新视频倍速与队列播完后的行为",
            entries =
                listOf(
                    playerNavigationSpec(
                        "默认视频播放器",
                        "选择打开外部视频文件时使用 Kiyori 内置播放器或系统默认播放器",
                        KiyoriPlayerSettingsAction.SELECT_DEFAULT_VIDEO_PLAYER,
                    ),
                    playerNavigationSpec(
                        "默认播放倍速",
                        "未开启倍速记忆时，新视频从此倍速开始",
                        KiyoriPlayerSettingsAction.SELECT_DEFAULT_SPEED,
                    ),
                    playerToggleSpec(
                        "记忆播放倍速",
                        "保存播放器中最后一次实际选择的倍速",
                        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_PLAYBACK_SPEED,
                    ),
                    playerToggleSpec(
                        "自动播放下一集",
                        "当前视频自然结束后播放队列中的下一项",
                        KiyoriPlayerSettingsAction.TOGGLE_AUTO_PLAY_NEXT,
                    ),
                    playerNavigationSpec(
                        "队列播完后",
                        "最后一项播放结束时停留、关闭播放器或循环当前项",
                        KiyoriPlayerSettingsAction.SELECT_QUEUE_END_BEHAVIOR,
                    ),
                ),
        ),
        KiyoriPlayerSettingsGroupSpec(
            title = "画质增强 · 超分与插帧",
            description = "旗舰动漫/写实超分与多倍 GPU 光流插帧均可实时热切换并同时开启",
            entries =
                listOf(
                    playerToggleSpec(
                        "记忆超分模式",
                        "新视频自动使用设定的默认超分方案",
                        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_ANIME4K,
                    ),
                    playerNavigationSpec(
                        "默认超分模式",
                        "支持动漫旗舰、降噪旗舰、写实 FSR、影院 SSim、自然 CAS 及经典 Anime4K",
                        KiyoriPlayerSettingsAction.SELECT_DEFAULT_ANIME4K,
                        KiyoriPlayerSettingsDependency.REMEMBER_ANIME4K,
                    ),
                    playerToggleSpec(
                        "记忆插帧模式",
                        "新视频自动保持 GPU 光流插帧模式与倍率，可与超分并行开启",
                        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_FRAME_INTERPOLATION,
                    ),
                    playerNavigationSpec(
                        "默认插帧模式",
                        "选择关闭、极致光流、动漫专精、均衡光流或电影自然",
                        KiyoriPlayerSettingsAction.SELECT_DEFAULT_FRAME_INTERPOLATION,
                        KiyoriPlayerSettingsDependency.REMEMBER_FRAME_INTERPOLATION,
                    ),
                    playerNavigationSpec(
                        "插帧高级参数",
                        "配置 2×–5×/满帧倍率、伪影抑制、切镜处理、帧率上限（最高 144fps）与帧率浮标",
                        KiyoriPlayerSettingsAction.OPEN_FRAME_INTERPOLATION_ADVANCED,
                    ),
                ),
        ),
        KiyoriPlayerSettingsGroupSpec(
            title = "手势与进度",
            description = "调整双击、长按加速、跳转精度、章节节点和缩略图预览",
            entries =
                listOf(
                    playerNavigationSpec(
                        "双击手势",
                        "双击任意位置暂停/播放，或按左右半屏快退/快进",
                        KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_ACTION,
                    ),
                    playerNavigationSpec(
                        "双击跳转时长",
                        "仅在左右双击快退/快进模式下使用",
                        KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_SEEK_STEP,
                        KiyoriPlayerSettingsDependency.DOUBLE_TAP_SEEK,
                    ),
                    playerToggleSpec(
                        "长按加速",
                        "按当前速度分段临时提升到 1x、2x 或 3x，松手恢复按下前速度",
                        KiyoriPlayerSettingsAction.TOGGLE_LONG_PRESS_SPEED_BOOST,
                    ),
                    playerNavigationSpec(
                        "按钮跳转时长",
                        "播放器快退和快进按钮每次跳转的秒数",
                        KiyoriPlayerSettingsAction.SELECT_SEEK_STEP,
                    ),
                    playerToggleSpec(
                        "精确进度定位",
                        "定位到更准确的画面；在线流和长视频可能需要更多解码时间",
                        KiyoriPlayerSettingsAction.TOGGLE_PRECISE_SEEKING,
                    ),
                    playerToggleSpec(
                        "显示章节进度条",
                        "在进度条绘制章节节点，并显示当前章节名称",
                        KiyoriPlayerSettingsAction.TOGGLE_CHAPTER_BAR,
                    ),
                    playerToggleSpec(
                        "进度条缩略图预览",
                        "本地视频直接提取；已缓存的在线直链从同一 MPV 缓存快速提取",
                        KiyoriPlayerSettingsAction.TOGGLE_SEEKBAR_THUMBNAIL,
                    ),
                ),
        ),
        KiyoriPlayerSettingsGroupSpec(
            title = "网络与存储",
            description = "缓存策略对新视频生效；目录未指定时默认跟随文件下载器",
            entries =
                listOf(
                    playerNavigationSpec(
                        "在线播放缓存",
                        "省流、智能均衡、流畅优先或完整缓存",
                        KiyoriPlayerSettingsAction.SELECT_NETWORK_CACHE_POLICY,
                    ),
                    playerNavigationSpec(
                        "截图保存位置",
                        "保存右侧截图按钮生成的 PNG 图片",
                        KiyoriPlayerSettingsAction.SELECT_SCREENSHOT_DIRECTORY,
                    ),
                    playerNavigationSpec(
                        "视频下载位置",
                        "保存右侧下载按钮获取的在线视频",
                        KiyoriPlayerSettingsAction.SELECT_VIDEO_DOWNLOAD_DIRECTORY,
                    ),
                ),
        ),
        KiyoriPlayerSettingsGroupSpec(
            title = "窗口与后台",
            description = "控制屏幕方向、退出全屏与切入后台时的播放行为",
            entries =
                listOf(
                    playerToggleSpec(
                        "跟随重力自动旋转",
                        "根据设备方向自动切换横屏或竖屏；开启后停用手动旋转按钮",
                        KiyoriPlayerSettingsAction.TOGGLE_FOLLOW_GRAVITY_ROTATION,
                    ),
                    playerNavigationSpec(
                        "退出全屏后",
                        "浏览器视频可返回同一会话悬浮窗，本地视频会关闭",
                        KiyoriPlayerSettingsAction.SELECT_FULLSCREEN_EXIT_BEHAVIOR,
                    ),
                    playerNavigationSpec(
                        "切到后台时",
                        "决定全屏播放器进入后台时暂停还是继续播放",
                        KiyoriPlayerSettingsAction.SELECT_BACKGROUND_BEHAVIOR,
                    ),
                ),
        ),
        KiyoriPlayerSettingsGroupSpec(
            title = "解码与渲染（高级）",
            description = "解码方式与渲染预设即时生效；渲染引擎变更在下次创建播放器内核时生效",
            entries =
                listOf(
                    playerNavigationSpec(
                        "解码方式",
                        "明确选择软件解码、MediaCodec 直通或 MediaCodec Copy；不会静默切换",
                        KiyoriPlayerSettingsAction.SELECT_DECODER_BACKEND,
                    ),
                    playerNavigationSpec(
                        "渲染预设",
                        "切换 MPV 缩放算法与画质/低延迟配置，不改变解码方式",
                        KiyoriPlayerSettingsAction.SELECT_RENDERING_PROFILE,
                    ),
                    playerNavigationSpec(
                        "渲染引擎",
                        "选择标准 OpenGL 或新版 GPU Next（OpenGL / Vulkan 实验性）",
                        KiyoriPlayerSettingsAction.SELECT_RENDERING_ENGINE,
                    ),
                ),
        ),
    )

private enum class PlayerDirectoryPickerTarget {
    SCREENSHOT,
    VIDEO_DOWNLOAD,
}

private data class PlayerExperienceDetailEntry(
    val title: String,
    val description: String,
    val icon: ImageVector,
    val tone: KiyoriSemanticTone,
    val summary: (PlayerSettings) -> String,
)

private val playerExperienceDetails =
    listOf(
        PlayerExperienceDetailEntry(
            title = KIYORI_PLAYER_DETAIL_SUBTITLE,
            description = "实时预览、大小、颜色、描边、字体与语言优先",
            icon = Icons.Outlined.Subtitles,
            tone = KiyoriSemanticTone.BLUE,
            summary = { s -> "${(s.subtitleScale * 100).toInt()}%" },
        ),
        PlayerExperienceDetailEntry(
            title = KIYORI_PLAYER_DETAIL_AUDIO,
            description = "输出声道、响度均衡与音量增强",
            icon = Icons.Outlined.GraphicEq,
            tone = KiyoriSemanticTone.GREEN,
            summary = { s ->
                val ch = when (s.audioOptions.channels) {
                    "stereo" -> "立体声"
                    "mono" -> "单声道"
                    else -> "自动"
                }
                if (s.volumeBoostEnabled) "$ch · 增强" else ch
            },
        ),
        PlayerExperienceDetailEntry(
            title = KIYORI_PLAYER_DETAIL_VIDEO_COLOR,
            description = "动漫鲜明、影院深邃、护眼预设与亮度/对比度/饱和度/伽马精调",
            icon = Icons.Outlined.Palette,
            tone = KiyoriSemanticTone.CYAN,
            summary = { s -> formatVideoColorSummary(s.videoColor) },
        ),
        PlayerExperienceDetailEntry(
            title = KIYORI_PLAYER_DETAIL_DANMAKU,
            description = "实时预览、来源筛选、样式、区域与关键词屏蔽",
            icon = Icons.Outlined.ChatBubbleOutline,
            tone = KiyoriSemanticTone.PURPLE,
            summary = { s -> if (s.danmaku.enabled) "开 · ${s.danmaku.areaPercent}%" else "已关闭" },
        ),
        PlayerExperienceDetailEntry(
            title = KIYORI_PLAYER_DETAIL_CONTROLS,
            description = "顶部状态栏、控制栏自动隐藏与自动跳过片头片尾",
            icon = Icons.Outlined.Tune,
            tone = KiyoriSemanticTone.ORANGE,
            summary = { s -> "${s.controls.autoHideSeconds} 秒隐藏" },
        ),
    )

@Composable
internal fun KiyoriPlayerSettingsPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val store = remember(context) { PlayerSettingsStore.getInstance(context) }
    val settings by store.state.collectAsState()
    val browserDownloadSettingsStore =
        remember(context) { BrowserDownloadSettingsStore.getInstance(context) }
    val browserDownloadSettings by browserDownloadSettingsStore.state.collectAsState()
    var selection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var directoryPickerTarget by remember { mutableStateOf<PlayerDirectoryPickerTarget?>(null) }
    val directoryPickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri: Uri? ->
            val target = directoryPickerTarget
            directoryPickerTarget = null
            if (uri == null || target == null) {
                return@rememberLauncherForActivityResult
            }
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                val displayName =
                    DocumentFile.fromTreeUri(context, uri)?.name
                        ?: throw IllegalStateException("无法读取所选目录名称")
                when (target) {
                    PlayerDirectoryPickerTarget.SCREENSHOT ->
                        store.setScreenshotDirectory(uri.toString(), displayName)
                    PlayerDirectoryPickerTarget.VIDEO_DOWNLOAD ->
                        store.setVideoDownloadDirectory(uri.toString(), displayName)
                }
            } catch (error: Exception) {
                BrowserDownloadManager.getInstance(context)
                    .releasePersistedDirectoryPermissionIfUnused(uri.toString())
                AppLogger.e(
                    "KiyoriPlayerSettings",
                    "Failed to persist player storage directory",
                    error,
                )
                Toast.makeText(
                        context,
                        "保存目录失败：${error.message ?: error.javaClass.simpleName}",
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }

    val rootScroll = rememberLazyListState()
    val detailScroll = rememberLazyListState()
    LaunchedEffect(detail) { if (detail != null) detailScroll.scrollToItem(0) }
    KiyoriCollapsingSettingsPage(
        title = detail ?: KIYORI_PLAYER_SETTINGS_PAGE_TITLE,
        onBack = { if (detail != null) detail = null else onBack() },
        modifier = modifier,
        listState = if (detail == null) rootScroll else detailScroll,
    ) {
        if (detail != null) {
            item {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (detail) {
                        KIYORI_PLAYER_DETAIL_FRAME_INTERPOLATION ->
                            PlayerFrameInterpolationSettingsSubpage(
                                settings = settings,
                                store = store,
                                onOpenSelection = { selection = it },
                            )
                        KIYORI_PLAYER_DETAIL_SUBTITLE ->
                            PlayerSubtitleSettings(settings, store, settingsPage = true)
                        KIYORI_PLAYER_DETAIL_AUDIO ->
                            PlayerAudioSettings(settings, store, settingsPage = true)
                        KIYORI_PLAYER_DETAIL_VIDEO_COLOR ->
                            PlayerVideoColorSettingsContent(settings, store, settingsPage = true)
                        KIYORI_PLAYER_DETAIL_DANMAKU ->
                            PlayerDanmakuSettingsContent(settings, store, settingsPage = true)
                        KIYORI_PLAYER_DETAIL_CONTROLS ->
                            PlayerControlSettingsContent(settings, store, settingsPage = true)
                    }
                }
            }
        }
        if (detail == null) {
            item(key = "player_overview_card") {
                PlayerSettingsOverviewHeroCard(
                    settings = settings,
                    store = store,
                )
            }

            // 将核心播放、画质增强与手势放在前半段，紧接着显示与交互子页面，最后是网络存储、窗口后台与高级解码渲染。
            val primaryGroups = kiyoriPlayerSettingsGroups.take(3)
            val secondaryGroups = kiyoriPlayerSettingsGroups.drop(3)

            items(primaryGroups, key = KiyoriPlayerSettingsGroupSpec::title) { group ->
                PlayerSettingsGroupBlock(
                    group = group,
                    settings = settings,
                    browserDownloadSettings = browserDownloadSettings,
                    store = store,
                    onOpenDetail = { detail = it },
                    onOpenSelection = { selection = it },
                    onRequestDirectory = { target ->
                        directoryPickerTarget = target
                        directoryPickerLauncher.launch(null)
                    },
                )
            }

            item(key = "player_experience_group") {
                KiyoriSettingsGroupSection(
                    title = "播放体验",
                    description = "与播放面板实时同步的字幕、声音、弹幕与界面偏好",
                ) {
                    playerExperienceDetails.forEachIndexed { index, entry ->
                        KiyoriSettingsRow(
                            title = entry.title,
                            description = entry.description,
                            kind = KiyoriSettingsRowKind.NAVIGATION,
                            icon = entry.icon,
                            iconTone = entry.tone,
                            value = entry.summary(settings),
                            onClick = { detail = entry.title },
                        )
                        if (index != playerExperienceDetails.lastIndex) {
                            KiyoriSettingsDivider()
                        }
                    }
                }
            }

            items(secondaryGroups, key = KiyoriPlayerSettingsGroupSpec::title) { group ->
                PlayerSettingsGroupBlock(
                    group = group,
                    settings = settings,
                    browserDownloadSettings = browserDownloadSettings,
                    store = store,
                    onOpenDetail = { detail = it },
                    onOpenSelection = { selection = it },
                    onRequestDirectory = { target ->
                        directoryPickerTarget = target
                        directoryPickerLauncher.launch(null)
                    },
                )
            }
        }
    }

    BackHandler(enabled = detail != null) { detail = null }
    selection?.let { current ->
        KiyoriSettingsSelectionSheet(
            selection = current,
            onDismiss = { selection = null },
            onSelect = { option ->
                option.onSelect()
            },
        )
    }
}

@Composable
private fun PlayerSettingsGroupBlock(
    group: KiyoriPlayerSettingsGroupSpec,
    settings: PlayerSettings,
    browserDownloadSettings: BrowserDownloadSettings,
    store: PlayerSettingsStore,
    onOpenDetail: (String) -> Unit,
    onOpenSelection: (KiyoriSettingsSelection) -> Unit,
    onRequestDirectory: (PlayerDirectoryPickerTarget) -> Unit,
) {
    KiyoriSettingsGroupSection(
        title = group.title,
        description = group.description,
    ) {
        group.entries.forEachIndexed { index, entry ->
            val enabled = isPlayerSettingEnabled(entry, settings)
            val (rowIcon, rowTone) = playerSettingVisual(entry.action)
            KiyoriSettingsRow(
                title = entry.title,
                description = entry.description,
                kind = entry.kind,
                icon = rowIcon,
                iconTone = rowTone,
                value =
                    if (entry.kind == KiyoriSettingsRowKind.NAVIGATION) {
                        playerSettingValue(entry.action, settings)
                    } else {
                        null
                    },
                checked =
                    if (entry.kind == KiyoriSettingsRowKind.TOGGLE) {
                        playerSettingToggleValue(entry.action, settings)
                    } else {
                        false
                    },
                enabled = enabled,
                onClick = {
                    if (entry.action == KiyoriPlayerSettingsAction.OPEN_FRAME_INTERPOLATION_ADVANCED) {
                        onOpenDetail(KIYORI_PLAYER_DETAIL_FRAME_INTERPOLATION)
                    } else if (entry.kind == KiyoriSettingsRowKind.NAVIGATION) {
                        onOpenSelection(
                            playerSettingSelection(
                                entry = entry,
                                settings = settings,
                                browserDownloadSettings = browserDownloadSettings,
                                store = store,
                                onRequestDirectory = onRequestDirectory,
                            ),
                        )
                    } else {
                        togglePlayerSetting(entry.action, settings, store)
                    }
                },
            )
            if (index != group.entries.lastIndex) {
                KiyoriSettingsDivider()
            }
        }
    }
}

private fun playerSettingVisual(
    action: KiyoriPlayerSettingsAction,
): Pair<ImageVector, KiyoriSemanticTone> =
    when (action) {
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_VIDEO_PLAYER -> Icons.Outlined.PlayCircle to KiyoriSemanticTone.BLUE
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_SPEED -> Icons.Outlined.Speed to KiyoriSemanticTone.CYAN
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_PLAYBACK_SPEED -> Icons.Outlined.History to KiyoriSemanticTone.PURPLE
        KiyoriPlayerSettingsAction.TOGGLE_AUTO_PLAY_NEXT -> Icons.Outlined.QueuePlayNext to KiyoriSemanticTone.GREEN
        KiyoriPlayerSettingsAction.SELECT_QUEUE_END_BEHAVIOR -> Icons.Outlined.Repeat to KiyoriSemanticTone.ORANGE
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_ANIME4K -> Icons.Outlined.AutoAwesome to KiyoriSemanticTone.PURPLE
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_ANIME4K -> Icons.Outlined.HighQuality to KiyoriSemanticTone.BLUE
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_FRAME_INTERPOLATION -> Icons.Outlined.SlowMotionVideo to KiyoriSemanticTone.CYAN
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_FRAME_INTERPOLATION -> Icons.Outlined.Bolt to KiyoriSemanticTone.ORANGE
        KiyoriPlayerSettingsAction.OPEN_FRAME_INTERPOLATION_ADVANCED -> Icons.Outlined.Tune to KiyoriSemanticTone.PINK
        KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_ACTION -> Icons.Outlined.TouchApp to KiyoriSemanticTone.BLUE
        KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_SEEK_STEP -> Icons.Outlined.FastForward to KiyoriSemanticTone.CYAN
        KiyoriPlayerSettingsAction.TOGGLE_LONG_PRESS_SPEED_BOOST -> Icons.Outlined.Speed to KiyoriSemanticTone.ORANGE
        KiyoriPlayerSettingsAction.SELECT_SEEK_STEP -> Icons.Outlined.FastForward to KiyoriSemanticTone.GREEN
        KiyoriPlayerSettingsAction.TOGGLE_PRECISE_SEEKING -> Icons.Outlined.Tune to KiyoriSemanticTone.PURPLE
        KiyoriPlayerSettingsAction.TOGGLE_CHAPTER_BAR -> Icons.Outlined.Bookmarks to KiyoriSemanticTone.BLUE
        KiyoriPlayerSettingsAction.TOGGLE_SEEKBAR_THUMBNAIL -> Icons.Outlined.PhotoLibrary to KiyoriSemanticTone.PINK
        KiyoriPlayerSettingsAction.SELECT_NETWORK_CACHE_POLICY -> Icons.Outlined.Storage to KiyoriSemanticTone.CYAN
        KiyoriPlayerSettingsAction.SELECT_SCREENSHOT_DIRECTORY -> Icons.Outlined.PhotoCamera to KiyoriSemanticTone.GREEN
        KiyoriPlayerSettingsAction.SELECT_VIDEO_DOWNLOAD_DIRECTORY -> Icons.Outlined.Folder to KiyoriSemanticTone.ORANGE
        KiyoriPlayerSettingsAction.TOGGLE_FOLLOW_GRAVITY_ROTATION -> Icons.Outlined.ScreenRotation to KiyoriSemanticTone.BLUE
        KiyoriPlayerSettingsAction.SELECT_FULLSCREEN_EXIT_BEHAVIOR -> Icons.Outlined.ExitToApp to KiyoriSemanticTone.PURPLE
        KiyoriPlayerSettingsAction.SELECT_BACKGROUND_BEHAVIOR -> Icons.Outlined.Headphones to KiyoriSemanticTone.GREEN
        KiyoriPlayerSettingsAction.SELECT_DECODER_BACKEND -> Icons.Outlined.Memory to KiyoriSemanticTone.ORANGE
        KiyoriPlayerSettingsAction.SELECT_RENDERING_PROFILE -> Icons.Outlined.Palette to KiyoriSemanticTone.CYAN
        KiyoriPlayerSettingsAction.SELECT_RENDERING_ENGINE -> Icons.Outlined.Videocam to KiyoriSemanticTone.PINK
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerSettingsOverviewHeroCard(
    settings: PlayerSettings,
    store: PlayerSettingsStore,
) {
    val context = LocalContext.current
    val colors = LocalKiyoriSettingsColors.current
    val fontScale = LocalDensity.current.fontScale
    val displayRefreshHz = remember(context) { detectDeviceDisplayRefreshHz(context) }
    val recommendedFpsCap = remember(displayRefreshHz) { recommendedMaxOutputFpsForDisplay(displayRefreshHz) }
    var selectedCategory by rememberSaveable { mutableStateOf(PlayerVisualPresetCategory.ALL) }

    val activeEngine =
        PlayerRenderingEngine.fromFlags(
            gpuNextEnabled = settings.gpuNextEnabled,
            vulkanEnabled = settings.vulkanEnabled,
        )
    val matchedPreset = PlayerVisualPreset.findMatchingSettings(settings)
    val visiblePresets = remember(selectedCategory) { PlayerVisualPreset.forCategory(selectedCategory) }
    val srLabel =
        if (settings.rememberAnime4KMode && settings.anime4KMode != Anime4KMode.OFF) {
            formatAnime4KMode(settings.anime4KMode)
        } else {
            "默认关闭"
        }
    val vfiLabel =
        if (settings.rememberFrameInterpolation && settings.frameInterpolation.enabled) {
            "${settings.frameInterpolation.mode.shortLabel} · ${settings.frameInterpolation.multiplier.shortLabel}"
        } else {
            "按需开启"
        }

    KiyoriSettingsGroupSection(
        title = "场景画质预设",
        description =
            buildString {
                append("一键协同超分、GPU 光流插帧与画面调色，随时切换不覆盖下方单选项")
                displayRefreshHz?.let { append(" · 当前主屏 ${it}Hz") }
            },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. 当前画质管线状态摘要
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = matchedPreset?.icon ?: Icons.Outlined.AutoAwesome,
                    tone = matchedPreset?.tone ?: KiyoriSemanticTone.PURPLE,
                    contentDescription = null,
                    containerSize = 40.dp,
                    iconSize = 21.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = matchedPreset?.title ?: "自定义画质方案",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        displayRefreshHz?.let { hz ->
                            Surface(
                                shape = KiyoriUiShapes.small,
                                color = colors.accent.copy(alpha = 0.12f),
                            ) {
                                Text(
                                    text = "${hz}Hz",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = "${settings.decoderBackend.displayName} · ${activeEngine.displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 2. 管线参数实时胶囊条
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlayerPipelineSpecPill(label = "超分", value = srLabel)
                PlayerPipelineSpecPill(label = "插帧", value = vfiLabel)
                PlayerPipelineSpecPill(label = "调色", value = formatVideoColorSummary(settings.videoColor))
            }

            HorizontalDivider(color = colors.divider, thickness = 0.6.dp)

            // 3. 预设场景分类筛选栏
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlayerVisualPresetCategory.entries.forEach { category ->
                    val selected = selectedCategory == category
                    FilterChip(
                        selected = selected,
                        onClick = { selectedCategory = category },
                        label = {
                            Text(
                                text = category.label,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                                selectedLabelColor = colors.accent,
                            ),
                    )
                }
            }

            // 4. 响应式预设卡片网格（宽屏/标准两列，窄屏或大字体自动单列）
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = if (maxWidth < 300.dp || fontScale > 1.3f) 1 else 2
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visiblePresets.chunked(columns).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowPresets.forEach { preset ->
                                PlayerVisualPresetCard(
                                    preset = preset,
                                    selected = matchedPreset == preset,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        val nextVfi =
                                            preset.buildFrameInterpolation(
                                                base = settings.frameInterpolation,
                                                recommendedFpsCap = recommendedFpsCap,
                                            )
                                        store.applyVisualPreset(
                                            decoderBackend = preset.preferredDecoder,
                                            rememberAnime4KMode = preset.rememberAnime4K,
                                            anime4KMode = preset.anime4KMode,
                                            rememberFrameInterpolation = preset.rememberVfi,
                                            frameInterpolation = nextVfi,
                                            videoColor = preset.colorPreset.settings,
                                        )
                                    },
                                )
                            }
                            if (rowPresets.size < columns) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 5. 当前方案详细说明条
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text =
                        matchedPreset?.description
                            ?: "当前为手动组合参数；选择上方任一场景预设即可一键协同配置超分、光流插帧与画面调色。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }

            // 6. 软解协同提示（绝不静默切换，提供一键显式切换入口）
            if (settings.decoderBackend == PlayerDecoderBackend.SOFTWARE &&
                ((settings.rememberAnime4KMode && settings.anime4KMode != Anime4KMode.OFF) ||
                    (settings.rememberFrameInterpolation && settings.frameInterpolation.enabled))
            ) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Bolt,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "已开启画质增强，建议切至 MediaCodec Copy 硬解以降低发热与帧率抖动",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.primaryText,
                            modifier = Modifier.weight(1f),
                        )
                        AssistChip(
                            onClick = { store.setDecoderBackend(PlayerDecoderBackend.MEDIACODEC_COPY) },
                            label = { Text("切换") },
                            colors =
                                AssistChipDefaults.assistChipColors(
                                    containerColor = colors.accent.copy(alpha = 0.14f),
                                    labelColor = colors.accent,
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerPipelineSpecPill(
    label: String,
    value: String,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.secondaryText,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlayerVisualPresetCard(
    preset: PlayerVisualPreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        onClick = onClick,
        modifier = modifier.semantics { this.selected = selected },
        shape = KiyoriUiShapes.control,
        color =
            if (selected) {
                colors.accent.copy(alpha = 0.10f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        border =
            BorderStroke(
                width = if (selected) 1.2.dp else 0.6.dp,
                color = if (selected) colors.accent.copy(alpha = 0.72f) else colors.divider,
            ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = preset.icon,
                    tone = preset.tone,
                    contentDescription = null,
                    containerSize = 28.dp,
                    iconSize = 16.dp,
                    shape = KiyoriUiShapes.small,
                    toneIsAuthoritative = true,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (selected) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = "当前已选中",
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = preset.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) colors.accent else colors.primaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preset.specTag,
                style = MaterialTheme.typography.labelSmall,
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlayerFrameInterpolationSettingsSubpage(
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    onOpenSelection: (KiyoriSettingsSelection) -> Unit,
) {
    val context = LocalContext.current
    val vfi = settings.frameInterpolation
    val colors = LocalKiyoriSettingsColors.current
    val displayRefreshHz = remember(context) { detectDeviceDisplayRefreshHz(context) }
    var confirmReset by remember { mutableStateOf(false) }

    KiyoriSettingsGroupSection(
        title = "GPU 光流多倍插帧 (VFI v3 防撕裂)",
        description = "独立于 MPV 伪插帧运行；采用 4×4 抗混叠金字塔、9 点结构光流、边缘屏障滤波、逐相位精准投影与全分辨率轮廓吸附合成，与全部旗舰超分深度协同。",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = Icons.Outlined.Speed,
                tone = KiyoriSemanticTone.BLUE,
                contentDescription = null,
                containerSize = 36.dp,
                iconSize = 20.dp,
                toneIsAuthoritative = true,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text =
                        if (vfi.enabled) {
                            "默认：${vfi.mode.displayName} · ${vfi.multiplier.shortLabel}"
                        } else {
                            "默认关闭（可在播放底栏超分右侧一键开启）"
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                Text(
                    text =
                        buildString {
                            append("支持 24→60/72/96/120/144 fps · 30→120 · 60→120")
                            displayRefreshHz?.let { append(" · 主屏 ${it}Hz") }
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
    }

    KiyoriSettingsGroupSection(
        title = "模式、倍率与记忆",
        description = "开启记忆后，切换剧集或打开新视频将自动沿用上次或此处的默认插帧模式与倍率",
    ) {
        KiyoriSettingsRow(
            title = "记忆插帧模式",
            description = "新视频自动保持 GPU 光流插帧模式与倍率",
            kind = KiyoriSettingsRowKind.TOGGLE,
            checked = settings.rememberFrameInterpolation,
            onClick = { store.setRememberFrameInterpolation(!settings.rememberFrameInterpolation) },
        )
        KiyoriSettingsDivider()
        KiyoriSettingsRow(
            title = "默认插帧模式",
            description = "选择关闭、极致光流、动漫专精、均衡光流或电影自然",
            kind = KiyoriSettingsRowKind.NAVIGATION,
            value = vfi.mode.displayName,
            enabled = settings.rememberFrameInterpolation,
            onClick = {
                onOpenSelection(
                    KiyoriSettingsSelection(
                        title = "默认插帧模式",
                        currentValue = vfi.mode.displayName,
                        options =
                            PlayerFrameInterpolationMode.entries.map { mode ->
                                KiyoriSettingsSelectionOption(
                                    label = mode.displayName,
                                    description = mode.description,
                                    selected = mode == vfi.mode,
                                ) { store.setFrameInterpolation(vfi.copy(mode = mode)) }
                            },
                    ),
                )
            },
        )
        KiyoriSettingsDivider()
        KiyoriSettingsRow(
            title = "目标插帧倍率",
            description = vfi.multiplier.description,
            kind = KiyoriSettingsRowKind.NAVIGATION,
            value = vfi.multiplier.displayName,
            onClick = {
                onOpenSelection(
                    KiyoriSettingsSelection(
                        title = "目标插帧倍率",
                        currentValue = vfi.multiplier.displayName,
                        options =
                            PlayerFrameInterpolationMultiplier.entries.map { mult ->
                                KiyoriSettingsSelectionOption(
                                    label = mult.displayName,
                                    description = mult.description,
                                    selected = mult == vfi.multiplier,
                                ) { store.setFrameInterpolation(vfi.copy(multiplier = mult)) }
                            },
                    ),
                )
            },
        )
    }

    KiyoriSettingsGroupSection(
        title = "防伪影与画面保护",
        description = "所有微调参数在播放中实时热生效，无需重新加载视频",
    ) {
        KiyoriSettingsRow(
            title = "伪影抑制",
            description = vfi.artifactMasking.description,
            kind = KiyoriSettingsRowKind.NAVIGATION,
            value = vfi.artifactMasking.displayName,
            onClick = {
                onOpenSelection(
                    KiyoriSettingsSelection(
                        title = "伪影抑制",
                        currentValue = vfi.artifactMasking.displayName,
                        options =
                            PlayerFrameInterpolationArtifactMasking.entries.map { masking ->
                                KiyoriSettingsSelectionOption(
                                    label = masking.displayName,
                                    description = masking.description,
                                    selected = masking == vfi.artifactMasking,
                                ) { store.setFrameInterpolation(vfi.copy(artifactMasking = masking)) }
                            },
                    ),
                )
            },
        )
        KiyoriSettingsDivider()
        KiyoriSettingsRow(
            title = "场景切换处理",
            description = vfi.sceneChangeMode.description,
            kind = KiyoriSettingsRowKind.NAVIGATION,
            value = vfi.sceneChangeMode.displayName,
            onClick = {
                onOpenSelection(
                    KiyoriSettingsSelection(
                        title = "场景切换处理",
                        currentValue = vfi.sceneChangeMode.displayName,
                        options =
                            PlayerFrameInterpolationSceneChange.entries.map { mode ->
                                KiyoriSettingsSelectionOption(
                                    label = mode.displayName,
                                    description = mode.description,
                                    selected = mode == vfi.sceneChangeMode,
                                ) { store.setFrameInterpolation(vfi.copy(sceneChangeMode = mode)) }
                            },
                    ),
                )
            },
        )
        KiyoriSettingsDivider()
        KiyoriSettingsRow(
            title = "字幕与静态文字保护",
            description = "识别高对比度 ASS/SRT 字幕与台标并锁定零位移，防止文字边缘拉扯变形",
            kind = KiyoriSettingsRowKind.TOGGLE,
            checked = vfi.subtitleGuard,
            onClick = { store.setFrameInterpolation(vfi.copy(subtitleGuard = !vfi.subtitleGuard)) },
        )
    }

    KiyoriSettingsGroupSection(
        title = "帧率与浮标",
        description = "按屏幕刷新率自动匹配无缝高刷切换；高于 2.25× 倍速或片源超限时自动无感直通",
    ) {
        KiyoriSettingsRow(
            title = "最高输出帧率上限",
            description = "按屏幕刷新率与功耗偏好限制最大输出帧率",
            kind = KiyoriSettingsRowKind.NAVIGATION,
            value = "${vfi.maxOutputFps} fps",
            onClick = {
                onOpenSelection(
                    KiyoriSettingsSelection(
                        title = "最高输出帧率上限",
                        currentValue = "${vfi.maxOutputFps} fps",
                        options =
                            PLAYER_FRAME_INTERPOLATION_MAX_FPS_OPTIONS.map { cap ->
                                KiyoriSettingsSelectionOption(
                                    label = "$cap fps",
                                    description =
                                        when (cap) {
                                            60 -> "24fps 精确 2.5× 分数满帧至 60fps（零 3:2 抖动），兼顾省电温控"
                                            90 -> "适配 90Hz 屏幕，24/30fps 自动平滑提升至 90fps"
                                            120 -> "120Hz 旗舰推荐：24fps 5×、30fps 4×、60fps 2× 全系 1:1 满帧"
                                            else -> "适配 144Hz 高刷屏：24fps 6× 输出至 144fps（推荐旗舰芯片）"
                                        },
                                    selected = cap == vfi.maxOutputFps,
                                ) { store.setFrameInterpolation(vfi.copy(maxOutputFps = cap)) }
                            },
                    ),
                )
            },
        )
        KiyoriSettingsDivider()
        KiyoriSettingsRow(
            title = "显示实时帧率浮标",
            description = "开启光流插帧时在播放画面左上角显示实时倍率、帧率与 GPU 耗时",
            kind = KiyoriSettingsRowKind.TOGGLE,
            checked = vfi.showFpsHud,
            onClick = { store.setFrameInterpolation(vfi.copy(showFpsHud = !vfi.showFpsHud)) },
        )
    }

    KiyoriSettingsGroupSection(title = "", description = "") {
        TextButton(
            onClick = { confirmReset = true },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        ) {
            Text("恢复默认插帧参数")
        }
    }

    if (confirmReset) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认插帧参数？") },
            text = { Text("将重置默认插帧模式、伪影抑制、切镜处理、帧率上限、字幕保护和帧率浮标。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.setFrameInterpolation(PlayerFrameInterpolationSettings())
                        store.setRememberFrameInterpolation(false)
                        confirmReset = false
                    },
                ) { Text("恢复默认") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            },
        )
    }
}

private fun isPlayerSettingEnabled(
    entry: KiyoriPlayerSettingsEntrySpec,
    settings: PlayerSettings,
): Boolean =
    when (entry.dependency) {
        KiyoriPlayerSettingsDependency.ALWAYS -> true
        KiyoriPlayerSettingsDependency.DOUBLE_TAP_SEEK ->
            settings.doubleTapAction == PlayerDoubleTapAction.SEEK
        KiyoriPlayerSettingsDependency.REMEMBER_ANIME4K -> settings.rememberAnime4KMode
        KiyoriPlayerSettingsDependency.REMEMBER_FRAME_INTERPOLATION ->
            settings.rememberFrameInterpolation
    }

private fun togglePlayerSetting(
    action: KiyoriPlayerSettingsAction,
    settings: PlayerSettings,
    store: PlayerSettingsStore,
) {
    when (action) {
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_PLAYBACK_SPEED ->
            store.setRememberPlaybackSpeed(!settings.rememberPlaybackSpeed)
        KiyoriPlayerSettingsAction.TOGGLE_AUTO_PLAY_NEXT ->
            store.setAutoPlayNext(!settings.autoPlayNext)
        KiyoriPlayerSettingsAction.TOGGLE_PRECISE_SEEKING ->
            store.setPreciseSeeking(!settings.preciseSeeking)
        KiyoriPlayerSettingsAction.TOGGLE_LONG_PRESS_SPEED_BOOST ->
            store.setLongPressSpeedBoostEnabled(!settings.longPressSpeedBoostEnabled)
        KiyoriPlayerSettingsAction.TOGGLE_CHAPTER_BAR ->
            store.setChapterBarEnabled(!settings.chapterBarEnabled)
        KiyoriPlayerSettingsAction.TOGGLE_SEEKBAR_THUMBNAIL ->
            store.setSeekbarThumbnailEnabled(!settings.seekbarThumbnailEnabled)
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_ANIME4K ->
            store.setRememberAnime4KMode(!settings.rememberAnime4KMode)
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_FRAME_INTERPOLATION ->
            store.setRememberFrameInterpolation(!settings.rememberFrameInterpolation)
        KiyoriPlayerSettingsAction.TOGGLE_FOLLOW_GRAVITY_ROTATION ->
            store.setFollowGravityRotation(!settings.followGravityRotation)
        else -> error("Player setting action is not a toggle: $action")
    }
}

internal fun playerSettingValue(
    action: KiyoriPlayerSettingsAction,
    settings: PlayerSettings,
): String =
    when (action) {
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_VIDEO_PLAYER ->
            settings.defaultVideoPlayer.displayName
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_SPEED ->
            formatPlayerSpeedLabel(settings.defaultSpeed)
        KiyoriPlayerSettingsAction.SELECT_QUEUE_END_BEHAVIOR ->
            formatQueueEndBehavior(settings.queueEndBehavior)
        KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_ACTION ->
            formatDoubleTapAction(settings.doubleTapAction)
        KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_SEEK_STEP ->
            "${settings.doubleTapSeekSeconds}s"
        KiyoriPlayerSettingsAction.SELECT_SEEK_STEP -> "${settings.seekStepSeconds}s"
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_ANIME4K ->
            formatAnime4KMode(settings.anime4KMode)
        KiyoriPlayerSettingsAction.SELECT_DEFAULT_FRAME_INTERPOLATION ->
            settings.frameInterpolation.mode.displayName
        KiyoriPlayerSettingsAction.OPEN_FRAME_INTERPOLATION_ADVANCED ->
            "${settings.frameInterpolation.multiplier.shortLabel} · ${settings.frameInterpolation.maxOutputFps}fps"
        KiyoriPlayerSettingsAction.SELECT_DECODER_BACKEND ->
            settings.decoderBackend.displayName
        KiyoriPlayerSettingsAction.SELECT_RENDERING_PROFILE ->
            settings.renderingProfile.displayName
        KiyoriPlayerSettingsAction.SELECT_RENDERING_ENGINE ->
            PlayerRenderingEngine.fromFlags(
                gpuNextEnabled = settings.gpuNextEnabled,
                vulkanEnabled = settings.vulkanEnabled,
            ).displayName
        KiyoriPlayerSettingsAction.SELECT_SCREENSHOT_DIRECTORY ->
            formatPlayerDirectoryValue(
                settings.screenshotDirectoryUri,
                settings.screenshotDirectoryName,
            )
        KiyoriPlayerSettingsAction.SELECT_VIDEO_DOWNLOAD_DIRECTORY ->
            formatPlayerDirectoryValue(
                settings.videoDownloadDirectoryUri,
                settings.videoDownloadDirectoryName,
            )
        KiyoriPlayerSettingsAction.SELECT_NETWORK_CACHE_POLICY ->
            formatNetworkCachePolicy(settings.networkCachePolicy)
        KiyoriPlayerSettingsAction.SELECT_FULLSCREEN_EXIT_BEHAVIOR ->
            formatFullscreenExitBehavior(settings.fullscreenExitBehavior)
        KiyoriPlayerSettingsAction.SELECT_BACKGROUND_BEHAVIOR ->
            formatBackgroundBehavior(settings.backgroundBehavior)
        else -> ""
    }

private fun playerSettingToggleValue(
    action: KiyoriPlayerSettingsAction,
    settings: PlayerSettings,
): Boolean =
    when (action) {
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_PLAYBACK_SPEED ->
            settings.rememberPlaybackSpeed
        KiyoriPlayerSettingsAction.TOGGLE_AUTO_PLAY_NEXT -> settings.autoPlayNext
        KiyoriPlayerSettingsAction.TOGGLE_PRECISE_SEEKING -> settings.preciseSeeking
        KiyoriPlayerSettingsAction.TOGGLE_LONG_PRESS_SPEED_BOOST ->
            settings.longPressSpeedBoostEnabled
        KiyoriPlayerSettingsAction.TOGGLE_CHAPTER_BAR -> settings.chapterBarEnabled
        KiyoriPlayerSettingsAction.TOGGLE_SEEKBAR_THUMBNAIL ->
            settings.seekbarThumbnailEnabled
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_ANIME4K -> settings.rememberAnime4KMode
        KiyoriPlayerSettingsAction.TOGGLE_REMEMBER_FRAME_INTERPOLATION ->
            settings.rememberFrameInterpolation
        KiyoriPlayerSettingsAction.TOGGLE_FOLLOW_GRAVITY_ROTATION ->
            settings.followGravityRotation
        else -> false
    }

private fun playerSettingSelection(
    entry: KiyoriPlayerSettingsEntrySpec,
    settings: PlayerSettings,
    browserDownloadSettings: BrowserDownloadSettings,
    store: PlayerSettingsStore,
    onRequestDirectory: (PlayerDirectoryPickerTarget) -> Unit,
): KiyoriSettingsSelection {
    val options =
        when (entry.action) {
            KiyoriPlayerSettingsAction.SELECT_DEFAULT_VIDEO_PLAYER ->
                PlayerDefaultVideoPlayer.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = value.displayName,
                        description = value.description,
                        selected = value == settings.defaultVideoPlayer,
                    ) { store.setDefaultVideoPlayer(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_DEFAULT_SPEED ->
                PLAYER_SPEED_OPTIONS.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = formatPlayerSpeedLabel(value),
                        selected = value == settings.defaultSpeed,
                    ) { store.setDefaultSpeed(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_QUEUE_END_BEHAVIOR ->
                PlayerQueueEndBehavior.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = formatQueueEndBehavior(value),
                        description =
                            when (value) {
                                PlayerQueueEndBehavior.STAY -> "停留在最后一帧并保持播放器"
                                PlayerQueueEndBehavior.CLOSE -> "关闭当前播放会话"
                                PlayerQueueEndBehavior.LOOP_CURRENT -> "从头重新播放当前视频"
                            },
                        selected = value == settings.queueEndBehavior,
                    ) { store.setQueueEndBehavior(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_ACTION ->
                PlayerDoubleTapAction.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = formatDoubleTapAction(value),
                        description =
                            when (value) {
                                PlayerDoubleTapAction.PLAY_PAUSE ->
                                    "双击屏幕任意位置暂停或继续播放"
                                PlayerDoubleTapAction.SEEK ->
                                    "双击左半屏快退，双击右半屏快进"
                            },
                        selected = value == settings.doubleTapAction,
                    ) { store.setDoubleTapAction(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_DOUBLE_TAP_SEEK_STEP ->
                PLAYER_DOUBLE_TAP_SEEK_OPTIONS.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = "${value}s",
                        selected = value == settings.doubleTapSeekSeconds,
                    ) { store.setDoubleTapSeekSeconds(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_SEEK_STEP ->
                PLAYER_SEEK_STEP_OPTIONS.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = "${value}s",
                        selected = value == settings.seekStepSeconds,
                    ) { store.setSeekStepSeconds(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_DEFAULT_ANIME4K ->
                Anime4KMode.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = formatAnime4KMode(value),
                        description = anime4KModeDescription(value),
                        selected = value == settings.anime4KMode,
                    ) { store.setAnime4KMode(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_DEFAULT_FRAME_INTERPOLATION ->
                PlayerFrameInterpolationMode.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = value.displayName,
                        description = value.description,
                        selected = value == settings.frameInterpolation.mode,
                    ) {
                        store.setFrameInterpolation(settings.frameInterpolation.copy(mode = value))
                    }
                }
            KiyoriPlayerSettingsAction.SELECT_DECODER_BACKEND ->
                PlayerDecoderBackend.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = value.displayName,
                        description = value.description,
                        selected = value == settings.decoderBackend,
                    ) { store.setDecoderBackend(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_RENDERING_PROFILE -> {
                // SW_FAST 仅作旧配置兼容；未选中时不暴露，避免与“解码方式”混淆。
                val visibleProfiles =
                    PlayerRenderingProfile.entries.filter { profile ->
                        profile != PlayerRenderingProfile.SW_FAST ||
                            settings.renderingProfile == PlayerRenderingProfile.SW_FAST
                    }
                visibleProfiles.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = value.displayName,
                        description = value.description,
                        selected = value == settings.renderingProfile,
                    ) { store.setRenderingProfile(value) }
                }
            }
            KiyoriPlayerSettingsAction.SELECT_RENDERING_ENGINE -> {
                val activeEngine =
                    PlayerRenderingEngine.fromFlags(
                        gpuNextEnabled = settings.gpuNextEnabled,
                        vulkanEnabled = settings.vulkanEnabled,
                    )
                PlayerRenderingEngine.entries.map { engine ->
                    KiyoriSettingsSelectionOption(
                        label = engine.displayName,
                        description = engine.description,
                        selected = engine == activeEngine,
                    ) { store.setRenderingEngine(engine) }
                }
            }
            KiyoriPlayerSettingsAction.SELECT_SCREENSHOT_DIRECTORY ->
                playerDirectoryOptions(
                    currentUri = settings.screenshotDirectoryUri,
                    currentName = settings.screenshotDirectoryName,
                    inheritedDescription =
                        formatInheritedDownloadDirectory(browserDownloadSettings),
                    onFollowSettings = store::clearScreenshotDirectory,
                    onRequestDirectory = {
                        onRequestDirectory(PlayerDirectoryPickerTarget.SCREENSHOT)
                    },
                    independentDescription =
                        "直接将 PNG 写入所选目录，不改变文件下载器主设置",
                )
            KiyoriPlayerSettingsAction.SELECT_VIDEO_DOWNLOAD_DIRECTORY ->
                playerDirectoryOptions(
                    currentUri = settings.videoDownloadDirectoryUri,
                    currentName = settings.videoDownloadDirectoryName,
                    inheritedDescription =
                        formatInheritedDownloadDirectory(browserDownloadSettings),
                    onFollowSettings = store::clearVideoDownloadDirectory,
                    onRequestDirectory = {
                        onRequestDirectory(PlayerDirectoryPickerTarget.VIDEO_DOWNLOAD)
                    },
                    independentDescription =
                        "普通视频由现有内置下载器写入；M3U8 离线包按下载器规则保留在应用目录",
                )
            KiyoriPlayerSettingsAction.SELECT_NETWORK_CACHE_POLICY ->
                PlayerNetworkCachePolicy.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = formatNetworkCachePolicy(value),
                        description = networkCachePolicyDescription(value),
                        selected = value == settings.networkCachePolicy,
                    ) { store.setNetworkCachePolicy(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_FULLSCREEN_EXIT_BEHAVIOR ->
                PlayerFullscreenExitBehavior.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = formatFullscreenExitBehavior(value),
                        description =
                            when (value) {
                                PlayerFullscreenExitBehavior.RETURN_TO_FLOATING ->
                                    "浏览器候选返回同一会话悬浮窗；本地视频关闭"
                                PlayerFullscreenExitBehavior.CLOSE ->
                                    "退出全屏时关闭当前播放会话"
                            },
                        selected = value == settings.fullscreenExitBehavior,
                    ) { store.setFullscreenExitBehavior(value) }
                }
            KiyoriPlayerSettingsAction.SELECT_BACKGROUND_BEHAVIOR ->
                PlayerBackgroundBehavior.entries.map { value ->
                    KiyoriSettingsSelectionOption(
                        label = formatBackgroundBehavior(value),
                        description =
                            when (value) {
                                PlayerBackgroundBehavior.PAUSE -> "进入后台时暂停"
                                PlayerBackgroundBehavior.CONTINUE -> "进入后台后保持播放状态"
                            },
                        selected = value == settings.backgroundBehavior,
                    ) { store.setBackgroundBehavior(value) }
                }
            else -> error("Player setting action does not own a selection sheet: ${entry.action}")
        }
    return KiyoriSettingsSelection(
        title = entry.title,
        currentValue = playerSettingValue(entry.action, settings),
        options = options,
    )
}

private fun playerDirectoryOptions(
    currentUri: String,
    currentName: String,
    inheritedDescription: String,
    onFollowSettings: () -> Unit,
    onRequestDirectory: () -> Unit,
    independentDescription: String,
): List<KiyoriSettingsSelectionOption> =
    listOf(
        KiyoriSettingsSelectionOption(
            label = "跟随文件下载器",
            description = inheritedDescription,
            selected = currentUri.isBlank(),
            onSelect = onFollowSettings,
        ),
        KiyoriSettingsSelectionOption(
            label = "使用独立目录",
            description =
                if (currentUri.isBlank()) {
                    independentDescription
                } else {
                    "$currentName · $independentDescription"
                },
            selected = currentUri.isNotBlank(),
            onSelect = onRequestDirectory,
        ),
    )

private fun formatQueueEndBehavior(value: PlayerQueueEndBehavior): String =
    when (value) {
        PlayerQueueEndBehavior.STAY -> "停在结尾"
        PlayerQueueEndBehavior.CLOSE -> "关闭播放器"
        PlayerQueueEndBehavior.LOOP_CURRENT -> "循环当前视频"
    }

private fun formatDoubleTapAction(value: PlayerDoubleTapAction): String =
    when (value) {
        PlayerDoubleTapAction.PLAY_PAUSE -> "暂停/播放"
        PlayerDoubleTapAction.SEEK -> "左退右进"
    }

internal fun formatAnime4KMode(value: Anime4KMode): String =
    when (value) {
        Anime4KMode.OFF -> "关"
        Anime4KMode.ANIME_ULTRA -> "动漫旗舰 Ultra"
        Anime4KMode.ANIME_DENOISE_ULTRA -> "动漫降噪旗舰"
        Anime4KMode.REAL_FSR -> "写实超分 · FSR"
        Anime4KMode.REAL_CINEMA -> "影院质感 · SSim"
        Anime4KMode.SHARP_CAS -> "自然锐化 · CAS"
        Anime4KMode.A -> "经典 A"
        Anime4KMode.B -> "经典 B"
        Anime4KMode.C -> "经典 C"
        Anime4KMode.A_PLUS -> "经典 A+"
        Anime4KMode.B_PLUS -> "经典 B+"
        Anime4KMode.C_PLUS -> "经典 C+"
    }

internal fun anime4KModeDescription(value: Anime4KMode): String =
    when (value) {
        Anime4KMode.OFF -> "原始画质，不加载 GPU 超分着色器"
        Anime4KMode.ANIME_ULTRA -> "骁龙 8 系旗舰推荐：亮度引导色度去锯齿 + 双阶段 M 级 CNN 重建放大 + CAS 线条收敛"
        Anime4KMode.ANIME_DENOISE_ULTRA -> "B站/在线低码率番剧推荐：去色带去振铃 + 降噪放大 + M 级柔和重建"
        Anime4KMode.REAL_FSR -> "真人电影/剧集/实拍/游戏推荐：方向自适应 EASU 超分 + RCAS 防振铃锐化，零油画感"
        Anime4KMode.REAL_CINEMA -> "高码率电影与纪录片推荐：去色带 + SSim 结构细节重建，保留自然肤色与胶片颗粒"
        Anime4KMode.SHARP_CAS -> "4K/高码率原盘推荐：极低开销对比度自适应锐化，不改变原画风"
        Anime4KMode.A -> "强力重建，使用 Restore M 与双阶段 Upscale"
        Anime4KMode.B -> "柔和重建，使用 Soft Restore M 与双阶段 Upscale"
        Anime4KMode.C -> "降噪处理，使用 Denoise Upscale 与二次放大"
        Anime4KMode.A_PLUS -> "双重强化，在二次放大前再次执行强力重建"
        Anime4KMode.B_PLUS -> "双重柔和，在二次放大前再次执行柔和重建"
        Anime4KMode.C_PLUS -> "降噪强化，在降噪放大后追加重建与二次放大"
    }

private fun formatFullscreenExitBehavior(value: PlayerFullscreenExitBehavior): String =
    when (value) {
        PlayerFullscreenExitBehavior.RETURN_TO_FLOATING -> "返回浏览器悬浮窗"
        PlayerFullscreenExitBehavior.CLOSE -> "关闭播放器"
    }

private fun formatBackgroundBehavior(value: PlayerBackgroundBehavior): String =
    when (value) {
        PlayerBackgroundBehavior.PAUSE -> "暂停播放"
        PlayerBackgroundBehavior.CONTINUE -> "继续播放"
    }

private fun formatNetworkCachePolicy(value: PlayerNetworkCachePolicy): String =
    when (value) {
        PlayerNetworkCachePolicy.COMPACT -> "省流模式"
        PlayerNetworkCachePolicy.BALANCED -> "智能均衡"
        PlayerNetworkCachePolicy.LARGE -> "流畅优先"
        PlayerNetworkCachePolicy.FULL_VIDEO -> "完整缓存"
    }

private fun networkCachePolicyDescription(value: PlayerNetworkCachePolicy): String =
    when (value) {
        PlayerNetworkCachePolicy.COMPACT ->
            "减少提前预读，适合流量受限场景；前向 64 MB / 后向 32 MB / 60s"
        PlayerNetworkCachePolicy.BALANCED ->
            "兼顾启动速度、拖动与流量；前向 128 MB / 后向 64 MB / 180s"
        PlayerNetworkCachePolicy.LARGE ->
            "扩大前后缓冲，优先弱网抗抖和长视频拖动；前向 256 MB / 后向 128 MB / 300s"
        PlayerNetworkCachePolicy.FULL_VIDEO ->
            "符合条件的 HTTP/HTTPS 直链点播会边播边缓存整个文件；占用较多内部存储，关闭播放器或切换视频后释放"
    }

private fun formatPlayerDirectoryValue(uri: String, name: String): String =
    if (uri.isBlank()) "跟随文件下载器" else name

private fun formatInheritedDownloadDirectory(settings: BrowserDownloadSettings): String =
    when {
        settings.defaultEngine == BrowserDownloadEngine.SYSTEM ->
            "当前主设置：Android 系统下载目录"
        settings.customDirectoryUri.isNotBlank() ->
            "当前主设置：${settings.customDirectoryName}"
        settings.autoTransferToPublicDirectory ->
            "当前主设置：公开下载目录"
        else ->
            "当前主设置：应用下载目录"
    }
