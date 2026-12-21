package com.kiyori.feature.settings.screens.theme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CharacterCard
import com.ai.assistance.operit.data.model.CharacterGroupCard
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.sections.SaveThemeSettingsAction
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriConfirmDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

internal data class ThemeSettingsShared(
    val context: android.content.Context,
    val preferencesManager: UserPreferencesManager,
    val displayPreferencesManager: DisplayPreferencesManager,
    val scope: CoroutineScope,
    val activePrompt: ActivePrompt,
    val activeCharacterCard: CharacterCard?,
    val activeCharacterGroup: CharacterGroupCard?,
    val activeThemeTargetName: String?,
    val activeThemeTargetAvatarUri: String?,
    val isGroupThemeTarget: Boolean,
    val saveThemeSettingsWithCharacterCard: SaveThemeSettingsAction,
    val onFeedback: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@NonRestartableComposable
@Composable
internal fun ThemeSettingsContent(
    initialSection: String = "BASIC",
    onFeedback: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val displayPreferencesManager = remember { DisplayPreferencesManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val characterGroupCardManager = remember { CharacterGroupCardManager.getInstance(context) }
    val activePromptManager = remember { ActivePromptManager.getInstance(context) }

    val activePrompt by activePromptManager.activePromptFlow.collectAsState(
        initial = ActivePrompt.CharacterCard(CharacterCardManager.DEFAULT_CHARACTER_CARD_ID),
    )
    val activeCharacterCard by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCardFlow(prompt.id)
            is ActivePrompt.CharacterGroup -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activeCharacterGroup by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterGroup -> characterGroupCardManager.getCharacterGroupCardFlow(prompt.id)
            is ActivePrompt.CharacterCard -> flowOf(null)
        }
    }.collectAsState(initial = null)

    ThemeSettingsContentEditor(
        initialSection = initialSection,
        preferencesManager = preferencesManager,
        displayPreferencesManager = displayPreferencesManager,
        scope = scope,
        activePrompt = activePrompt,
        activeCharacterCard = activeCharacterCard,
        activeCharacterGroup = activeCharacterGroup,
        onFeedback = onFeedback,
    )
}

