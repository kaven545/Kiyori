package com.kiyori.integration.webtoapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.feature.toolbox.screens.htmlpackager.HtmlPackagerScreen

/** Windows 沿用既有导出 owner，在同一个网页打包工具的动作中访问。 */
class WindowsWebExportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KiyoriTheme { HtmlPackagerScreen(onGoBack = ::finish, windowsOnly = true) } }
    }
}
