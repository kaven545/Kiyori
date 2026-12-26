package com.kiyori.ui.components.navigation

import androidx.compose.runtime.compositionLocalOf

/** Requests that the Kiyori host open a specific URL in the shared browser runtime (which uses built-in proxy). */
val LocalOpenUrlInBrowser = compositionLocalOf<((String) -> Unit)?> { null }

/** Requests that the Kiyori host navigate to the dedicated Codex configuration page. */
internal val LocalOpenCodexAccounts = compositionLocalOf<(() -> Unit)?> { null }
val LocalOpenCodexSettings = compositionLocalOf<(() -> Unit)?> { null }

/** Requests that the Kiyori host navigate to the Antigravity account page from chat model picker. */
internal val LocalOpenAntigravityAccount = compositionLocalOf<(() -> Unit)?> { null }
internal val LocalAntigravityOpenedFromChat = compositionLocalOf { false }
