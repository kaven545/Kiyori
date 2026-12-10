package com.webtoapp.embedded

import android.content.Intent
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import com.webtoapp.ui.theme.LocalAnimationSettings
import com.webtoapp.ui.theme.LocalAppTheme
import com.webtoapp.ui.theme.LocalIsDarkTheme
import com.webtoapp.ui.theme.AppThemes
import com.webtoapp.ui.theme.AnimationSettings

interface WebToAppChrome {
    @Composable fun Theme(appearance: Intent?, content: @Composable (Boolean) -> Unit)
    @Composable fun Actions()
    @Composable fun AppearanceSettings(onBack: () -> Unit)
}

object WebToAppDesign {
    private var chrome: WebToAppChrome? = null
    private var appearance by mutableStateOf<Intent?>(null)
    val isInstalled: Boolean get() = chrome != null
    fun install(value: WebToAppChrome) { chrome = value }
    fun accept(intent: Intent?) {
        if (intent?.hasExtra("kiyori.appearance.system") == true) appearance = Intent(intent)
    }
    @Composable fun HostActions() { chrome?.Actions() }
    @Composable fun HostAppearanceSettings(onBack: () -> Unit) { checkNotNull(chrome).AppearanceSettings(onBack) }
    @Composable fun Theme(content: @Composable (Boolean) -> Unit) {
        checkNotNull(chrome).Theme(appearance) { dark ->
            CompositionLocalProvider(
                LocalAppTheme provides AppThemes.Default,
                LocalIsDarkTheme provides dark,
                LocalAnimationSettings provides AnimationSettings(),
            ) { content(dark) }
        }
    }
}
