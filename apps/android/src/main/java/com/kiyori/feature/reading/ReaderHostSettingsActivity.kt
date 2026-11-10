package com.kiyori.feature.reading

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.integration.ai.onboarding.KiyoriPermissionsSettingsPage

/** 跨进程来源只改变承载 Activity，权限检查与请求仍复用同一个集中式设置页。 */
class ReaderHostSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KiyoriTheme {
                KiyoriSettingsTheme {
                    KiyoriPermissionsSettingsPage(onBack = ::finish)
                }
            }
        }
    }
}
