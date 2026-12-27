package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.ui.components.KiyoriDrawerQuickAction
import com.kiyori.ui.components.KiyoriMediaBottomTab

internal val musicRootTabs = listOf(
    KiyoriMediaBottomTab("搜索", "搜索", Icons.Outlined.Search, Icons.Filled.Search),
    KiyoriMediaBottomTab("发现", "发现", Icons.Outlined.Explore, Icons.Filled.Explore),
    KiyoriMediaBottomTab("排行榜", "榜单", Icons.Outlined.Leaderboard, Icons.Filled.Leaderboard),
    KiyoriMediaBottomTab("我的列表", "我的", Icons.Outlined.Person, Icons.Filled.Person),
)

internal fun musicLibraryChild(tab: String) = tab in setOf("播放历史", "本地音乐", "歌单", "下载管理")

@Composable
internal fun MusicLibraryShortcuts(workspace: MusicWorkspace, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val countFlow = remember(manager) { observeMusicDownloadCount(manager.taskSnapshots) }
    val downloadCount by countFlow.collectAsStateWithLifecycle(
        initialValue = remember(manager) { manager.taskSnapshots.value.count { it.sessionId == "kiyori.music" } },
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        KiyoriDrawerQuickAction(Icons.Outlined.History, KiyoriSemanticTone.BLUE,
            label = "历史", badgeText = workspace.history.size.toString(), selected = false, enabled = true,
            onClick = { onSelect("播放历史") }, modifier = Modifier.weight(1f))
        KiyoriDrawerQuickAction(Icons.Outlined.AudioFile, KiyoriSemanticTone.PINK,
            label = "本地", badgeText = "", selected = false, enabled = true,
            onClick = { onSelect("本地音乐") }, modifier = Modifier.weight(1f))
        KiyoriDrawerQuickAction(Icons.AutoMirrored.Outlined.QueueMusic, KiyoriSemanticTone.PURPLE,
            label = "导入", badgeText = "", selected = false, enabled = true,
            onClick = { onSelect("歌单") }, modifier = Modifier.weight(1f))
        KiyoriDrawerQuickAction(Icons.Outlined.Download, KiyoriSemanticTone.GREEN,
            label = "下载", badgeText = downloadCount.toString(), selected = false, enabled = true,
            onClick = { onSelect("下载管理") }, modifier = Modifier.weight(1f))
    }
}