@Composable
internal fun ThemeSettingsContentEditor(
    initialSection: String = "BASIC",
    preferencesManager: UserPreferencesManager,
    displayPreferencesManager: DisplayPreferencesManager,
    scope: CoroutineScope,
    activePrompt: ActivePrompt,
    activeCharacterCard: CharacterCard?,
    activeCharacterGroup: CharacterGroupCard?,
    onFeedback: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activeCardAvatarUri by remember(activeCharacterCard?.id) {
        activeCharacterCard?.id?.let { preferencesManager.getAiAvatarForCharacterCardFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeGroupAvatarUri by remember(activeCharacterGroup?.id) {
        activeCharacterGroup?.id?.let { preferencesManager.getAiAvatarForCharacterGroupFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)
    val cardColors =
        CardDefaults.cardColors(
            containerColor = LocalKiyoriSettingsColors.current.cardBackground,
        )
    val sections = rememberSaveableStateHolder()
    var selectedThemeTab by rememberSaveable(initialSection) {
        mutableStateOf(ThemeSettingsTab.entries.firstOrNull { it.name == initialSection } ?: ThemeSettingsTab.BASIC)
    }
    val writes = remember { Mutex() }
    val promptManager = remember(context) { ActivePromptManager.getInstance(context) }
    var showResetConfirmation by remember(activePrompt) { mutableStateOf(false) }
    var resetInProgress by remember { mutableStateOf(false) }
    var resetFailed by remember { mutableStateOf(false) }
    val activeThemeTargetName = activeCharacterGroup?.name ?: activeCharacterCard?.name
    val activeThemeTargetAvatarUri = activeGroupAvatarUri ?: activeCardAvatarUri
    val isGroupThemeTarget = activePrompt is ActivePrompt.CharacterGroup

    // Never attach a delayed picker result to a newly selected character.
    suspend fun requireCurrentTarget() {
        check(promptManager.activePromptFlow.first() == activePrompt)
    }

    fun saveThemeSettingsWithCharacterCard(saveAction: suspend () -> Unit) {
        if (resetInProgress) return
        scope.launch {
            try {
                writes.withLock {
                    requireCurrentTarget()
                    saveAction()
                    requireCurrentTarget()
                    when (activePrompt) {
                        is ActivePrompt.CharacterGroup ->
                            preferencesManager.saveCurrentThemeToCharacterGroup(activePrompt.id)
                        is ActivePrompt.CharacterCard ->
                            preferencesManager.saveCurrentThemeToCharacterCard(activePrompt.id)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("ThemeSettings", "Theme write failed (${error.javaClass.simpleName})")
                onFeedback(resources.getString(R.string.kiyori_settings_operation_failed))
            }
        }
    }

    val shared = ThemeSettingsShared(
        context = context,
        preferencesManager = preferencesManager,
        displayPreferencesManager = displayPreferencesManager,
        scope = scope,
        activePrompt = activePrompt,
        activeCharacterCard = activeCharacterCard,
        activeCharacterGroup = activeCharacterGroup,
        activeThemeTargetName = activeThemeTargetName,
        activeThemeTargetAvatarUri = activeThemeTargetAvatarUri,
        isGroupThemeTarget = isGroupThemeTarget,
        saveThemeSettingsWithCharacterCard = ::saveThemeSettingsWithCharacterCard,
        onFeedback = onFeedback,
    )

    val showSaved = { onFeedback(resources.getString(R.string.theme_saved)) }
    ThemeSettingsTabbedContent(
        selectedTab = selectedThemeTab,
        onSelectedTabChange = { selectedThemeTab = it },
        modifier = Modifier.fillMaxSize(),
    ) {
        sections.SaveableStateProvider(selectedThemeTab.name) {
            val scrollState = rememberScrollState()
            key(activePrompt) {
                ThemeStudioPage(
                    selectedTab = selectedThemeTab,
                    scrollState = scrollState,
                    basicContent = { ThemeSettingsBasicTab(shared, showSaved) },
                    schemesContent = { ThemeSettingsSchemesTab(shared) },
                    fontContent = { ThemeSettingsFontTab(shared, showSaved) },
                    backgroundContent = { ThemeSettingsBackgroundTab(shared, cardColors, scrollState, showSaved) },
                    chatTabContent = { ThemeSettingsChatTab(shared, cardColors, scrollState, footerContent = {}) },
                    inputContent = { ThemeSettingsInputTab(shared) },
                    interfaceContent = { ThemeSettingsInterfaceTab(shared, cardColors) },
                    footerContent = {
                        ThemeSettingsFooter(onReset = {
                            resetFailed = false
                            showResetConfirmation = true
                        })
                    },
                )
            }
        }
    }

    if (showResetConfirmation) {
        KiyoriConfirmDialog(
            onDismiss = { if (!resetInProgress) showResetConfirmation = false },
            title = stringResource(R.string.theme_reset),
            message =
                stringResource(
                    if (resetFailed) R.string.kiyori_settings_operation_failed
                    else R.string.kiyori_theme_reset_confirm,
                ),
            destructive = true,
            busy = resetInProgress,
            confirmText = stringResource(R.string.reset),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                resetInProgress = true
                resetFailed = false
                scope.launch {
                    try {
                        writes.withLock {
                            requireCurrentTarget()
                            preferencesManager.resetThemeSettings()
                            when (activePrompt) {
                                is ActivePrompt.CharacterGroup -> preferencesManager.deleteCharacterGroupTheme(activePrompt.id)
                                is ActivePrompt.CharacterCard -> preferencesManager.deleteCharacterCardTheme(activePrompt.id)
                            }
                        }
                        showResetConfirmation = false
                        onFeedback(resources.getString(R.string.theme_saved))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        AppLogger.e("ThemeSettings", "Theme reset failed", error)
                        resetFailed = true
                    } finally {
                        resetInProgress = false
                    }
                }
            },
        )
    }
}
