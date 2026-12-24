package com.kiyori.integration.webtoapp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.kiyori.app.ai.components.KiyoriEmbeddedSettingsNavigation
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import com.kiyori.app.ai.shell.KiyoriAppearanceSettingsAction
import com.kiyori.app.ai.shell.KiyoriAppearanceSettingsPage
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.feature.settings.screens.GlobalFontSettingsScreen
import com.kiyori.feature.settings.screens.LanguageSettingsScreen
import com.kiyori.platform.util.LocaleUtils
import com.webtoapp.embedded.WebToAppDesign

private enum class WebToAppAppearanceRoute {
    ROOT,
    GLOBAL_FONT,
    LANGUAGE,
}

/** 设置由主进程原 owner 写入，返回外观与语言快照，子进程不打开宿主 DataStore。 */
class WebToAppAppearanceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KiyoriTheme {
                KiyoriSettingsTheme {
                    var route by rememberSaveable { mutableStateOf(WebToAppAppearanceRoute.ROOT) }
                    BackHandler(enabled = route != WebToAppAppearanceRoute.ROOT) {
                        route = WebToAppAppearanceRoute.ROOT
                    }
                    when (route) {
                        WebToAppAppearanceRoute.ROOT -> {
                            CompositionLocalProvider(
                                LocalKiyoriEmbeddedSettingsNavigation provides
                                    KiyoriEmbeddedSettingsNavigation(
                                        icon = KiyoriSettingsNavigationIcon.BACK,
                                        onClick = ::finish,
                                    ),
                            ) {
                                KiyoriAppearanceSettingsPage(
                                    showChatAppearanceLink = false,
                                    onAction = { action ->
                                        when (action) {
                                            KiyoriAppearanceSettingsAction.OPEN_GLOBAL_FONT ->
                                                route = WebToAppAppearanceRoute.GLOBAL_FONT
                                            KiyoriAppearanceSettingsAction.OPEN_LANGUAGE ->
                                                route = WebToAppAppearanceRoute.LANGUAGE
                                            KiyoriAppearanceSettingsAction.OPEN_CHAT_APPEARANCE -> Unit
                                        }
                                    },
                                )
                            }
                        }

                        WebToAppAppearanceRoute.GLOBAL_FONT -> {
                            GlobalFontSettingsScreen(
                                onBackPressed = { route = WebToAppAppearanceRoute.ROOT },
                            )
                        }

                        WebToAppAppearanceRoute.LANGUAGE -> {
                            LanguageSettingsScreen(
                                onBackPressed = { route = WebToAppAppearanceRoute.ROOT },
                            )
                        }
                    }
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
