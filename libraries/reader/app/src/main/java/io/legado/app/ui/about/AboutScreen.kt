package io.legado.app.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.legado.app.BuildConfig
import io.legado.app.R
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.log.CrashLogSheet
import io.legado.app.ui.widget.components.modalBottomSheet.MarkdownSheet
import io.legado.app.ui.widget.components.progressIndicator.AppCircularProgressIndicator
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.SettingItem
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AboutScreen(
    state: AboutUiState,
    onIntent: (AboutIntent) -> Unit,
    onOpenLicenses: () -> Unit,
    onBack: () -> Unit = {},
    versionName: String = BuildConfig.MD3_ABOUT_VERSION,
) {
    val licenseTitle = stringResource(R.string.about_license_title)
    ReaderSettingsPage(title = "关于阅读", onBack = onBack) {
        SplicedColumnGroup(title = "内置阅读") {
            SettingItem(title = "Kiyori 阅读", description = "书架、书源、统一语音朗读与 Kiyori AI 伴读工作台",
                option = "上游版本 $versionName")
            ClickableSettingItem(title = "开源来源", description = "Legado / Legado with MD3",
                onClick = { onIntent(AboutIntent.OpenUrl("https://github.com/HapeLee/legado-with-MD3")) })
        }
        SplicedColumnGroup(title = "开源许可") {
            ClickableSettingItem(title = stringResource(R.string.license),
                onClick = { onIntent(AboutIntent.ShowMdFile(licenseTitle, "LICENSE.md")) })
            ClickableSettingItem(title = stringResource(R.string.about_third_party_licenses), onClick = onOpenLicenses)
        }
        SplicedColumnGroup(title = "诊断与维护") {
            ClickableSettingItem(title = stringResource(R.string.crash_log),
                onClick = { onIntent(AboutIntent.ShowCrashLogs) })
            ClickableSettingItem(title = stringResource(R.string.save_log),
                onClick = { onIntent(AboutIntent.SaveLog) })
            ClickableSettingItem(title = stringResource(R.string.create_heap_dump),
                onClick = { onIntent(AboutIntent.CreateHeapDump) })
        }
    }
    AboutOverlays(state = state, onIntent = onIntent)
}

@Composable
private fun AboutOverlays(
    state: AboutUiState,
    onIntent: (AboutIntent) -> Unit,
) {
    val currentSheet = state.sheet
    var renderedSheet by remember { mutableStateOf<AboutSheet>(AboutSheet.None) }
    LaunchedEffect(currentSheet) {
        if (currentSheet is AboutSheet.None) {
            delay(300)
            renderedSheet = AboutSheet.None
        } else {
            renderedSheet = currentSheet
        }
    }

    when (val sheet = renderedSheet) {
        is AboutSheet.None -> Unit
        is AboutSheet.Markdown -> MarkdownSheet(
            show = currentSheet is AboutSheet.Markdown,
            title = sheet.title,
            content = sheet.content,
            onDismissRequest = { onIntent(AboutIntent.DismissSheet) },
        )

        is AboutSheet.CrashLogs -> CrashLogSheet(
            show = currentSheet is AboutSheet.CrashLogs,
            logFiles = state.crashLogFiles,
            onDismissRequest = { onIntent(AboutIntent.DismissSheet) },
            onReadFile = { onIntent(AboutIntent.ReadCrashFile(it)) },
            onClear = { onIntent(AboutIntent.ClearCrashLogs) },
        )

        is AboutSheet.Update -> UpdateSheet(
            show = currentSheet is AboutSheet.Update,
            updateInfo = sheet.updateInfo,
            updateToVariant = state.updateToVariant,
            mode = sheet.mode,
            onDismissRequest = { onIntent(AboutIntent.DismissSheet) },
            onStartDownload = { onIntent(AboutIntent.StartDownload) },
        )
    }

    AppAlertDialog(
        show = state.dialog is AboutDialog.CheckingUpdate,
        onDismissRequest = {},
        content = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AppCircularProgressIndicator()
            }
        }
    )
}
