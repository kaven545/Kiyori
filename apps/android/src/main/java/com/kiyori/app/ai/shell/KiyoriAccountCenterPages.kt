package com.kiyori.app.ai.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage

@Composable
internal fun KiyoriAccountDetailPage(
    onOpenAccess: () -> Unit,
    onOpenSecurity: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "kiyori_account_detail") {
            KiyoriAccountSection(
                mode = KiyoriAccountSectionMode.DETAIL,
                onOpenAccess = onOpenAccess,
                onOpenSecurity = onOpenSecurity,
            )
        }
    }
}

@Composable
internal fun KiyoriAccountAccessPage(
    onOpenKiyoriAccountDetail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_access_group),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "kiyori_account_access") {
            KiyoriAccountSection(
                mode = KiyoriAccountSectionMode.ACCESS,
                onOpenKiyoriAccountDetail = onOpenKiyoriAccountDetail,
            )
        }
    }
}

@Composable
internal fun KiyoriAccountSecurityPage(
    onOpenKiyoriAccountDetail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.kiyori_account_security_group),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "kiyori_account_security") {
            KiyoriAccountSection(
                mode = KiyoriAccountSectionMode.SECURITY,
                onOpenKiyoriAccountDetail = onOpenKiyoriAccountDetail,
            )
        }
    }
}
