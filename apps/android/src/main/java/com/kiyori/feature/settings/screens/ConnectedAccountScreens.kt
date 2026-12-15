package com.kiyori.feature.settings.screens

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
import com.kiyori.app.ai.shell.KiyoriBilibiliAccountSection
import com.kiyori.app.ai.shell.KiyoriDoubaoAccountSection
import com.kiyori.integration.ai.KiyoriBangumiAccountSection
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage

@Composable
internal fun BilibiliAccountScreen(onBackPressed: () -> Unit) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_account_provider_bilibili),
        onBack = onBackPressed,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            KiyoriBilibiliAccountSection()
        }
    }
}

@Composable
internal fun DoubaoAccountScreen(onBackPressed: () -> Unit) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_account_provider_doubao),
        onBack = onBackPressed,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            KiyoriDoubaoAccountSection()
        }
    }
}

@Composable
internal fun BangumiAccountScreen(onBackPressed: () -> Unit) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_account_provider_bangumi),
        onBack = onBackPressed,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            KiyoriBangumiAccountSection()
        }
    }
}
