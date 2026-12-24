package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_TOP_SPACING_DP
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.ui.components.*
import com.kiyori.ui.components.KiyoriDrawerFooter
import com.kiyori.ui.components.KiyoriDrawerNavigationRow
import com.kiyori.ui.components.KiyoriDrawerQuickAction
import com.kiyori.ui.components.KiyoriDrawerStatusHeader
import com.kiyori.ui.components.LocalKiyoriDrawerNetworkStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val MusicNavigationDrawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)

/** 与 AI 共用展示组件，导航和计数仍来自音乐与下载的原状态所有者。 */
@Composable
internal fun MusicNavigationDrawer(
    workspace: MusicWorkspace,
    isOpen: Boolean,
    onSelect: (String) -> Unit,
    onSettings: () -> Unit,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
) {
    val network = LocalKiyoriDrawerNetworkStatus.current
    val context = LocalContext.current
    val manager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var downloadCount by remember(manager) {
        mutableIntStateOf(manager.snapshotTasks().count { it.sessionId == "kiyori.music" })
    }
    LaunchedEffect(isOpen, manager, lifecycle) {
        if (isOpen) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                downloadCount = manager.snapshotTasks().count { it.sessionId == "kiyori.music" }
                delay(1000)
            }
        }
    }
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = MusicNavigationDrawerShape,
        color = mistColors.sheetFill,
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(end = 8.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(KIYORI_DRAWER_HEADER_TOP_SPACING_DP.dp))
                KiyoriDrawerStatusHeader("音乐播放器", network.isAvailable, network.type)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KiyoriDrawerQuickAction(
                        icon = Icons.Outlined.FavoriteBorder, tone = KiyoriSemanticTone.PINK,
                        label = "收藏", badgeText = workspace.favorites.size.toString(),
                        selected = workspace.tab == "我的列表", enabled = isOpen,
                        onClick = { workspace.selectedList = ""; onSelect("我的列表") }, modifier = Modifier.weight(1f),
                    )
                    KiyoriDrawerQuickAction(
                        icon = Icons.Outlined.History, tone = KiyoriSemanticTone.PURPLE, toneIsAuthoritative = true,
                        label = "历史", badgeText = workspace.history.size.toString(),
                        selected = workspace.tab == "播放历史", enabled = isOpen,
                        onClick = { onSelect("播放历史") }, modifier = Modifier.weight(1f),
                    )
                    KiyoriDrawerQuickAction(
                        icon = Icons.Outlined.Download, tone = KiyoriSemanticTone.GREEN,
                        label = "下载", badgeText = downloadCount.toString(),
                        selected = workspace.tab == "下载管理", enabled = isOpen,
                        onClick = { onSelect("下载管理") }, modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(14.dp))
                KiyoriDrawerNavigationRow(
                    icon = Icons.Outlined.Language, tone = KiyoriSemanticTone.BLUE,
                    label = "在线音乐", selected = workspace.tab == "搜索", enabled = isOpen,
                    onClick = { onSelect("搜索") },
                )
                KiyoriDrawerNavigationRow(
                    icon = Icons.Outlined.Explore, tone = KiyoriSemanticTone.PURPLE,
                    label = "发现广场", selected = workspace.tab == "发现", enabled = isOpen,
                    onClick = { onSelect("发现") },
                )
                KiyoriDrawerNavigationRow(
                    icon = Icons.Outlined.Leaderboard, tone = KiyoriSemanticTone.ORANGE,
                    label = "排行榜", selected = workspace.tab == "排行榜", enabled = isOpen,
                    onClick = { onSelect("排行榜") },
                )
                KiyoriDrawerNavigationRow(
                    icon = Icons.AutoMirrored.Outlined.QueueMusic, tone = KiyoriSemanticTone.CYAN, toneIsAuthoritative = true,
                    label = "导入歌单", selected = workspace.tab == "歌单", enabled = isOpen,
                    onClick = { onSelect("歌单") },
                )
                KiyoriDrawerNavigationRow(
                    icon = Icons.Outlined.AudioFile, tone = KiyoriSemanticTone.GREEN, toneIsAuthoritative = true,
                    label = "本地音乐", selected = workspace.tab == "本地音乐", enabled = isOpen,
                    onClick = { onSelect("本地音乐") },
                )
                Spacer(Modifier.height(16.dp))
            }
            KiyoriDrawerFooter(
                enabled = isOpen, closeLabel = "停止播放并关闭音乐播放器",
                onCollapse = onCollapse, onClose = onClose, onSettings = onSettings,
            )
        }
    }
}
