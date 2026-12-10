package com.kiyori.integration.webtoapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.settings.screens.ThemeSettingsScreen
import com.kiyori.platform.util.LocaleUtils
import com.webtoapp.embedded.WebToAppDesign

/** 设置由主进程原 owner 写入，返回外观与语言快照，子进程不打开宿主 DataStore。 */
class WebToAppAppearanceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KiyoriTheme {
                KiyoriSettingsTheme {
                    ThemeSettingsScreen(onBackPressed = ::finish)
                }
            }
        }
    }

    override fun finish() {
        setResult(
            Activity.RESULT_OK,
            Intent().also {
                com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.applyTo(it)
                it.putExtra(WebToAppDesign.EXTRA_HOST_LANGUAGE, LocaleUtils.getCurrentLanguage(this))
            },
        )
        super.finish()
    }
}
