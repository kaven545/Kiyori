package io.legado.app.ui.config.translation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.domain.model.TranslationConstants
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.widget.components.settingItem.SliderSettingItem
import org.koin.androidx.compose.koinViewModel

@Composable
fun TranslationConfigRouteScreen(
    onBackClick: () -> Unit,
    onNavigateToAi: () -> Unit,
    viewModel: TranslationConfigViewModel = koinViewModel(),
) {
    TranslationConfigScreen(
        state = viewModel.uiState.collectAsStateWithLifecycle().value,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
        onNavigateToAi = onNavigateToAi,
    )
}

@Composable
fun TranslationConfigScreen(
    state: TranslationConfigUiState,
    onIntent: (TranslationConfigIntent) -> Unit,
    onBackClick: () -> Unit,
    onNavigateToAi: () -> Unit,
) {
    val settings = state.settings
    ReaderSettingsPage(
        title = "翻译设置",
        onBack = onBackClick,
    ) {
        SplicedColumnGroup(title = stringResource(R.string.translation_provider)) {
            DropdownListSettingItem(
                title = stringResource(R.string.llm_provider),
                selectedValue = settings.provider,
                displayEntries = TranslationConstants.providerDisplayNames.toTypedArray(),
                entryValues = TranslationConstants.providerValues.toTypedArray(),
                onValueChange = { onIntent(TranslationConfigIntent.SetProvider(it)) },
            )
        }
        SplicedColumnGroup(title = stringResource(R.string.translation_options)) {
            DropdownListSettingItem(
                title = stringResource(R.string.llm_target_language),
                selectedValue = settings.targetLanguage,
                displayEntries = TranslationConstants.targetLanguages.map { it.second }.toTypedArray(),
                entryValues = TranslationConstants.targetLanguages.map { it.first }.toTypedArray(),
                onValueChange = { onIntent(TranslationConfigIntent.SetTargetLanguage(it)) },
            )
            SliderSettingItem(
                title = stringResource(R.string.llm_max_chars_per_chunk),
                value = settings.maxCharsPerChunk.toFloat(),
                defaultValue = 10000f,
                valueRange = 1000f..10000f,
                steps = 17,
                onValueChange = {
                    onIntent(TranslationConfigIntent.SetMaxCharsPerChunk(it.toInt()))
                },
            )
        }
        if (settings.provider == TranslationConstants.PROVIDER_APP_AI) {
            SplicedColumnGroup(title = stringResource(R.string.ai_config)) {
                ClickableSettingItem(
                    title = stringResource(R.string.translation_app_ai_provider),
                    description = stringResource(R.string.translation_app_ai_provider_summary),
                    onClick = onNavigateToAi,
                )
            }
        }
    }
}
