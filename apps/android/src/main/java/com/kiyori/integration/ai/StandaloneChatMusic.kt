package com.kiyori.integration.ai

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.kiyori.feature.files.rememberFileManagerViewModel
import com.kiyori.feature.toolbox.music.MusicPlayerPage
import com.kiyori.runtime.player.PlayerSession

/** 独立对话只保存播放器窗口是否可见，避免拉起 singleTask 主入口清掉下方阅读或网页栈。 */
@Composable
internal fun rememberStandaloneChatMusicLauncher(): () -> Unit {
    var visible by rememberSaveable { mutableStateOf(false) }
    if (visible) {
        val context = LocalContext.current
        MusicPlayerPage(
            fileManager = rememberFileManagerViewModel(context),
            onBack = { visible = false },
            onClose = {
                PlayerSession.getInstance(context).stopMusic()
                visible = false
            },
        )
    }
    return remember { { visible = true } }
}
