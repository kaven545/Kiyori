package com.kiyori.feature.reading

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.feature.settings.screens.TtsSettingsScreen
import com.kiyori.feature.toolbox.screens.texttospeech.TtsWorkbenchScreen
import com.kiyori.platform.lifecycle.MainApplicationInitialization

/**
 * 供「内置阅读」与 Android 系统 TTS 设置共同进入的主进程统一语音设置 / TTS 中转器窗口。
 * 保留下方阅读返回栈，且所有语音配置与中转状态仍归主进程唯一所有者。
 */
class ReaderHostTtsSettingsActivity : ComponentActivity() {
    companion object {
        const val EXTRA_INITIAL_MODE = "initial_mode"
        const val MODE_SETTINGS = "settings"
        const val MODE_RELAY = "relay"

        fun createIntent(context: Context, openRelayWorkbench: Boolean = false): Intent =
            Intent(context, ReaderHostTtsSettingsActivity::class.java).apply {
                putExtra(EXTRA_INITIAL_MODE, if (openRelayWorkbench) MODE_RELAY else MODE_SETTINGS)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as? MainApplicationInitialization)?.initializeMainApplication()
        enableEdgeToEdge()
        val startInRelay = intent?.getStringExtra(EXTRA_INITIAL_MODE) == MODE_RELAY
        setContent {
            KiyoriTheme {
                var showRelay by rememberSaveable { mutableStateOf(startInRelay) }
                if (showRelay) {
                    TtsWorkbenchScreen(
                        onSettings = { showRelay = false },
                        onBack = {
                            if (!startInRelay) showRelay = false else finish()
                        },
                    )
                } else {
                    TtsSettingsScreen(
                        onBack = {
                            if (startInRelay) showRelay = true else finish()
                        },
                        onWorkbench = { showRelay = true },
                    )
                }
            }
        }
    }
}
