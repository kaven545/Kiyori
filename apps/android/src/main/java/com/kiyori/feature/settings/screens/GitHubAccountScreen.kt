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
import com.kiyori.integration.ai.KiyoriGitHubAccountSection
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage

@Composable
fun GitHubAccountScreen(onBackPressed: () -> Unit) {
    KiyoriSettingsWorkspacePage(title = stringResource(R.string.github_account), onBack = onBackPressed) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
        ) {
            KiyoriGitHubAccountSection()
        }
    }
}
