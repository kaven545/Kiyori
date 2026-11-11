package io.legado.app.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.widget.components.settingItem.DropdownListSettingItem
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.progressIndicator.AppCircularProgressIndicator
import io.legado.app.ui.widget.components.progressIndicator.AppLinearProgressIndicator
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.text.MarkdownBlock

@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    onIntent: (OnboardingIntent) -> Unit,
) {
    BackHandler {
        onIntent(OnboardingIntent.Prev)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            androidx.compose.material3.Icon(
                imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Filled.LibraryBooks,
                contentDescription = null,
                tint = LegadoTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 16.dp)
                    .size(48.dp)
            )
            AppText(
                text = pageTitle(state.page),
                style = LegadoTheme.typography.headlineLargeEmphasized,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
            AppText(
                text = pageSummary(state.page),
                style = LegadoTheme.typography.bodyLargeEmphasized,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp)
            )
            AppLinearProgressIndicator(
                progress = state.page * 1f / state.pageCount,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Crossfade(
            targetState = state.page,
            label = "onboarding-page",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    when (page) {
                        0 -> WelcomePage()
                        1 -> WebDavPage(state, onIntent)
                        2 -> BookFolderPage(state, onIntent)
                        else -> ThemePage(state, onIntent)
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            MediumTonalButton(
                onClick = { onIntent(OnboardingIntent.Next) },
                text = nextButtonText(state.page, state.pageCount),
                icon = Icons.AutoMirrored.Filled.ArrowForward
            )
        }
    }

    BusyDialog(state, onIntent)
    BackupSelectorDialog(state, onIntent)
    RestoreErrorDialog(state, onIntent)
}

@Composable
private fun BusyDialog(state: OnboardingUiState, onIntent: (OnboardingIntent) -> Unit) {
    val busyText = state.busyText ?: return
    AppAlertDialog(
        show = true,
        onDismissRequest = { onIntent(OnboardingIntent.CancelBusy) },
        content = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppCircularProgressIndicator(modifier = Modifier.size(28.dp))
                AppText(text = busyText)
            }
        }
    )
}

@Composable
private fun BackupSelectorDialog(state: OnboardingUiState, onIntent: (OnboardingIntent) -> Unit) {
    val backupNames = state.backupNames ?: return
    AppAlertDialog(
        show = true,
        onDismissRequest = { onIntent(OnboardingIntent.DismissBackupSelector) },
        title = stringResource(R.string.select_restore_file),
        onDismiss = { onIntent(OnboardingIntent.DismissBackupSelector) },
        content = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                backupNames.forEach { name ->
                    AppText(
                        text = name,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onIntent(OnboardingIntent.RestoreBackup(name)) }
                            .padding(vertical = 10.dp, horizontal = 4.dp)
                    )
                }
            }
        }
    )
}

@Composable
private fun RestoreErrorDialog(state: OnboardingUiState, onIntent: (OnboardingIntent) -> Unit) {
    val message = state.restoreErrorMessage ?: return
    AppAlertDialog(
        show = true,
        onDismissRequest = { onIntent(OnboardingIntent.DismissRestoreError) },
        title = stringResource(R.string.restore),
        text = message,
        confirmText = stringResource(R.string.legado_md3_ok),
        onConfirm = { onIntent(OnboardingIntent.StartLocalRestore) },
        onDismiss = { onIntent(OnboardingIntent.DismissRestoreError) }
    )
}

@Composable
private fun WelcomePage() {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        AppText(
            text = "开始使用阅读",
            style = LegadoTheme.typography.titleMedium,
            color = LegadoTheme.colorScheme.secondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        AppText(
            text = "将书籍集中到书架，通过书源发现内容，也可以打开自己的 TXT、EPUB 和漫画。\n\n接下来可以设置备份和书籍目录；这些选项也能稍后在阅读设置中调整。开源来源与许可保留在“关于阅读”中。",
            style = LegadoTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun WebDavPage(state: OnboardingUiState, onIntent: (OnboardingIntent) -> Unit) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AppTextField(
            value = state.webDavUrl,
            onValueChange = { onIntent(OnboardingIntent.UpdateWebDavUrl(it)) },
            label = stringResource(R.string.web_dav_url),
            modifier = Modifier.fillMaxWidth()
        )
        AppTextField(
            value = state.webDavAccount,
            onValueChange = { onIntent(OnboardingIntent.UpdateWebDavAccount(it)) },
            label = stringResource(R.string.web_dav_account),
            modifier = Modifier.fillMaxWidth()
        )
        AppTextField(
            value = state.webDavPassword,
            onValueChange = { onIntent(OnboardingIntent.UpdateWebDavPassword(it)) },
            label = stringResource(R.string.web_dav_pw),
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            MediumTonalButton(
                onClick = { onIntent(OnboardingIntent.FetchBackups) },
                text = stringResource(R.string.restore),
                modifier = Modifier.weight(1f)
            )
            MediumTonalButton(
                onClick = { onIntent(OnboardingIntent.SaveAndTestWebDav) },
                text = stringResource(R.string.action_save),
                modifier = Modifier.weight(1f)
            )
        }
        AppText(
            text = stringResource(R.string.set_local_password_summary),
            style = LegadoTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 8.dp)
        )
        AppTextField(
            value = state.appAccessPassword,
            onValueChange = { onIntent(OnboardingIntent.UpdateAppAccessPassword(it)) },
            label = stringResource(R.string.set_local_password),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun BookFolderPage(state: OnboardingUiState, onIntent: (OnboardingIntent) -> Unit) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        AppText(
            text = stringResource(R.string.welcome_book_folder_tip),
            style = LegadoTheme.typography.bodySmall,
            color = LegadoTheme.colorScheme.onSurfaceVariant
        )
        AppText(
            text = stringResource(R.string.select_book_folder),
            style = LegadoTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 12.dp)
        )
        AppText(
            text = state.bookFolderUri
                ?: stringResource(R.string.welcome_book_folder_not_selected),
            style = LegadoTheme.typography.bodySmall,
            color = LegadoTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp)
        )
        MediumTonalButton(
            onClick = { onIntent(OnboardingIntent.SelectFolder) },
            text = stringResource(R.string.select_folder),
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
private fun ThemePage(state: OnboardingUiState, onIntent: (OnboardingIntent) -> Unit) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        DropdownListSettingItem(title = stringResource(R.string.theme_mode),
            selectedValue = state.themeMode,
            displayEntries = stringArrayResource(R.array.theme_mode),
            entryValues = stringArrayResource(R.array.theme_mode_v),
            onValueChange = { onIntent(OnboardingIntent.SetThemeMode(it)) })
        AppText("阅读使用 Kiyori 的统一界面。正文的字体、背景与排版可在阅读设置中调整。",
            style = LegadoTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun pageTitle(page: Int): String = if (page == 0) "Kiyori 阅读" else stringResource(
    when (page) {
        0 -> R.string.onboarding_title_welcome
        1 -> R.string.onboarding_title_backup
        2 -> R.string.onboarding_title_book_folder
        else -> R.string.onboarding_title_theme
    }
)

@Composable
private fun pageSummary(page: Int): String = if (page == 0) "书架、书源与阅读工作台" else stringResource(
    when (page) {
        0 -> R.string.onboarding_summary_welcome
        1 -> R.string.onboarding_summary_backup
        2 -> R.string.onboarding_summary_book_folder
        else -> R.string.onboarding_summary_theme
    }
)

@Composable
private fun nextButtonText(page: Int, pageCount: Int): String = stringResource(
    when {
        page == pageCount - 1 -> R.string.onboarding_next_done
        else -> R.string.onboarding_next_step
    }
)
