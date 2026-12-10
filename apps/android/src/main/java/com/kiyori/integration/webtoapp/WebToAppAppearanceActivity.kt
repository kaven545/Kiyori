package com.kiyori.integration.webtoapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.feature.settings.screens.ThemeSettingsScreen

/** 设置由主进程原 owner 写入，返回的是外观快照，子进程不打开宿主 DataStore。 */
class WebToAppAppearanceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KiyoriTheme { ThemeSettingsScreen(onBackPressed = ::finish) } }
    }
    override fun finish() {
        setResult(Activity.RESULT_OK, Intent().also {
            com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.applyTo(it)
        })
        super.finish()
    }
}
