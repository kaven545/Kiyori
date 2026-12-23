package com.kiyori.app.ai.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.integration.ai.KiyoriBangumiAccountSection
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage

@Composable
internal fun BilibiliAccountScreen(onBackPressed: () -> Unit) {
    ConnectedAccountPage(stringResource(R.string.kiyori_account_provider_bilibili), onBackPressed) {
        KiyoriBilibiliAccountSection()
    }
}

@Composable
internal fun DoubaoAccountScreen(onBackPressed: () -> Unit) {
    ConnectedAccountPage(stringResource(R.string.kiyori_account_provider_doubao), onBackPressed) {
        KiyoriDoubaoAccountSection()
    }
}

@Composable
internal fun BangumiAccountScreen(onBackPressed: () -> Unit) {
    ConnectedAccountPage(stringResource(R.string.kiyori_account_provider_bangumi), onBackPressed) {
        KiyoriBangumiAccountSection()
    }
}

@Composable
private fun ConnectedAccountPage(
    title: String,
    onBack: () -> Unit,
    section: @Composable () -> Unit,
) {
    KiyoriSettingsWorkspacePage(title = title, onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
        ) {
            section()
        }
    }
}
