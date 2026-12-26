package com.kiyori.app.ai.navigation

import android.content.Context
import androidx.compose.runtime.Composable
import com.kiyori.ui.components.accounts.LoginBrowserPicker as SharedLoginBrowserPicker
import com.kiyori.ui.components.accounts.copyLoginSecret as sharedCopyLoginSecret
import com.kiyori.ui.components.accounts.isExternalBrowser as sharedIsExternalBrowser
import com.kiyori.ui.components.accounts.loginBrowsers as sharedLoginBrowsers
import com.kiyori.ui.components.accounts.rememberBrowserChoice as sharedRememberBrowserChoice

internal typealias LoginBrowser = com.kiyori.ui.components.accounts.LoginBrowser

internal fun Context.copyLoginSecret(label: String, value: String): Boolean =
    sharedCopyLoginSecret(label, value)

internal fun isExternalBrowser(pkg: String): Boolean =
    sharedIsExternalBrowser(pkg)

internal fun Context.loginBrowsers(): List<LoginBrowser> =
    sharedLoginBrowsers()

@Composable
internal fun rememberBrowserChoice(): ((LoginBrowser) -> Unit) -> Unit =
    sharedRememberBrowserChoice()

@Composable
internal fun LoginBrowserPicker(
    onDismiss: () -> Unit,
    onSelect: (LoginBrowser) -> Unit,
    onCopyLink: (() -> Unit)? = null,
) = SharedLoginBrowserPicker(
    onDismiss = onDismiss,
    onSelect = onSelect,
    onCopyLink = onCopyLink,
)
