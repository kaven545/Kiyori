package io.legado.app.ui.config.labConfig

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun LabConfigRouteScreen(
    onBackClick: () -> Unit,
    viewModel: LabConfigViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.lab_page_estimate_diagnostics_share_title)
    LaunchedEffect(viewModel) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                is LabConfigEffect.SharePageEstimateDiagnostics -> {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        putExtra(Intent.EXTRA_TEXT, effect.text)
                        type = "text/plain"
                    }
                    context.startActivity(Intent.createChooser(sendIntent, shareTitle))
                }
            }
        }
    }
    LabConfigScreen(
        state = viewModel.uiState.collectAsStateWithLifecycle().value,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
    )
}

@Composable
fun LabConfigScreen(
    state: LabConfigUiState,
    onIntent: (LabConfigIntent) -> Unit,
    onBackClick: () -> Unit,
) {
    val settings = state.settings
    ReaderSettingsPage(
        title = "实验室",
        onBack = onBackClick,
    ) {
        SplicedColumnGroup(title = "实验性功能") {
            SwitchSettingItem(
                title = stringResource(R.string.lab_enabled_title),
                description = stringResource(R.string.lab_enabled_summary),
                checked = settings.enabled,
                onCheckedChange = { onIntent(LabConfigIntent.SetEnabled(it)) },
            )
        }
        AnimatedVisibility(visible = settings.enabled) {
            SplicedColumnGroup(title = stringResource(R.string.lab_display)) {
                SwitchSettingItem(
                    title = stringResource(R.string.lab_eink_display_title),
                    description = stringResource(R.string.lab_eink_display_summary),
                    checked = settings.eInkDisplay,
                    onCheckedChange = { onIntent(LabConfigIntent.SetEInkDisplay(it)) },
                )
                if (settings.eInkDisplay) {
                    HintText(R.string.lab_eink_display_hint)
                }
            }
        }
        SplicedColumnGroup(title = stringResource(R.string.lab_diagnostics)) {
            ClickableSettingItem(
                title = stringResource(R.string.lab_page_estimate_diagnostics_title),
                description = stringResource(R.string.lab_page_estimate_diagnostics_summary),
                option = stringResource(
                    R.string.lab_page_estimate_diagnostics_count,
                    state.pageEstimateDiagnosticCount,
                ),
                onClick = { onIntent(LabConfigIntent.ExportPageEstimateDiagnostics) },
            )
        }
    }
}

@Composable
private fun HintText(textRes: Int) {
    Text(
        text = stringResource(textRes),
        style = LegadoTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}
