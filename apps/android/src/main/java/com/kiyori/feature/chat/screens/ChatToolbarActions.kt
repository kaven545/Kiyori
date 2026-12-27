package com.kiyori.feature.chat.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriOpenFileManager
import com.kiyori.app.ai.navigation.LocalOpenBrowser
import com.kiyori.app.ai.navigation.LocalOpenMusicPlayer
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.player.MusicSystemStatus
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.projectMusicSystem
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import com.kiyori.ui.components.KiyoriToolbarAction
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** 三个固定触控区不随标题长度变化。详情的审计提醒始终在三点按钮左侧。 */
@Composable
internal fun ChatToolbarActions(
    preparing: Boolean,
    computerOpen: Boolean,
    detailsOpen: Boolean,
    auditWarning: Boolean,
    onComputer: () -> Unit,
    onDetails: () -> Unit,
    beforeNavigate: () -> Unit,
    onRevealShortcuts: (() -> Unit)? = null,
) {
    val browser = LocalOpenBrowser.current
    val files = LocalKiyoriOpenFileManager.current
    val music = LocalOpenMusicPlayer.current
    var expanded by remember { mutableStateOf(false) }
    KiyoriToolbarAction(
        Icons.Outlined.Terminal, stringResource(R.string.ai_computer), KiyoriActionRole.EXECUTE,
        enabled = !preparing, selected = computerOpen,
    ) {
        beforeNavigate()
        onComputer()
    }
    KiyoriToolbarAction(
        Icons.AutoMirrored.Outlined.Article, stringResource(R.string.conversation_details_title),
        KiyoriActionRole.CONFIGURE, enabled = !preparing, selected = detailsOpen, badge = auditWarning,
    ) {
        beforeNavigate()
        onDetails()
    }
    Box {
        KiyoriToolbarAction(
            Icons.Outlined.MoreVert, stringResource(R.string.ks_more), KiyoriActionRole.ORGANIZE,
            selected = expanded,
        ) { expanded = true }
        KiyoriPopupMenu(expanded, onDismissRequest = { expanded = false }) {
            // 仅在菜单展开时只读订阅现有播放状态，不初始化新播放器或轮询播放进度。
            val isMusicPlaying = rememberChatMenuMusicPlaying()
            @Composable
            fun Tool(
                icon: ImageVector,
                label: String,
                open: (() -> Unit)?,
                trailing: (@Composable () -> Unit)? = null,
            ) {
                KiyoriMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) },
                    enabled = open != null,
                    trailingContent = trailing,
                    onClick = {
                        if (expanded && open != null) {
                            expanded = false
                            beforeNavigate()
                            open()
                        }
                    },
                )
            }
            if (onRevealShortcuts != null) {
                Tool(Icons.Outlined.ExpandMore, stringResource(R.string.chat_reveal_shortcuts), onRevealShortcuts)
            }
            Tool(Icons.Outlined.Language, stringResource(R.string.kiyori_shell_browser_home), browser.takeUnless { preparing })
            Tool(Icons.Outlined.Folder, stringResource(R.string.file_manager_title), files)
            Tool(
                Icons.Outlined.MusicNote,
                stringResource(R.string.ks_music),
                music,
                trailing = if (isMusicPlaying) { { MusicPlayingBarsIndicator() } } else null,
            )
        }
    }
}

@Composable
private fun rememberChatMenuMusicPlaying(): Boolean {
    val session = PlayerSession.peekInstance() ?: return false
    val initial = remember(session) {
        projectMusicSystem(session.state.value, session.music.value).status == MusicSystemStatus.PLAYING
    }
    val playingFlow = remember(session) {
        combine(session.state, session.music) { state, music ->
            projectMusicSystem(state, music).status == MusicSystemStatus.PLAYING
        }.distinctUntilChanged()
    }
    val playing by playingFlow.collectAsState(initial = initial)
    return playing
}

@Composable
private fun MusicPlayingBarsIndicator() {
    val reduced = rememberKiyoriReducedMotion()
    val color = MaterialTheme.colorScheme.primary
    val phase = if (reduced) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "chatMenuMusicBars")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 720, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "musicBarPhase",
        ).value
    }
    val heights = if (reduced) {
        floatArrayOf(0.50f, 0.92f, 0.62f)
    } else {
        floatArrayOf(0.35f + 0.55f * phase, 0.95f - 0.50f * phase, 0.45f + 0.45f * (1f - phase))
    }
    Row(
        modifier = Modifier.size(16.dp).semantics { contentDescription = "正在播放" },
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (fraction in heights) {
            Box(
                Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(fraction)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(color),
            )
        }
    }
}
