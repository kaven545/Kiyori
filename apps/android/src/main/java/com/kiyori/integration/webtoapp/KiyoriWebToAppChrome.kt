package com.kiyori.integration.webtoapp

import android.content.Intent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.webtoapp.embedded.WebToAppChrome
import com.kiyori.design.theme.createCustomTypography
import com.kiyori.design.theme.resolveKiyoriColorScheme

internal object KiyoriWebToAppChrome : WebToAppChrome {
    @Composable override fun AppearanceSettings(onBack: () -> Unit) {
        val context = LocalContext.current
        val latestBack by rememberUpdatedState(onBack)
        var launched by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
            result.data?.let(com.webtoapp.embedded.WebToAppDesign::accept)
            latestBack()
        }
        LaunchedEffect(Unit) { if (!launched) {
            launched = true
            launcher.launch(Intent(context, WebToAppAppearanceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } }
    }
    @Composable override fun Actions() {
        val context = LocalContext.current
        IconButton(onClick = { context.startActivity(Intent(context, WindowsWebExportActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)) }) {
            Icon(Icons.Outlined.DesktopWindows, stringResource(R.string.configure_windows_app))
        }
        IconButton(onClick = {
            var current = context
            while (current is android.content.ContextWrapper && current !is android.app.Activity) current = current.baseContext
            (current as? android.app.Activity)?.finish()
        }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
    }
    @Composable override fun Theme(appearance: Intent?, content: @Composable (Boolean) -> Unit) {
        val context = LocalContext.current
        val input = appearance ?: Intent()
        val dark = if (input.getBooleanExtra("kiyori.appearance.system", true)) isSystemInDarkTheme()
            else input.getBooleanExtra("kiyori.appearance.dark", false)
        val typography = remember(appearance) {
            createCustomTypography(context,
                useCustomFont = input.getBooleanExtra("kiyori.appearance.custom", false),
                fontType = input.getStringExtra("kiyori.appearance.fontType") ?: "system",
                systemFontName = input.getStringExtra("kiyori.appearance.systemFont") ?: "default",
                customFontPath = input.getStringExtra("kiyori.appearance.fontPath"),
                fontScale = input.getFloatExtra("kiyori.appearance.scale", 1f))
        }
        val colors = resolveKiyoriColorScheme(dark)
        com.kiyori.platform.window.KiyoriStatusBarAppearanceScope {
            com.kiyori.platform.window.KiyoriApplicationSystemBars(dark, colors.background,
                input.getBooleanExtra("kiyori.appearance.hideStatus", false))
            com.kiyori.design.theme.KiyoriTheme(colorScheme = colors, typography = typography) { content(dark) }
        }
    }
}
