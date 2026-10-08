package com.kiyori.feature.player

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.ai.assistance.operit.ui.features.player.PlayerActivity
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.runtime.player.PlayerSession

/** 原运行时确认切换后才交给现有宿主导航；Activity/页面不进入播放器状态所有者。 */
internal fun openVideoListening(context: Context, session: PlayerSession) {
    runCatching {
        session.listenToVideo {
            launchPlayerDestination(context, Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_KIYORI_MUSIC)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }.onFailure { Toast.makeText(context, "视频尚未就绪或正在切换，请稍后重试", Toast.LENGTH_SHORT).show() }
}

internal fun returnFromVideoListening(context: Context, session: PlayerSession, onVideoOpened: () -> Unit) {
    runCatching {
        session.returnToListeningVideo {
            // 运行时 ACK 后音乐投影已恢复成旧队列，不能再走歌曲详情的 Back 分支。
            // 只在 Activity 成功打开后收起整个音乐页，退出视频才能露出原来源页面。
            if (launchPlayerDestination(context, PlayerActivity.createReuseSessionIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
                onVideoOpened()
            }
        }
    }.onFailure { Toast.makeText(context, "画面正在切换或播放现场已结束，请稍后重试", Toast.LENGTH_SHORT).show() }
}

private fun launchPlayerDestination(context: Context, intent: Intent): Boolean =
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "页面打开失败，请重新进入播放器", Toast.LENGTH_LONG).show()
    }.isSuccess
