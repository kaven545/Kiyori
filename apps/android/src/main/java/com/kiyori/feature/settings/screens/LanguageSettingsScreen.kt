package com.kiyori.feature.settings.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 语言设置界面。
 */
@Composable
fun LanguageSettingsScreen(
    onBackPressed: () -> Unit,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val colors = LocalKiyoriSettingsColors.current
    val feedback = rememberKiyoriSnackbarFeedback()
    var currentLanguage by remember { mutableStateOf(LocaleUtils.getCurrentLanguage(context)) }
    val supportedLanguages = remember { LocaleUtils.getSupportedLanguages() }
    var isChangingLanguage by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        currentLanguage = LocaleUtils.getCurrentLanguage(context)
    }

    // 切换语言期间阻止返回，避免未完成重启就切回旧页面导致多语言混杂。
    BackHandler(enabled = isChangingLanguage) {}

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_language_settings),
        onBack = { if (!isChangingLanguage) onBackPressed() },
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isChangingLanguage) {
                KiyoriSettingsSectionCard(
                    title = stringResource(R.string.select_language),
                    icon = Icons.Default.Language,
                    iconTone = KiyoriSemanticTone.BLUE,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                        Text(
                            text = stringResource(id = R.string.language_changing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.primaryText,
                        )
                    }
                }
            } else {
                KiyoriSettingsSectionCard(
                    title = stringResource(R.string.select_language),
                    icon = Icons.Default.Language,
                    iconTone = KiyoriSemanticTone.BLUE,
                ) {
                    supportedLanguages.forEachIndexed { index, language ->
                        if (index > 0) {
                            KiyoriSettingsSectionDivider()
                        }
                        LanguageItem(
                            language = language,
                            isSelected = language.code == currentLanguage,
                            onClick = {
                                if (language.code != currentLanguage && !isChangingLanguage) {
                                    isChangingLanguage = true
                                    LocaleUtils.setAppLanguage(context, language.code)
                                    feedback.show(localizedResources.getString(R.string.language_changed))
                                    scope.launch {
                                        delay(500)
                                        val intent =
                                            Intent(context, MainActivity::class.java).apply {
                                                flags =
                                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                                        Intent.FLAG_ACTIVITY_CLEAR_TASK
                                            }
                                        context.startActivity(intent)
                                    }
                                }
                            },
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.card,
                color = colors.cardBackground,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.padding(top = 2.dp).size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.language_info),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
            }
        }
    }
}

@Composable
fun LanguageItem(
    language: LocaleUtils.Language,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = language.displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isSelected) colors.accent else colors.primaryText,
            )
            if (language.nativeName != language.displayName) {
                Text(
                    text = language.nativeName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
