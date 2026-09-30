package com.ai.assistance.operit.ui.features.player

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.ai.assistance.operit.core.player.PlayerSession
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.app.startup.KiyoriMainIntentContract

/** 原运行时确认切换后才交给现有宿主导航；Activity/页面不进入播放器状态所有者。 */
internal fun openVideoListening(context: Context, session: PlayerSession) {
    runCatching {
        session.listenToVideo {
            launchPlayerDestination(context, Intent(context, MainActivity::class.java)
                .setAction(KiyoriMainIntentContract.ACTION_OPEN_KIYORI_MUSIC)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }.onFailure { Toast.makeText(context, "视频尚未就绪或正在切换，请稍后重试", Toast.LENGTH_SHORT).show() }
}

internal fun returnFromVideoListening(context: Context, session: PlayerSession) {
    runCatching {
        session.returnToListeningVideo {
            launchPlayerDestination(context, PlayerActivity.createReuseSessionIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.onFailure { Toast.makeText(context, "画面正在切换或播放现场已结束，请稍后重试", Toast.LENGTH_SHORT).show() }
}

private fun launchPlayerDestination(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }.onFailure {
        Toast.makeText(context, "页面打开失败，请重新进入播放器", Toast.LENGTH_LONG).show()
    }
}
